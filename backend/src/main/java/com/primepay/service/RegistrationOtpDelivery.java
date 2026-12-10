package com.primepay.service;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Delivers Distributor registration codes (email, mobile, Aadhaar). For the current phase only a simulation exists:
 * nothing is sent to any email, SMS or Aadhaar (UIDAI) provider. A real integration replaces the
 * {@link SimulatedRegistrationOtpDelivery} bean.
 */
public interface RegistrationOtpDelivery {

    void deliver(DistributorOtpService.Purpose purpose, String destination, String code, Duration validFor);

    /**
     * Writes the code to the application log, only where {@code app.otp.log-delivery-allowed=true} (the dev
     * profile); elsewhere it records that a code was issued without the code.
     */
    @Component
    class SimulatedRegistrationOtpDelivery implements RegistrationOtpDelivery {
        private static final Logger log = LoggerFactory.getLogger(SimulatedRegistrationOtpDelivery.class);
        private final boolean logCodes;

        public SimulatedRegistrationOtpDelivery(@Value("${app.otp.log-delivery-allowed:false}") boolean logCodes) {
            this.logCodes = logCodes;
        }

        @Override
        public void deliver(DistributorOtpService.Purpose purpose, String destination, String code, Duration validFor) {
            if (logCodes) {
                log.warn("SIMULATED {} OTP (DEV ONLY, not sent) for distributor registration: {} valid {} min",
                        purpose, code, validFor.toMinutes());
            } else {
                log.info("SIMULATED {} OTP issued for distributor registration (not sent; code not logged)", purpose);
            }
        }
    }
}
