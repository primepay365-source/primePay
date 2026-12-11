package com.primepay.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The 5-step distributor onboarding submission. Sensitive numbers (Aadhaar, PAN, bank account) are only ever sent and
 * stored as the last four — the full numbers never leave the browser. Email and mobile must be OTP-verified first.
 */
public record OnboardDistributorRequest(
        // Account to create and where it sits (parentId is null only for a Platform Admin). Created PENDING_APPROVAL.
        @NotNull AccountRole role,
        Long parentId,
        @NotBlank @Size(min = 3, max = 40) @Pattern(regexp = "[A-Za-z0-9_-]+") String accountCode,
        // Personal
        @NotBlank @Size(max = 160) String fullName,
        @NotBlank @Pattern(regexp = "\\+?[0-9]{7,15}") String mobile,
        @Pattern(regexp = "|\\+?[0-9]{7,15}", message = "Enter a valid alternate mobile number") String alternateMobile,
        @NotBlank @Email @Size(max = 160) String email,
        @NotNull @Past LocalDate dateOfBirth,
        @NotBlank @Size(max = 500) String address,
        // KYC — Aadhaar and PAN (name + last four of each)
        @NotBlank @Size(max = 160) String nameOnAadhaar,
        @NotBlank @Pattern(regexp = "[0-9]{4}") String aadhaarLastFour,
        @NotBlank @Size(max = 160) String nameOnPan,
        @NotBlank @Pattern(regexp = "[0-9A-Za-z]{4}") String panLastFour,
        // Bank
        @NotBlank @Size(max = 160) String bankAccountHolder,
        @NotBlank @Size(max = 120) String bankName,
        @NotBlank @Pattern(regexp = "[A-Za-z]{4}0[A-Za-z0-9]{6}") String bankIfsc,
        @NotBlank @Pattern(regexp = "[0-9]{4}") String bankAccountLastFour,
        // Velocity — separate PAYIN and PAYOUT per-transaction and daily limits
        @NotNull @DecimalMin("0.01") BigDecimal velocityPayinPerTxn,
        @NotNull @DecimalMin("0.01") BigDecimal velocityPayinDaily,
        @NotNull @DecimalMin("0.01") BigDecimal velocityPayoutPerTxn,
        @NotNull @DecimalMin("0.01") BigDecimal velocityPayoutDaily,
        // Commission
        @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal commissionPayin,
        @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal commissionPayout,
        @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal commissionBillPayment,
        @NotBlank @Size(max = 40) String agreementVersion) {
}
