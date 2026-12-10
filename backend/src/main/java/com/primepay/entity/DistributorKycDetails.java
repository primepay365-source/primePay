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
import java.time.LocalDate;
import java.time.OffsetDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Step 2. Aadhaar and PAN are held only encrypted (AES-GCM) plus a keyed hash for duplicate checks; responses show
 * the last four characters. verificationMode is SIMULATED until a real provider is integrated.
 */
@Getter
@Entity
@Table(name = "pp_distributor_kyc")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DistributorKycDetails extends AuditableEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registration_id", nullable = false, unique = true)
    private DistributorRegistration registration;

    @Column(name = "aadhaar_encrypted", nullable = false)
    private String aadhaarEncrypted;

    @Column(name = "aadhaar_hash", nullable = false, length = 64)
    private String aadhaarHash;

    @Column(name = "aadhaar_last4", nullable = false, length = 4)
    private String aadhaarLast4;

    @Column(name = "name_on_aadhaar", nullable = false, length = 160)
    private String nameOnAadhaar;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Column(name = "aadhaar_verified_at")
    private OffsetDateTime aadhaarVerifiedAt;

    @Column(name = "pan_encrypted", nullable = false)
    private String panEncrypted;

    @Column(name = "pan_hash", nullable = false, length = 64)
    private String panHash;

    @Column(name = "pan_masked", nullable = false, length = 10)
    private String panMasked;

    @Column(name = "name_on_pan", nullable = false, length = 160)
    private String nameOnPan;

    @Column(name = "pan_registered_name", length = 160)
    private String panRegisteredName;

    @Column(name = "pan_verified_at")
    private OffsetDateTime panVerifiedAt;

    @Column(name = "verification_mode", nullable = false, length = 12)
    private String verificationMode = "SIMULATED";

    public DistributorKycDetails(DistributorRegistration registration) {
        this.registration = registration;
    }

    /** Saves new values; a changed Aadhaar or PAN must be verified again. */
    public void update(String aadhaarEncrypted, String aadhaarHash, String aadhaarLast4, String nameOnAadhaar, LocalDate dateOfBirth,
                       String panEncrypted, String panHash, String panMasked, String nameOnPan) {
        if (!aadhaarHash.equals(this.aadhaarHash) || !nameOnAadhaar.equals(this.nameOnAadhaar) || !dateOfBirth.equals(this.dateOfBirth)) {
            this.aadhaarVerifiedAt = null;
        }
        if (!panHash.equals(this.panHash) || !nameOnPan.equals(this.nameOnPan)) {
            this.panVerifiedAt = null;
            this.panRegisteredName = null;
        }
        this.aadhaarEncrypted = aadhaarEncrypted;
        this.aadhaarHash = aadhaarHash;
        this.aadhaarLast4 = aadhaarLast4;
        this.nameOnAadhaar = nameOnAadhaar;
        this.dateOfBirth = dateOfBirth;
        this.panEncrypted = panEncrypted;
        this.panHash = panHash;
        this.panMasked = panMasked;
        this.nameOnPan = nameOnPan;
    }

    public void aadhaarVerified(OffsetDateTime at) {
        this.aadhaarVerifiedAt = at;
    }

    public void panVerified(String registeredName, OffsetDateTime at) {
        this.panRegisteredName = registeredName;
        this.panVerifiedAt = at;
    }

    public boolean complete() {
        return aadhaarVerifiedAt != null && panVerifiedAt != null;
    }
}
