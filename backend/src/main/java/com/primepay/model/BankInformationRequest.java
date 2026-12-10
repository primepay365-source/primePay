package com.primepay.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Step 3. Bank name, branch and city are taken from the IFSC lookup, not from the client. */
public record BankInformationRequest(
        @NotBlank @Size(max = 18) String accountNumber,
        @NotBlank @Size(max = 18) String confirmAccountNumber,
        @NotBlank @Size(max = 11) String ifsc,
        @NotBlank @Pattern(regexp = "SAVINGS|CURRENT") String accountType,
        @NotBlank @Size(max = 160) String holderName) {
}
