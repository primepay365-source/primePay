package com.primepay.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.primepay.exception.BusinessException;
import com.primepay.model.CommissionSettingsRequest;
import com.primepay.model.VelocityChecksRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Format and rule checks for Distributor registration (no Spring, no database). */
class DistributorValidationServiceTest {
    private final DistributorValidationService v = new DistributorValidationService();

    /** A synthetic, checksum-valid Aadhaar-format number (not a real person's). */
    static String aadhaar(String elevenDigits) {
        return elevenDigits + DistributorValidationService.verhoeffCheckDigit(elevenDigits);
    }

    @Test
    void aadhaarNeeds12DigitsStarting2to9WithAValidChecksum() {
        String valid = aadhaar("23456789012");
        assertThat(v.normaliseAadhaar(valid.substring(0, 4) + " " + valid.substring(4, 8) + "-" + valid.substring(8))).isEqualTo(valid);
        char wrong = (char) ('0' + (valid.charAt(11) - '0' + 1) % 10);
        assertThatThrownBy(() -> v.normaliseAadhaar(valid.substring(0, 11) + wrong)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> v.normaliseAadhaar(aadhaar("13456789012"))).hasMessageContaining("Aadhaar");
        assertThatThrownBy(() -> v.normaliseAadhaar("2345678901")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> v.normaliseAadhaar(null)).isInstanceOf(BusinessException.class);
    }

    @Test
    void panFormat() {
        assertThat(v.normalisePan(" abcpe1234f ")).isEqualTo("ABCPE1234F");
        assertThatThrownBy(() -> v.normalisePan("ABCPE12345")).hasMessageContaining("PAN");
        assertThatThrownBy(() -> v.normalisePan("ABCXE1234F")).as("4th letter must be a holder type").isInstanceOf(BusinessException.class);
    }

    @Test
    void ifscFormat() {
        assertThat(v.normaliseIfsc("hdfc0001234")).isEqualTo("HDFC0001234");
        assertThatThrownBy(() -> v.normaliseIfsc("HDFC1001234")).as("5th character must be 0").hasMessageContaining("IFSC");
        assertThatThrownBy(() -> v.normaliseIfsc("HDF0001234")).isInstanceOf(BusinessException.class);
    }

    @Test
    void accountNumberMustBe9to18DigitsAndMatchTheConfirmation() {
        assertThat(v.normaliseAccountNumber("1234 5678 9012", "123456789012")).isEqualTo("123456789012");
        assertThatThrownBy(() -> v.normaliseAccountNumber("12345678", "12345678")).hasMessageContaining("9 to 18");
        assertThatThrownBy(() -> v.normaliseAccountNumber("000000000", "000000000")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> v.normaliseAccountNumber("123456789012", "123456789013")).hasMessageContaining("don't match");
    }

    @Test
    void distributorMustBeAnAdult() {
        LocalDate today = LocalDate.of(2026, 12, 9);
        v.requireAdult(LocalDate.of(2008, 12, 9), today);
        assertThatThrownBy(() -> v.requireAdult(LocalDate.of(2008, 12, 10), today)).hasMessageContaining("18");
    }

    @Test
    void velocityLimitsMustBeOrderedMinMaxDailyMonthly() {
        v.validateVelocity(limits("100", "50000", "200000", "2000000"), "Pay-ins");
        assertThatThrownBy(() -> v.validateVelocity(limits("60000", "50000", "200000", "2000000"), "Pay-ins"))
                .hasMessageContaining("minimum");
        assertThatThrownBy(() -> v.validateVelocity(limits("100", "50000", "40000", "2000000"), "Pay-outs"))
                .hasMessageContaining("Pay-outs").hasMessageContaining("daily");
        assertThatThrownBy(() -> v.validateVelocity(limits("100", "50000", "200000", "100000"), "Pay-ins"))
                .hasMessageContaining("monthly");
    }

    @Test
    void commissionNeedsPayinAndPayoutOnceEachWithinRange() {
        v.validateCommission(List.of(item("PAYIN", "PERCENT", "0.50"), item("PAYOUT", "FLAT", "5")));
        assertThatThrownBy(() -> v.validateCommission(List.of(item("PAYIN", "PERCENT", "1"))))
                .hasMessageContaining("both PAYIN and PAYOUT");
        assertThatThrownBy(() -> v.validateCommission(List.of(item("PAYIN", "PERCENT", "101"), item("PAYOUT", "PERCENT", "1"))))
                .hasMessageContaining("100");
        assertThatThrownBy(() -> v.validateCommission(List.of(item("PAYIN", "FLAT", "10001"), item("PAYOUT", "PERCENT", "1"))))
                .hasMessageContaining("10,000");
        assertThatThrownBy(() -> v.validateCommission(List.of(item("PAYIN", "PERCENT", "1"), item("PAYIN", "FLAT", "1"),
                item("PAYOUT", "PERCENT", "1")))).hasMessageContaining("twice");
    }

    private static VelocityChecksRequest.Limits limits(String min, String max, String day, String month) {
        return new VelocityChecksRequest.Limits(new BigDecimal(min), new BigDecimal(max), new BigDecimal(day), new BigDecimal(month));
    }

    private static CommissionSettingsRequest.Item item(String service, String type, String value) {
        return new CommissionSettingsRequest.Item(service, type, new BigDecimal(value));
    }
}
