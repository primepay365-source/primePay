package com.primepay.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Full registration. Aadhaar, PAN and bank account numbers are never returned, only masked; every verification
 * carries its mode (SIMULATED until a real provider is integrated).
 */
public record DistributorRegistrationDetails(
        Long id, String registrationRef, AccountRole role, DistributorRegistrationStatus status,
        Long parentAccountId, String parentAccountCode,
        Personal personal, Kyc kyc, Bank bank, List<Velocity> velocityLimits, List<Commission> commissions,
        Agreement agreement, String distributorCode, Long accountId, Long onboardingId,
        OffsetDateTime createdAt, String createdBy, OffsetDateTime updatedAt, String updatedBy,
        OffsetDateTime submittedAt, OffsetDateTime decidedAt, String decisionNote) {

    public record Personal(String firstName, String lastName, String email, boolean emailVerified, String mobile,
                           boolean mobileVerified, String alternateMobile, String businessName, String businessAddress,
                           boolean hasProfilePhoto) {
    }

    public record Kyc(String aadhaarMasked, String nameOnAadhaar, LocalDate dateOfBirth, boolean aadhaarVerified,
                      String panMasked, String nameOnPan, boolean panVerified, String panRegisteredName, String verificationMode) {
    }

    public record Bank(String accountMasked, String ifsc, String accountType, String holderName, String bankName,
                       String branch, String city, boolean ifscVerified, boolean accountVerified, String registeredName,
                       String verificationMode) {
    }

    public record Velocity(String direction, BigDecimal minTransactionAmount, BigDecimal maxTransactionLimit,
                           BigDecimal dailyVolumeLimit, BigDecimal monthlyVolumeLimit) {
    }

    public record Commission(String serviceCode, String commissionType, BigDecimal value) {
    }

    public record Agreement(String version, OffsetDateTime acceptedAt) {
    }
}
