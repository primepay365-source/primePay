package com.primepay.entity;

import com.primepay.model.DistributorRegistrationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Append-only record of every status change of a registration. */
@Getter
@Entity
@Table(name = "pp_distributor_registration_history")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DistributorRegistrationHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "registration_id", nullable = false)
    private Long registrationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 30)
    private DistributorRegistrationStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 30)
    private DistributorRegistrationStatus toStatus;

    @Column(length = 500)
    private String note;

    @Column(name = "changed_by_account_id")
    private Long changedByAccountId;

    @Column(name = "changed_at", nullable = false)
    private OffsetDateTime changedAt;

    public DistributorRegistrationHistory(Long registrationId, DistributorRegistrationStatus fromStatus,
                                          DistributorRegistrationStatus toStatus, String note, Long changedByAccountId) {
        this.registrationId = registrationId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.note = note;
        this.changedByAccountId = changedByAccountId;
        this.changedAt = OffsetDateTime.now();
    }
}
