package com.primepay.repository;

import com.primepay.entity.DistributorBankDetails;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DistributorBankRepository extends JpaRepository<DistributorBankDetails, Long> {
    Optional<DistributorBankDetails> findByRegistration_Id(Long registrationId);

    @org.springframework.data.jpa.repository.Query("select count(b) > 0 from DistributorBankDetails b where b.accountHash = :hash "
            + "and b.registration.id <> :registrationId and b.registration.status <> com.primepay.model.DistributorRegistrationStatus.REJECTED")
    boolean accountInUse(String hash, Long registrationId);
}
