package com.primepay.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** A six-digit one-time code typed by the user (email, mobile or Aadhaar). */
public record OtpCodeRequest(@NotBlank @Pattern(regexp = "[0-9]{6}", message = "must be 6 digits") String code) {
}
