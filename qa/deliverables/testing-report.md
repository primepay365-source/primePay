# PrimePay — Testing Report (static-data functional completion)

_Status as of this run. Environment: Spring Boot backend on PostgreSQL (Azure `primepay_test`, port 8080),
Vite frontend dev server (port 5173). Development profile: simulated money, login OTP disabled for testing._

This report accompanies the gap-fill work (Phases A–D) and records what has been verified. The full 5-role
browser walkthrough and the 12-sheet Excel workbook are the final phase and are noted as in progress at the end.

## 1. What was built and committed

| Commit | Feature |
|---|---|
| `64ada94` | Recharge (prepaid mobile, DTH, data card) on the bill-payment engine |
| `6014188` | Peer fund requests + parent→child wallet transfers |
| `a0a08e8` | Excel (.xlsx) export for reports and transactions |
| `2f67a86` | Expanded dev seed (full role tree) + `docs/dev-test-logins.md` |

Branch: `feature/payswitch-hierarchy-commission` (not merged).

## 2. Static / build verification

| Check | Command | Result |
|---|---|---|
| Backend compiles | `mvnw -DskipTests compile` / `package` | PASS (clean, incl. Apache POI) |
| Frontend type-checks | `npm run typecheck` (`tsc --noEmit`) | PASS (0 errors) |

## 3. Database migration verification

Ran the app against a **freshly dropped** `primepay_test` (Liquibase `drop-first=true`), so every change set is
applied from scratch.

| Check | Result |
|---|---|
| All change sets apply on an empty schema | PASS — 32 change sets ran (001–032) |
| New change set 031 (recharge operators + `service_type`) | PASS — applied |
| New change set 032 (`pp_fund_requests`) | PASS — applied |
| Hibernate `ddl-auto=validate` passes against the schema | PASS — context started, no validation error |

## 4. Seed data verification (via the live API)

| Role | Expected | Found |
|---|---|---|
| ADMIN | 1 (+1 maker-checker) | ✓ |
| SUPER_DISTRIBUTOR | 2 | 2 |
| MASTER_DISTRIBUTOR | 2 | 2 |
| DISTRIBUTOR | 4 | 4 |
| RETAILER | 8 | 8 |

Verified with `GET /api/v1/users/counts` as the Platform Admin. Logins are documented in
[docs/dev-test-logins.md](../../docs/dev-test-logins.md).

## 5. Authentication

| Check | Result |
|---|---|
| Admin sign-in (`POST /api/v1/auth/login`, OTP disabled for dev) returns a JWT | PASS |
| Token authorizes an API call (`/users/counts`) | PASS |

## 6. New endpoint smoke tests (live API)

Exercised against the running app (tokens obtained via `/auth/login`; retailer/distributor/admin as noted).

| # | Flow | Endpoint | Result |
|---|---|---|---|
| 1 | Recharge — list categories (RT) | `GET /recharge/categories` | PASS — Mobile prepaid, DTH, Datacard |
| 2 | Recharge — list operators (RT) | `GET /recharge/operators?category=MOBILE_PREPAID` | PASS — Airtel/BSNL/Jio/Vi |
| 3 | Recharge — pay a valid number (RT) | `POST /recharge/pay` | PASS — status SUCCESS, biller Airtel Prepaid |
| 4 | Recharge — unknown number is rejected (RT) | `POST /recharge/pay` | PASS — `NOT_FOUND` "No account found…" (no random success) |
| 5 | Transfer — list recipients (DT) | `GET /transfers/recipients` | PASS — only the two direct-child retailers |
| 6 | Transfer — to a subordinate (DT) | `POST /transfers` | PASS — WALLET_TRANSFER, status SUCCESS |
| 7 | Fund request — raise then approve (RT→DT) | `POST /fund-requests` + `/{id}/approve` | PASS — APPROVED, linked transfer txn `PPT…033` |
| 8 | Reversal — reverse a transfer (admin) | `POST /transactions/{id}/reverse` | PASS — REVERSAL txn SUCCESS; original → REVERSED |
| 9 | Excel — report export (admin) | `GET /reports/transactions/export.xlsx` | PASS — valid .xlsx (ZIP/`PK`, 6,124 bytes) |
| 10 | Excel — transactions export (admin) | `GET /transactions/export.xlsx` | PASS — valid .xlsx (ZIP/`PK`, 6,069 bytes) |

Authorization spot-checks: recharge/transfer/fund-request endpoints require a bearer token (anonymous calls are
rejected by the security filter), and `/transfers/recipients` returns only the caller's direct children.

## 7. Not yet done (final QA phase)

- Full manual walkthrough of every screen/button for all five roles in the browser.
- The 12-sheet Excel test workbook (Executive Summary, Module, Role, …, Defect Tracker) and screenshots.
- Negative-case and cross-hierarchy access checks exercised through the UI (the backend enforces these; they
  are covered by `MandatoryScenariosTest` but not yet re-exercised end-to-end here).

## 8. Seeded sample activity (observed)

After the clean reseed, transaction status counts (`GET /transactions/status-counts`, admin): **SUCCESS 27,
PENDING 1, REVERSED 1, FAILED 1** (plus the smoke-test transactions above). This confirms the seed produced:

- a **PENDING** recharge (awaiting operator confirmation — `9000000013`),
- a **REVERSED** wallet transfer (reversed by the admin),
- a **FAILED** withdrawal (the intentionally-declined account ending `0000`),
- and successful loads, top-ups, a credit-card bill payment, a recharge, a transfer and an approved fund request.

Known seed gap (fixed in code, applies on next fresh seed): the **electricity** bill step was skipped on this
run because the seed selected the wrong electricity operator for the test consumer number; the credit-card bill
in the same group did succeed. The fix (select the operator by code) is committed with this report.
