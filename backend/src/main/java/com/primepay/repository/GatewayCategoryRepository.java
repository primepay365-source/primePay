package com.primepay.repository;

import com.primepay.entity.GatewayCategory;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GatewayCategoryRepository extends JpaRepository<GatewayCategory, Long> {
    Optional<GatewayCategory> findByCode(String code);

    List<GatewayCategory> findAllByOrderByIdAsc();
}
