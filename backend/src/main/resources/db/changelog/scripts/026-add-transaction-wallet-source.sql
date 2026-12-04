-- 026: record which wallet a payout/withdrawal was taken from (MAIN or COMMISSION) so withdrawal history can show it.
ALTER TABLE pp_transactions ADD wallet_source VARCHAR(20);
