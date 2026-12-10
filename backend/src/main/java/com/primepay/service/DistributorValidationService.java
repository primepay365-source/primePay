package com.primepay.service;

import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.CommissionSettingsRequest;
import com.primepay.model.VelocityChecksRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Format and business-rule checks for Distributor registration. Each normalise method returns the canonical value
 * (no spaces, upper-case) or throws VALIDATION_FAILED with a message the user can act on.
 */
@Component
public class DistributorValidationService {
    private static final Pattern AADHAAR = Pattern.compile("[2-9][0-9]{11}");
    /** 5 letters (4th = holder type), 4 digits, 1 letter. */
    private static final Pattern PAN = Pattern.compile("[A-Z]{3}[ABCFGHJLPT][A-Z][0-9]{4}[A-Z]");
    private static final Pattern IFSC = Pattern.compile("[A-Z]{4}0[A-Z0-9]{6}");
    private static final Pattern ACCOUNT = Pattern.compile("[0-9]{9,18}");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    /** A flat commission above this per transaction is almost certainly a typo. */
    static final BigDecimal MAX_FLAT_COMMISSION = new BigDecimal("10000");

    public String normaliseAadhaar(String raw) {
        String value = raw == null ? "" : raw.replaceAll("[\\s-]", "");
        if (!AADHAAR.matcher(value).matches() || !verhoeffValid(value)) {
            throw invalid("Enter a valid 12-digit Aadhaar number.");
        }
        return value;
    }

    public String normalisePan(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!PAN.matcher(value).matches()) {
            throw invalid("Enter a valid PAN, for example ABCPE1234F.");
        }
        return value;
    }

    public String normaliseIfsc(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!IFSC.matcher(value).matches()) {
            throw invalid("Enter a valid 11-character IFSC, for example HDFC0001234.");
        }
        return value;
    }

    public String normaliseAccountNumber(String raw, String confirm) {
        String value = raw == null ? "" : raw.replaceAll("\\s", "");
        String again = confirm == null ? "" : confirm.replaceAll("\\s", "");
        if (!ACCOUNT.matcher(value).matches() || value.chars().allMatch(c -> c == '0')) {
            throw invalid("Enter a valid bank account number (9 to 18 digits).");
        }
        if (!value.equals(again)) {
            throw invalid("The account numbers don't match.");
        }
        return value;
    }

    public void requireAdult(LocalDate dateOfBirth, LocalDate today) {
        int age = Period.between(dateOfBirth, today).getYears();
        if (age < 18 || age > 120) {
            throw invalid("The Distributor must be at least 18 years old.");
        }
    }

    public void validateVelocity(VelocityChecksRequest.Limits limits, String label) {
        if (limits.minTransactionAmount().compareTo(limits.maxTransactionLimit()) > 0) {
            throw invalid(label + ": the minimum transaction amount can't be more than the maximum.");
        }
        if (limits.maxTransactionLimit().compareTo(limits.dailyVolumeLimit()) > 0) {
            throw invalid(label + ": the daily volume must be at least the maximum transaction limit.");
        }
        if (limits.dailyVolumeLimit().compareTo(limits.monthlyVolumeLimit()) > 0) {
            throw invalid(label + ": the monthly volume must be at least the daily volume.");
        }
    }

    /** PAYIN and PAYOUT are required, each service once; percentages 0-100, flat amounts up to 10,000. */
    public void validateCommission(List<CommissionSettingsRequest.Item> items) {
        Set<String> seen = new HashSet<>();
        for (CommissionSettingsRequest.Item item : items) {
            if (!seen.add(item.serviceCode())) {
                throw invalid("Each service can have only one commission setting (" + item.serviceCode() + " appears twice).");
            }
            if ("PERCENT".equals(item.commissionType()) && item.value().compareTo(HUNDRED) > 0) {
                throw invalid(item.serviceCode() + ": a percentage commission can't be more than 100.");
            }
            if ("FLAT".equals(item.commissionType()) && item.value().compareTo(MAX_FLAT_COMMISSION) > 0) {
                throw invalid(item.serviceCode() + ": a flat commission can't be more than ₹10,000 per transaction.");
            }
        }
        if (!seen.contains("PAYIN") || !seen.contains("PAYOUT")) {
            throw invalid("Set a commission for both PAYIN and PAYOUT.");
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }

    // Verhoeff checksum, used by Aadhaar for its last digit.
    private static final int[][] D = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9}, {1, 2, 3, 4, 0, 6, 7, 8, 9, 5}, {2, 3, 4, 0, 1, 7, 8, 9, 5, 6},
            {3, 4, 0, 1, 2, 8, 9, 5, 6, 7}, {4, 0, 1, 2, 3, 9, 5, 6, 7, 8}, {5, 9, 8, 7, 6, 0, 4, 3, 2, 1},
            {6, 5, 9, 8, 7, 1, 0, 4, 3, 2}, {7, 6, 5, 9, 8, 2, 1, 0, 4, 3}, {8, 7, 6, 5, 9, 3, 2, 1, 0, 4},
            {9, 8, 7, 6, 5, 4, 3, 2, 1, 0}};
    private static final int[][] P = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9}, {1, 5, 7, 6, 2, 8, 3, 0, 9, 4}, {5, 8, 0, 3, 7, 9, 6, 1, 4, 2},
            {8, 9, 1, 6, 0, 4, 3, 5, 2, 7}, {9, 4, 5, 3, 1, 2, 6, 8, 7, 0}, {4, 2, 8, 6, 5, 7, 3, 9, 0, 1},
            {2, 7, 9, 3, 8, 0, 6, 4, 1, 5}, {7, 0, 4, 6, 9, 1, 3, 2, 5, 8}};
    private static final int[] INV = {0, 4, 3, 2, 1, 5, 6, 7, 8, 9};

    static boolean verhoeffValid(String digits) {
        int c = 0;
        for (int i = 0; i < digits.length(); i++) {
            c = D[c][P[i % 8][digits.charAt(digits.length() - 1 - i) - '0']];
        }
        return c == 0;
    }

    /** The digit to append to {@code digits} to make a Verhoeff-valid number (used to build synthetic test data). */
    public static char verhoeffCheckDigit(String digits) {
        int c = 0;
        for (int i = 0; i < digits.length(); i++) {
            c = D[c][P[(i + 1) % 8][digits.charAt(digits.length() - 1 - i) - '0']];
        }
        return (char) ('0' + INV[c]);
    }
}
