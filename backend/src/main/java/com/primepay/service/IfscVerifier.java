package com.primepay.service;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * IFSC lookup (in production a bank-branch directory API). Only a simulation exists: the first four characters pick a
 * bank name from a small table; the format is checked. An IFSC ending in '0000' is reported as not found (for testing).
 */
public interface IfscVerifier {

    record Result(boolean valid, String bankName, String branch, String reason) {
    }

    Result verify(String ifsc);

    @Component
    class MockIfscVerifier implements IfscVerifier {
        private static final Pattern IFSC = Pattern.compile("[A-Za-z]{4}0[A-Za-z0-9]{6}");
        private static final Map<String, String> BANKS = Map.ofEntries(
                Map.entry("HDFC", "HDFC Bank"), Map.entry("ICIC", "ICICI Bank"), Map.entry("SBIN", "State Bank of India"),
                Map.entry("UTIB", "Axis Bank"), Map.entry("KKBK", "Kotak Mahindra Bank"), Map.entry("PUNB", "Punjab National Bank"),
                Map.entry("BARB", "Bank of Baroda"), Map.entry("CNRB", "Canara Bank"), Map.entry("FDRL", "Federal Bank"),
                Map.entry("IDFB", "IDFC FIRST Bank"), Map.entry("YESB", "Yes Bank"), Map.entry("UBIN", "Union Bank of India"));

        @Override
        public Result verify(String ifsc) {
            String code = ifsc == null ? "" : ifsc.trim().toUpperCase(Locale.ROOT);
            if (!IFSC.matcher(code).matches()) {
                return new Result(false, null, null, "That is not a valid IFSC (format ABCD0123456).");
            }
            if (code.endsWith("0000")) {
                return new Result(false, null, null, "No branch found for this IFSC (simulated).");
            }
            String bank = BANKS.getOrDefault(code.substring(0, 4), code.substring(0, 4) + " Bank");
            return new Result(true, bank, "Main Branch", null);
        }
    }
}
