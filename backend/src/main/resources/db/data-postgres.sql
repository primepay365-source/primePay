-- ====================================================================================================
-- PrimePay reference/config seed data for PostgreSQL (Azure deployment, profile 'postgres').
-- The schema itself is created by Hibernate (ddl-auto=update); this file seeds only the reference/config
-- rows that the Oracle Liquibase change sets inserted (008, 015, 016, 017, 019, 022).
-- Every statement is idempotent (INSERT ... WHERE NOT EXISTS), so it is safe to run on every start-up.
-- Runs after Hibernate via spring.jpa.defer-datasource-initialization=true.
-- ====================================================================================================

-- Transaction reference sequence (Oracle: pp_txn_ref_seq.nextval). Used by ReferenceGenerator.
CREATE SEQUENCE IF NOT EXISTS pp_txn_ref_seq START WITH 1000 INCREMENT BY 1;

-- ---------------------------------------------------------------- 008: services (pp_service_master)
INSERT INTO pp_service_master (service_code, name, fee_amount, enabled, provider)
SELECT 'WALLET_LOAD', 'Wallet load', 0, TRUE, 'Manual bank transfer (admin approval)'
WHERE NOT EXISTS (SELECT 1 FROM pp_service_master WHERE service_code = 'WALLET_LOAD');
INSERT INTO pp_service_master (service_code, name, fee_amount, enabled, provider)
SELECT 'WALLET_TRANSFER', 'Wallet transfer', 0, FALSE, 'Disabled: money never moves down the chain'
WHERE NOT EXISTS (SELECT 1 FROM pp_service_master WHERE service_code = 'WALLET_TRANSFER');
INSERT INTO pp_service_master (service_code, name, fee_amount, enabled, provider)
SELECT 'PAYOUT', 'Withdraw funds (payout)', 10.00, TRUE, 'Mock payout adapter (simulated)'
WHERE NOT EXISTS (SELECT 1 FROM pp_service_master WHERE service_code = 'PAYOUT');
INSERT INTO pp_service_master (service_code, name, fee_amount, enabled, provider)
SELECT 'BILL_PAYMENT', 'Bill payment', 5.00, TRUE, 'Mock bill payment adapter (simulated)'
WHERE NOT EXISTS (SELECT 1 FROM pp_service_master WHERE service_code = 'BILL_PAYMENT');
INSERT INTO pp_service_master (service_code, name, fee_amount, enabled, provider)
SELECT 'ADD_FUNDS', 'Add funds (pay-in)', 0, TRUE, 'Mock payment gateway (simulated); charge % per gateway category'
WHERE NOT EXISTS (SELECT 1 FROM pp_service_master WHERE service_code = 'ADD_FUNDS');

-- ---------------------------------------------------------------- 015: commission rules + distributions
INSERT INTO pp_commission_rules (rule_code, service_code, calc_type, effective_from, status, created_at)
SELECT 'CR-PAYOUT-01', 'PAYOUT', 'PERCENT', DATE '2026-01-01', 'ACTIVE', CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_commission_rules WHERE rule_code = 'CR-PAYOUT-01');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'RETAILER', 0.10, 0.01, 500 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-PAYOUT-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'RETAILER');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'DISTRIBUTOR', 0.20, 0.01, 500 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-PAYOUT-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'DISTRIBUTOR');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'MASTER_DISTRIBUTOR', 0.15, 0.01, 500 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-PAYOUT-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'MASTER_DISTRIBUTOR');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'SUPER_DISTRIBUTOR', 0.10, 0.01, 500 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-PAYOUT-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'SUPER_DISTRIBUTOR');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'PLATFORM', 0.05, 0.01, 500 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-PAYOUT-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'PLATFORM');

INSERT INTO pp_commission_rules (rule_code, service_code, calc_type, effective_from, status, created_at)
SELECT 'CR-BILL-01', 'BILL_PAYMENT', 'PERCENT', DATE '2026-01-01', 'ACTIVE', CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_commission_rules WHERE rule_code = 'CR-BILL-01');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'RETAILER', 0.10, 0.01, 200 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-BILL-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'RETAILER');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'DISTRIBUTOR', 0.05, 0.01, 100 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-BILL-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'DISTRIBUTOR');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'MASTER_DISTRIBUTOR', 0.03, 0.01, 60 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-BILL-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'MASTER_DISTRIBUTOR');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'SUPER_DISTRIBUTOR', 0.02, 0.01, 40 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-BILL-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'SUPER_DISTRIBUTOR');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate, min_amount, max_amount)
SELECT r.id, 'PLATFORM', 0.02, 0.01, 40 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-BILL-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'PLATFORM');

INSERT INTO pp_commission_rules (rule_code, service_code, calc_type, effective_from, status, created_at)
SELECT 'CR-ADDF-01', 'ADD_FUNDS', 'PERCENT', DATE '2026-01-01', 'ACTIVE', CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_commission_rules WHERE rule_code = 'CR-ADDF-01');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate)
SELECT r.id, 'PLATFORM', 0.5 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-ADDF-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'PLATFORM');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate)
SELECT r.id, 'SUPER_DISTRIBUTOR', 0.5 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-ADDF-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'SUPER_DISTRIBUTOR');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate)
SELECT r.id, 'MASTER_DISTRIBUTOR', 0.5 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-ADDF-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'MASTER_DISTRIBUTOR');
INSERT INTO pp_commission_distribution (rule_id, level_role, rate)
SELECT r.id, 'DISTRIBUTOR', 0.5 FROM pp_commission_rules r
WHERE r.rule_code = 'CR-ADDF-01' AND NOT EXISTS (SELECT 1 FROM pp_commission_distribution d WHERE d.rule_id = r.id AND d.level_role = 'DISTRIBUTOR');

-- ---------------------------------------------------------------- 016: velocity limits (role defaults)
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'SUPER_DISTRIBUTOR', 'WALLET_LOAD', 1000, 10000000, 50000000, 1000000000, 50, 1000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='SUPER_DISTRIBUTOR' AND account_id IS NULL AND service_code='WALLET_LOAD');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'MASTER_DISTRIBUTOR', 'WALLET_LOAD', 1000, 5000000, 20000000, 400000000, 50, 1000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='MASTER_DISTRIBUTOR' AND account_id IS NULL AND service_code='WALLET_LOAD');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'RETAILER', 'PAYOUT', 100, 50000, 200000, 4000000, 200, 5000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='RETAILER' AND account_id IS NULL AND service_code='PAYOUT');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'DISTRIBUTOR', 'PAYOUT', 100, 200000, 750000, 15000000, 200, 5000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='DISTRIBUTOR' AND account_id IS NULL AND service_code='PAYOUT');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'MASTER_DISTRIBUTOR', 'PAYOUT', 100, 200000, 1000000, 20000000, 300, 8000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='MASTER_DISTRIBUTOR' AND account_id IS NULL AND service_code='PAYOUT');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'SUPER_DISTRIBUTOR', 'PAYOUT', 100, 200000, 2000000, 40000000, 500, 12000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='SUPER_DISTRIBUTOR' AND account_id IS NULL AND service_code='PAYOUT');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'RETAILER', 'BILL_PAYMENT', 100, 200000, 500000, 10000000, 100, 3000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='RETAILER' AND account_id IS NULL AND service_code='BILL_PAYMENT');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'DISTRIBUTOR', 'BILL_PAYMENT', 100, 200000, 750000, 15000000, 200, 5000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='DISTRIBUTOR' AND account_id IS NULL AND service_code='BILL_PAYMENT');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'MASTER_DISTRIBUTOR', 'BILL_PAYMENT', 100, 200000, 1000000, 20000000, 300, 8000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='MASTER_DISTRIBUTOR' AND account_id IS NULL AND service_code='BILL_PAYMENT');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'SUPER_DISTRIBUTOR', 'BILL_PAYMENT', 100, 200000, 2000000, 40000000, 500, 12000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='SUPER_DISTRIBUTOR' AND account_id IS NULL AND service_code='BILL_PAYMENT');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'RETAILER', 'ADD_FUNDS', 100, 200000, 500000, 10000000, 50, 1500, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='RETAILER' AND account_id IS NULL AND service_code='ADD_FUNDS');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'DISTRIBUTOR', 'ADD_FUNDS', 100, 200000, 750000, 15000000, 75, 2000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='DISTRIBUTOR' AND account_id IS NULL AND service_code='ADD_FUNDS');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'MASTER_DISTRIBUTOR', 'ADD_FUNDS', 100, 200000, 1000000, 20000000, 100, 3000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='MASTER_DISTRIBUTOR' AND account_id IS NULL AND service_code='ADD_FUNDS');
INSERT INTO pp_transaction_limits (scope, role_code, service_code, min_txn, max_txn, daily_amount, monthly_amount, daily_count, monthly_count, updated_at)
SELECT 'ROLE', 'SUPER_DISTRIBUTOR', 'ADD_FUNDS', 100, 200000, 2000000, 40000000, 200, 5000, CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM pp_transaction_limits WHERE scope='ROLE' AND role_code='SUPER_DISTRIBUTOR' AND account_id IS NULL AND service_code='ADD_FUNDS');

-- ---------------------------------------------------------------- 017: billers (credit-card issuers)
INSERT INTO pp_billers (category, biller_code, name, enabled)
SELECT 'CREDIT_CARD', 'CC-HDFC', 'HDFC Bank Credit Card', TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_billers WHERE biller_code='CC-HDFC');
INSERT INTO pp_billers (category, biller_code, name, enabled)
SELECT 'CREDIT_CARD', 'CC-ICICI', 'ICICI Bank Credit Card', TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_billers WHERE biller_code='CC-ICICI');
INSERT INTO pp_billers (category, biller_code, name, enabled)
SELECT 'CREDIT_CARD', 'CC-SBI', 'SBI Card', TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_billers WHERE biller_code='CC-SBI');
INSERT INTO pp_billers (category, biller_code, name, enabled)
SELECT 'CREDIT_CARD', 'CC-AXIS', 'Axis Bank Credit Card', TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_billers WHERE biller_code='CC-AXIS');
INSERT INTO pp_billers (category, biller_code, name, enabled)
SELECT 'CREDIT_CARD', 'CC-KOTAK', 'Kotak Mahindra Bank Credit Card', TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_billers WHERE biller_code='CC-KOTAK');
INSERT INTO pp_billers (category, biller_code, name, enabled)
SELECT 'CREDIT_CARD', 'CC-IDFC', 'IDFC FIRST Bank Credit Card', TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_billers WHERE biller_code='CC-IDFC');
INSERT INTO pp_billers (category, biller_code, name, enabled)
SELECT 'CREDIT_CARD', 'CC-AU', 'AU Small Finance Bank Credit Card', TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_billers WHERE biller_code='CC-AU');
INSERT INTO pp_billers (category, biller_code, name, enabled)
SELECT 'CREDIT_CARD', 'CC-RBL', 'RBL Bank Credit Card', TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_billers WHERE biller_code='CC-RBL');

-- ---------------------------------------------------------------- 019 + 022: gateway categories (charge 1%)
INSERT INTO pp_gateway_categories (code, name, min_amount, max_amount, charge_percent, enabled)
SELECT 'ECOM', 'E-commerce', 100, 100000, 1.000000, TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_gateway_categories WHERE code='ECOM');
INSERT INTO pp_gateway_categories (code, name, min_amount, max_amount, charge_percent, enabled)
SELECT 'EDU', 'Education', 100, 200000, 1.000000, TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_gateway_categories WHERE code='EDU');
INSERT INTO pp_gateway_categories (code, name, min_amount, max_amount, charge_percent, enabled)
SELECT 'TRAVEL', 'Travel', 100, 50000, 1.000000, TRUE WHERE NOT EXISTS (SELECT 1 FROM pp_gateway_categories WHERE code='TRAVEL');
