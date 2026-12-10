package com.primepay.repository;

import com.primepay.entity.DistributorAgreement;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DistributorAgreementRepository extends JpaRepository<DistributorAgreement, Long> {
    Optional<DistributorAgreement> findByRegistration_Id(Long registrationId);
}
