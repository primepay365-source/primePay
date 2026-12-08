# PrimePay — Full Application Overview

*A single, current reference for what the application is and everything it does.*
*Last updated: 2026-12-07. Where this document and older docs disagree, this one is current — in particular the platform now runs on **PostgreSQL** (migrated from Oracle) and is deployed on **Azure**.*

---

## 1. What PrimePay is

PrimePay is a **multi-level distributor wallet and commission platform**. A five-level hierarchy of accounts transacts through their own wallets, and commission on every transaction flows **up** the chain to the levels above the account that transacted.

```
Platform Admin → Super Distributor → Master Distributor → Distributor → Retailer
```

- **Platform Admin** runs the platform and never does business (no wallet).
- **Super / Master / Distributor** manage their networks and do business from their own wallet, and **earn commission** on the business of accounts below them.
- **Retailer** is the front line: pays bills, adds funds, withdraws — and **earns no commission**.

Everything in development uses **simulated providers** (payment gateway, BBPS bill payer, bank verification, payouts, KYC). No real money moves.

---

## 2. Technology stack

| Part | Stack | Folder |
|---|---|---|
| **API** | Java 17 · Spring Boot 3.4.3 · Spring Security (JWT) · JPA/Hibernate 6 · Liquibase · Maven | `backend/` |
| **Web** | React 19 · TypeScript · Vite · MUI 7 · React Router · Axios · React Hook Form + Zod · Vitest | `frontend/` |
| **Database** | **PostgreSQL** (Azure Database for PostgreSQL Flexible Server). Schema owned by Liquibase; Hibernate runs in `validate` mode. | `backend/src/main/resources/db/changelog/` |
| **Hosting** | Azure App Service (API, serving the built web app) + Azure PostgreSQL | — |

> **Oracle → PostgreSQL:** the platform was originally built on Oracle. All Liquibase change scripts were converted to PostgreSQL and Liquibase re-enabled as the schema owner. The Oracle JDBC driver remains in `pom.xml` but is unused.

---

## 3. Architecture

### Backend (feature-module packages under `com.primepay`)

| Module | Responsibility |
|---|---|
| `auth` | Sign-in (two-step OTP, optional password-only), forgot/reset password, account switching, JWT issue, dev bootstrap |
| `user` | Accounts, account creation/validation (`AccountService`), profiles, status changes, user listing |
| `registration` | Public self-registration with DB-backed mobile OTP |
| `distributor` | The onboarding wizard (create **any** role with KYC/bank/photo/agreement), onboarding OTP, approvals |
| `hierarchy` | Parent-chain scope computation (who can see/manage whom) |
| `wallet` | Main + commission wallets, load, commission move-to-main, balance history |
| `ledger` | Immutable double-entry ledger lines (insert-only) with running balance |
| `transaction` | Transaction records, status lifecycle, payouts, reversals |
| `addfunds` | Instant gateway top-up with charge + upline commission split |
| `billpay` | Credit-card bill payment (BBPS), fetch → pay → settle |
| `beneficiary` | Saved bank accounts, bank verification, withdrawals |
| `commission` | Commission engine (rules, up-chain split, vacant-tier rollup) and stats |
| `velocity` | Per-transaction and daily limits per role/user |
| `reports` | Dashboards and reports (computed per hierarchy scope) |
| `admin` | Service definitions, gateway categories, platform configuration |
| `notification` | In-app notifications |
| `audit` | Audit log of privileged actions |
| `security` | JWT filter, method/endpoint authorization, CORS |
| `common` | Money, errors, API envelope, CSV, paging |
| `config` | App configuration beans |

### Frontend (`frontend/src`)
- `pages/` — one folder per area (auth, dashboard, users, distributors, services, wallets, transactions, commissions, reports, settings, hierarchy).
- `app/router/` — routes + the sidebar navigation (single source of truth in `navigation.ts`, re-checked by the API).
- `components/`, `hooks/`, `services/` (Axios client + typed API), `context/`/`providers/` (auth), `utils/`, `theme/`.

### Request flow
Browser → Axios (`/api/v1/...` with `Authorization: Bearer <JWT>` and, for money actions, an `Idempotency-Key`) → Spring Security JWT filter → controller → service (business rules, hierarchy scope, ledger) → PostgreSQL. The UI only **hides** what a role can't use; the API enforces every rule again.

---

## 4. Roles, hierarchy and permissions

| Level | Belongs to | Can create & manage | Can see | Does business | Earns commission |
|---|---|---|---|---|---|
| **Platform Admin** | — | Super, Master, Distributor, Retailer | Everything | No | No (platform **share** only) |
| **Super Distributor** | Admin | Master, Distributor, Retailer in its network | Its whole downstream | Yes | Yes |
| **Master Distributor** | Super | Distributors; Retailers under itself or its Distributors | Its network | Yes | Yes |
| **Distributor** | Master | Retailers under itself | Its own Retailers | Yes | Yes |
| **Retailer** | Distributor / Master / Super / Admin | Nobody | Only itself | Yes | **No** |

Any role may be placed directly under any level above it (vacant tiers roll up in the commission split). Scope is computed by walking the parent chain; the API rejects anything outside your network.

---

## 5. Authentication & security

- **Two-step sign-in:** (1) email **or** mobile + password → (2) one-time code by email (SMTP) or SMS (MSG91). The dashboard opens only after the code is verified.
- **Password-only mode (demo):** `app.security.login-otp-required=false` returns the session token at step 1 and skips OTP — used for local demos. OTP is on by default.
- **Sessions:** HS256 JWT signed with `JWT_SECRET_BASE64`, **2-hour** lifetime. Impersonation (“switch account”) adds an `impersonated_by` claim.
- **Account switching:** a Platform Admin can “View as” any account to operate it, with a banner to return to self.
- **Password & code handling:** passwords BCrypt (strength 12); OTP codes BCrypt-hashed, expire in ~5 min, limited attempts/resends; lockout after repeated wrong passwords.
- **Field encryption:** bank account numbers stored AES-GCM (`FIELD_ENCRYPTION_KEY_BASE64`), shown only as last 4.
- **Idempotency:** every money action requires an `Idempotency-Key`; a repeat returns the original result instead of moving money twice.
- **Secrets:** environment variables / git-ignored `.env`; never committed.

---

## 6. Creating users — the onboarding wizard

**Every user is created through one full onboarding wizard**, and every account created this way starts **Pending approval** (whoever creates it):

1. **Personal info** — role to create, parent account, user ID, name, email, **mobile + OTP verification**, business address, **photo upload**.
2. **KYC** — document type + number (only the last 4 are stored).
3. **Bank details** — holder, bank, IFSC, account number (stored encrypted).
4. **Limits & commission** — per-transaction / daily limits and indicative commission.
5. **Agreement** — accept the role-specific agreement, then submit.

- The wizard creates **any role** below you (the picker excludes Platform Admin — admins have no KYC/bank/parent and are seed/SQL-only).
- Entry points: the **Add user** button on the Users page, the **Add user** dashboard CTA, and the **Add user** sidebar item (shown to every creator role).
- Submitted applications go to **Approvals**, where a Platform Admin (or the eligible upline) approves or rejects. On approval the account becomes Active and gets its wallet.

There is also a **public self-registration** flow (`/register`) that creates a pending account with DB-backed mobile OTP.

---

## 7. Wallets

Each business account has **two wallets**:

- **Main wallet** — funded by Add funds / Load; bill payments and withdrawals are paid from here.
- **Commission wallet** — commission earned is credited here, kept separate from the main balance. Funds can be **moved to main** or withdrawn.

**Retailers have a main wallet only** (no commission wallet anywhere in their UI), because they earn no commission.

- **Load wallet** (distributor roles): a **direct, instant top-up** — no admin approval step.
- **Statement**: every credit/debit is a ledger line with **opening and closing balance** per row, date filters and CSV export.
- **Balance history** chart (30 days).

---

## 8. Money flows

### Add funds (`/add-funds`)
Choose a gateway category (each with an amount range and charge %), enter an amount, confirm — funds are credited instantly (dev: no real gateway). The amount **minus the charge and the upline commission split** is credited. Retailers don’t see the upline split (on screen or on the receipt).

### Bill payments (`/bills`) — BBPS
Category → issuing bank → card last-4 + registered mobile → **fetch bill** → pay. The bill amount + service charge is debited from the main wallet. Outcomes: **success**, **failed** (full refund), **pending** (settled later with **Recheck**). **Commission on a bill payment is never credited to the payer** — only the platform and any upline the rule rewards.

### Withdraw funds (`/withdraw`)
Add a bank account → the bank verifies it → withdraw from a verified account. Features: **account search bar**, per-account **view details**, and withdrawal history. Distributor roles can withdraw from **main or commission**; **retailers withdraw from main only**.

### Simulated provider test values (dev)
Add funds: card ending `0000` or UPI starting `fail` declines. Bill: `9999` no bill; pay `0000` fails (refunded), `1111` pending→success on recheck, `2222` pending→fail. Bank: `9999` can’t verify; `0000` verifies but transfer declined (refunded).

---

## 9. Commission engine

- **Commission goes up the chain only and stops at the account that transacts** (the transactor earns nothing on its own transaction).
- Each level **above** the account keeps its configured share; **vacant tiers roll up** to the nearest eligible upline, and at the very top become the **platform share**.
- Credits land in each earner’s **commission wallet** through a single COMMISSION transaction; the platform share is recorded without a wallet.
- **Reversals** debit each earner’s commission back when a source transaction is reversed.
- Rates are set per **service** and per **level** under **Commission rules** (Platform Admin); there are no per-user overrides.

---

## 10. Transactions, ledger & reversals

- **Transactions** carry type, status lifecycle (INITIATED → PENDING → SUCCESS / FAILED / REVERSED), amounts, references and the wallet source.
- **Ledger** is immutable, insert-only double entry with `balance_before`/`balance_after` per line.
- **Transaction detail** (“receipt”) shows status history, ledger lines, the commission split (hidden for retailers), and related transactions; supports print, reversal (admin) and load approval.
- **Transactions list** has search, type/status/date filters and CSV export; each service’s history links to a view **pre-filtered to that service**.

---

## 11. Dashboards & reports

- **Dashboard** is role-specific with live figures/charts:
  - Business roles: **My wallet · available**, **My commission · available**, business today/this month, network.
  - **Admin**: wallet balances (all users), **Commission · platform share**, business volume, active accounts.
  - **Retailer**: main wallet, bill payments / funds added / withdrawals today, **Pending today**, **Refunds today** — no commission.
- **Reports** (CSV): wallet load, transactions, bill payments, add funds, withdrawals, failed, commission, per-level network reports, daily business, wallet balances, audit. Service reports show **opening and closing balance** per row.

---

## 12. Admin & operations

- **Approvals** — approve/reject onboarding applications.
- **Admin configuration** — permission matrix, services & fees, gateway categories, platform settings.
- **Limits** — role defaults and per-user velocity overrides.
- **Adjustments** — maker-checker wallet adjustments (second admin approves).
- **Reconciliation** — ledger vs wallet balance checks.
- **Audit log** — privileged actions with actor, target, IP, result.
- **Notifications** — in-app alerts for money events and account changes.

---

## 13. Data model (key tables)

`agent_account` (accounts + parent link) · `account_user` (sign-in) · `pp_wallets` (per account, `wallet_type` MAIN/COMMISSION) · `pp_wallet_ledger` (immutable lines) · `pp_transactions` (+ status history) · `pp_commission_rules` / distribution / transactions · `pp_transaction_limits` · `pp_billers` / `pp_bill_fetches` · `pp_gateway_categories` · `pp_beneficiaries` · `distributor_onboarding` · `pp_registration_otps` · `pp_otp_verifications` · `pp_notifications` · `pp_audit_logs`. Full ER detail in [docs/database.md](database.md).

---

## 14. Deployment & running

- **Azure:** the API (which also serves the built web app from its static folder) runs on **Azure App Service**; data is in **Azure Database for PostgreSQL Flexible Server**. The `postgres` Spring profile points at the Azure database.
- **Local:** build the frontend into the backend’s static folder and run the jar, or run `mvnw spring-boot:run` (API) + `npm run dev` (web, proxying `/api`). Swagger UI at `/swagger-ui/index.html`.
- **Config** (`.env` / env vars): `SPRING_DATASOURCE_*`, `JWT_SECRET_BASE64`, `FIELD_ENCRYPTION_KEY_BASE64`, `MAIL_*` (SMTP), `MSG91_*` (SMS), and `dev`-only demo passwords.

### Demo accounts (dev seed)
`admin@primepay.local`, `admin2@primepay.local` (admins) · `super@`, `master@`, `distributor@`, `retailer@`, `retailer2@primepay.local`. Passwords from `APP_DEV_BOOTSTRAP_PASSWORD` / `APP_DEV_SEED_PASSWORD`.

---

## 15. Recent changes (this iteration)

- **PostgreSQL migration** from Oracle (all Liquibase scripts converted; Liquibase re-enabled, Hibernate `validate`) and **Azure deployment**.
- **Session length** raised to **2 hours**; optional **password-only login** (demo).
- **Separate commission wallet** (MAIN/COMMISSION) with move-to-main and commission withdrawal.
- **Retailer commission scoping** — retailers earn no commission and see none (menu, dashboard, wallet, withdraw, add-funds split and receipt all hidden); bill payments credit the payer no commission.
- **“My commission”** moved out of the distributor sidebar into the **wallet card** + a **dashboard tile**; Admin gets a **platform-share** tile.
- **Wallet load** is now an instant top-up (no admin approval).
- **Withdraw**: account **search** + **view details**; service histories link to type-filtered lists; service reports show **opening/closing balance**; retailer dashboard gains **Pending** and **Refunds today**.
- **Onboarding generalized**: the full wizard creates **any role** (role + parent picker), always Pending approval; the old quick “Add user” form was removed.
- **Public registration** with DB-backed mobile OTP; admin can run onboarding and switch accounts.

---

## 16. Open items

- **Provider credentials**: SMTP (email OTP) and MSG91 (SMS OTP) are integrated but need keys; KYC, bank verification, payouts, BBPS and the payment gateway use mock adapters pending real, credentialed providers.
- **Refresh tokens** (rotation / logout revoke) not built.
- **Creating a Platform Admin** is seed/SQL-only (not offered in the wizard).
- Some older docs (`README.md`, `docs/database.md`) still describe the Oracle setup and predate the changes above.

---

## 17. Detailed docs

[Architecture](architecture.md) · [Database & ER](database.md) · [Roles & access control](access-control.md) · [Financial lifecycles](financial-lifecycles.md) · [API contracts](api-contracts.md) · [Roadmap & screens](roadmap.md) · [Security](security.md)
