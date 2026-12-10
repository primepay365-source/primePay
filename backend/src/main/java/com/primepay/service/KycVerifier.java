package com.primepay.service;

import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * PAN and IFSC verification (in production: an NSDL/Protean PAN API and an IFSC registry). Only a simulation exists:
 * no external service is called and every result says {@code mode = SIMULATED}. A real provider replaces the
 * {@link SimulatedKycVerifier} bean. Aadhaar OTP is handled by {@link DistributorOtpService} the same way.
 */
public interface KycVerifier {

    String SIMULATED = "SIMULATED";

    record PanResult(boolean valid, String registeredName, String reason, String mode) {
    }

    record IfscResult(boolean valid, String bankName, String branch, String city, String reason, String mode) {
    }

    PanResult verifyPan(String pan, String nameOnPan);

    IfscResult lookupIfsc(String ifsc);

    /**
     * Deterministic for testing: a PAN whose digits are 9999 is "not found"; an IFSC whose bank prefix is unknown,
     * or whose branch code is 999999, is "not found". Anything else is accepted as typed.
     */
    @Component
    class SimulatedKycVerifier implements KycVerifier {
        @Override
        public PanResult verifyPan(String pan, String nameOnPan) {
            if (pan.substring(5, 9).equals("9999")) {
                return new PanResult(false, null, "PAN not found (simulated)", SIMULATED);
            }
            return new PanResult(true, nameOnPan.trim().toUpperCase(Locale.ROOT), null, SIMULATED);
        }

        @Override
        public IfscResult lookupIfsc(String ifsc) {
            String bank = BankVerifier.MockBankVerifier.BANKS.get(ifsc.substring(0, 4));
            String branchCode = ifsc.substring(5);
            if (bank == null || branchCode.equals("999999")) {
                return new IfscResult(false, null, null, null, "IFSC not found (simulated)", SIMULATED);
            }
            return new IfscResult(true, bank, "Simulated branch " + branchCode, "Simulated city", null, SIMULATED);
        }
    }
}
