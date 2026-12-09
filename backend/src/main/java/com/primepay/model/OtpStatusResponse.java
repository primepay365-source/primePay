package com.primepay.model;

/** Whether the mobile and the email are still verified (within 30 minutes of verifying). */
public record OtpStatusResponse(boolean mobileVerified, boolean emailVerified) {
}
