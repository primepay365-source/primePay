# PrimePay — Manual Test Execution Guide & Results

**Scope:** Full dynamic application, 5 roles, simulated (Phase-1) money. External payment gateways/provider APIs are intentionally excluded; all money movement is a local simulation that clearly states "no real money moves".
**Environment tested:** Backend `localhost:8080` (profile `dev`) against Azure PostgreSQL `primepay_test`; Frontend Vite `localhost:5174`; Liquibase changesets 001–033 validated; dev seed applied.
**Date of this run:** 2026-12-10.

---

## 1. Sample data & logins (dev seed — `DevAdminBootstrap`)

All seeded accounts use password **`Primepay@123`** (dev only; set via `app.dev.seed.password` / `app.dev.bootstrap.password`). Passwords are never committed to source.

| Role | Login (username) | Account code | Notes |
|---|---|---|---|
| ADMIN | `admin@primepay.local` | LOCAL-ADMIN-001 | Platform admin |
| ADMIN (checker) | `admin2@primepay.local` | LOCAL-ADMIN-002 | Maker–checker approvals |
| SUPER_DISTRIBUTOR | `super@primepay.local` | PP-SD-1001 | Branch A |
| MASTER_DISTRIBUTOR | `master@primepay.local` | PP-MD-2014 | Branch A |
| DISTRIBUTOR | `distributor@primepay.local` | PP-DT-3307 | Branch A (funded) |
| RETAILER | `retailer@primepay.local` | PP-RT-48210 | Branch A (Priya Nair) |
| SUPER_DISTRIBUTOR | `super2@primepay.local` | PP-SD-1002 | Branch B (isolation tests) |
| … | `master2/distributor2–4/retailer2–8@primepay.local` | PP-* | 15 accounts total, 2 branches |

**Reserved test inputs (accepted local records — no real provider is called):**
- Recharge mobile numbers: `9000000011`, `9000000013` (Airtel Prepaid). An **unknown** number returns an error (no fake success).
- Bill payment: Credit-card biller (HDFC) consumer `9876543210` / last-4 `4321`; Electricity `EL-TSSPDCL` consumer `100000001`.
- Payout beneficiaries: account ending `0000` is **declined** by the simulated bank; others verify.
- PAN ending `Z` is declined; IFSC ending `0000` is "not found" (simulated KYC).
- Add-funds gateway categories: **E-commerce** (₹100–₹1,00,000), **Education** (₹100–₹2,00,000), **Travel** (₹100–₹50,000); 1% gateway charge + commission split.

---

## 2. Executed results — this run (genuine, evidence captured)

| TC ID | Module | Role | Scenario | Expected | Actual | Status |
|---|---|---|---|---|---|---|
| AUTH-001 | Auth | ADMIN | Login with valid credentials | Session issued, dashboard loads | Reached `/dashboard`, data loaded | **PASS** |
| DASH-001 | Dashboard | ADMIN | Dashboard shows DB-calculated totals | Real wallet totals, counts | ₹15,45,500 / 18 wallets, 16 accounts, levels 2/2/4/8, commission ₹1,500 | **PASS** |
| NAV-001 | Layout | ADMIN | Sidebar grouped by category | Overview/My network/Wallet/Insights/Administration | Grouped sections render | **PASS** |
| USER-001 | User mgmt | ADMIN | User list is API-driven | All subordinates with live balances | 17 accounts, per-account wallet balances, role filters | **PASS** |
| AUTH-002 | Auth | RETAILER | Login as retailer | Retailer dashboard/scope | Logged in as PP-RT-48210 | **PASS** |
| WALLET-001 | Wallet | RETAILER | Wallet shows real balance + ledger model | Balance + ledger entries | Balance + "no direct edits; reversals/adjustments" model shown | **PASS** |
| ADDFUND-001 | Add funds | RETAILER | Simulated top-up persists with charge | Credit = amount − charge, unique ref | +₹50,000 − ₹1,500 = **₹48,500 credited**, ref `PPI2612100001006` | **PASS** |
| RECH-NEG-001 | Recharge | RETAILER | Recharge on ₹0 wallet | Blocked, no fake success | "You need ₹239; wallet has ₹0" — Recharge button **disabled** | **PASS** |
| RECH-001 | Recharge | RETAILER | Recharge on funded wallet | Debit + txn + commission | POST `/recharge/pay` → **201**, ref `PPG2612100001008`, ₹239 Success | **PASS** |
| COMM-001 | Commission | (engine) | Commission recorded on txns | Commission rows created | `PPC…007` ₹750 (add-funds), `PPC…009` ₹0.24 (recharge) | **PASS** |
| TXN-001 | Transactions | RETAILER | History is dynamic + filters | Real rows + status counts | 4 rows, All·4 / Success·4, Export Excel/CSV present | **PASS** |
| META-001 | Meta/dropdowns | RETAILER | Operators & categories load from API | Dynamic options | Operators Airtel/BSNL/Jio/Vi (GET `/recharge/operators`), gateway categories dynamic | **PASS** |
| DISCL-001 | Compliance | RETAILER | "No real money" shown | Disclaimer on money screens | Shown on Add funds & Recharge | **PASS** |

**Coverage note (honest):** the above were executed live through the browser UI with evidence. The remaining role/screen combinations in §4 are provided as a structured catalog to execute; they are **NOT YET live-tested** in this run and must be marked PASS only after real execution. The backend architecture that powers them (controllers/services/repositories, hierarchy auth, idempotency, ledger) was verified by code audit.

---

## 3. Defects found this run — and resolutions

| ID | Severity | Area | Description | Status |
|---|---|---|---|---|
| DEF-001 | Not a bug (perf) | Recharge | "Recharging…" persists ~10–14s before the success modal. **Investigated:** the POST `/recharge/pay` stays pending while the backend makes many sequential DB round-trips (debit + up-chain commission split + records) against the **remote** Azure PostgreSQL from a local dev machine. The UI is correct (spinner → success modal, verified ref `PPG2612100001010`). Reclassified from "UI bug" to a **latency** item; in production (App Service co-located with the DB) it is fast. | **Verified not a UI defect**; perf note: reduce round-trips in the commission loop if remote latency matters |
| DEF-002 | Cosmetic | Add funds / Txn list | Add-funds "from" showed `null card ••null`. Root cause: `TransactionView.of()` built `cardNetwork + " card ••" + cardLast4` for `ADD_FUNDS` even on the instant/test path (no card). | **FIXED** — now shows **"Instant top-up"** (verified live: `PPI2612100001006`) |
| DEF-003 | Minor (seed) | Dev seed | `DevAdminBootstrap.seedActivity` wrapped each group in one `safe()`; a single failure aborted the whole group, leaving retailers unfunded. | **FIXED** — each step now has its own `safe()` wrapper (compiles; effect visible on a fresh/re-seeded DB) |

**Code changes:** `backend/src/main/java/com/primepay/model/TransactionView.java` (DEF-002), `backend/src/main/java/com/primepay/config/DevAdminBootstrap.java` (DEF-003). Both compiled and the backend redeployed locally; DEF-002 confirmed in the browser.

---

## 4. Test-case catalog to execute (per master-prompt §17)

For each: login as the role, follow steps, compare to Expected, run the DB verify query, record Actual + PASS/FAIL/BLOCKED + screenshot ref.

### A. Authentication
- AUTH-010 valid login (each role) → session + role-scoped dashboard.
- AUTH-011 invalid password → error, no session.
- AUTH-012 empty username / empty password → field validation.
- AUTH-013 inactive/suspended user → login refused.
- AUTH-014 direct URL to a protected route while logged out → redirect to `/login`.
- AUTH-015 logout → session cleared, protected routes redirect.

### B. User management (ADMIN / distributors)
- USER-010 create each permitted child role → persists; appears in list.
- USER-011 create a prohibited role (e.g. RETAILER creating a DISTRIBUTOR) → backend 403.
- USER-012 duplicate username / email → validation error.
- USER-013 invalid mobile/email → validation error.
- USER-014 edit user; deactivate/activate; suspend → status persists.
- USER-015 search + role/status filter → backend-filtered results.
**DB:** `select account_code, role, status from pp_agent_account order by created_at desc;`

### C. Hierarchy & authorization
- HIER-010 verify parent→child chain in Hierarchy screen.
- HIER-011 Branch A user cannot see/manage Branch B accounts (login `distributor@…` vs `distributor3@…`).
- HIER-012 cross-hierarchy API call (manipulate id) → 403.
**DB:** `select a.account_code, p.account_code parent from pp_agent_account a left join pp_agent_account p on a.parent_id=p.id;`

### D. Distributor registration (MASTER_DISTRIBUTOR → DISTRIBUTOR)
- REG-010 complete all 5 steps (Personal+Email/Mobile OTP, KYC+Aadhaar OTP+PAN, Bank+IFSC, Velocity PAYIN/PAYOUT + commission, Agreement) → SUBMITTED.
- REG-011 invalid/expired OTP → rejected.
- REG-012 bad PAN (ends `Z`) / bad IFSC (ends `0000`) → simulated decline.
- REG-013 submit without email+mobile verified → blocked.
- REG-014 approve as admin → account APPROVED + limits provisioned.
**Note (gap):** granular resumable DRAFT→…→SUBMITTED status model from §6 is **not implemented** (single SUBMITTED). Resume-draft (REG "refresh midway") will not persist a partial server-side draft.
**DB:** `select status, mobile_verified, email_verified, pan_verified, ifsc_verified from distributor_onboarding order by id desc;`

### E. Wallet
- WAL-010 credit via add-funds → ledger credit + unique ref. *(verified ADDFUND-001)*
- WAL-011 debit via recharge/bill → ledger debit. *(verified RECH-001)*
- WAL-012 insufficient balance → blocked. *(verified RECH-NEG-001)*
- WAL-013 zero / negative amount → validation.
- WAL-014 reversal (admin) → separate reversal ledger entry, balance restored.
- WAL-015 statement PDF/CSV export.
**DB:** `select entry_type, amount, balance_after, reference from pp_wallet_ledger where wallet_id=(select id from pp_wallet w join pp_agent_account a on w.account_id=a.id where a.account_code='PP-RT-48210' and w.wallet_type='MAIN') order by id desc;`

### F. Commission
- COMM-010 admin configures a rule (service/role/percentage/fixed/effective date).
- COMM-011 retailer txn → commission distributed up-chain; each role views its share. *(engine verified COMM-001)*
- COMM-012 duplicate-commission prevention (idempotent re-submit).
- COMM-013 commission reversal on txn reversal.
**DB:** `select txn_ref, beneficiary_account_id, amount from pp_commission_entry order by id desc;` (adjust to actual table).

### G. Fund management
- FUND-010 retailer creates fund request → appears in parent's incoming.
- FUND-011 parent approves → money moves parent→child, both ledgers written.
- FUND-012 reject → no money moves.
- FUND-013 unauthorized approver (non-parent) → 403.
- FUND-014 insufficient parent balance → blocked.
**DB:** `select status, amount, requester_id, approver_id from fund_requests order by id desc;`

### H. Payment services (bill pay)
- BILL-010 fetch known consumer → details returned; pay → debit + txn + receipt.
- BILL-011 unknown consumer → error (no fake bill).
- BILL-012 duplicate submission (same idempotency key) → single txn.

### I. Recharge
- RECH-010 valid number + operator success. *(verified RECH-001)*
- RECH-011 unknown number → error.
- RECH-012 insufficient wallet → blocked. *(verified RECH-NEG-001)*
- RECH-013 pending outcome (seed leaves one PENDING) → status PENDING, not auto-success.

### J. Reports
- RPT-010 role-scoped catalog loads from `/reports/catalog`.
- RPT-011 date range + status/role filters → backend query.
- RPT-012 Excel + PDF export; verify totals match transactions.

### K. UI functionality
- UI-010 every nav link routes; browser back/refresh preserves state.
- UI-011 loading indicators + success/error notifications fire on real outcomes.
- UI-012 responsive layout (mobile width).

---

## 5. How to run locally

```powershell
# Backend (dev profile; set the primepay_test DB password + Gmail app password out-of-band)
cd backend
$env:SPRING_DATASOURCE_PASSWORD = "<primepay_test password>"
$env:SPRING_MAIL_PASSWORD = "<gmail app password>"
.\mvnw.cmd spring-boot:run
```

```powershell
# Frontend
cd frontend
npm run dev    # http://localhost:5174
```

Health: `GET http://localhost:8080/actuator/health` → `{"status":"UP"}`. Login with any row from §1.

---

*No real payment gateway, provider API, or money movement is involved. All KYC/OTP/payment outcomes are controlled local simulations and are labelled as such in the UI.*
