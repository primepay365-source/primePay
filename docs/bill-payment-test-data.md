# Bill Payments — Accepted Test Data (Phase 1, simulated)

*All data is synthetic. No real provider, gateway, or money is involved. The mock bill enquiry reads these
records from `pp_bill_test_records` (seeded by migration `027`). A consumer number **not** in this table returns
**no bill** (an error), never a random one.*

## How it works
1. **Category → Operator → Consumer field → Fetch bill.** Each operator defines its own consumer-field label.
2. **Fetch** looks the consumer number up here: `DUE` → shows the bill; `PAID` → "already paid"; `EXPIRED` →
   "expired"; unknown → "no bill found".
3. **Pay** debits the amount + a **₹5** flat fee from the main wallet. The **outcome is fixed by the record**:
   - `SUCCESS` → paid; `FAILED` → declined and the full amount+fee **refunded**; `PENDING` → stays pending,
     then **succeeds on Recheck**; `PENDING_FAIL` → pending, then **fails (refunds) on Recheck**.
4. The paying account **earns no commission** on its own bill payment (commission goes up the chain only).

## Accepted records (consumer number → outcome)

| Category | Operator | Consumer field | Consumer number | Customer | Amount | Result |
|---|---|---|---|---|---|---|
| Electricity | TSSPDCL - Southern Telangana | Service / Unique number | `100000001` | Ramesh Kumar | ₹1,450.00 | **SUCCESS** |
| Electricity | TSSPDCL | Service / Unique number | `100000002` | Sita Devi | ₹980.50 | **FAILED** (refunded) |
| Electricity | TSSPDCL | Service / Unique number | `100000003` | Anil Reddy | ₹2,310.00 | **PENDING** → success on recheck |
| Electricity | TSSPDCL | Service / Unique number | `100000004` | Priya Nair | ₹640.00 | **PENDING** → fail on recheck |
| Electricity | TSSPDCL | Service / Unique number | `100009000` | Vikram Singh | ₹1,200.00 | **Already PAID** (error) |
| Electricity | TSSPDCL | Service / Unique number | `100009001` | Meena Iyer | ₹875.00 | **EXPIRED** (error) |
| Electricity | APCPDCL - Central Andhra | Service number | `200000001` | Lakshmi Rao | ₹1,675.25 | SUCCESS |
| Electricity | APCPDCL | Service number | `200009000` | Suresh Babu | ₹540.00 | Already PAID |
| Electricity | BESCOM - Bangalore | Account ID | `300000001` | Kiran Gowda | ₹1,980.00 | SUCCESS |
| Electricity | BESCOM | Account ID | `300000002` | Divya Shetty | ₹760.00 | FAILED (refunded) |
| Water | Hyderabad Metro Water (HMWSSB) | CAN number | `400000001` | Harish Varma | ₹620.00 | SUCCESS |
| Water | HMWSSB | CAN number | `400009001` | Naveen Kumar | ₹410.00 | EXPIRED |
| Piped gas | Bharat Gas - Piped Gas | Consumer number | `500000001` | Farhan Ali | ₹330.00 | SUCCESS |
| Piped gas | Bharat Gas | Consumer number | `500000003` | Deepa Menon | ₹455.00 | PENDING → success |
| Broadband | ACT Fibernet | User / Account ID | `600000001` | Rohit Sharma | ₹1,099.00 | SUCCESS |
| Broadband | ACT Fibernet | User / Account ID | `600009000` | Asha Verma | ₹1,099.00 | Already PAID |
| DTH | Tata Play | Subscriber ID | `700000001` | Imran Shaikh | ₹399.00 | SUCCESS |
| DTH | Tata Play | Subscriber ID | `700000002` | Karan Gill | ₹599.00 | FAILED (refunded) |
| Mobile postpaid | Airtel Postpaid | Mobile number | `9000000001` | Neha Kapoor | ₹749.00 | SUCCESS |
| Mobile postpaid | Airtel Postpaid | Mobile number | `9000000003` | Sanjay Dutt | ₹499.00 | PENDING → success |

### Negative cases to try
- **Unknown consumer number** (e.g. `999999`) → "No bill found …".
- **Already paid** (e.g. `100009000`) → "This bill is already paid …".
- **Expired** (e.g. `100009001`) → "This bill has expired …".
- **Amount over total due** → rejected.
- **Insufficient wallet balance** → rejected before any debit (Add funds first).
- **Fetch older than 15 minutes** → "Fetch it again."

## Credit card (existing flow, unchanged)
Credit card uses **card last-4 + registered mobile** (any 10-digit number starting 6–9). Outcome by card last-4:
`9999` → no bill · `0000` → fails (refunded) · `1111` → pending then success · `2222` → pending then fail ·
anything else → success.

## Verified (API, retailer `retailer@primepay.local`)
Categories list (7); operators carry field label + ₹5 fee; fetch of a valid number returns the bill; unknown→404,
paid→409, expired→409; pay SUCCESS debits and holds, FAILED refunds, PENDING holds then **recheck → SUCCESS**;
commission to the payer stays **₹0**. Wallet maths reconciled (₹5,820 → ₹2,050 after a success + a held pending,
with the failed one refunded).
