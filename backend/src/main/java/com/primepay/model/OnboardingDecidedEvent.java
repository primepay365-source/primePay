package com.primepay.model;

/** Published when a Platform Admin approves or rejects an onboarding application (same transaction). */
public record OnboardingDecidedEvent(Long onboardingId, Long accountId, boolean approved, String note, Long adminId) {
}
