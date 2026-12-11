-- 033: Full-brief distributor onboarding. Adds the extra KYC fields (alternate mobile, date of birth, Aadhaar and
-- PAN name + last-four, simulated-verification flags) and splits velocity into PAYIN and PAYOUT pairs. Sensitive
-- numbers are still stored as last-four only. Also gives the OTP table a "verified but not yet consumed" state so a
-- code can be verified in one step and required (consumed) at submit, which multi-step onboarding needs.

ALTER TABLE distributor_onboarding ADD COLUMN alternate_mobile       VARCHAR(20);
ALTER TABLE distributor_onboarding ADD COLUMN date_of_birth          DATE;
ALTER TABLE distributor_onboarding ADD COLUMN name_on_aadhaar        VARCHAR(160);
ALTER TABLE distributor_onboarding ADD COLUMN aadhaar_last_four      VARCHAR(4);
ALTER TABLE distributor_onboarding ADD COLUMN name_on_pan            VARCHAR(160);
ALTER TABLE distributor_onboarding ADD COLUMN pan_last_four          VARCHAR(4);
ALTER TABLE distributor_onboarding ADD COLUMN email_verified         BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE distributor_onboarding ADD COLUMN mobile_verified        BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE distributor_onboarding ADD COLUMN aadhaar_verified       BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE distributor_onboarding ADD COLUMN pan_verified           BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE distributor_onboarding ADD COLUMN ifsc_verified          BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE distributor_onboarding ADD COLUMN velocity_payin_per_txn  NUMERIC(18, 2);
ALTER TABLE distributor_onboarding ADD COLUMN velocity_payin_daily    NUMERIC(18, 2);
ALTER TABLE distributor_onboarding ADD COLUMN velocity_payout_per_txn NUMERIC(18, 2);
ALTER TABLE distributor_onboarding ADD COLUMN velocity_payout_daily   NUMERIC(18, 2);

ALTER TABLE pp_otp_verifications ADD COLUMN verified BOOLEAN DEFAULT FALSE NOT NULL;
