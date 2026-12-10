package com.primepay.repository;

import com.primepay.entity.DistributorRegistration;
import com.primepay.model.DistributorRegistrationStatus;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DistributorRegistrationRepository extends JpaRepository<DistributorRegistration, Long> {
    Optional<DistributorRegistration> findByOnboardingId(Long onboardingId);

    Page<DistributorRegistration> findByParent_IdIn(Collection<Long> parentIds, Pageable pageable);

    Page<DistributorRegistration> findByParent_IdInAndStatus(Collection<Long> parentIds, DistributorRegistrationStatus status, Pageable pageable);

    Page<DistributorRegistration> findByStatus(DistributorRegistrationStatus status, Pageable pageable);

    /** Another registration that is still open (not rejected) with this email. */
    boolean existsByEmailAndStatusNotAndIdNot(String email, DistributorRegistrationStatus status, Long id);

    boolean existsByMobileAndStatusNotAndIdNot(String mobile, DistributorRegistrationStatus status, Long id);

    @Query(value = "select nextval('pp_distributor_code_seq')", nativeQuery = true)
    long nextDistributorNumber();
}
