package com.primepay.repository;

import com.primepay.entity.PaymentSession;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentSessionRepository extends JpaRepository<PaymentSession, Long> {
    Optional<PaymentSession> findBySessionRef(String sessionRef);
}
