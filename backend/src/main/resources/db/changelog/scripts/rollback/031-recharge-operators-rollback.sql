-- Rollback 031: remove recharge test records and operators, then drop the service_type column.
DELETE FROM pp_bill_test_records WHERE biller_id IN (SELECT id FROM pp_billers WHERE service_type = 'RECHARGE');
DELETE FROM pp_billers WHERE service_type = 'RECHARGE';
ALTER TABLE pp_billers DROP CONSTRAINT ck_pp_billers_service_type;
ALTER TABLE pp_billers DROP COLUMN service_type;
