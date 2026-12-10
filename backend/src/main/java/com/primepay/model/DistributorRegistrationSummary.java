package com.primepay.model;

import java.time.OffsetDateTime;

/** One row of the registrations list. */
public record DistributorRegistrationSummary(
        Long id, String registrationRef, AccountRole role, String fullName, String businessName, String mobileMasked, String emailMasked,
        DistributorRegistrationStatus status, String distributorCode, String parentAccountCode,
        OffsetDateTime createdAt, OffsetDateTime submittedAt) {
}
