package com.primepay.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/** Step 4b. One entry per service; PERCENT values are 0-100, FLAT values are rupees per transaction. */
public record CommissionSettingsRequest(@NotEmpty @Size(max = 10) List<@Valid @NotNull Item> settings) {

    public record Item(
            @NotBlank @Pattern(regexp = "PAYIN|PAYOUT|BILL_PAYMENT") String serviceCode,
            @NotBlank @Pattern(regexp = "PERCENT|FLAT") String commissionType,
            @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal value) {
    }
}
