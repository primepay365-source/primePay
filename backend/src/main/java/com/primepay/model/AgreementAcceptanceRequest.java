package com.primepay.model;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Step 5. The version shown to the user, and the acceptance checkbox (must be true). */
public record AgreementAcceptanceRequest(
        @NotBlank @Size(max = 40) String agreementVersion,
        @AssertTrue(message = "must be accepted") boolean accepted) {
}
