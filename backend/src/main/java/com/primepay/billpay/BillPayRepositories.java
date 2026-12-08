package com.primepay.billpay;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface BillerRepository extends JpaRepository<Biller, Long> {
    List<Biller> findByCategoryAndEnabledTrueOrderByNameAsc(String category);

    List<Biller> findAllByOrderByCategoryAscNameAsc();

    /** Distinct enabled categories, for the category picker. */
    @org.springframework.data.jpa.repository.Query("select distinct b.category from Biller b where b.enabled = true order by b.category")
    List<String> findDistinctEnabledCategories();
}

interface BillFetchRepository extends JpaRepository<BillFetch, Long> {
    Optional<BillFetch> findByFetchRef(String fetchRef);
}

interface BillTestRecordRepository extends JpaRepository<BillTestRecord, Long> {
    Optional<BillTestRecord> findByBillerIdAndConsumerNumber(Long billerId, String consumerNumber);
}
