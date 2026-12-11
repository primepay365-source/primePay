package com.primepay.repository;

import com.primepay.entity.FundRequest;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FundRequestRepository extends JpaRepository<FundRequest, Long> {
    List<FundRequest> findByRequesterAccountIdOrderByIdDesc(Long requesterAccountId);

    List<FundRequest> findByApproverAccountIdOrderByIdDesc(Long approverAccountId);
}
