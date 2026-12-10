package com.primepay.support;

import com.primepay.service.DistributorOtpService;
import com.primepay.service.RegistrationOtpDelivery;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Tests only: keeps the last Distributor registration code per purpose (email, mobile, Aadhaar). */
@Component
@Primary
@Profile("test")
public class CapturingRegistrationOtpDelivery implements RegistrationOtpDelivery {
    private final Map<DistributorOtpService.Purpose, String> last = new ConcurrentHashMap<>();

    @Override
    public void deliver(DistributorOtpService.Purpose purpose, String destination, String code, Duration validFor) {
        last.put(purpose, code);
    }

    public String code(DistributorOtpService.Purpose purpose) {
        return last.get(purpose);
    }
}
