-- 025: give each account two wallets — a MAIN wallet and a COMMISSION wallet — instead of one.
-- Commission is credited to the COMMISSION wallet; it can be moved to MAIN or withdrawn separately.
ALTER TABLE pp_wallets ADD wallet_type VARCHAR(20) DEFAULT 'MAIN' NOT NULL;
ALTER TABLE pp_wallets DROP CONSTRAINT uq_pp_wallet_account;
ALTER TABLE pp_wallets ADD CONSTRAINT uq_pp_wallet_account_type UNIQUE (account_id, wallet_type);
ALTER TABLE pp_wallets ADD CONSTRAINT ck_pp_wallet_type CHECK (wallet_type IN ('MAIN', 'COMMISSION'));

-- Back-fill a COMMISSION wallet for every account that already has a (MAIN) wallet.
INSERT INTO pp_wallets (wallet_code, account_id, available_balance, blocked_balance, total_credit, total_debit, wallet_type, status, created_at)
SELECT 'C' || w.wallet_code, w.account_id, 0, 0, 0, 0, 'COMMISSION', 'ACTIVE', CURRENT_TIMESTAMP
FROM pp_wallets w
WHERE w.wallet_type = 'MAIN'
  AND NOT EXISTS (SELECT 1 FROM pp_wallets c WHERE c.account_id = w.account_id AND c.wallet_type = 'COMMISSION');
