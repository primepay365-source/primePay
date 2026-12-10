package com.primepay.service;

import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.DistributorRegistrationRepository;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

/** Registration references (DREG-YYMMDD-XXXXXX) and Distributor IDs (DT-600001, from a database sequence). */
@Component
public class DistributorIdGenerator {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final DistributorRegistrationRepository registrations;
    private final AgentAccountRepository accounts;
    private final SecureRandom random = new SecureRandom();

    public DistributorIdGenerator(DistributorRegistrationRepository registrations, AgentAccountRepository accounts) {
        this.registrations = registrations;
        this.accounts = accounts;
    }

    public String registrationRef(LocalDate today) {
        StringBuilder suffix = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            suffix.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return "DREG-" + today.format(DateTimeFormatter.ofPattern("yyMMdd")) + "-" + suffix;
    }

    /** Next free Distributor ID; skips any code already taken by an account created another way. */
    public String nextDistributorCode() {
        for (int i = 0; i < 100; i++) {
            String code = "DT-" + registrations.nextDistributorNumber();
            if (!accounts.existsByAccountCode(code)) {
                return code;
            }
        }
        throw new IllegalStateException("Could not allocate a Distributor ID");
    }
}
