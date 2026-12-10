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

/** Step 3. The account number is held only encrypted plus a keyed hash; responses show the last four digits. */
@Getter
@Entity
@Table(name = "pp_distributor_bank")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DistributorBankDetails extends AuditableEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registration_id", nullable = false, unique = true)
    private DistributorRegistration registration;

    @Column(name = "account_encrypted", nullable = false)
    private String accountEncrypted;

    @Column(name = "account_hash", nullable = false, length = 64)
    private String accountHash;

    @Column(name = "account_last4", nullable = false, length = 4)
    private String accountLast4;

    @Column(nullable = false, length = 11)
    private String ifsc;

    @Column(name = "account_type", nullable = false, length = 10)
    private String accountType;

    @Column(name = "holder_name", nullable = false, length = 160)
    private String holderName;

    @Column(name = "bank_name", nullable = false, length = 120)
    private String bankName;

    @Column(nullable = false, length = 120)
    private String branch;

    @Column(nullable = false, length = 80)
    private String city;

    @Column(name = "registered_name", length = 160)
    private String registeredName;

    @Column(name = "ifsc_verified_at")
    private OffsetDateTime ifscVerifiedAt;

    @Column(name = "account_verified_at")
    private OffsetDateTime accountVerifiedAt;

    @Column(name = "verification_mode", nullable = false, length = 12)
    private String verificationMode = "SIMULATED";

    public DistributorBankDetails(DistributorRegistration registration) {
        this.registration = registration;
    }

    public void update(String accountEncrypted, String accountHash, String accountLast4, String ifsc, String accountType,
                       String holderName, String bankName, String branch, String city, String registeredName, OffsetDateTime verifiedAt) {
        this.accountEncrypted = accountEncrypted;
        this.accountHash = accountHash;
        this.accountLast4 = accountLast4;
        this.ifsc = ifsc;
        this.accountType = accountType;
        this.holderName = holderName;
        this.bankName = bankName;
        this.branch = branch;
        this.city = city;
        this.registeredName = registeredName;
        this.ifscVerifiedAt = verifiedAt;
        this.accountVerifiedAt = verifiedAt;
    }

    public boolean complete() {
        return ifscVerifiedAt != null && accountVerifiedAt != null;
    }
}
