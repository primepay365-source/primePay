package com.primepay.model;

import java.time.OffsetDateTime;

/** Returned once on submit: the generated Distributor ID and the one-time initial password to hand over. */
public record DistributorSubmitResponse(
        Long registrationId, String distributorCode, Long accountId, Long onboardingId, String username,
        String initialPassword, DistributorRegistrationStatus status, OffsetDateTime submittedAt) {
}
