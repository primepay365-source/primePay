-- 032: the step-by-step registration now covers every role below the creator (Super Distributor, Master
-- Distributor, Distributor, Retailer), not only a Distributor. Existing rows were all Distributors.
ALTER TABLE pp_distributor_registrations ADD COLUMN target_role VARCHAR(32) DEFAULT 'DISTRIBUTOR' NOT NULL;
ALTER TABLE pp_distributor_registrations ADD CONSTRAINT ck_pp_dreg_target_role
    CHECK (target_role IN ('SUPER_DISTRIBUTOR', 'MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER'));
