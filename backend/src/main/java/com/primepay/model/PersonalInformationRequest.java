package com.primepay.model;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Step 1 (the profile photo is a separate multipart part). Mobile numbers are normalised to +91XXXXXXXXXX.
 * {@code role} is the role of the account being registered (default DISTRIBUTOR); it is fixed once the registration
 * exists, so it is ignored when step 1 is edited.
 */
public record PersonalInformationRequest(
        @NotBlank @Size(max = 80) @Pattern(regexp = "[\\p{L} .'-]+", message = "may contain letters, spaces, . ' and - only") String firstName,
        @NotBlank @Size(max = 80) @Pattern(regexp = "[\\p{L} .'-]+", message = "may contain letters, spaces, . ' and - only") String lastName,
        @NotBlank @Email @Size(max = 160) String email,
        @NotBlank @Size(max = 20) String mobile,
        @Size(max = 20) String alternateMobile,
        @NotBlank @Size(max = 160) String businessName,
        @NotBlank @Size(min = 10, max = 500) String businessAddress,
        AccountRole role) {

    public PersonalInformationRequest(String firstName, String lastName, String email, String mobile, String alternateMobile,
                                      String businessName, String businessAddress) {
        this(firstName, lastName, email, mobile, alternateMobile, businessName, businessAddress, null);
    }
}
