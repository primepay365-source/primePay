package com.primepay.repository;

import com.primepay.entity.CommissionRule;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CommissionRuleRepository extends JpaRepository<CommissionRule, Long> {
    List<CommissionRule> findByServiceCodeOrderByEffectiveFromDesc(String serviceCode);

    List<CommissionRule> findAllByOrderByServiceCodeAscEffectiveFromDesc();

    Optional<CommissionRule> findByRuleCode(String ruleCode);

    boolean existsByRuleCode(String ruleCode);
}
