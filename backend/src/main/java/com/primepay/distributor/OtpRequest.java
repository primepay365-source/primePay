package com.primepay.distributor;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request to send a verification code to a distributor's mobile. The email (optional) is used as a delivery
 * fallback when no SMS provider is configured. */
public record OtpRequest(@NotBlank @Pattern(regexp = "\\+?[0-9]{7,15}") String mobile,
                         @Size(max = 160) String email) {
}
