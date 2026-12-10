package com.primepay.service;

import com.primepay.model.AccountRole;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.DistributorRegistrationRepository;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

/**
 * Registration references (DREG-YYMMDD-XXXXXX) and account IDs from one database sequence, prefixed by role:
 * SD-600001, MD-600002, DT-600003, RT-600004.
 */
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

    public String nextDistributorCode() {
        return nextAccountCode(AccountRole.DISTRIBUTOR);
    }

    /** Next free account ID for the role; skips any code already taken by an account created another way. */
    public String nextAccountCode(AccountRole role) {
        String prefix = switch (role) {
            case SUPER_DISTRIBUTOR -> "SD-";
            case MASTER_DISTRIBUTOR -> "MD-";
            case DISTRIBUTOR -> "DT-";
            case RETAILER -> "RT-";
            case ADMIN -> throw new IllegalArgumentException("Platform Admins are not registered here");
        };
        for (int i = 0; i < 100; i++) {
            String code = prefix + registrations.nextDistributorNumber();
            if (!accounts.existsByAccountCode(code)) {
                return code;
            }
        }
        throw new IllegalStateException("Could not allocate an account ID");
    }
}
