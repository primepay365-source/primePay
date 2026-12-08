-- Rollback 027: remove multi-category bill payments, leaving the credit-card setup intact.
DROP TABLE IF EXISTS pp_bill_test_records;
DELETE FROM pp_billers WHERE category <> 'CREDIT_CARD';
ALTER TABLE pp_bill_fetches DROP COLUMN IF EXISTS consumer_number;
ALTER TABLE pp_billers DROP COLUMN IF EXISTS customer_field_label;
ALTER TABLE pp_billers DROP COLUMN IF EXISTS customer_field_hint;
ALTER TABLE pp_billers DROP COLUMN IF EXISTS fee_amount;
