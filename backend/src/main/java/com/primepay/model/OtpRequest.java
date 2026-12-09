package com.primepay.model;

import jakarta.validation.constraints.Size;

/**
 * Request to send an onboarding verification code. {@code channel} SMS (the default, for older clients) verifies the
 * mobile; EMAIL verifies the email address. The service normalises and validates whichever contact is being verified;
 * for SMS the email is also used as a delivery fallback when no SMS provider is configured.
 */
public record OtpRequest(OtpChannel channel,
                         @Size(max = 20) String mobile,
                         @Size(max = 160) String email) {
    public OtpChannel channelOrDefault() {
        return channel == null ? OtpChannel.SMS : channel;
    }
}
