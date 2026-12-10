package com.primepay.model;

/**
 * Where a Master Distributor's Distributor registration stands. The step statuses are derived from what has been
 * completed (see {@code DistributorRegistrationService#recomputeStatus}); SUBMITTED is set only by submit, and
 * APPROVED / REJECTED only by a Platform Admin's decision, never automatically.
 */
public enum DistributorRegistrationStatus {
    DRAFT,
    PERSONAL_INFO_COMPLETED,
    KYC_COMPLETED,
    BANK_DETAILS_COMPLETED,
    VELOCITY_SETTINGS_COMPLETED,
    AGREEMENT_PENDING,
    AGREEMENT_ACCEPTED,
    SUBMITTED,
    APPROVED,
    REJECTED;

    /** Steps can still be edited. */
    public boolean editable() {
        return ordinal() < SUBMITTED.ordinal();
    }
}
