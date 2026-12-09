package com.primepay.model;

/** What the browser needs to show the OTP step. Never contains the code itself. */
public record RegistrationChallenge(
        String challengeRef,
        String channel,
        String destinationMasked,
        int codeLength,
        String expiresAt,
        long resendAfterSeconds,
        int resendsLeft) {
}
