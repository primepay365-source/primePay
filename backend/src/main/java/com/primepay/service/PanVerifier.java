package com.primepay.service;

import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * PAN verification (in production an NSDL/Protean name-match API). Only a simulation exists: no external service is
 * contacted. Deterministic for testing: an invalid PAN format, or a PAN ending in 'Z', is reported as not verified;
 * otherwise it "returns" the given name in upper case.
 */
public interface PanVerifier {

    record Result(boolean valid, String registeredName, String reason) {
    }

    Result verify(String pan, String name);

    @Component
    class MockPanVerifier implements PanVerifier {
        private static final Pattern PAN = Pattern.compile("[A-Z]{5}[0-9]{4}[A-Z]");

        @Override
        public Result verify(String pan, String name) {
            String p = pan == null ? "" : pan.trim().toUpperCase(Locale.ROOT);
            if (!PAN.matcher(p).matches()) {
                return new Result(false, null, "That is not a valid PAN (format ABCDE1234F).");
            }
            if (p.endsWith("Z")) {
                return new Result(false, null, "PAN could not be verified with the issuing authority (simulated).");
            }
            return new Result(true, name == null ? null : name.trim().toUpperCase(Locale.ROOT), null);
        }
    }
}
