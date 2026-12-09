package com.primepay.repository;

import com.primepay.entity.BillTestRecord;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillTestRecordRepository extends JpaRepository<BillTestRecord, Long> {
    Optional<BillTestRecord> findByBillerIdAndConsumerNumber(Long billerId, String consumerNumber);
}
