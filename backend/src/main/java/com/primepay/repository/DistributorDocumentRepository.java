package com.primepay.repository;

import com.primepay.entity.DistributorDocument;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DistributorDocumentRepository extends JpaRepository<DistributorDocument, Long> {
    Optional<DistributorDocument> findByRegistration_IdAndDocumentType(Long registrationId, String documentType);
}
