package com.primepay.repository;

import com.primepay.entity.RegistrationOtp;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RegistrationOtpRepository extends JpaRepository<RegistrationOtp, Long> {
    Optional<RegistrationOtp> findByChallengeRef(String challengeRef);
}
