package com.primepay.repository;

import com.primepay.entity.CommissionEntry;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CommissionEntryRepository extends JpaRepository<CommissionEntry, Long> {
    List<CommissionEntry> findBySourceTxnIdOrderByIdAsc(Long sourceTxnId);

    Page<CommissionEntry> findByEarnerAccountIdOrderByIdDesc(Long earnerAccountId, Pageable pageable);

    Page<CommissionEntry> findByEarnerAccountIdAndStatusOrderByIdDesc(Long earnerAccountId, String status, Pageable pageable);

    List<CommissionEntry> findByEarnerAccountIdAndStatus(Long earnerAccountId, String status);

    @Query("select coalesce(sum(c.commissionAmount), 0) from CommissionEntry c where c.earnerAccountId = :accountId and c.status = :status and c.createdAt >= :from")
    BigDecimal sumForEarner(Long accountId, String status, OffsetDateTime from);

    @Query("select coalesce(sum(c.commissionAmount), 0) from CommissionEntry c where c.status = :status and c.createdAt >= :from")
    BigDecimal sumAll(String status, OffsetDateTime from);

    @Query("select coalesce(sum(c.commissionAmount), 0) from CommissionEntry c where c.status = 'CREDITED'")
    BigDecimal totalCredited();
}
