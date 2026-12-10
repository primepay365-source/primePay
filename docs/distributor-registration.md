# Distributor registration by a Master Distributor (step-by-step API)

A Master Distributor registers a Distributor in five steps. Each step is saved on the server as it is completed, so the
work survives a page reload or a switch of device. On submit, the registration becomes a normal **Pending approval**
account plus onboarding application. A Platform Admin then approves it on the existing **Onboarding approvals** page.
Nothing is ever approved automatically.

> **Update (change 032): every role, not only Distributor.** The same five steps now register any account below the
> creator, and the screen is the **Add user** page (`/distributors/register`):
>
> | Signed in as | Can register |
> |---|---|
> | Platform Admin | Super Distributor, Master Distributor, Distributor, Retailer |
> | Super Distributor | Master Distributor, Distributor, Retailer |
> | Master Distributor | Distributor, Retailer |
> | Distributor | Retailer |
> | Retailer | no one |
>
> - Step 1 takes `"role"` in the `request` part (default `DISTRIBUTOR`); it is stored as `target_role` and can't be
>   changed later. A role at or above the creator's own, or `ADMIN`, is refused with 403.
> - Each role has its own agreement: `GET /api/v1/distributors/agreement?role=RETAILER` returns `RETAILER-V1`, and so on.
> - The new account ID is prefixed by role from the same sequence: `SD-6xxxxx`, `MD-6xxxxx`, `DT-6xxxxx`, `RT-6xxxxx`.
> - Approval, limits on approval, and every check below are unchanged. The older one-page wizard
>   (`/distributors/onboard`) is kept only for adding another Platform Admin.
>
> Where this guide says "Master Distributor" and "Distributor", read "creator" and "new account".

> **Every identity check is simulated in this phase.** No email, SMS, Aadhaar (UIDAI), PAN or bank service is called.
> Simulated records carry `verification_mode = SIMULATED`, and API messages say "(simulated)". The real providers plug
> in behind the interfaces described in [Simulated verification](#simulated-verification).

## Contents

1. [Relation to the existing code](#relation-to-the-existing-code)
2. [Flow and statuses](#flow-and-statuses)
3. [Package structure](#package-structure)
4. [Database](#database)
5. [API](#api)
6. [Validation rules](#validation-rules)
7. [Security](#security)
8. [Simulated verification](#simulated-verification)
9. [Static test data](#static-test-data)
10. [Automated tests](#automated-tests)
11. [Manual API testing](#manual-api-testing)
12. [UI testing](#ui-testing)
13. [Open items](#open-items)

## Relation to the existing code

The module follows the project's layer packages: `controller`, `service`, `repository`, `entity`, `model`, `exception`.
It reuses existing building blocks rather than duplicating them. The requested class list was mapped as follows:

| Requested | Built as | Why |
| --- | --- | --- |
| `Distributor`, `DistributorPersonalInfo` | `DistributorRegistration` | Step 1 is the registration's own data. The Distributor *account* is the existing `AgentAccount`, created on submit. |
| `DistributorKycDetails`, `DistributorBankDetails`, `DistributorAgreement`, `DistributorDocument`, `DistributorRegistrationHistory` | Same names | Sensitive data sits in separate tables. |
| `DistributorVelocityLimits`, `DistributorCommissionSettings` | `DistributorVelocityLimit`, `DistributorCommissionSetting` | One row per direction or service. |
| `OtpVerification` | **Reused** (`pp_otp_verifications`) | It already stores BCrypt-hashed codes; this module adds purposes `DREG_EMAIL`, `DREG_MOBILE` and `DREG_AADHAAR`. |
| `DistributorService` + `DistributorServiceImpl` and 8 per-step services | `DistributorRegistrationService` | The project uses concrete `@Service` classes, not interface + Impl pairs. Format rules live in `DistributorValidationService`. |
| `DistributorOtpService` | Same name | |
| 7 controllers | `DistributorRegistrationController` | The project has one controller per feature. |
| `DistributorException`, `DistributorGlobalExceptionHandler` | **Reused** `BusinessException`, `ErrorCode`, `GlobalExceptionHandler` | This gives the same error format as the rest of the API. |
| `DistributorMapper`, `DistributorIdGenerator`, `DistributorValidationService`, `DistributorRegistrationStatus` | `DistributorRegistrationMapper`, `DistributorIdGenerator`, `DistributorValidationService`, `model/DistributorRegistrationStatus` | |
| `DistributorConstants` | Constants on the classes that use them | |
| PAN / IFSC / Aadhaar providers | New `KycVerifier`, `RegistrationOtpDelivery` interfaces; **reused** `BankVerifier` | Each has a simulated implementation only. |
| Approval | **Reused** `ApprovalService` | It now publishes `OnboardingDecidedEvent`, which this module listens to. |

The following existing classes changed:

- `DistributorOnboardingService`: the account-creation part of `submit` was extracted into
  `createPendingApplication(...)`, so the Add user wizard and this module share one code path.
- `ApprovalService`: publishes `OnboardingDecidedEvent` after each decision.
- `OtpVerification`: new `forChallenge(...)` factory.
- `BankVerifier`: the bank-name table is visible within the package, so the simulated IFSC lookup can use it.

The existing **Add user** wizard (`/api/v1/onboarding/distributors`) is unchanged and still works for every role.

## Flow and statuses

```
POST /personal-info ─► send/verify email OTP ─► send/verify mobile OTP     DRAFT → PERSONAL_INFO_COMPLETED
POST /{id}/kyc ─► send/verify Aadhaar OTP ─► verify PAN                     → KYC_COMPLETED
POST /verify-ifsc (optional preview) ─► POST /{id}/bank-information         → BANK_DETAILS_COMPLETED
POST /{id}/velocity-checks                                                  → VELOCITY_SETTINGS_COMPLETED
POST /{id}/commission-settings                                              → AGREEMENT_PENDING
GET /agreement ─► POST /{id}/agreement                                      → AGREEMENT_ACCEPTED
POST /{id}/submit   (generates DT-6xxxxx, account PENDING_APPROVAL)         → SUBMITTED
Platform Admin approves / rejects on Onboarding approvals                   → APPROVED / REJECTED
```

- Up to `AGREEMENT_ACCEPTED`, the status is **derived** from what is complete, always in step order. A later step
  can't count while an earlier one is missing.
- A step can't be saved before the previous one is done. Trying returns `409 INVALID_STATE` with the reason.
- Changing the email or mobile in step 1 clears that verification. Changing the Aadhaar or PAN clears its
  verification. The status drops back to match.
- `SUBMITTED` is set only by submit, and `APPROVED` / `REJECTED` only by the admin's decision. After submit, nothing
  can be edited.
- Every status change is written to `pp_distributor_registration_history`.
- On approval, the PAYIN and PAYOUT velocity limits become the Distributor's own transaction limits:
  - PAYIN is written to `ADD_FUNDS`; PAYOUT is written to `PAYOUT`.
  - The amount limits are min, max, daily and monthly. The count limits are 1,000 a day and 25,000 a month.
  - The account becomes Active with a wallet, as before.

## Package structure

```
com.primepay
├── controller/DistributorRegistrationController.java
├── entity/
│   ├── DistributorRegistration.java          (pp_distributor_registrations)
│   ├── DistributorKycDetails.java            (pp_distributor_kyc)
│   ├── DistributorBankDetails.java           (pp_distributor_bank)
│   ├── DistributorVelocityLimit.java         (pp_distributor_velocity_limits)
│   ├── DistributorCommissionSetting.java     (pp_distributor_commissions)
│   ├── DistributorAgreement.java             (pp_distributor_agreements)
│   ├── DistributorDocument.java              (pp_distributor_documents)
│   └── DistributorRegistrationHistory.java   (pp_distributor_registration_history)
├── model/   PersonalInformationRequest, OtpCodeRequest, KycDetailsRequest, BankInformationRequest,
│            IfscVerificationRequest, IfscDetailsResponse, VelocityChecksRequest, CommissionSettingsRequest,
│            AgreementAcceptanceRequest, AgreementDocumentResponse, DistributorRegistrationSummary,
│            DistributorRegistrationDetails, DistributorRegistrationStatusResponse, DistributorSubmitResponse,
│            DistributorRegistrationStatus, OnboardingDecidedEvent
├── repository/  DistributorRegistrationRepository, DistributorKycRepository, DistributorBankRepository,
│                DistributorAgreementRepository, DistributorDocumentRepository,
│                DistributorRegistrationHistoryRepository   (+ existing OtpVerificationRepository)
└── service/
    ├── DistributorRegistrationService.java   (all steps, submit, reads, approval listener)
    ├── DistributorValidationService.java     (Aadhaar/PAN/IFSC/account/age/velocity/commission rules)
    ├── DistributorOtpService.java            (hashed codes: expiry, attempts, resend interval)
    ├── RegistrationOtpDelivery.java          (interface + SimulatedRegistrationOtpDelivery)
    ├── KycVerifier.java                      (interface + SimulatedKycVerifier: PAN, IFSC)
    ├── DistributorIdGenerator.java           (DREG-YYMMDD-XXXXXX refs, DT-600001… IDs)
    └── DistributorRegistrationMapper.java    (entity → response; masks sensitive numbers)
```

## Database

The Liquibase changeset `031` is in `db/changelog/scripts/031-create-distributor-registration-tables.sql`, with a
rollback script. It is additive: it creates new tables only and changes no existing one.

```
agent_account 1 ──< pp_distributor_registrations >── 0..1 agent_account (created Distributor)
                          │  └── 0..1 distributor_onboarding (application on the approvals page)
                          ├── 0..1 pp_distributor_kyc
                          ├── 0..1 pp_distributor_bank
                          ├── 0..2 pp_distributor_velocity_limits   (PAYIN, PAYOUT)
                          ├── 0..n pp_distributor_commissions       (one per service)
                          ├── 0..1 pp_distributor_agreements
                          ├── 0..n pp_distributor_documents         (PROFILE_PHOTO)
                          └── 0..n pp_distributor_registration_history
```

**Constraints**

- Unique `registration_ref` and `distributor_code`.
- Unique `account_id` and `onboarding_id`.
- One open (not rejected) registration per email and per mobile, enforced by partial unique indexes.
- One KYC, bank and agreement row per registration.
- Unique `(registration, direction)` and `(registration, service)`.
- CHECK constraints on:
  - status values, account type and verification mode;
  - velocity order: `0 < min ≤ max ≤ daily ≤ monthly`;
  - commission value `≥ 0`.

**Audit columns** `created_at/by` and `updated_at/by` come from `AuditableEntity`, with a `version` column for
optimistic locking.

**Sensitive data**

- Aadhaar, PAN and the bank account number are stored AES-256-GCM encrypted (`FieldEncryptor`), with:
  - an HMAC-SHA256 hash, used to find duplicates without decrypting;
  - the last 4 characters.
- The API never returns them unmasked.
- OTP codes are stored only as BCrypt hashes.
- The photo is stored as `bytea` with its SHA-256.

## API

The base path is `/api/v1/distributors`, following the project's `/api/v1` convention. Every endpoint needs a
signed-in user. Responses use the standard envelope `{"success":true,"data":…,"message":…}`. Errors look like this:

```json
{"success":false,"error":{"code":"VALIDATION_FAILED","message":"Enter a valid PAN, for example ABCPE1234F."}}
```

> The requested paths had no registration id, for example `POST /api/distributors/kyc`. Step 1 now returns an `id`,
> and every later step is addressed as `/{id}/…`. That is the only way the server knows which registration a step
> belongs to.

| Method and path | Who | Body | Result |
| --- | --- | --- | --- |
| `POST /personal-info` | MD | multipart: `request` (JSON) + `photo` | 201, details |
| `PUT /{id}` | MD owner | multipart: `request` + optional `photo` | details |
| `POST /{id}/send-email-otp` | MD owner | – | message (simulated) |
| `POST /{id}/verify-email-otp` | MD owner | `{"code":"123456"}` | status |
| `POST /{id}/send-mobile-otp` | MD owner | – | message |
| `POST /{id}/verify-mobile-otp` | MD owner | `{"code":"123456"}` | status |
| `POST /{id}/kyc` | MD owner | KYC JSON | details |
| `POST /{id}/send-aadhaar-otp` | MD owner | – | message |
| `POST /{id}/verify-aadhaar-otp` | MD owner | `{"code":"123456"}` | status |
| `POST /{id}/verify-pan` | MD owner | – | status |
| `POST /verify-ifsc` | any signed-in user | `{"ifsc":"HDFC0001234"}` | bank, branch, city |
| `POST /{id}/bank-information` | MD owner | bank JSON | details |
| `POST /{id}/velocity-checks` | MD owner | velocity JSON | details |
| `POST /{id}/commission-settings` | MD owner | commission JSON | details |
| `GET /agreement` | any signed-in user | – | version, title, text |
| `POST /{id}/agreement` | MD owner | `{"agreementVersion":"DISTRIBUTOR-V1","accepted":true}` | status |
| `POST /{id}/submit` | MD owner | – | 201, Distributor ID and initial password |
| `GET /{id}` | owner, users above it, Admin | – | details (masked) |
| `GET /{id}/registration-status` | owner, users above it, Admin | – | status, steps, next step, history |
| `GET ?status=&page=&size=` | MD: own; SD: its network; Admin: all | – | page of summaries |

Approve and reject stay at `POST /api/v1/onboarding/distributors/applications/{onboardingId}/approve|reject` (Admin).

### Request and response examples

**Step 1, `POST /personal-info`** (multipart part `request`):

```json
{"firstName":"Ravi","lastName":"Kumar","email":"ravi.dt@example.com","mobile":"98765 01001",
 "alternateMobile":"9876509999","businessName":"Ravi Telecom",
 "businessAddress":"4-12 Station Road, Secunderabad 500003"}
```

```json
{"success":true,"message":"Registration started","data":{
  "id":1,"registrationRef":"DREG-261209-K7M2QX","status":"DRAFT","parentAccountId":12,"parentAccountCode":"MD-2014",
  "personal":{"firstName":"Ravi","lastName":"Kumar","email":"ravi.dt@example.com","emailVerified":false,
              "mobile":"+919876501001","mobileVerified":false,"alternateMobile":"+919876509999",
              "businessName":"Ravi Telecom","businessAddress":"4-12 Station Road, Secunderabad 500003","hasProfilePhoto":true},
  "kyc":null,"bank":null,"velocityLimits":[],"commissions":[],"agreement":null,"distributorCode":null, "…":"…"}}
```

**OTP send and verify:**

```json
// POST /1/send-email-otp
{"success":true,"data":{"message":"A verification code was sent to r•••@example.com (simulated).","developmentCode":null}}
// POST /1/verify-email-otp  {"code":"000000"}  → 400
{"success":false,"error":{"code":"VALIDATION_FAILED","message":"Wrong code. 4 tries left."}}
```

**Step 2, `POST /1/kyc`:**

```json
{"aadhaarNumber":"2345 6789 0124","nameOnAadhaar":"Ravi Kumar","dateOfBirth":"1990-04-15",
 "panNumber":"ABCPE1234F","nameOnPan":"Ravi Kumar"}
```

```json
"kyc":{"aadhaarMasked":"XXXX XXXX 0124","nameOnAadhaar":"Ravi Kumar","dateOfBirth":"1990-04-15","aadhaarVerified":false,
       "panMasked":"XXXXX1234F","nameOnPan":"Ravi Kumar","panVerified":false,"verificationMode":"SIMULATED"}
```

**Step 3, `POST /verify-ifsc`** → `{"ifsc":"HDFC0001234","bankName":"HDFC Bank","branch":"Simulated branch 001234","city":"Simulated city","verificationMode":"SIMULATED"}`

`POST /1/bank-information`:

```json
{"accountNumber":"501002345678","confirmAccountNumber":"501002345678","ifsc":"HDFC0001234",
 "accountType":"CURRENT","holderName":"Ravi Kumar"}
```

**Step 4, `POST /1/velocity-checks`** (amounts in rupees):

```json
{"payins": {"minTransactionAmount":100,"maxTransactionLimit":50000,"dailyVolumeLimit":200000,"monthlyVolumeLimit":2000000},
 "payouts":{"minTransactionAmount":100,"maxTransactionLimit":50000,"dailyVolumeLimit":200000,"monthlyVolumeLimit":3000000}}
```

`POST /1/commission-settings`:

```json
{"settings":[{"serviceCode":"PAYIN","commissionType":"PERCENT","value":0.50},
             {"serviceCode":"PAYOUT","commissionType":"PERCENT","value":0.40},
             {"serviceCode":"BILL_PAYMENT","commissionType":"FLAT","value":2}]}
```

**Step 5, `POST /1/agreement`** `{"agreementVersion":"DISTRIBUTOR-V1","accepted":true}`, then `POST /1/submit`:

```json
{"success":true,"message":"Submitted for Platform Admin approval","data":{
  "registrationId":1,"distributorCode":"DT-600001","accountId":57,"onboardingId":31,"username":"dt-600001",
  "initialPassword":"<shown once>","status":"SUBMITTED","submittedAt":"2026-12-09T16:05:11+05:30"}}
```

**`GET /1/registration-status`:**

```json
{"id":1,"registrationRef":"DREG-261209-K7M2QX","status":"SUBMITTED",
 "steps":{"personalInfo":true,"emailVerified":true,"mobileVerified":true,"kyc":true,"aadhaarVerified":true,
          "panVerified":true,"bank":true,"velocity":true,"commission":true,"agreement":true},
 "nextStep":"wait for Platform Admin approval","distributorCode":"DT-600001",
 "history":[{"fromStatus":null,"toStatus":"DRAFT","note":"Registration started","changedAt":"…"}, "…"]}
```

## Validation rules

| Field | Rule | Error |
| --- | --- | --- |
| Names | Required; letters, spaces, `. ' -`; up to 80 | 400 |
| Email | Valid address; not used by any account or another open registration | 400 / 409 |
| Mobile, alternative mobile | 10-digit Indian mobile (6-9…), stored `+91…`; the alternative must differ | 400 |
| Mobile | Not used by any account or another open registration | 409 |
| Business name / address | Required; address 10-500 characters | 400 |
| Profile photo | Required on create; JPEG, PNG or WebP **checked by file signature**, not just the label; up to 5 MB | 400 / 413 |
| OTP | 6 digits; valid 5 minutes; 5 wrong tries; a new code once per 60 s; tied to the exact contact | 400 / 409 / 429 |
| Aadhaar | 12 digits, first 2-9, valid Verhoeff checksum; not in another open registration | 400 / 409 |
| Date of birth | In the past, age 18-120 | 400 |
| PAN | `AAAAA9999A`, 4th letter a valid holder type; not in another open registration | 400 / 409 |
| IFSC | `AAAA0XXXXXX` | 400 |
| Account number | 9-18 digits, not all zeros, matches the confirmation; not in another open registration | 400 / 409 |
| Velocity | All amounts > 0, 2 decimals; `min ≤ max ≤ daily ≤ monthly` | 400 |
| Velocity | Not above the Master Distributor's own limit for ADD_FUNDS / PAYOUT | 422 |
| Commission | PAYIN and PAYOUT required, each service once; PERCENT 0-100, FLAT 0-10,000 | 400 |
| Agreement | `accepted` must be true; the version must be the current `DISTRIBUTOR-V1` | 400 |
| Step order | Each step needs the previous one | 409 |
| Submitted | Can't edit or resubmit | 409 |

## Security

- **Create and edit:** only an **active `MASTER_DISTRIBUTOR`**, through `CurrentActor.requireRole`. Other roles get
  403, including Platform Admin (by the requirement).
- **Parent:** always the signed-in Master Distributor. No parent id is accepted from the client.
  `AccountService.createAccount` re-checks the hierarchy on submit.
- **Ownership:** a Master Distributor can change only its own registrations. Anyone else's returns 404, so their
  existence doesn't leak.
- **Reads:** the owner, accounts above it in the hierarchy (`HierarchyService.isInScope`) and Platform Admins.
- **Sensitive data:** encrypted at rest and always masked in responses. There is no endpoint that returns the full
  Aadhaar, PAN or account number.
- **Audit:** `DIST_REG_CREATE` and `DIST_REG_SUBMIT` go to the audit log, along with the existing `ONBOARD_APPROVE` /
  `ONBOARD_REJECT`.

## Simulated verification

| Check | Interface | Simulated behaviour (deterministic, for testing) |
| --- | --- | --- |
| Email, mobile and Aadhaar OTP | `RegistrationOtpDelivery` | Nothing is sent. In the dev profile (`app.otp.log-delivery-allowed=true`), the code is logged as `SIMULATED EMAIL/MOBILE/AADHAAR OTP (DEV ONLY, not sent)…`. Elsewhere it is not logged. |
| PAN | `KycVerifier.verifyPan` | A PAN whose digits are `9999` → "PAN not found (simulated)" (422). Any other PAN is accepted, with the registered name = name on PAN. |
| IFSC | `KycVerifier.lookupIfsc` | Known prefixes (HDFC, ICIC, SBIN, UTIB, KKBK, PUNB, BARB, CNRB, FDRL, IDFB, YESB, UBIN) → bank name, "Simulated branch …", "Simulated city". An unknown prefix or branch `999999` → not found (422). |
| Bank account | `BankVerifier` (existing) | An account ending `9999` → not found (422). Otherwise the holder name is returned in capitals. |

To integrate a real provider, add a bean that implements the interface. The provider's code should set
`verification_mode = 'LIVE'`; the column already allows it. Then remove or `@Profile`-restrict the simulated bean.

## Static test data

All numbers are **synthetic**: they are in the official formats and pass the checksum, but they are not real
people's.

| Field | Valid | Invalid (expected error) |
| --- | --- | --- |
| Aadhaar | `2345 6789 0124`, `3456 7890 1238`, `4567 8901 2341` | `2345 6789 0125` (checksum), `1345 6789 0124` (starts with 1) |
| PAN | `ABCPE1234F`, `BCDPK5678L` | `ABCPE12345` (format), `ABCXE1234F` (holder type), `ABCPE9999F` (simulated not found) |
| IFSC | `HDFC0001234`, `SBIN0004567`, `ICIC0000999` | `HDFC1001234` (format), `ZZZZ0001234` / `HDFC0999999` (not found) |
| Account number | `501002345678`, `0012345678901` | `12345678` (too short), `501002349999` (not found) |
| Mobile | `98765 01001`, `+91 98765 01002` | `12345`, `5876501001` |
| Velocity | min 100, max 50,000, daily 2,00,000, monthly 20,00,000 | max 60,000 with daily 50,000; max 9,00,000 (above the MD role default of 2,00,000) |
| Commission | PAYIN 0.50 %, PAYOUT 0.40 %, BILL_PAYMENT ₹2 flat | PAYIN 150 %; PAYIN only |

## Automated tests

| Class | Type | Covers |
| --- | --- | --- |
| `service/DistributorValidationServiceTest` (7) | JUnit 5 | Aadhaar checksum and format, PAN, IFSC, account number and confirmation, age, velocity order, commission rules |
| `service/DistributorOtpServiceTest` (5) | JUnit 5 + Mockito | Hash-only storage, single use, attempt limit, expiry, 60-second resend, code bound to the contact |
| `service/DistributorRegistrationServiceTest` (11) | JUnit 5 + Mockito | Only an MD can create; the parent is the signed-in MD; fake image refused; duplicate contact; another owner's registration gives 404; reads outside the hierarchy; step order; no edits after submit; submit names the next step; status derivation; approval only by event, which applies the limits |
| `DistributorRegistrationFlowTest` (9) | Spring Boot + MockMvc + PostgreSQL | The whole flow end to end (below), plus the database contents |

`DistributorRegistrationFlowTest` covers:

- wrong roles (Super Distributor and Admin get 403);
- invalid email, mobile and photo;
- duplicate email or mobile;
- another MD gets 404;
- KYC before verification;
- OTP resend limit and wrong-code count;
- bad Aadhaar and PAN;
- IFSC lookup, including not found and bad format;
- mismatched account numbers;
- velocity order and parent limit;
- commission range;
- agreement not ticked or an old version;
- submit by the owner only, then no resubmit or edits;
- the account is `PENDING_APPROVAL` after submit;
- no plain Aadhaar, PAN or account number in the database, and OTPs stored hashed;
- the full status history;
- `created_by` is filled;
- the admin approves on the existing endpoint, then:
  - the status is `APPROVED`;
  - the account is `ACTIVE`;
  - the PAYOUT limit is applied;
  - list scoping works for Admin, the owner MD and another MD.

Run in Docker (JDK 17, test database `primepay_test`):

```bash
docker run --rm -v "$PWD/backend":/src -v primepay-m2:/root/.m2 -w /src -e TEST_DATASOURCE_URL=jdbc:postgresql://host.docker.internal:5432/primepay_test -e TEST_DATASOURCE_USERNAME=primepay -e TEST_DATASOURCE_PASSWORD=<test db password> eclipse-temurin:17-jdk sh ./mvnw -o test -Dtest='Distributor*Test,OnboardingFlowTest'
```

Result on 2026-12-09:

- These classes and `OnboardingFlowTest`: 38 tests, all passed.
- Full suite: the only failures are the 14 that already failed before this work, in `MandatoryScenariosTest`,
  `PayswitchFlowsTest`, `CommissionChainTest` and `AuthApiTest`.

## Manual API testing

**Prerequisites**

- The backend is running with changeset 031 applied, which happens automatically on start.
- You are signed in as a **Master Distributor**: sign in in the UI, then copy the bearer token from the browser's
  network tab. Use it as `$TOKEN`.
- In the dev profile, codes appear in the backend log on lines containing `SIMULATED`.

**Steps**

1. **Start the registration.** Create `personal.json` with the step 1 example, then run:

   ```bash
   curl -s -X POST http://localhost:8080/api/v1/distributors/personal-info -H "Authorization: Bearer $TOKEN" -F 'request=@personal.json;type=application/json' -F 'photo=@photo.jpg;type=image/jpeg'
   ```

   Note `data.id`; it is used as `1` below. Expect `status: DRAFT`.
2. **Verify the email.** Call `POST /1/send-email-otp`. Read the code from the log:

   ```bash
   docker logs primepay-api-pg 2>&1 | grep 'SIMULATED EMAIL'
   ```

   Then call `POST /1/verify-email-otp` with that code.
3. **Check the OTP rules.**
   - Send again within 60 s: expect 429.
   - Use a wrong code: expect "4 tries left".
4. **Verify the mobile** the same way. The status becomes `PERSONAL_INFO_COMPLETED`.
5. **KYC.**
   - `POST /1/kyc` with test Aadhaar `2345 6789 0124` and PAN `ABCPE1234F`. The response shows only masked values.
   - `POST /1/send-aadhaar-otp`, then `POST /1/verify-aadhaar-otp` with the logged code.
   - `POST /1/verify-pan`. The status becomes `KYC_COMPLETED`.
   - Try PAN `ABCPE9999F` on a second registration: expect 422 "PAN not found (simulated)".
6. **Bank.**
   - `POST /verify-ifsc` with `HDFC0001234` returns HDFC Bank.
   - `POST /1/bank-information`. The status becomes `BANK_DETAILS_COMPLETED`.
7. **Velocity and commission.**
   - `POST /1/velocity-checks`, then `POST /1/commission-settings`. The status becomes `AGREEMENT_PENDING`.
   - Try max 9,00,000: expect 422 (above your own limit).
8. **Agreement.** `GET /agreement`, then `POST /1/agreement` with `accepted: true`. The status becomes
   `AGREEMENT_ACCEPTED`.
9. **Submit.** `POST /1/submit` returns `DT-6xxxxx` and a one-time password. A second submit returns 409.
10. **Status.** `GET /1/registration-status` shows `SUBMITTED` and 8 history entries.
11. **Approve.** As **Platform Admin**, open **Onboarding approvals**. The Distributor appears with the MD as
    submitter. Approve it.
12. **Check the approval.**
    - `GET /1/registration-status` now shows `APPROVED`.
    - The Distributor can sign in.
    - Its limits page shows the PAYOUT and ADD_FUNDS limits from step 4.
13. **Access checks.**
    - As another Master Distributor, `GET /1` returns 404.
    - As a Super Distributor or Admin, `POST /personal-info` returns 403.
    - As the Super Distributor above the MD, `GET /1` returns 200.

## UI testing

The React wizard (**Users → Add user**) still uses the earlier `/api/v1/onboarding/distributors` endpoint. It saves
the draft in the browser and sends one submit at the end. **No screen calls this new API yet**, so it is tested
through the API (above). Once the wizard is moved to these endpoints, test each step screen for:

- a reload in the middle of any step, which should resume from the server;
- the step list showing the status from `/registration-status`;
- masked KYC and bank values on the review step;
- the generated Distributor ID on the confirmation screen.

The approval part can already be tested in the UI (manual step 11).

## Open items

- Move the Add user wizard (for the Master Distributor → Distributor case) onto this API.
- Replace the simulated delivery and verifiers with real providers, and set `verification_mode = LIVE`.
- Commission settings are recorded with the application and shown to the admin. The PERCENT values also go to the
  onboarding summary. Payouts still use the platform commission rules (`pp_commission_rules`). Applying a
  per-Distributor commission needs a decision on how it combines with those rules.
- The requirements PDF (`MASTER-DISTRIBUTOR-1.pdf`) could not be rendered in this environment, so the build follows
  the written task. Cross-check the field list against the PDF.
