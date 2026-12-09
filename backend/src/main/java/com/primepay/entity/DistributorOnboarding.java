package com.primepay.entity;

import com.primepay.model.OnboardDistributorRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@Table(name = "distributor_onboarding")
public class DistributorOnboarding {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "distributor_account_id", nullable = false, unique = true)
    private AgentAccount distributor;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by_account_id", nullable = false)
    private AgentAccount createdBy;

    @Column(name = "full_name", nullable = false, length = 160)
    private String fullName;

    @Column(nullable = false, length = 20)
    private String mobile;

    @Column(name = "alternate_mobile", length = 20)
    private String alternateMobile;

    @Column(nullable = false, length = 160)
    private String email;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Column(nullable = false, length = 500)
    private String address;

    @Column(name = "photo_content_type", nullable = false, length = 100)
    private String photoContentType;

    @Lob
    @Column(name = "photo_data", nullable = false)
    private byte[] photoData;

    // Legacy single-document KYC columns (kept populated from PAN for back-compat).
    @Column(name = "kyc_document_type", nullable = false, length = 32)
    private String kycDocumentType;

    @Column(name = "kyc_last_four", nullable = false, length = 4)
    private String kycLastFour;

    @Column(name = "name_on_aadhaar", length = 160)
    private String nameOnAadhaar;

    @Column(name = "aadhaar_last_four", length = 4)
    private String aadhaarLastFour;

    @Column(name = "name_on_pan", length = 160)
    private String nameOnPan;

    @Column(name = "pan_last_four", length = 4)
    private String panLastFour;

    @Column(name = "bank_account_holder", nullable = false, length = 160)
    private String bankAccountHolder;

    @Column(name = "bank_name", nullable = false, length = 120)
    private String bankName;

    @Column(name = "bank_ifsc", nullable = false, length = 11)
    private String bankIfsc;

    @Column(name = "bank_account_last_four", nullable = false, length = 4)
    private String bankAccountLastFour;

    // Legacy single velocity pair (kept populated from the PAYOUT values for back-compat).
    @Column(name = "velocity_per_transaction", nullable = false, precision = 18, scale = 2)
    private BigDecimal velocityPerTransaction;

    @Column(name = "velocity_daily", nullable = false, precision = 18, scale = 2)
    private BigDecimal velocityDaily;

    @Column(name = "velocity_payin_per_txn", precision = 18, scale = 2)
    private BigDecimal velocityPayinPerTxn;

    @Column(name = "velocity_payin_daily", precision = 18, scale = 2)
    private BigDecimal velocityPayinDaily;

    @Column(name = "velocity_payout_per_txn", precision = 18, scale = 2)
    private BigDecimal velocityPayoutPerTxn;

    @Column(name = "velocity_payout_daily", precision = 18, scale = 2)
    private BigDecimal velocityPayoutDaily;

    @Column(name = "commission_payin", nullable = false, precision = 5, scale = 2)
    private BigDecimal commissionPayin;

    @Column(name = "commission_payout", nullable = false, precision = 5, scale = 2)
    private BigDecimal commissionPayout;

    @Column(name = "commission_bill_payment", nullable = false, precision = 5, scale = 2)
    private BigDecimal commissionBillPayment;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "mobile_verified", nullable = false)
    private boolean mobileVerified;

    @Column(name = "aadhaar_verified", nullable = false)
    private boolean aadhaarVerified;

    @Column(name = "pan_verified", nullable = false)
    private boolean panVerified;

    @Column(name = "ifsc_verified", nullable = false)
    private boolean ifscVerified;

    @Column(name = "agreement_version", nullable = false, length = 40)
    private String agreementVersion;

    @Column(name = "agreement_accepted_at", nullable = false)
    private OffsetDateTime agreementAcceptedAt;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "submitted_at", nullable = false)
    private OffsetDateTime submittedAt;

    @Column(name = "decided_by_account_id")
    private Long decidedByAccountId;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "decision_note", length = 500)
    private String decisionNote;

    protected DistributorOnboarding() {
    }

    public DistributorOnboarding(
            AgentAccount distributor,
            AgentAccount createdBy,
            OnboardDistributorRequest request,
            String photoContentType,
            byte[] photoData,
            String verifiedBankName,
            Verifications verifications,
            OffsetDateTime now) {
        this.distributor = distributor;
        this.createdBy = createdBy;
        this.fullName = request.fullName().trim();
        this.mobile = request.mobile().trim();
        this.alternateMobile = blankToNull(request.alternateMobile());
        this.email = request.email().trim().toLowerCase();
        this.dateOfBirth = request.dateOfBirth();
        this.address = request.address().trim();
        this.photoContentType = photoContentType;
        this.photoData = photoData;
        this.nameOnAadhaar = request.nameOnAadhaar().trim();
        this.aadhaarLastFour = request.aadhaarLastFour();
        this.nameOnPan = request.nameOnPan().trim();
        this.panLastFour = request.panLastFour().toUpperCase();
        // Legacy KYC columns stay populated from PAN.
        this.kycDocumentType = "PAN";
        this.kycLastFour = this.panLastFour;
        this.bankAccountHolder = request.bankAccountHolder().trim();
        this.bankName = verifiedBankName != null ? verifiedBankName : request.bankName().trim();
        this.bankIfsc = request.bankIfsc().trim().toUpperCase();
        this.bankAccountLastFour = request.bankAccountLastFour();
        this.velocityPayinPerTxn = request.velocityPayinPerTxn();
        this.velocityPayinDaily = request.velocityPayinDaily();
        this.velocityPayoutPerTxn = request.velocityPayoutPerTxn();
        this.velocityPayoutDaily = request.velocityPayoutDaily();
        this.velocityPerTransaction = request.velocityPayoutPerTxn();
        this.velocityDaily = request.velocityPayoutDaily();
        this.commissionPayin = request.commissionPayin();
        this.commissionPayout = request.commissionPayout();
        this.commissionBillPayment = request.commissionBillPayment();
        this.emailVerified = verifications.email();
        this.mobileVerified = verifications.mobile();
        this.aadhaarVerified = verifications.aadhaar();
        this.panVerified = verifications.pan();
        this.ifscVerified = verifications.ifsc();
        this.agreementVersion = request.agreementVersion();
        this.agreementAcceptedAt = now;
        this.status = "SUBMITTED";
        this.submittedAt = now;
    }

    /** Which simulated verifications passed at submit time. */
    public record Verifications(boolean mobile, boolean email, boolean aadhaar, boolean pan, boolean ifsc) {
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public Long getId() { return id; }
    public AgentAccount getDistributor() { return distributor; }
    public String getFullName() { return fullName; }
    public String getStatus() { return status; }
    public OffsetDateTime getSubmittedAt() { return submittedAt; }
    public AgentAccount getCreatedBy() { return createdBy; }
    public String getMobile() { return mobile; }
    public String getAlternateMobile() { return alternateMobile; }
    public String getEmail() { return email; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public String getAddress() { return address; }
    public String getKycDocumentType() { return kycDocumentType; }
    public String getKycLastFour() { return kycLastFour; }
    public String getNameOnAadhaar() { return nameOnAadhaar; }
    public String getAadhaarLastFour() { return aadhaarLastFour; }
    public String getNameOnPan() { return nameOnPan; }
    public String getPanLastFour() { return panLastFour; }
    public String getBankAccountHolder() { return bankAccountHolder; }
    public String getBankName() { return bankName; }
    public String getBankIfsc() { return bankIfsc; }
    public String getBankAccountLastFour() { return bankAccountLastFour; }
    public BigDecimal getVelocityPerTransaction() { return velocityPerTransaction; }
    public BigDecimal getVelocityDaily() { return velocityDaily; }
    public BigDecimal getVelocityPayinPerTxn() { return velocityPayinPerTxn; }
    public BigDecimal getVelocityPayinDaily() { return velocityPayinDaily; }
    public BigDecimal getVelocityPayoutPerTxn() { return velocityPayoutPerTxn; }
    public BigDecimal getVelocityPayoutDaily() { return velocityPayoutDaily; }
    public BigDecimal getCommissionPayin() { return commissionPayin; }
    public BigDecimal getCommissionPayout() { return commissionPayout; }
    public BigDecimal getCommissionBillPayment() { return commissionBillPayment; }
    public boolean isEmailVerified() { return emailVerified; }
    public boolean isMobileVerified() { return mobileVerified; }
    public boolean isAadhaarVerified() { return aadhaarVerified; }
    public boolean isPanVerified() { return panVerified; }
    public boolean isIfscVerified() { return ifscVerified; }
    public String getAgreementVersion() { return agreementVersion; }
    public OffsetDateTime getAgreementAcceptedAt() { return agreementAcceptedAt; }
    public Long getDecidedByAccountId() { return decidedByAccountId; }
    public OffsetDateTime getDecidedAt() { return decidedAt; }
    public String getDecisionNote() { return decisionNote; }

    public void decide(boolean approved, Long adminId, String note) {
        this.status = approved ? "APPROVED" : "REJECTED";
        this.decidedByAccountId = adminId;
        this.decidedAt = OffsetDateTime.now();
        this.decisionNote = note;
    }
}
