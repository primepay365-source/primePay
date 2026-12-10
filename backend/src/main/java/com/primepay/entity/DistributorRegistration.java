package com.primepay.entity;

import com.primepay.model.AccountRole;
import com.primepay.model.DistributorRegistrationStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * An account (Super Distributor, Master Distributor, Distributor or Retailer) being registered by the level above it,
 * step by step, with the personal information of step 1.
 * KYC, bank, agreement and photo are separate rows (restricted, sensitive data); velocity limits and commission
 * settings are owned collections. On submit it is linked to the created account and onboarding application.
 */
@Getter
@Entity
@Table(name = "pp_distributor_registrations")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DistributorRegistration extends AuditableEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "registration_ref", nullable = false, unique = true, length = 30)
    private String registrationRef;

    /** The account the new one sits under: always the signed-in creator, never a client value. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "parent_account_id", nullable = false)
    private AgentAccount parent;

    /** The role the new account gets on submit; fixed when the registration starts. */
    @Enumerated(EnumType.STRING)
    @Column(name = "target_role", nullable = false, length = 32)
    private AccountRole targetRole;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DistributorRegistrationStatus status;

    @Column(name = "first_name", nullable = false, length = 80)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 80)
    private String lastName;

    @Column(nullable = false, length = 160)
    private String email;

    @Column(name = "email_verified_at")
    private OffsetDateTime emailVerifiedAt;

    @Column(nullable = false, length = 20)
    private String mobile;

    @Column(name = "mobile_verified_at")
    private OffsetDateTime mobileVerifiedAt;

    @Column(name = "alternate_mobile", length = 20)
    private String alternateMobile;

    @Column(name = "business_name", nullable = false, length = 160)
    private String businessName;

    @Column(name = "business_address", nullable = false, length = 500)
    private String businessAddress;

    @Column(name = "distributor_code", unique = true, length = 40)
    private String distributorCode;

    @Column(name = "account_id", unique = true)
    private Long accountId;

    @Column(name = "onboarding_id", unique = true)
    private Long onboardingId;

    @Column(name = "submitted_at")
    private OffsetDateTime submittedAt;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "decision_note", length = 500)
    private String decisionNote;

    @OneToMany(mappedBy = "registration", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("direction")
    private List<DistributorVelocityLimit> velocityLimits = new ArrayList<>();

    @OneToMany(mappedBy = "registration", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("serviceCode")
    private List<DistributorCommissionSetting> commissions = new ArrayList<>();

    public DistributorRegistration(String registrationRef, AgentAccount parent) {
        this(registrationRef, parent, AccountRole.DISTRIBUTOR);
    }

    public DistributorRegistration(String registrationRef, AgentAccount parent, AccountRole targetRole) {
        this.registrationRef = registrationRef;
        this.parent = parent;
        this.targetRole = targetRole;
        this.status = DistributorRegistrationStatus.DRAFT;
    }

    /** Step 1. A changed email or mobile must be verified again. */
    public void updatePersonal(String firstName, String lastName, String email, String mobile, String alternateMobile,
                               String businessName, String businessAddress) {
        if (!email.equals(this.email)) {
            this.emailVerifiedAt = null;
        }
        if (!mobile.equals(this.mobile)) {
            this.mobileVerifiedAt = null;
        }
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.mobile = mobile;
        this.alternateMobile = alternateMobile;
        this.businessName = businessName;
        this.businessAddress = businessAddress;
    }

    public String fullName() {
        return firstName + " " + lastName;
    }

    public void markEmailVerified(OffsetDateTime at) {
        this.emailVerifiedAt = at;
    }

    public void markMobileVerified(OffsetDateTime at) {
        this.mobileVerifiedAt = at;
    }

    public boolean contactsVerified() {
        return emailVerifiedAt != null && mobileVerifiedAt != null;
    }

    public void changeStatus(DistributorRegistrationStatus status) {
        this.status = status;
    }

    public void submitted(String distributorCode, Long accountId, Long onboardingId, OffsetDateTime at) {
        this.distributorCode = distributorCode;
        this.accountId = accountId;
        this.onboardingId = onboardingId;
        this.submittedAt = at;
        this.status = DistributorRegistrationStatus.SUBMITTED;
    }

    public void decided(boolean approved, String note, OffsetDateTime at) {
        this.status = approved ? DistributorRegistrationStatus.APPROVED : DistributorRegistrationStatus.REJECTED;
        this.decisionNote = note;
        this.decidedAt = at;
    }
}
