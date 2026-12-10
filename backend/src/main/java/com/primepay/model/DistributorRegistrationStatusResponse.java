package com.primepay.model;

import java.time.OffsetDateTime;
import java.util.List;

/** Where the registration stands, which steps are done, what comes next, and the status history. */
public record DistributorRegistrationStatusResponse(
        Long id, String registrationRef, DistributorRegistrationStatus status, Steps steps, String nextStep,
        String distributorCode, List<HistoryEntry> history) {

    public record Steps(boolean personalInfo, boolean emailVerified, boolean mobileVerified, boolean kyc,
                        boolean aadhaarVerified, boolean panVerified, boolean bank, boolean velocity,
                        boolean commission, boolean agreement) {
    }

    public record HistoryEntry(DistributorRegistrationStatus fromStatus, DistributorRegistrationStatus toStatus,
                               String note, OffsetDateTime changedAt) {
    }
}
