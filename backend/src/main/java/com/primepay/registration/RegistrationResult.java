package com.primepay.registration;

/** Outcome of a completed registration: the new account code and its status (PENDING_APPROVAL). */
public record RegistrationResult(String accountCode, String status) {
}
