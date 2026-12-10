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

/** Step 4. One row per direction (PAYIN, PAYOUT). Applied as the account's transaction limits on approval. */
@Getter
@Entity
@Table(name = "pp_distributor_velocity_limits")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DistributorVelocityLimit extends AuditableEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registration_id", nullable = false)
    private DistributorRegistration registration;

    @Column(nullable = false, length = 10)
    private String direction;

    @Column(name = "min_txn", nullable = false, precision = 19, scale = 2)
    private BigDecimal minTxn;

    @Column(name = "max_txn", nullable = false, precision = 19, scale = 2)
    private BigDecimal maxTxn;

    @Column(name = "daily_volume", nullable = false, precision = 19, scale = 2)
    private BigDecimal dailyVolume;

    @Column(name = "monthly_volume", nullable = false, precision = 19, scale = 2)
    private BigDecimal monthlyVolume;

    public DistributorVelocityLimit(DistributorRegistration registration, String direction) {
        this.registration = registration;
        this.direction = direction;
    }

    public void update(BigDecimal minTxn, BigDecimal maxTxn, BigDecimal dailyVolume, BigDecimal monthlyVolume) {
        this.minTxn = minTxn;
        this.maxTxn = maxTxn;
        this.dailyVolume = dailyVolume;
        this.monthlyVolume = monthlyVolume;
    }
}
