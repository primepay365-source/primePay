package com.primepay.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Step 5. Which agreement version was accepted, when, by whom and from where. */
@Getter
@Entity
@Table(name = "pp_distributor_agreements")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DistributorAgreement extends AuditableEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registration_id", nullable = false, unique = true)
    private DistributorRegistration registration;

    @Column(name = "agreement_version", nullable = false, length = 40)
    private String agreementVersion;

    @Column(name = "accepted_at", nullable = false)
    private OffsetDateTime acceptedAt;

    @Column(name = "accepted_by_account_id", nullable = false)
    private Long acceptedByAccountId;

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "user_agent", length = 255)
    private String userAgent;

    public DistributorAgreement(DistributorRegistration registration) {
        this.registration = registration;
    }

    public void accept(String agreementVersion, Long acceptedBy, String ipAddress, String userAgent, OffsetDateTime at) {
        this.agreementVersion = agreementVersion;
        this.acceptedByAccountId = acceptedBy;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent == null || userAgent.length() <= 255 ? userAgent : userAgent.substring(0, 255);
        this.acceptedAt = at;
    }
}
