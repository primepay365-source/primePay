-- Rollback 033
ALTER TABLE pp_otp_verifications DROP COLUMN verified;
ALTER TABLE distributor_onboarding DROP COLUMN velocity_payout_daily;
ALTER TABLE distributor_onboarding DROP COLUMN velocity_payout_per_txn;
ALTER TABLE distributor_onboarding DROP COLUMN velocity_payin_daily;
ALTER TABLE distributor_onboarding DROP COLUMN velocity_payin_per_txn;
ALTER TABLE distributor_onboarding DROP COLUMN ifsc_verified;
ALTER TABLE distributor_onboarding DROP COLUMN pan_verified;
ALTER TABLE distributor_onboarding DROP COLUMN aadhaar_verified;
ALTER TABLE distributor_onboarding DROP COLUMN mobile_verified;
ALTER TABLE distributor_onboarding DROP COLUMN email_verified;
ALTER TABLE distributor_onboarding DROP COLUMN pan_last_four;
ALTER TABLE distributor_onboarding DROP COLUMN name_on_pan;
ALTER TABLE distributor_onboarding DROP COLUMN aadhaar_last_four;
ALTER TABLE distributor_onboarding DROP COLUMN name_on_aadhaar;
ALTER TABLE distributor_onboarding DROP COLUMN date_of_birth;
ALTER TABLE distributor_onboarding DROP COLUMN alternate_mobile;
