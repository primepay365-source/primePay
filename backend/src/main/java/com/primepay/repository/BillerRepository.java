package com.primepay.repository;

import com.primepay.entity.Biller;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillerRepository extends JpaRepository<Biller, Long> {
    List<Biller> findByCategoryAndEnabledTrueOrderByNameAsc(String category);

    List<Biller> findByCategoryAndServiceTypeAndEnabledTrueOrderByNameAsc(String category, String serviceType);

    List<Biller> findAllByOrderByCategoryAscNameAsc();

    /** Distinct enabled categories, for the category picker. */
    @org.springframework.data.jpa.repository.Query("select distinct b.category from Biller b where b.enabled = true order by b.category")
    List<String> findDistinctEnabledCategories();

    /** Distinct enabled categories for one service type (BILL or RECHARGE), for that picker. */
    @org.springframework.data.jpa.repository.Query("select distinct b.category from Biller b where b.enabled = true and b.serviceType = :serviceType order by b.category")
    List<String> findDistinctEnabledCategoriesByServiceType(String serviceType);
}
