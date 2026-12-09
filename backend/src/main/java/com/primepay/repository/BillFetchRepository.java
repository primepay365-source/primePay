package com.primepay.repository;

import com.primepay.entity.BillFetch;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillFetchRepository extends JpaRepository<BillFetch, Long> {
    Optional<BillFetch> findByFetchRef(String fetchRef);
}
