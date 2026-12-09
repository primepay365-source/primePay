package com.primepay.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The code the applicant received. {@code channel} SMS (default) checks the mobile code, EMAIL the email code. */
public record OtpVerificationRequest(
        OtpChannel channel,
        @Size(max = 20) String mobile,
        @Size(max = 160) String email,
        @NotBlank @Pattern(regexp = "[0-9]{6}", message = "Enter the 6-digit code") String code) {
    public OtpChannel channelOrDefault() {
        return channel == null ? OtpChannel.SMS : channel;
    }
}
