# PrimePay — development test logins

**Development only.** These fictional accounts are created at startup by `DevAdminBootstrap`
(`config/DevAdminBootstrap.java`), which runs only when `app.dev.bootstrap.enabled=true` (the `dev` profile).
All money is simulated. Do not use this profile for real users.

## Passwords (never stored in source)

Passwords come from environment variables; if unset, a strong password is generated per start and **printed once
to the server log** (look for the `DEV ONLY: test logins` banner).

| Accounts | Env var (preferred) | Fallback |
|---|---|---|
| Platform Admin (`admin@primepay.local`) | `APP_DEV_BOOTSTRAP_PASSWORD` | `DEV_ADMIN_PASSWORD`, else generated |
| All seeded distributors/retailers and the checker admin | `APP_DEV_SEED_PASSWORD` | `DEV_SEED_PASSWORD`, else generated |

Set these in the git-ignored `.env` to get stable logins, e.g.:

```
APP_DEV_BOOTSTRAP_PASSWORD=<choose-a-strong-password>
APP_DEV_SEED_PASSWORD=<choose-a-strong-password>
```

## Two-step sign-in

Sign in with the **email** below + the password, then a one-time code. In development no SMTP/SMS provider is set,
so the code is **written to the server log** (`app.otp.log-delivery-allowed=true` on the `dev` profile).

## Accounts and hierarchy

```
Platform Admin ─ admin@primepay.local            (LOCAL-ADMIN-001)
Platform Admin ─ admin2@primepay.local           (LOCAL-ADMIN-002, maker-checker)

Super Distributor ─ super@primepay.local         (PP-SD-1001, Rohan Mehta)
└─ Master Distributor ─ master@primepay.local     (PP-MD-2014, Meera Iyer)
   ├─ Distributor ─ distributor@primepay.local     (PP-DT-3307, Arjun Rao)
   │  ├─ Retailer ─ retailer@primepay.local         (PP-RT-48210, Priya Nair)
   │  └─ Retailer ─ retailer2@primepay.local        (PP-RT-48177, Vikram Singh)
   └─ Distributor ─ distributor2@primepay.local     (PP-DT-3308, Sana Khan)
      ├─ Retailer ─ retailer3@primepay.local         (PP-RT-48301, Deepak Verma)
      └─ Retailer ─ retailer4@primepay.local         (PP-RT-48302, Anjali Gupta)

Super Distributor ─ super2@primepay.local         (PP-SD-1002, Kavya Reddy)
└─ Master Distributor ─ master2@primepay.local     (PP-MD-2015, Rahul Nair)
   ├─ Distributor ─ distributor3@primepay.local     (PP-DT-3309, Imran Qureshi)
   │  ├─ Retailer ─ retailer5@primepay.local         (PP-RT-48303, Pooja Shah)
   │  └─ Retailer ─ retailer6@primepay.local         (PP-RT-48304, Karthik Menon)
   └─ Distributor ─ distributor4@primepay.local     (PP-DT-3310, Neha Joshi)
      ├─ Retailer ─ retailer7@primepay.local         (PP-RT-48305, Suresh Iyer)
      └─ Retailer ─ retailer8@primepay.local         (PP-RT-48306, Divya Pillai)
```

Totals: 2 admins, 2 super distributors, 2 master distributors, 4 distributors, 8 retailers.

## Seeded sample activity

Created through the real services (so dashboards, transactions, wallets, commission and reports all have data):

- Wallet loads for the super distributor and gateway top-ups at every level.
- Withdrawals to saved bank accounts, including one the simulated bank declines (account ending `0000`).
- Bill payments (a credit-card bill and an electricity bill) and recharges (one success, one left **pending**).
- Peer fund requests: one **approved** (money moved) and one left **open** for the approver to action.
- A direct parent→child transfer, and a second transfer **reversed** by the Platform Admin.

## Reset / reseed

The seed is idempotent — it only runs when `PP-SD-1001` does not yet exist, so restarts don't duplicate it. To
reseed from scratch, drop and recreate the development database (Liquibase rebuilds the schema on next start) and
start the app with `app.dev.bootstrap.enabled=true`.
