package com.primepay.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** Step 4a. Pay-in and pay-out limits; each must satisfy min <= max <= daily <= monthly. Amounts in rupees. */
public record VelocityChecksRequest(@NotNull @Valid Limits payins, @NotNull @Valid Limits payouts) {

    public record Limits(
            @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal minTransactionAmount,
            @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal maxTransactionLimit,
            @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal dailyVolumeLimit,
            @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal monthlyVolumeLimit) {
    }
}
