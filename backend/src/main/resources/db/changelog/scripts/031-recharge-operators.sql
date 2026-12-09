-- 031: Recharge (prepaid mobile, DTH, data card) built on the existing bill-payment engine. Operators are
-- pp_billers rows; a new service_type column separates them from bill-payment operators so each picker shows
-- only its own set. Recharge has no bill to fetch: the customer enters a number and chooses the amount, and the
-- accepted test records below drive the simulated SUCCESS / FAILED / PENDING result (no real recharge API).

-- Separate bill operators from recharge operators. Existing rows are bill-payment operators.
ALTER TABLE pp_billers ADD COLUMN service_type VARCHAR(20) NOT NULL DEFAULT 'BILL';
ALTER TABLE pp_billers ADD CONSTRAINT ck_pp_billers_service_type CHECK (service_type IN ('BILL', 'RECHARGE'));

-- Recharge operators (a representative, simulated subset). No convenience fee on recharge (fee_amount = 0).
INSERT INTO pp_billers (category, biller_code, name, enabled, customer_field_label, customer_field_hint, fee_amount, service_type) VALUES
 ('MOBILE_PREPAID', 'RC-AIRTEL', 'Airtel Prepaid',          TRUE, 'Mobile number',  '10-digit mobile number',       0.00, 'RECHARGE'),
 ('MOBILE_PREPAID', 'RC-JIO',    'Jio Prepaid',             TRUE, 'Mobile number',  '10-digit mobile number',       0.00, 'RECHARGE'),
 ('MOBILE_PREPAID', 'RC-VI',     'Vi (Vodafone Idea)',      TRUE, 'Mobile number',  '10-digit mobile number',       0.00, 'RECHARGE'),
 ('MOBILE_PREPAID', 'RC-BSNL',   'BSNL Prepaid',            TRUE, 'Mobile number',  '10-digit mobile number',       0.00, 'RECHARGE'),
 ('DTH',            'RC-TATAPLAY','Tata Play DTH',          TRUE, 'Subscriber ID',  'Registered subscriber / VC number', 0.00, 'RECHARGE'),
 ('DTH',            'RC-DISHTV', 'Dish TV',                 TRUE, 'Subscriber ID',  'Registered subscriber number', 0.00, 'RECHARGE'),
 ('DTH',            'RC-D2H',    'd2h',                     TRUE, 'Subscriber ID',  'Registered subscriber number', 0.00, 'RECHARGE'),
 ('DTH',            'RC-AIRTELTV','Airtel Digital TV',      TRUE, 'Customer ID',    'Registered customer ID',       0.00, 'RECHARGE'),
 ('DATACARD',       'RC-AIRTELDC','Airtel Data Card',       TRUE, 'Data card number','Data card / device number',   0.00, 'RECHARGE'),
 ('DATACARD',       'RC-JIODC',  'JioFi Data',              TRUE, 'Data card number','Data card / device number',   0.00, 'RECHARGE');

-- Accepted recharge numbers for the mock. An unknown number returns an error, never a random success.
-- Per operator: ...11 pays SUCCESS · ...12 pays FAILED (refunded) · ...13 PENDING (success on recheck).
-- status is always DUE (recharge is not a due-bill); amount is a nominal plan price and is ignored on pay
-- (the customer chooses the amount); pay_outcome drives the simulated result.
INSERT INTO pp_bill_test_records (biller_id, consumer_number, customer_name, amount, due_date, status, pay_outcome)
SELECT b.id, v.consumer_number, v.customer_name, v.amount, NULL, 'DUE', v.pay_outcome
FROM pp_billers b
JOIN (VALUES
  ('RC-AIRTEL','9000000011','Prepaid customer', 239.00,'SUCCESS'),
  ('RC-AIRTEL','9000000012','Prepaid customer', 239.00,'FAILED'),
  ('RC-AIRTEL','9000000013','Prepaid customer', 239.00,'PENDING'),
  ('RC-JIO',   '9000000021','Prepaid customer', 299.00,'SUCCESS'),
  ('RC-JIO',   '9000000022','Prepaid customer', 299.00,'FAILED'),
  ('RC-VI',    '9000000031','Prepaid customer', 269.00,'SUCCESS'),
  ('RC-BSNL',  '9000000041','Prepaid customer', 199.00,'SUCCESS'),
  ('RC-TATAPLAY','1000000011','Rahul Sharma',    350.00,'SUCCESS'),
  ('RC-TATAPLAY','1000000012','Rahul Sharma',    350.00,'FAILED'),
  ('RC-DISHTV','1100000011','Sneha Patel',       300.00,'SUCCESS'),
  ('RC-D2H',   '1200000011','Mohit Jain',        280.00,'SUCCESS'),
  ('RC-AIRTELTV','1300000011','Aditi Rao',       400.00,'SUCCESS'),
  ('RC-AIRTELDC','5000000011','Data customer',   201.00,'SUCCESS'),
  ('RC-JIODC', '5100000011','Data customer',     151.00,'SUCCESS')
) AS v(biller_code, consumer_number, customer_name, amount, pay_outcome)
  ON v.biller_code = b.biller_code;
