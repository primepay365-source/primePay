# PrimePay vs Payswitch — Audit, Gap Analysis & Phase‑1 Plan

*Discovery deliverable. No code was changed to produce this. Prepared 2026-12-07.*
*Scope note: Phase 1 = complete functional app on **manually accepted test data**, **no** real payment gateway / money movement.*

> **UPDATE — live audit in progress.** The user has now logged in to Payswitch, so §0's "login-walled / BLOCKED" no longer holds. **Verified** observations are in **Appendix A** below (Master Distributor `PSMD1` session fully inspected; Super Distributor `PSSD01` and Retailer `PSR8` pending a session switch). Where Appendix A and §§1–8 differ, **Appendix A is authoritative**.

---

## 0. Reference-access limitation (read first)

The reference app **`https://retailer.payswitch.co.in`** is **login-walled**. Opening `/bill-payments` redirects to `/login` ("Welcome Back! Enter your user id and password … PCI DSS Certified"). Per the task's own rule, I will **not** bypass authentication or create an account.

**Consequence:** every Payswitch screen behind the login is **BLOCKED – reference access unavailable**. I have **not** inspected them and will not invent their contents. The "Payswitch (reference)" column below therefore shows:
- **Login page** — the only screen I actually saw.
- **Everything else** — `BLOCKED`, with, where useful, the *generally expected* shape of such a BBPS/retailer-distributor platform **explicitly labelled "(convention, unverified)"**. These are **not** claims about the live app.

**To lift this block:** sign in to Payswitch yourself in the browser pane; I'll then inspect each screen and replace the `BLOCKED`/convention notes with verified observations + screenshots.

---

## 1. Payswitch — accessible module list

| Screen | Access | Observed |
|---|---|---|
| `/login` | ✅ Accessible | User ID + Password, "Forgot password?", "Log in"; "PCI DSS Certified / Secure payment processing"; © 2026 PAYSWITCH |
| Dashboard, Bill payments, Recharge, Wallet, Network, Reports, Commission, Settings, … | ⛔ BLOCKED (login required) | Not inspected |

That is the complete list of what is **actually** accessible without credentials: **one screen (login)**.

---

## 2. PrimePay — existing module list (verified in code this session)

| Area | Status | What exists |
|---|---|---|
| **Authentication** | ✅ | Two-step sign-in (email/mobile + password → OTP by email/SMS); optional **password-only** demo mode; forgot/reset password with OTP; **account switching** ("View as"); JWT (HS256, 2 h); lockout; BCrypt(12); per-request idempotency |
| **Dashboard** | ✅ | Role-specific KPIs (wallet available, **commission available**, business today/month, network; admin: platform commission share; retailer: pending + refunds today), 14-day chart, breakdowns, recent transactions |
| **Network / Users** | ✅ | Users list with role tabs, search, status filter; user detail; **hierarchy explorer**; suspend/reactivate; "View as" |
| **User creation (onboarding)** | ✅ | **One wizard creates any role** (role + parent picker → Personal info + OTP + photo → KYC → Bank → Limits & commission → Agreement), all **Pending approval**; **Approvals** screen |
| **Public registration** | ✅ | Self-signup with DB-backed mobile OTP |
| **Wallet** | ✅ | **Main + Commission** wallets; **Load** (instant top-up); **statement with opening & closing balance**; 30-day balance chart; **move commission → main** |
| **Add funds** | ✅ | Gateway categories (charge %, amount range); instant credit (simulated); charge + upline commission split |
| **Bill payments** | ⚠️ Partial | **Credit-card bills only** (single category). Fetch → pay → settle → **recheck**; mock provider with deterministic SUCCESS/FAILED/PENDING by card last-4 |
| **Recharge** | ❌ | Not present |
| **DMT / AEPS / FASTag / cash in-out** | ❌ | Not present |
| **Withdraw** | ✅ | Beneficiaries (add/verify/remove, **search**, **view details**); withdraw from **main or commission** (retailer: main only); history |
| **Commission** | ✅ | Engine (up-chain split, vacant-tier rollup, platform share); **Commission rules** (per service/level); **statement**; **reversal** |
| **Transactions** | ✅ | List (search, type/status/date filters, CSV); **detail/receipt** (status history, ledger lines, commission split, reversal, load approval); idempotent |
| **Reports** | ✅ (CSV only) | ~13 report types incl. opening/closing balances; **CSV export only — no Excel/PDF** |
| **Limits** | ✅ | Per-transaction / daily velocity, role defaults + per-user overrides |
| **Adjustments** | ✅ | Maker-checker wallet adjustments (second admin approves) |
| **Reconciliation** | ✅ | Ledger vs wallet balance checks |
| **Audit log** | ✅ | Privileged actions (actor, target, IP, result) |
| **Notifications** | ✅ | In-app money/account alerts |
| **Admin configuration** | ✅ | Permission matrix, services & fees, gateway categories, settings |
| **Bank accounts** | ⚠️ Partial | Add/verify/list/remove, encrypted (AES-GCM), view details; **no "primary" flag / edit** |
| **Complaints / support tickets** | ❌ | Not present |
| **Operator management / API config** | ❌ | Not present (no "operator" concept yet) |

---

## 3. The five roles and their permissions (verified)

**Hierarchy:** ADMIN → SUPER_DISTRIBUTOR → MASTER_DISTRIBUTOR → DISTRIBUTOR → RETAILER.

**Creation matrix — matches the brief exactly** (enforced in `AccountService.canCreate` + `allowedParentRoles`, and mirrored in the UI `CREATABLE`):

| Logged-in role | Can create | PrimePay |
|---|---|---|
| ADMIN | Super, Master, Distributor, Retailer | ✅ |
| SUPER_DISTRIBUTOR | Master, Distributor, Retailer | ✅ |
| MASTER_DISTRIBUTOR | Distributor, Retailer | ✅ |
| DISTRIBUTOR | Retailer | ✅ |
| RETAILER | none | ✅ |

**Enforcement:** server-side on every call (hierarchy scope by walking the parent chain; `canManage`/`canCreate`); the sidebar only hides screens. **Retailers earn no commission** and see no commission UI. **Admin** does no business and has no personal wallet (gets the platform commission **share**).

> **To still verify by test (Workflow 2):** direct unauthorized URL/API access per role, and cross-account data access (one retailer reading another's transactions). The code paths scope by hierarchy, but this must be **proven by manual test**, not assumed.

---

## 4. Comparison matrix (Payswitch reference vs PrimePay)

Status key: **MATCHED** · **PARTIAL** · **MISSING** · **N/A** · **BLOCKED** (reference not inspected).

| Module | Payswitch (reference) | PrimePay (current) | Gap vs Phase‑1 target | Status | Priority |
|---|---|---|---|---|---|
| Login / auth | Login page seen; MFA/flow behind it unknown | 2-step OTP + password-only, reset, lockout, JWT | None known; verify vs reference once accessible | BLOCKED-ref / **MATCHED** in PrimePay | — |
| Dashboard | BLOCKED (convention: KPIs, graphs) | Role-specific KPIs + charts | None material | BLOCKED-ref / **MATCHED** | — |
| User / network mgmt | BLOCKED (convention: hierarchy CRUD) | Full hierarchy + onboarding wizard + approvals | None material | BLOCKED-ref / **MATCHED** | — |
| Role permissions | BLOCKED | 5-level, server-enforced | None (verify by test) | **MATCHED** (to test) | High (test) |
| **Bill payments** | BLOCKED (convention: multi-category + operators + bill enquiry) | **Credit-card only**, mock provider | **Multi-category + operator + dynamic fields + local bill-enquiry test records** | **PARTIAL** | **High** |
| **Recharge** | BLOCKED (convention: prepaid/postpaid/DTH/datacard/FASTag) | None | **Whole module** (if in scope) | **MISSING** | **High** (if in scope) |
| DMT / AEPS / BBPS-other / cash | BLOCKED | None | Out of Phase-1 scope unless requested | **N/A / MISSING** | Low |
| Wallet | BLOCKED (convention: balance, statement, fund req) | Main + commission, statement w/ open/close, load | **Fund transfer *down* the chain + fund request/approve/reject** (see §6) | **PARTIAL** | Medium |
| Commission | BLOCKED | Up-chain engine, rules, statement, reversal | None material | **MATCHED** (to test end-to-end) | Medium |
| Transactions | BLOCKED | List + receipt + ledger + reversal + filters | **TIMEOUT** status; richer status views | **PARTIAL** | Medium |
| Reports | BLOCKED (convention: Excel/PDF export) | 13 types, **CSV only** | **Excel / PDF export** | **PARTIAL** | Medium |
| Bank accounts | BLOCKED | Add/verify/list/remove, view | **Primary flag, edit** | **PARTIAL** | Low |
| Notifications | BLOCKED | In-app | None material | **MATCHED** | Low |
| Complaints / tickets | BLOCKED | None | Whole module (if in scope) | **MISSING** | Low |
| Operator / API config | BLOCKED | None | Needed for multi-category + recharge | **MISSING** | High (enables Bill/Recharge) |

---

## 5. Missing functionality (Phase-1 target gaps), prioritized

**High**
1. **Multi-category bill payments** — categories (Electricity, Water, Gas, Broadband, DTH, …) + **operators** per category + **dynamic customer fields** per operator + **local bill-enquiry test records** (not random bills). Extends the existing `Biller`/`BillPaymentProvider`/`BillPaymentService` (the service-interface the brief asks for **already exists**).
2. **Operator / biller catalogue + field config** — a small data model (category → operator → required fields) that both Bill payments and Recharge consume. Prerequisite for (1) and (6).
3. **Recharge module** (if in Phase-1 scope) — mobile prepaid/postpaid, DTH, data card, FASTag, as **simulated** flows reusing the wallet + commission + transaction plumbing.

**Medium**
4. **Fund transfer down the chain + fund request/approve/reject** — a **design difference**, not just a gap (see §6). Needs your decision before building.
5. **Excel + PDF export** for reports/receipts (today: CSV + printable receipt only).
6. **Transaction statuses TIMEOUT / REVERSED** surfaced consistently (REVERSED exists via admin reversal; TIMEOUT is not modelled).
7. **Accepted test-data pack** — fixed billers/operators/consumer numbers with deterministic SUCCESS/FAILED/PENDING/"already paid"/"expired"/invalid records, documented.

**Low**
8. Bank account **primary** flag + edit. 9. **Complaints/support tickets**. 10. Operator-based commission (today: service + level).

---

## 6. Critical differences, risks & things to verify

**Design differences to decide before coding (do not silently change):**
- **Money does not move *down* the chain today.** Each account self-funds via **Add funds**; **Load** now credits **instantly with no approval** (changed earlier this session). The brief's Workflow 4 expects **admin → subordinate fund transfer** and **fund request → approve/reject**. These are **deliberately absent / changed**. → *Decision needed:* add downstream transfer + request/approval, or keep the self-fund model and document the difference.
- **Password-only login toggle** exists for demos (`app.security.login-otp-required=false`). Safe only in dev; **must be ON in any shared/prod environment**.

**Risks / to verify by manual test (not yet proven):**
- Backend authorization per role (unauthorized URL/API, cross-account reads) — code scopes by hierarchy, but Workflow 2 must **prove** it.
- Commission end-to-end at every level with **ledger traceability** (Workflow 3/5) — engine exists; needs a full hierarchy run.
- Idempotency + "browser refresh / duplicate submit" on every money action — keys exist; test each flow.
- Pending → never auto-success (bill recheck path) — verify the state machine.

**Known open items (from README, still true):** no refresh tokens; KYC/bank-verify/payout/BBPS/gateway are mock adapters; reference research not done.

**I am not asserting any fabricated "critical bug."** The above are real gaps/risks; each marked "to verify" needs a manual test before it's called pass or fail.

---

## 7. Recommended implementation plan (phased; build only after approval)

**Phase B-1 — Catalogue & bill-payment generalization (High)**
- Data model: `category` → `operator` → `field definitions`; seed Electricity/Water/Gas/Broadband/DTH + operators.
- Backend: extend `Biller`/`BillPaymentProvider`/`BillPaymentService` + bill-enquiry against **local accepted test records** (unknown → proper error, not a random bill); keep the provider interface for Phase 2.
- Frontend: generalize `BillPaymentPage` to category → operator → dynamic fields → fetch → confirm → **simulated** pay (SUCCESS/FAILED/PENDING selectable in dev) → result/receipt → history.

**Phase B-2 — Recharge module (High, if in scope)** — reuse B-1 catalogue + wallet/commission/transaction plumbing for prepaid/postpaid/DTH/data card/FASTag (simulated).

**Phase B-3 — Wallet transfer & fund requests (Medium, after §6 decision).**

**Phase B-4 — Exports & receipts (Medium)** — Excel (reports) + PDF (receipt), reusing existing data.

**Phase B-5 — Test-data pack + polish (Medium)** — documented accepted/negative records; TIMEOUT surfacing; bank primary flag.

Each phase: build → migration → unit/integration → **manual UI test** → commit, preserving existing working code and conventions.

---

## 8. Manual testing strategy

- **Harness already exists:** `qa/` drives the real web app in Chrome and produces a narrated **MP4** + **Excel** workbooks (hierarchy, commission, role matrix) + a **PDF report** (see README §"QA pack"). I'll extend it to cover the new flows rather than build a new one.
- **Accounts:** dev seed — `admin@`, `admin2@`, `super@`, `master@`, `distributor@`, `retailer@`, `retailer2@primepay.local` (passwords from `.env`); the generalized wizard creates the rest.
- **Coverage:** the brief's **8 workflows** + **16 negative cases** + **screen-by-screen** per role, each recorded with **expected vs actual** and a **DB check** (ledger/commission/status), fed into the **7-sheet Excel** report. No feature marked PASS without a UI run + DB verification.
- **Environment:** local, all providers simulated; `APP_SECURITY_LOGIN_OTP_REQUIRED` set per test need; browser console + backend logs checked each run.

---

## 9. What I need from you to proceed

1. **Payswitch access** — log in so I can inspect/screenshot the real screens, **or** confirm I should proceed from BBPS conventions (clearly labelled) for the reference column.
2. **Scope confirmation** — is **Recharge** in Phase 1, or Bill-payments-only first?
3. **§6 decision** — add downstream **fund transfer + request/approve**, or keep the self-fund model and document the difference?
4. **Go/no-go** on the Phase B plan order above.

*No implementation will start until you approve.*

---

# Appendix A — Verified live audit (authoritative)

*Logged-in session: **Master Distributor · VENU GURRAM · PSMD1**. Inspected read-only; no financial action taken. Super Distributor `PSSD01` and Retailer `PSR8` still require a session switch (awaiting user permission).*

## A.1 The Payswitch model (verified)

Payswitch is a **merchant payment-collection + payout + BBPS** agent platform, not just a distributor wallet. Core money flows seen in the Reports ledger: **Payin (Add-Fund)**, **Payout (Withdraw)**, **Bbps**, plus a **POS** channel.

- **Two wallets:** **Funds wallet** (₹4,167.25) + **Commission wallet** (₹72,085.56) — same split PrimePay has.
- **PayIn = collect a card/QR payment *from a customer*** into the Funds wallet, minus a %charge (net credited). Categories **ECOM / Education / Travel**, each with Domestic/Business rates (e.g. 2.56%/3.2%), card limits, amount ranges. This is the **reverse framing** of PrimePay's "Add funds" (which tops up your *own* wallet).
- **Payout = withdraw** Funds wallet to bank.
- **BBPS = bill payments** (debited from Funds wallet), flat **₹5 convenience fee** seen.
- **Commission** accrues to the separate Commission wallet.
- **Auth:** User ID + **6-digit passcode** (not password + OTP as in PrimePay).

## A.2 Master Distributor sidebar & modules (verified)

| Route | Module | What it does (verified) | PrimePay equivalent |
|---|---|---|---|
| `/` | **Dashboard** | Funds; summary cards **PayIns** (₹6,03,588 · 15 txns · Success/Failed), **Payouts** (Processed/Failed/Pending/Refund), **Bill Payments** (Success/Failed/Processing/Refund); Add funds / Pay a bill / Collect by QR | Dashboard (different KPIs; no PayIn/Payout/BBPS split) |
| `/bill-payments` | **Bill Payments** | Pick biller (Biller 1/2) → **20 BBPS categories** (Credit Card, Electricity, FASTag, Water, Education, Broadband, Insurance/LIC, Landline, Recharge, DTH, Municipal Tax, Donation, Cable TV, Piped Gas, Loan Repayment, Subscriptions, Housing society, Hospital, Recurring deposits, Clubs) → **real operator directory** (40+ electricity boards) → consumer field + **₹5 fee** → Pay. Transaction-history tab. reCAPTCHA. | **Credit-card only** → **big gap** |
| `/qr` | **QR / Collect by QR** | Customer scans QR to pay agent; per-QR pricing; **upload receipt/UTR** for pending; QR payment history | **Missing** |
| `/wallet` | **Wallet** | Funds + Commission wallets; tabs **Add funds** (card collection: category→sub-category→card details→summary of charges/net), **Withdraw funds**, **Commissions**; 421-row PayIn table | Partial (self top-up framing; no POS/QR) |
| `/reports` | **Reports** | Tabs **Funds / Commissions**; Opening/Credited/Debited/Closing; per-row Opening/Amount/Closing; types Payin/Payout/Bbps; Download | Matched (CSV; added open/close) |
| `/distributors` | **Distributors** | 48 downline distributors; columns Agent (code PSD…, mobile, email) / Business / Onboard status / **Wallet (Comm + Funds)** / Last txn (**Payin / POS**) / Action; **Add distributor**; date+status filters; Download | Partial (Users list; no Comm/Funds/POS columns) |
| `/retailers` | **Retailers** | Downline retailers (analogous to Distributors; not yet opened) | Partial |
| `/team-business` | **Team Business** | Network rollup; tabs **Accounts / Payins / Payouts / BBPS / POS**; totals (451 accounts, 48 distributors, 403 retailers); per-agent volumes + **your commission by channel** | **Missing** (partial via dashboard/reports) |
| `/notifications` | **Notifications** | Alerts (2 unread) | Matched |
| `/support` | **Help & Support** | **Ticketing**: raise/track issues from stuck payouts/POS; All/Open/In-progress/Resolved; auto-delete resolved after 30 days | **Missing** |
| `/profile` | **Profile & Settings** | Edit name/mobile/email; **6-digit passcode** change | Matched (different auth) |
| `/pdf-generation` | **Pdf Generation** | Generate PDF statements | **Missing** (PrimePay CSV only) |

## A.3 New gaps surfaced by the live audit (beyond the pre-login doc)

| # | Gap (PrimePay lacks / differs) | Priority |
|---|---|---|
| 1 | **Multi-category BBPS** (20 categories, real-style operator directory, per-operator consumer field, flat fee) vs credit-card-only | **High** |
| 2 | **PayIn merchant-collection** framing — collect card payment *from a customer* (ECOM/Travel/Education, %charge, net credited) with a transactions ledger | **High** (reframes "Add funds") |
| 3 | **QR / Collect-by-QR** PayIn channel (+ receipt/UTR upload for pending) | **High/Med** |
| 4 | **POS** channel (card-machine collections) + POS commission | Medium |
| 5 | **Team Business** network rollup by channel with per-channel commission | Medium |
| 6 | **Help & Support ticketing** (raise/track from stuck txns) | Medium |
| 7 | **PDF generation** of statements/receipts | Medium |
| 8 | Downline list shows **Comm + Funds wallet** and **last-txn channel** per agent | Low/Med |
| 9 | Auth is **User ID + 6-digit passcode** (PrimePay: email/mobile + password + OTP) — a difference to note, not necessarily to change | Info |

**Reframing:** the earlier doc treated PrimePay as ~equivalent with bill-payments the main gap. The live audit shows Payswitch is a **payment-collection aggregator** (PayIn/QR/POS) + payout + full BBPS, with distributor management on top. PrimePay matches the **wallet/commission/withdraw/hierarchy** backbone well, but the **revenue-generating collection side (PayIn/QR/POS) and full BBPS** are the real gaps.

## A.4 Super Distributor (PSSD01 · GURRAM SOWMYA) — verified

Fresh account (Funds ₹0). **Sidebar is narrower than the Master's — no PAYMENTS section at all:**

| Section | Items |
|---|---|
| (top) | Dashboard |
| MONEY | Wallet (`/wallet`, + `/wallet/withdraw-funds`), Reports |
| NETWORK | **Master Distributors** (`/master-distributors`), Team Business |
| ACCOUNT | Notifications, Help & Support, Profile & Settings, Pdf Generation, Logout |

- **A Super Distributor does not transact** — no Bill Payments, no QR (the dashboard still shows a bill-payments history card at ₹0, but there is no way to initiate).
- **Network management is one level only:** `/master-distributors` lists **only the Master Distributors it onboarded** (2 shown), with an **"Add master distributor"** button. It does **not** directly list Distributors or Retailers (those roll up under **Team Business**).
- Downline row balances include **Comm + Funds + `T+1`** (a next-day **settlement** balance — another wallet concept PrimePay doesn't model).

### ⚠ Hierarchy/permission difference to decide (do not silently change)
| | Payswitch (verified) | PrimePay (current) + the task's §4 table |
|---|---|---|
| Who a **Super** can create | **Master Distributor only** (1 level down) | Master **and** Distributor **and** Retailer (all levels below) |
| Who a **Master** can manage | Distributors **and** Retailers (seen in PSMD1) | Distributors and Retailers ✓ matches |

PrimePay (and the task's own permission table) let each level create **any** level below it; Payswitch restricts creation to the **immediate** child level. This contradicts the task's §4 table, so it needs your call: **keep PrimePay's "any level below" rule** (matches the task table) or **tighten to immediate-child-only** (matches Payswitch). Flagged, not changed.

## A.5 Retailer (PSR8 · KANCHIPELLI MAHA LAKSHMI) — verified

Funds ₹1,042.94. **Sidebar — transacts but manages no one:**

| Section | Items |
|---|---|
| (top) | Dashboard |
| PAYMENTS | Bill Payments, QR |
| MONEY | Wallet, Reports |
| ACCOUNT | Notifications, Help & Support, Profile & Settings, Logout |

- **No NETWORK section, no Pdf Generation** (those are distributor-only).
- **Wallet = Funds wallet only** — tabs **Add funds | Withdraw funds**, **no Commission wallet and no Commissions tab**. → **Payswitch retailers earn/hold no commission**, exactly like PrimePay's retailer scoping. ✅ strong validation of PrimePay's design.
- Add funds = same **PayIn card-collection** (ECOM/Education/Travel, %charge, net credited); Bill Payments + QR available.
- **Unauthorized route test:** navigating the retailer to `/master-distributors` **redirected back to `/` (Dashboard)** → route authorization enforced (frontend; backend not probed to avoid triggering calls).

## A.6 Role → module/permission matrix (verified, 3 roles)

| Module / capability | Super (PSSD01) | Master (PSMD1) | Retailer (PSR8) |
|---|---|---|---|
| Transacts (Bill Payments, QR) | ❌ no | ✅ yes | ✅ yes |
| Wallet — Funds | ✅ | ✅ | ✅ |
| Wallet — **Commission wallet** | ✅ | ✅ | ❌ **none** |
| Add funds (PayIn) / Withdraw | ✅ | ✅ | ✅ |
| Reports (Funds + Commissions) | ✅ | ✅ | ✅ (Funds; no commission) |
| Network — creates | **Master Dist. only** | Distributors + Retailers | none |
| Team Business rollup | ✅ | ✅ | ❌ |
| Pdf Generation | ✅ | ✅ | ❌ |
| Help & Support | ✅ | ✅ | ✅ |

**Hierarchy confirmed:** Super → **Master** → (Distributor → Retailer). Each role creates its **immediate child only**; full network visibility is via **Team Business**, not direct management.

## A.7 Conclusions (verified) — what this changes in the plan

**Validated matches (PrimePay already aligns — no work):**
- Two wallets (Funds + Commission); **retailers hold no commission wallet** ✅
- Withdraw/Payout; commission accrues up-chain ✅
- Reports with opening/closing balances ✅; unauthorized routes blocked ✅
- Hierarchy Admin→Super→Master→Distributor→Retailer ✅

**Resolved open questions from §6/§9:**
- **No down-chain fund transfer exists in Payswitch.** Agents fund their **own** wallet via *Add funds* (PayIn card collection) and earn **commission** up-chain. PrimePay's self-fund model **matches** → **drop** the "fund transfer to subordinate" idea.
- **Recharge is not a separate module** — it's **BBPS categories** ("Recharge", "DTH", "FASTag", …). → one multi-category BBPS build covers recharge; **no separate recharge module needed**.

**Confirmed gaps (PrimePay missing/partial), re-prioritized:**

| # | Gap | Status in PrimePay | Priority |
|---|---|---|---|
| 1 | **Multi-category BBPS** (20 categories incl Recharge/DTH/FASTag, operators, per-operator consumer field, flat fee, mock enquiry) | credit-card only | **High** |
| 2 | **PayIn = collect card payment *from a customer*** (customer name/mobile/card, %charge, net credited, PayIn ledger) | Add funds is close but framed as self-topup | **High (mostly reuse)** |
| 3 | **QR collection** channel (+ receipt/UTR upload for pending) | none | **Medium-High** |
| 4 | **POS** channel + POS commission | none | Medium |
| 5 | **Team Business** network rollup by channel (Payins/Payouts/BBPS/POS + your commission) | partial (dashboard/reports) | Medium |
| 6 | **Help & Support ticketing** | none | Medium |
| 7 | **PDF generation** of statements/receipts (distributor roles) | CSV + printable receipt only | Medium |
| 8 | **T+1 settlement** balance concept | none | Low |

**One permission decision still open (A.4):** Payswitch lets a role create its **immediate child only** (Super→Master); PrimePay (and the task's §4 table) allow **any level below**. Keep PrimePay's rule, or tighten to match Payswitch?

---

*Discovery complete for the three supplied roles. Awaiting approval of the Phase-B build order (gaps 1→8) and the A.4 hierarchy decision before any implementation.*

