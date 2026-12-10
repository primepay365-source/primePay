package com.primepay.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Step 2. Formats (12-digit Aadhaar with checksum, PAN AAAAA9999A, age 18+) are checked by DistributorValidationService. */
public record KycDetailsRequest(
        @NotBlank @Size(max = 14) String aadhaarNumber,
        @NotBlank @Size(max = 160) String nameOnAadhaar,
        @NotNull @Past LocalDate dateOfBirth,
        @NotBlank @Size(max = 10) String panNumber,
        @NotBlank @Size(max = 160) String nameOnPan) {
}
