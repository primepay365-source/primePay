package com.primepay.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Step 4. The commission the Master Distributor proposes for one service: a percentage or a flat amount. */
@Getter
@Entity
@Table(name = "pp_distributor_commissions")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DistributorCommissionSetting extends AuditableEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registration_id", nullable = false)
    private DistributorRegistration registration;

    @Column(name = "service_code", nullable = false, length = 30)
    private String serviceCode;

    @Column(name = "commission_type", nullable = false, length = 10)
    private String commissionType;

    @Column(name = "commission_value", nullable = false, precision = 10, scale = 2)
    private BigDecimal commissionValue;

    public DistributorCommissionSetting(DistributorRegistration registration, String serviceCode, String commissionType,
                                        BigDecimal commissionValue) {
        this.registration = registration;
        this.serviceCode = serviceCode;
        this.commissionType = commissionType;
        this.commissionValue = commissionValue;
    }

    public void update(String commissionType, BigDecimal commissionValue) {
        this.commissionType = commissionType;
        this.commissionValue = commissionValue;
    }
}
