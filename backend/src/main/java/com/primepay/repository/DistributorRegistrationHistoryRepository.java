package com.primepay.repository;

import com.primepay.entity.DistributorRegistrationHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DistributorRegistrationHistoryRepository extends JpaRepository<DistributorRegistrationHistory, Long> {
    List<DistributorRegistrationHistory> findByRegistrationIdOrderByIdAsc(Long registrationId);
}
