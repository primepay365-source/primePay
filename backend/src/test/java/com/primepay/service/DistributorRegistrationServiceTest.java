package com.primepay.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.primepay.entity.AgentAccount;
import com.primepay.entity.DistributorRegistration;
import com.primepay.entity.DistributorVelocityLimit;
import com.primepay.entity.TransactionLimit;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountRole;
import com.primepay.model.DistributorRegistrationStatus;
import com.primepay.model.DistributorRegistrationStatusResponse.Steps;
import com.primepay.model.KycDetailsRequest;
import com.primepay.model.OnboardingDecidedEvent;
import com.primepay.model.PersonalInformationRequest;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.DistributorAgreementRepository;
import com.primepay.repository.DistributorBankRepository;
import com.primepay.repository.DistributorDocumentRepository;
import com.primepay.repository.DistributorKycRepository;
import com.primepay.repository.DistributorRegistrationHistoryRepository;
import com.primepay.repository.DistributorRegistrationRepository;
import com.primepay.repository.TransactionLimitRepository;
import com.primepay.security.CurrentActor;
import com.primepay.security.FieldEncryptor;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

/** Authorization, ownership, step order and status rules of the registration service, with mocked collaborators. */
@ExtendWith(MockitoExtension.class)
class DistributorRegistrationServiceTest {
    @Mock DistributorRegistrationRepository registrations;
    @Mock DistributorKycRepository kycs;
    @Mock DistributorBankRepository banks;
    @Mock DistributorAgreementRepository agreements;
    @Mock DistributorDocumentRepository documents;
    @Mock DistributorRegistrationHistoryRepository history;
    @Mock AgentAccountRepository accounts;
    @Mock TransactionLimitRepository limits;
    @Mock CurrentActor currentActor;
    @Mock HierarchyService hierarchy;
    @Mock DistributorOtpService otps;
    @Mock KycVerifier kycVerifier;
    @Mock BankVerifier bankVerifier;
    @Mock FieldEncryptor encryptor;
    @Mock DistributorIdGenerator ids;
    @Mock DistributorOnboardingService onboarding;
    @Mock LimitService limitService;
    @Mock AuditService audit;

    /** The roles allowed to register someone below them (a Retailer is not). */
    static final AccountRole[] CREATORS = {AccountRole.ADMIN, AccountRole.SUPER_DISTRIBUTOR, AccountRole.MASTER_DISTRIBUTOR,
            AccountRole.DISTRIBUTOR};

    DistributorRegistrationService service;
    AgentAccount master = account(10L, AccountRole.MASTER_DISTRIBUTOR);
    AgentAccount otherMaster = account(11L, AccountRole.MASTER_DISTRIBUTOR);

    @BeforeEach
    void setUp() {
        service = new DistributorRegistrationService(registrations, kycs, banks, agreements, documents, history, accounts, limits,
                currentActor, hierarchy, new DistributorValidationService(), otps, kycVerifier, bankVerifier, encryptor, ids,
                onboarding, limitService, audit, Optional.of(Clock.fixed(java.time.Instant.parse("2026-12-09T05:00:00Z"), ZoneId.of("Asia/Kolkata"))));
    }

    static AgentAccount account(Long id, AccountRole role) {
        AgentAccount account = mock(AgentAccount.class);
        lenient().when(account.getId()).thenReturn(id);
        lenient().when(account.getRole()).thenReturn(role);
        lenient().when(account.getAccountCode()).thenReturn("ACC-" + id);
        return account;
    }

    private DistributorRegistration registration(Long id, AgentAccount parent) {
        DistributorRegistration r = new DistributorRegistration("DREG-TEST-" + id, parent);
        ReflectionTestUtils.setField(r, "id", id);
        r.updatePersonal("Asha", "Rao", "asha@example.com", "+919876500001", null, "Asha Traders", "12 Market Road, Hyderabad");
        lenient().when(registrations.findById(id)).thenReturn(Optional.of(r));
        return r;
    }

    private static PersonalInformationRequest personal() {
        return new PersonalInformationRequest("Asha", "Rao", "asha@example.com", "98765 00001", null, "Asha Traders", "12 Market Road, Hyderabad");
    }

    private static MockMultipartFile png() {
        return new MockMultipartFile("photo", "p.png", "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0});
    }

    @Test
    void aRetailerCannotRegisterAnyone() {
        when(currentActor.requireRole(CREATORS)).thenThrow(new AccessDeniedException("Your role can't do this."));
        assertThatThrownBy(() -> service.createPersonalInfo(personal(), png())).isInstanceOf(AccessDeniedException.class);
        verify(registrations, never()).save(any());
    }

    @Test
    void theParentIsAlwaysTheSignedInMasterDistributor() {
        when(currentActor.requireRole(CREATORS)).thenReturn(master);
        when(ids.registrationRef(any(LocalDate.class))).thenReturn("DREG-261209-AAAAAA");
        when(registrations.save(any())).thenAnswer(i -> {
            DistributorRegistration r = i.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 1L);
            return r;
        });
        when(documents.findByRegistration_IdAndDocumentType(anyLong(), any())).thenReturn(Optional.empty());
        var details = service.createPersonalInfo(personal(), png());
        assertThat(details.parentAccountId()).isEqualTo(10L);
        assertThat(details.status()).isEqualTo(DistributorRegistrationStatus.DRAFT);
        assertThat(details.personal().mobile()).isEqualTo("+919876500001");
    }

    @Test
    void aPhotoThatIsNotReallyAnImageIsRefused() {
        when(currentActor.requireRole(CREATORS)).thenReturn(master);
        MockMultipartFile fake = new MockMultipartFile("photo", "p.png", "image/png", "<script>alert(1)</script>".getBytes());
        assertThatThrownBy(() -> service.createPersonalInfo(personal(), fake)).hasMessageContaining("JPEG, PNG or WebP");
    }

    @Test
    void duplicateEmailOrMobileIsRefused() {
        when(currentActor.requireRole(CREATORS)).thenReturn(master);
        when(accounts.existsByEmail("asha@example.com")).thenReturn(true);
        assertThatThrownBy(() -> service.createPersonalInfo(personal(), png()))
                .satisfies(e -> assertThat(((BusinessException) e).code()).isEqualTo(ErrorCode.DUPLICATE));
    }

    @Test
    void anotherMasterDistributorsRegistrationIsNotFound() {
        registration(5L, otherMaster);
        when(currentActor.requireRole(CREATORS)).thenReturn(master);
        assertThatThrownBy(() -> service.sendContactOtp(5L, DistributorOtpService.Purpose.EMAIL))
                .satisfies(e -> assertThat(((BusinessException) e).code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void readsOutsideTheHierarchyAreNotFound() {
        registration(5L, otherMaster);
        when(currentActor.require()).thenReturn(master);
        when(hierarchy.isInScope(master, 11L)).thenReturn(false);
        assertThatThrownBy(() -> service.get(5L)).hasMessageContaining("not found");
    }

    @Test
    void kycNeedsVerifiedContactsFirst() {
        registration(5L, master);
        when(currentActor.requireRole(CREATORS)).thenReturn(master);
        KycDetailsRequest kyc = new KycDetailsRequest("234567890124", "Asha Rao", LocalDate.of(1990, 1, 1), "ABCPE1234F", "Asha Rao");
        assertThatThrownBy(() -> service.saveKyc(5L, kyc)).hasMessageContaining("Verify the email and mobile");
    }

    @Test
    void aSubmittedRegistrationCannotBeChanged() {
        DistributorRegistration r = registration(5L, master);
        r.submitted("DT-600001", 99L, 77L, java.time.OffsetDateTime.now());
        when(currentActor.requireRole(CREATORS)).thenReturn(master);
        assertThatThrownBy(() -> service.updatePersonalInfo(5L, personal(), null))
                .satisfies(e -> assertThat(((BusinessException) e).code()).isEqualTo(ErrorCode.INVALID_STATE));
    }

    @Test
    void submitBeforeEveryStepIsDoneIsRefusedAndNamesTheNextStep() {
        registration(5L, master);
        when(currentActor.requireRole(CREATORS)).thenReturn(master);
        assertThatThrownBy(() -> service.submit(5L)).hasMessageContaining("Next: verify the email address");
        verify(onboarding, never()).createPendingApplication(any(), any(), any(), any());
    }

    @Test
    void statusFollowsTheFurthestCompletedStepInOrder() {
        assertThat(DistributorRegistrationService.derive(steps(false, false, false, false, false, false))).isEqualTo(DistributorRegistrationStatus.DRAFT);
        assertThat(DistributorRegistrationService.derive(steps(true, false, true, true, true, true)))
                .as("a later step can't count while an earlier one is missing").isEqualTo(DistributorRegistrationStatus.PERSONAL_INFO_COMPLETED);
        assertThat(DistributorRegistrationService.derive(steps(true, true, false, false, false, false))).isEqualTo(DistributorRegistrationStatus.KYC_COMPLETED);
        assertThat(DistributorRegistrationService.derive(steps(true, true, true, false, false, false))).isEqualTo(DistributorRegistrationStatus.BANK_DETAILS_COMPLETED);
        assertThat(DistributorRegistrationService.derive(steps(true, true, true, true, false, false))).isEqualTo(DistributorRegistrationStatus.VELOCITY_SETTINGS_COMPLETED);
        assertThat(DistributorRegistrationService.derive(steps(true, true, true, true, true, false))).isEqualTo(DistributorRegistrationStatus.AGREEMENT_PENDING);
        assertThat(DistributorRegistrationService.derive(steps(true, true, true, true, true, true))).isEqualTo(DistributorRegistrationStatus.AGREEMENT_ACCEPTED);
    }

    @Test
    void onlyAnAdminDecisionApprovesAndAppliesTheVelocityLimits() {
        DistributorRegistration r = registration(5L, master);
        DistributorVelocityLimit payout = new DistributorVelocityLimit(r, "PAYOUT");
        payout.update(new BigDecimal("100"), new BigDecimal("50000"), new BigDecimal("200000"), new BigDecimal("3000000"));
        r.getVelocityLimits().add(payout);
        r.submitted("DT-600001", 99L, 77L, java.time.OffsetDateTime.now());
        assertThat(r.getStatus()).isEqualTo(DistributorRegistrationStatus.SUBMITTED);
        when(registrations.findByOnboardingId(77L)).thenReturn(Optional.of(r));
        when(limits.findByScopeAndAccountIdAndServiceCode("USER", 99L, "PAYOUT")).thenReturn(Optional.empty());

        service.onDecision(new OnboardingDecidedEvent(77L, 99L, true, null, 1L));

        assertThat(r.getStatus()).isEqualTo(DistributorRegistrationStatus.APPROVED);
        ArgumentCaptor<TransactionLimit> saved = ArgumentCaptor.forClass(TransactionLimit.class);
        verify(limits).save(saved.capture());
        assertThat(saved.getValue().getMaxTxn()).isEqualByComparingTo("50000");
        assertThat(saved.getValue().getMonthlyAmount()).isEqualByComparingTo("3000000");
    }

    private static Steps steps(boolean personal, boolean kyc, boolean bank, boolean velocity, boolean commission, boolean agreement) {
        return new Steps(personal, personal, personal, kyc, kyc, kyc, bank, velocity, commission, agreement);
    }

    private PersonalInformationRequest personalAs(AccountRole role) {
        return new PersonalInformationRequest("Asha", "Rao", "asha@example.com", "98765 00001", null, "Asha Traders",
                "12 Market Road, Hyderabad", role);
    }

    private void savesWithId() {
        when(ids.registrationRef(any(LocalDate.class))).thenReturn("DREG-261209-BBBBBB");
        when(registrations.save(any())).thenAnswer(i -> {
            DistributorRegistration r = i.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 2L);
            return r;
        });
        when(documents.findByRegistration_IdAndDocumentType(anyLong(), any())).thenReturn(Optional.empty());
    }

    @Test
    void eachLevelRegistersTheRolesBelowIt() {
        AgentAccount superDistributor = account(20L, AccountRole.SUPER_DISTRIBUTOR);
        when(currentActor.requireRole(CREATORS)).thenReturn(superDistributor);
        savesWithId();
        var details = service.createPersonalInfo(personalAs(AccountRole.MASTER_DISTRIBUTOR), png());
        assertThat(details.role()).isEqualTo(AccountRole.MASTER_DISTRIBUTOR);
        assertThat(details.parentAccountId()).isEqualTo(20L);
    }

    @Test
    void noOneRegistersTheirOwnLevelOrAbove() {
        when(currentActor.requireRole(CREATORS)).thenReturn(master);
        assertThatThrownBy(() -> service.createPersonalInfo(personalAs(AccountRole.SUPER_DISTRIBUTOR), png()))
                .isInstanceOf(BusinessException.class).hasMessageContaining("can't register a Super Distributor");
        assertThatThrownBy(() -> service.createPersonalInfo(personalAs(AccountRole.MASTER_DISTRIBUTOR), png()))
                .isInstanceOf(BusinessException.class);
        AgentAccount admin = account(1L, AccountRole.ADMIN);
        when(currentActor.requireRole(CREATORS)).thenReturn(admin);
        assertThatThrownBy(() -> service.createPersonalInfo(personalAs(AccountRole.ADMIN), png()))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Platform Admin");
        verify(registrations, never()).save(any());
    }

    @Test
    void withoutARoleItIsADistributorRegistration() {
        when(currentActor.requireRole(CREATORS)).thenReturn(master);
        savesWithId();
        assertThat(service.createPersonalInfo(personal(), png()).role()).isEqualTo(AccountRole.DISTRIBUTOR);
    }

    @Test
    void eachRoleHasItsOwnAgreement() {
        when(currentActor.require()).thenReturn(master);
        var retailer = service.agreement(AccountRole.RETAILER);
        assertThat(retailer.version()).isEqualTo("RETAILER-V1");
        assertThat(retailer.title()).isEqualTo("PrimePay Retailer Agreement");
        assertThat(retailer.text()).contains("The Retailer will offer");
        assertThat(service.agreement(null).version()).isEqualTo(DistributorRegistrationService.AGREEMENT_VERSION);
        assertThatThrownBy(() -> service.agreement(AccountRole.ADMIN)).isInstanceOf(BusinessException.class);
    }
}
