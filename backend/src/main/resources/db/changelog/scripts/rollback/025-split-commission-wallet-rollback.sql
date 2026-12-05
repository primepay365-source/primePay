DELETE FROM pp_wallets WHERE wallet_type = 'COMMISSION';
ALTER TABLE pp_wallets DROP CONSTRAINT ck_pp_wallet_type;
ALTER TABLE pp_wallets DROP CONSTRAINT uq_pp_wallet_account_type;
ALTER TABLE pp_wallets ADD CONSTRAINT uq_pp_wallet_account UNIQUE (account_id);
ALTER TABLE pp_wallets DROP COLUMN wallet_type;
