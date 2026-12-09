package com.primepay.model;

import jakarta.validation.constraints.Size;

/** The applicant's contacts as currently typed in the wizard; either may be blank. */
public record OtpStatusRequest(@Size(max = 20) String mobile, @Size(max = 160) String email) {
}
