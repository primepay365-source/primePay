package com.primepay.repository;

import com.primepay.entity.DistributorKycDetails;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DistributorKycRepository extends JpaRepository<DistributorKycDetails, Long> {
    Optional<DistributorKycDetails> findByRegistration_Id(Long registrationId);

    /** Another open registration already uses this Aadhaar / PAN (compared by keyed hash, never in plain text). */
    @org.springframework.data.jpa.repository.Query("select count(k) > 0 from DistributorKycDetails k where k.aadhaarHash = :hash "
            + "and k.registration.id <> :registrationId and k.registration.status <> com.primepay.model.DistributorRegistrationStatus.REJECTED")
    boolean aadhaarInUse(String hash, Long registrationId);

    @org.springframework.data.jpa.repository.Query("select count(k) > 0 from DistributorKycDetails k where k.panHash = :hash "
            + "and k.registration.id <> :registrationId and k.registration.status <> com.primepay.model.DistributorRegistrationStatus.REJECTED")
    boolean panInUse(String hash, Long registrationId);
}
