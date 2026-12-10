package com.primepay.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record IfscVerificationRequest(@NotBlank @Size(max = 11) String ifsc) {
}
