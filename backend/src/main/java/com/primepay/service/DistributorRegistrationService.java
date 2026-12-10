package com.primepay.service;

import com.primepay.entity.AgentAccount;
import com.primepay.entity.DistributorAgreement;
import com.primepay.entity.DistributorBankDetails;
import com.primepay.entity.DistributorCommissionSetting;
import com.primepay.entity.DistributorDocument;
import com.primepay.entity.DistributorKycDetails;
import com.primepay.entity.DistributorRegistration;
import com.primepay.entity.DistributorRegistrationHistory;
import com.primepay.entity.DistributorVelocityLimit;
import com.primepay.entity.ServiceDefinition;
import com.primepay.entity.TransactionLimit;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountRole;
import com.primepay.model.AgreementAcceptanceRequest;
import com.primepay.model.AgreementDocumentResponse;
import com.primepay.model.BankInformationRequest;
import com.primepay.model.CommissionSettingsRequest;
import com.primepay.model.DistributorRegistrationDetails;
import com.primepay.model.DistributorRegistrationStatus;
import com.primepay.model.DistributorRegistrationStatusResponse;
import com.primepay.model.DistributorRegistrationSummary;
import com.primepay.model.DistributorSubmitResponse;
import com.primepay.model.IfscDetailsResponse;
import com.primepay.model.KycDetailsRequest;
import com.primepay.model.OnboardDistributorRequest;
import com.primepay.model.OnboardingDecidedEvent;
import com.primepay.model.OnboardingResponse;
import com.primepay.model.OtpResponse;
import com.primepay.model.PageResponse;
import com.primepay.model.PersonalInformationRequest;
import com.primepay.model.VelocityChecksRequest;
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
import com.primepay.util.ContactNormalizer;
import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Step-by-step registration of a new account by the level above it (Platform Admin, Super Distributor, Master
 * Distributor or Distributor registers any role below its own: Super Distributor, Master Distributor, Distributor,
 * Retailer):
 * personal info (email + mobile OTP) -> KYC (Aadhaar OTP + PAN) -> bank (IFSC + account) -> velocity limits and
 * commission -> agreement -> submit. Every step is saved on the server, so the work survives a reload or another device.
 *
 * <p>Security: only an active account that may create the chosen role ({@link AccountService#canManage}) creates
 * and edits, always as the parent (the parent id is never taken from the client) and only its own registrations.
 * Retailers register no one. Reads are allowed to the owner, anyone above it in the
 * hierarchy, and Platform Admins; anything else gets 404 so existence doesn't leak. Aadhaar, PAN and bank account
 * numbers are encrypted at rest and only returned masked.
 *
 * <p>Submit creates the account as PENDING_APPROVAL through the same path as the Add user wizard, so the Platform
 * Admin approves it on the existing Approvals page. Nothing here approves automatically.
 *
 * <p>All identity verifications are simulated for now ({@link KycVerifier}, {@link BankVerifier},
 * {@link RegistrationOtpDelivery}); records carry verification_mode = SIMULATED.
 */
@Service
public class DistributorRegistrationService {
    /** The Distributor agreement version (each role has its own, see {@link #agreementVersion}). */
    public static final String AGREEMENT_VERSION = DistributorOnboardingService.expectedAgreement(AccountRole.DISTRIBUTOR);
    private static final Set<AccountRole> REGISTRABLE = Set.of(AccountRole.SUPER_DISTRIBUTOR, AccountRole.MASTER_DISTRIBUTOR,
            AccountRole.DISTRIBUTOR, AccountRole.RETAILER);
    private static final String AGREEMENT_TEXT = """
            1. The %1$s will offer PrimePay services only to %2$s in their own network.
            2. The %1$s keeps their sign-in details secret and is responsible for every action taken with them.
            3. Transaction limits and commissions are those approved by PrimePay and may be changed by PrimePay.
            4. The %1$s complies with KYC, anti-money-laundering and data-protection rules, and gives PrimePay \
            the documents it asks for.
            5. PrimePay may suspend the account for suspected fraud, misuse or breach of this agreement.
            6. The account becomes active only after approval by a PrimePay Platform Admin.""";
    private static final long MAX_PHOTO_BYTES = 5L * 1024 * 1024;
    private static final Set<String> PHOTO_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Map<String, String> LIMIT_SERVICE = Map.of("PAYIN", ServiceDefinition.ADD_FUNDS, "PAYOUT", ServiceDefinition.PAYOUT);

    private final DistributorRegistrationRepository registrations;
    private final DistributorKycRepository kycs;
    private final DistributorBankRepository banks;
    private final DistributorAgreementRepository agreements;
    private final DistributorDocumentRepository documents;
    private final DistributorRegistrationHistoryRepository history;
    private final AgentAccountRepository accounts;
    private final TransactionLimitRepository limits;
    private final CurrentActor currentActor;
    private final HierarchyService hierarchy;
    private final DistributorValidationService validation;
    private final DistributorOtpService otps;
    private final KycVerifier kycVerifier;
    private final BankVerifier bankVerifier;
    private final FieldEncryptor encryptor;
    private final DistributorIdGenerator ids;
    private final DistributorOnboardingService onboarding;
    private final LimitService limitService;
    private final AuditService audit;
    private final Clock clock;

    public DistributorRegistrationService(DistributorRegistrationRepository registrations, DistributorKycRepository kycs,
                                          DistributorBankRepository banks, DistributorAgreementRepository agreements,
                                          DistributorDocumentRepository documents, DistributorRegistrationHistoryRepository history,
                                          AgentAccountRepository accounts, TransactionLimitRepository limits, CurrentActor currentActor,
                                          HierarchyService hierarchy, DistributorValidationService validation, DistributorOtpService otps,
                                          KycVerifier kycVerifier, BankVerifier bankVerifier, FieldEncryptor encryptor,
                                          DistributorIdGenerator ids, DistributorOnboardingService onboarding, LimitService limitService,
                                          AuditService audit, Optional<Clock> clock) {
        this.registrations = registrations;
        this.kycs = kycs;
        this.banks = banks;
        this.agreements = agreements;
        this.documents = documents;
        this.history = history;
        this.accounts = accounts;
        this.limits = limits;
        this.currentActor = currentActor;
        this.hierarchy = hierarchy;
        this.validation = validation;
        this.otps = otps;
        this.kycVerifier = kycVerifier;
        this.bankVerifier = bankVerifier;
        this.encryptor = encryptor;
        this.ids = ids;
        this.onboarding = onboarding;
        this.limitService = limitService;
        this.audit = audit;
        this.clock = clock.orElse(Clock.systemDefaultZone());
    }

    // ---------------------------------------------------------------- Step 1: personal information

    @Transactional
    public DistributorRegistrationDetails createPersonalInfo(PersonalInformationRequest request, MultipartFile photo) {
        AgentAccount actor = creator();
        AccountRole role = request.role() == null ? AccountRole.DISTRIBUTOR : request.role();
        if (!REGISTRABLE.contains(role) || !AccountService.canManage(actor.getRole(), role)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Your role can't register a " + AccountService.label(role) + ".");
        }
        Photo image = readPhoto(photo, true);
        DistributorRegistration registration = new DistributorRegistration(ids.registrationRef(LocalDate.now(clock)), actor, role);
        applyPersonal(registration, request, -1L);
        registration = registrations.save(registration);
        savePhoto(registration, image);
        record(registration, null, DistributorRegistrationStatus.DRAFT, "Registration started", actor.getId());
        audit.record(actor, "DIST_REG_CREATE", "DIST_REGISTRATION", registration.getRegistrationRef(), "role=" + role);
        return details(registration);
    }

    /** PUT /{id}: edits step 1 while the registration is still a draft. A changed email or mobile must be verified again. */
    @Transactional
    public DistributorRegistrationDetails updatePersonalInfo(Long id, PersonalInformationRequest request, MultipartFile photo) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        Photo image = readPhoto(photo, false);
        applyPersonal(registration, request, registration.getId());
        if (image != null) {
            savePhoto(registration, image);
        }
        recompute(registration, actor, "Personal information updated");
        return details(registration);
    }

    @Transactional
    public OtpResponse sendContactOtp(Long id, DistributorOtpService.Purpose purpose) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        String destination = purpose == DistributorOtpService.Purpose.EMAIL ? registration.getEmail() : registration.getMobile();
        String masked = purpose == DistributorOtpService.Purpose.EMAIL
                ? ContactNormalizer.maskEmail(destination) : ContactNormalizer.maskMobile(destination);
        otps.send(actor.getId(), registration.getId(), purpose, destination, masked, now());
        return new OtpResponse("A verification code was sent to " + masked + " (simulated).", null);
    }

    /** A wrong code is counted even though the call fails, so this method must not roll back on BusinessException. */
    @Transactional(noRollbackFor = BusinessException.class)
    public DistributorRegistrationStatusResponse verifyContactOtp(Long id, DistributorOtpService.Purpose purpose, String code) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        boolean email = purpose == DistributorOtpService.Purpose.EMAIL;
        otps.verify(registration.getId(), purpose, email ? registration.getEmail() : registration.getMobile(), code, now());
        if (email) {
            registration.markEmailVerified(now());
        } else {
            registration.markMobileVerified(now());
        }
        recompute(registration, actor, (email ? "Email" : "Mobile") + " verified with a one-time code (simulated delivery)");
        return statusOf(registration);
    }

    // ---------------------------------------------------------------- Step 2: KYC

    @Transactional
    public DistributorRegistrationDetails saveKyc(Long id, KycDetailsRequest request) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        requireStep(registration.contactsVerified(), "Verify the email and mobile number first.");
        String aadhaar = validation.normaliseAadhaar(request.aadhaarNumber());
        String pan = validation.normalisePan(request.panNumber());
        validation.requireAdult(request.dateOfBirth(), LocalDate.now(clock));
        String aadhaarHash = encryptor.hash("AADHAAR:" + aadhaar);
        String panHash = encryptor.hash("PAN:" + pan);
        if (kycs.aadhaarInUse(aadhaarHash, registration.getId())) {
            throw new BusinessException(ErrorCode.DUPLICATE, "This Aadhaar number is already used by another registration.");
        }
        if (kycs.panInUse(panHash, registration.getId())) {
            throw new BusinessException(ErrorCode.DUPLICATE, "This PAN is already used by another registration.");
        }
        DistributorKycDetails kyc = kycs.findByRegistration_Id(registration.getId()).orElseGet(() -> new DistributorKycDetails(registration));
        kyc.update(encryptor.encrypt(aadhaar), aadhaarHash, aadhaar.substring(8), clean(request.nameOnAadhaar()), request.dateOfBirth(),
                encryptor.encrypt(pan), panHash, DistributorRegistrationMapper.maskPan(pan), clean(request.nameOnPan()));
        kycs.save(kyc);
        recompute(registration, actor, "KYC details saved");
        return details(registration);
    }

    @Transactional
    public OtpResponse sendAadhaarOtp(Long id) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        DistributorKycDetails kyc = requireKyc(registration);
        otps.send(actor.getId(), registration.getId(), DistributorOtpService.Purpose.AADHAAR, kyc.getAadhaarHash(),
                "the mobile linked to Aadhaar XXXX XXXX " + kyc.getAadhaarLast4(), now());
        return new OtpResponse("An Aadhaar OTP was sent to the mobile linked to Aadhaar XXXX XXXX "
                + kyc.getAadhaarLast4() + " (simulated; UIDAI is not contacted).", null);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public DistributorRegistrationStatusResponse verifyAadhaarOtp(Long id, String code) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        DistributorKycDetails kyc = requireKyc(registration);
        otps.verify(registration.getId(), DistributorOtpService.Purpose.AADHAAR, kyc.getAadhaarHash(), code, now());
        kyc.aadhaarVerified(now());
        recompute(registration, actor, "Aadhaar OTP verified (simulated)");
        return statusOf(registration);
    }

    @Transactional
    public DistributorRegistrationStatusResponse verifyPan(Long id) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        DistributorKycDetails kyc = requireKyc(registration);
        String pan = encryptor.decrypt(kyc.getPanEncrypted());
        KycVerifier.PanResult result = kycVerifier.verifyPan(pan, kyc.getNameOnPan());
        if (!result.valid()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, result.reason());
        }
        kyc.panVerified(result.registeredName(), now());
        recompute(registration, actor, "PAN verified (" + result.mode().toLowerCase(Locale.ROOT) + ")");
        return statusOf(registration);
    }

    // ---------------------------------------------------------------- Step 3: bank

    public IfscDetailsResponse verifyIfsc(String rawIfsc) {
        currentActor.require();
        String ifsc = validation.normaliseIfsc(rawIfsc);
        KycVerifier.IfscResult result = kycVerifier.lookupIfsc(ifsc);
        if (!result.valid()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, result.reason());
        }
        return new IfscDetailsResponse(ifsc, result.bankName(), result.branch(), result.city(), result.mode());
    }

    @Transactional
    public DistributorRegistrationDetails saveBank(Long id, BankInformationRequest request) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        requireStep(kycs.findByRegistration_Id(registration.getId()).map(DistributorKycDetails::complete).orElse(false),
                "Complete and verify the KYC details first.");
        String account = validation.normaliseAccountNumber(request.accountNumber(), request.confirmAccountNumber());
        String ifsc = validation.normaliseIfsc(request.ifsc());
        String accountHash = encryptor.hash("BANK:" + ifsc + ":" + account);
        if (banks.accountInUse(accountHash, registration.getId())) {
            throw new BusinessException(ErrorCode.DUPLICATE, "This bank account is already used by another registration.");
        }
        KycVerifier.IfscResult branch = kycVerifier.lookupIfsc(ifsc);
        if (!branch.valid()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, branch.reason());
        }
        BankVerifier.Result check = bankVerifier.verify(account, ifsc, request.holderName());
        if (!check.valid()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, check.reason());
        }
        DistributorBankDetails bank = banks.findByRegistration_Id(registration.getId()).orElseGet(() -> new DistributorBankDetails(registration));
        bank.update(encryptor.encrypt(account), accountHash, account.substring(account.length() - 4), ifsc, request.accountType(),
                clean(request.holderName()), branch.bankName(), branch.branch(), branch.city(), check.registeredName(), now());
        banks.save(bank);
        recompute(registration, actor, "Bank details saved; IFSC and account verified (simulated)");
        return details(registration);
    }

    // ---------------------------------------------------------------- Step 4: velocity and commission

    @Transactional
    public DistributorRegistrationDetails saveVelocity(Long id, VelocityChecksRequest request) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        requireStep(banks.findByRegistration_Id(registration.getId()).map(DistributorBankDetails::complete).orElse(false),
                "Save and verify the bank details first.");
        validation.validateVelocity(request.payins(), "Pay-ins");
        validation.validateVelocity(request.payouts(), "Pay-outs");
        withinParent(actor, "PAYIN", request.payins());
        withinParent(actor, "PAYOUT", request.payouts());
        Map<String, DistributorVelocityLimit> existing = registration.getVelocityLimits().stream()
                .collect(Collectors.toMap(DistributorVelocityLimit::getDirection, Function.identity()));
        for (Map.Entry<String, VelocityChecksRequest.Limits> entry : Map.of("PAYIN", request.payins(), "PAYOUT", request.payouts()).entrySet()) {
            DistributorVelocityLimit limit = existing.get(entry.getKey());
            if (limit == null) {
                limit = new DistributorVelocityLimit(registration, entry.getKey());
                registration.getVelocityLimits().add(limit);
            }
            VelocityChecksRequest.Limits v = entry.getValue();
            limit.update(v.minTransactionAmount(), v.maxTransactionLimit(), v.dailyVolumeLimit(), v.monthlyVolumeLimit());
        }
        recompute(registration, actor, "Velocity limits saved");
        return details(registration);
    }

    @Transactional
    public DistributorRegistrationDetails saveCommission(Long id, CommissionSettingsRequest request) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        requireStep(registration.getVelocityLimits().size() == 2, "Save the velocity limits first.");
        validation.validateCommission(request.settings());
        Map<String, CommissionSettingsRequest.Item> wanted = request.settings().stream()
                .collect(Collectors.toMap(CommissionSettingsRequest.Item::serviceCode, Function.identity()));
        registration.getCommissions().removeIf(c -> !wanted.containsKey(c.getServiceCode()));
        for (CommissionSettingsRequest.Item item : request.settings()) {
            Optional<DistributorCommissionSetting> current = registration.getCommissions().stream()
                    .filter(c -> c.getServiceCode().equals(item.serviceCode())).findFirst();
            if (current.isPresent()) {
                current.get().update(item.commissionType(), item.value());
            } else {
                registration.getCommissions().add(new DistributorCommissionSetting(registration, item.serviceCode(), item.commissionType(), item.value()));
            }
        }
        recompute(registration, actor, "Commission settings saved");
        return details(registration);
    }

    // ---------------------------------------------------------------- Step 5: agreement and submit

    public AgreementDocumentResponse agreement(AccountRole role) {
        currentActor.require();
        AccountRole forRole = role == null ? AccountRole.DISTRIBUTOR : role;
        if (!REGISTRABLE.contains(forRole)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "There is no agreement for this role.");
        }
        String label = AccountService.label(forRole);
        String customers = forRole == AccountRole.RETAILER ? "customers" : "the accounts and customers";
        return new AgreementDocumentResponse(agreementVersion(forRole), "PrimePay " + label + " Agreement",
                AGREEMENT_TEXT.formatted(label, customers));
    }

    /** DISTRIBUTOR-V1, RETAILER-V1, ...: the same versions the Add user wizard uses. */
    static String agreementVersion(AccountRole role) {
        return DistributorOnboardingService.expectedAgreement(role);
    }

    @Transactional
    public DistributorRegistrationStatusResponse acceptAgreement(Long id, AgreementAcceptanceRequest request, String ipAddress, String userAgent) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        requireStep(!registration.getCommissions().isEmpty(), "Save the commission settings first.");
        String version = agreementVersion(registration.getTargetRole());
        if (!version.equals(request.agreementVersion())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "The agreement has changed. Reload it and accept the current version.");
        }
        DistributorAgreement agreement = agreements.findByRegistration_Id(registration.getId()).orElseGet(() -> new DistributorAgreement(registration));
        agreement.accept(version, actor.getId(), ipAddress, userAgent, now());
        agreements.save(agreement);
        recompute(registration, actor, "Agreement " + version + " accepted");
        return statusOf(registration);
    }

    @Transactional
    public DistributorSubmitResponse submit(Long id) {
        AgentAccount actor = creator();
        DistributorRegistration registration = owned(id, actor);
        recompute(registration, actor, null);
        if (registration.getStatus() != DistributorRegistrationStatus.AGREEMENT_ACCEPTED) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "Complete every step before submitting. Next: " + nextStep(registration) + ".");
        }
        // Someone may have taken the email or mobile for another account since step 1.
        duplicateContacts(registration.getEmail(), registration.getMobile(), registration.getId());
        DistributorKycDetails kyc = requireKyc(registration);
        DistributorBankDetails bank = banks.findByRegistration_Id(registration.getId()).orElseThrow();
        DistributorDocument photo = documents.findByRegistration_IdAndDocumentType(registration.getId(), DistributorDocument.PROFILE_PHOTO)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_STATE, "Upload a profile photo before submitting."));
        DistributorVelocityLimit payout = velocity(registration, "PAYOUT");

        AccountRole role = registration.getTargetRole();
        String code = ids.nextAccountCode(role);
        OnboardDistributorRequest application = new OnboardDistributorRequest(role, actor.getId(), code,
                registration.fullName(), registration.getMobile(), registration.getEmail(), registration.getBusinessAddress(),
                "AADHAAR", kyc.getAadhaarLast4(), bank.getHolderName(), bank.getBankName(), bank.getIfsc(), bank.getAccountLast4(),
                payout.getMaxTxn(), payout.getDailyVolume(), percent(registration, "PAYIN"), percent(registration, "PAYOUT"),
                percent(registration, "BILL_PAYMENT"), agreementVersion(role));
        OnboardingResponse created = onboarding.createPendingApplication(actor, application, photo.getContentType(), photo.getData());
        accounts.findById(created.distributorAccountId()).ifPresent(account -> account.setBusinessName(registration.getBusinessName()));

        DistributorRegistrationStatus previous = registration.getStatus();
        registration.submitted(code, created.distributorAccountId(), created.onboardingId(), now());
        record(registration, previous, DistributorRegistrationStatus.SUBMITTED,
                "Submitted for Platform Admin approval as " + AccountService.label(role) + " " + code, actor.getId());
        audit.record(actor, "DIST_REG_SUBMIT", "DIST_REGISTRATION", registration.getRegistrationRef(), code);
        return new DistributorSubmitResponse(registration.getId(), code, created.distributorAccountId(), created.onboardingId(),
                created.username(), created.initialPassword(), registration.getStatus(), registration.getSubmittedAt());
    }

    /** The Platform Admin's decision on the linked onboarding application (ApprovalService, same transaction). */
    @EventListener
    public void onDecision(OnboardingDecidedEvent event) {
        registrations.findByOnboardingId(event.onboardingId()).ifPresent(registration -> {
            DistributorRegistrationStatus previous = registration.getStatus();
            registration.decided(event.approved(), event.note(), now());
            record(registration, previous, registration.getStatus(),
                    event.approved() ? "Approved by Platform Admin" : "Rejected: " + event.note(), event.adminId());
            if (event.approved()) {
                // The pay-in / pay-out velocity limits become the new account's own transaction limits.
                for (DistributorVelocityLimit v : registration.getVelocityLimits()) {
                    String service = LIMIT_SERVICE.get(v.getDirection());
                    TransactionLimit limit = limits.findByScopeAndAccountIdAndServiceCode("USER", event.accountId(), service)
                            .orElseGet(() -> TransactionLimit.forUser(event.accountId(), service));
                    limit.update(v.getMinTxn(), v.getMaxTxn(), v.getDailyVolume(), v.getMonthlyVolume(), 1000, 25000, null, event.adminId());
                    limits.save(limit);
                }
            }
        });
    }

    // ---------------------------------------------------------------- Reads

    @Transactional(readOnly = true)
    public DistributorRegistrationDetails get(Long id) {
        return details(readable(id, currentActor.require()));
    }

    @Transactional(readOnly = true)
    public DistributorRegistrationStatusResponse status(Long id) {
        return statusOf(readable(id, currentActor.require()));
    }

    @Transactional(readOnly = true)
    public PageResponse<DistributorRegistrationSummary> list(DistributorRegistrationStatus status, int page, int size) {
        AgentAccount actor = currentActor.require();
        PageRequest paging = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100), Sort.by(Sort.Direction.DESC, "id"));
        Page<DistributorRegistration> found;
        if (actor.getRole() == AccountRole.ADMIN) {
            found = status == null ? registrations.findAll(paging) : registrations.findByStatus(status, paging);
        } else {
            Set<Long> scope = hierarchy.descendantsIncludingSelf(actor.getId());
            found = status == null ? registrations.findByParent_IdIn(scope, paging) : registrations.findByParent_IdInAndStatus(scope, status, paging);
        }
        return PageResponse.from(found, DistributorRegistrationMapper::summary);
    }

    // ---------------------------------------------------------------- Helpers

    /** Any active account that can create accounts below it (not a Retailer); always as itself. */
    private AgentAccount creator() {
        return currentActor.requireRole(AccountRole.ADMIN, AccountRole.SUPER_DISTRIBUTOR, AccountRole.MASTER_DISTRIBUTOR,
                AccountRole.DISTRIBUTOR);
    }

    /** The actor's own registration, still editable. Someone else's gives 404, like the rest of the API. */
    private DistributorRegistration owned(Long id, AgentAccount actor) {
        DistributorRegistration registration = registrations.findById(id)
                .filter(r -> r.getParent().getId().equals(actor.getId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Registration not found."));
        if (!registration.getStatus().editable()) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "This registration was already submitted and can't be changed.");
        }
        return registration;
    }

    private DistributorRegistration readable(Long id, AgentAccount actor) {
        return registrations.findById(id)
                .filter(r -> hierarchy.isInScope(actor, r.getParent().getId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Registration not found."));
    }

    private void applyPersonal(DistributorRegistration registration, PersonalInformationRequest request, Long selfId) {
        String email = ContactNormalizer.email(request.email());
        String mobile = ContactNormalizer.mobile(request.mobile());
        String alternate = ContactNormalizer.mobileOrNull(request.alternateMobile());
        if (mobile.equals(alternate)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "The alternative mobile number must be different from the mobile number.");
        }
        duplicateContacts(email, mobile, selfId);
        registration.updatePersonal(clean(request.firstName()), clean(request.lastName()), email, mobile, alternate,
                clean(request.businessName()), clean(request.businessAddress()));
    }

    private void duplicateContacts(String email, String mobile, Long selfId) {
        if (accounts.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.DUPLICATE, "This email address is already used by another account.");
        }
        if (accounts.existsByMobile(mobile)) {
            throw new BusinessException(ErrorCode.DUPLICATE, "This mobile number is already used by another account.");
        }
        if (registrations.existsByEmailAndStatusNotAndIdNot(email, DistributorRegistrationStatus.REJECTED, selfId)) {
            throw new BusinessException(ErrorCode.DUPLICATE, "There is already an open registration with this email address.");
        }
        if (registrations.existsByMobileAndStatusNotAndIdNot(mobile, DistributorRegistrationStatus.REJECTED, selfId)) {
            throw new BusinessException(ErrorCode.DUPLICATE, "There is already an open registration with this mobile number.");
        }
    }

    /** The new account's limits can't exceed what its parent is allowed itself (a Platform Admin has no own limits). */
    private void withinParent(AgentAccount parent, String direction, VelocityChecksRequest.Limits wanted) {
        limitService.effective(parent, LIMIT_SERVICE.get(direction)).ifPresent(own -> {
            if (wanted.maxTransactionLimit().compareTo(own.getMaxTxn()) > 0
                    || wanted.dailyVolumeLimit().compareTo(own.getDailyAmount()) > 0
                    || wanted.monthlyVolumeLimit().compareTo(own.getMonthlyAmount()) > 0) {
                throw new BusinessException(ErrorCode.LIMIT_EXCEEDED, (direction.equals("PAYIN") ? "Pay-ins" : "Pay-outs")
                        + " can't be higher than your own limits (max ₹" + own.getMaxTxn().toPlainString() + " per transaction, ₹"
                        + own.getDailyAmount().toPlainString() + " a day, ₹" + own.getMonthlyAmount().toPlainString() + " a month).");
            }
        });
    }

    private Photo readPhoto(MultipartFile photo, boolean required) {
        if (photo == null || photo.isEmpty()) {
            if (required) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "A profile photo is required.");
            }
            return null;
        }
        if (photo.getSize() > MAX_PHOTO_BYTES) {
            throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE, "The photo must be 5 MB or less.");
        }
        String type = photo.getContentType() == null ? "" : photo.getContentType().toLowerCase(Locale.ROOT);
        byte[] data;
        try {
            data = photo.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "The photo could not be read.");
        }
        // Check the file really is the image type it claims to be, not just its label.
        if (!PHOTO_TYPES.contains(type) || !magicMatches(type, data)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "The photo must be a JPEG, PNG or WebP image.");
        }
        return new Photo(type, data);
    }

    private static boolean magicMatches(String type, byte[] d) {
        return switch (type) {
            case "image/jpeg" -> d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF;
            case "image/png" -> d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G';
            case "image/webp" -> d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                    && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P';
            default -> false;
        };
    }

    private void savePhoto(DistributorRegistration registration, Photo photo) {
        DistributorDocument document = documents.findByRegistration_IdAndDocumentType(registration.getId(), DistributorDocument.PROFILE_PHOTO)
                .orElseGet(() -> new DistributorDocument(registration, DistributorDocument.PROFILE_PHOTO));
        document.replace(photo.contentType(), photo.data(), sha256(photo.data()));
        documents.save(document);
    }

    private DistributorKycDetails requireKyc(DistributorRegistration registration) {
        return kycs.findByRegistration_Id(registration.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_STATE, "Save the KYC details first."));
    }

    private static void requireStep(boolean done, String message) {
        if (!done) {
            throw new BusinessException(ErrorCode.INVALID_STATE, message);
        }
    }

    /** The furthest step completed, in order. Only moves while editable; logs every change. */
    void recompute(DistributorRegistration registration, AgentAccount actor, String note) {
        if (!registration.getStatus().editable()) {
            return;
        }
        DistributorRegistrationStatus derived = derive(steps(registration));
        if (derived != registration.getStatus()) {
            DistributorRegistrationStatus previous = registration.getStatus();
            registration.changeStatus(derived);
            record(registration, previous, derived, note, actor.getId());
        }
    }

    static DistributorRegistrationStatus derive(DistributorRegistrationStatusResponse.Steps s) {
        if (!s.personalInfo()) return DistributorRegistrationStatus.DRAFT;
        if (!s.kyc()) return DistributorRegistrationStatus.PERSONAL_INFO_COMPLETED;
        if (!s.bank()) return DistributorRegistrationStatus.KYC_COMPLETED;
        if (!s.velocity()) return DistributorRegistrationStatus.BANK_DETAILS_COMPLETED;
        if (!s.commission()) return DistributorRegistrationStatus.VELOCITY_SETTINGS_COMPLETED;
        if (!s.agreement()) return DistributorRegistrationStatus.AGREEMENT_PENDING;
        return DistributorRegistrationStatus.AGREEMENT_ACCEPTED;
    }

    private DistributorRegistrationStatusResponse.Steps steps(DistributorRegistration r) {
        Optional<DistributorKycDetails> kyc = kycs.findByRegistration_Id(r.getId());
        boolean aadhaar = kyc.map(k -> k.getAadhaarVerifiedAt() != null).orElse(false);
        boolean pan = kyc.map(k -> k.getPanVerifiedAt() != null).orElse(false);
        boolean bank = banks.findByRegistration_Id(r.getId()).map(DistributorBankDetails::complete).orElse(false);
        String version = agreementVersion(r.getTargetRole());
        boolean agreement = agreements.findByRegistration_Id(r.getId()).map(a -> version.equals(a.getAgreementVersion())).orElse(false);
        return new DistributorRegistrationStatusResponse.Steps(r.contactsVerified(), r.getEmailVerifiedAt() != null,
                r.getMobileVerifiedAt() != null, aadhaar && pan, aadhaar, pan, bank, r.getVelocityLimits().size() == 2,
                !r.getCommissions().isEmpty(), agreement);
    }

    private String nextStep(DistributorRegistration r) {
        DistributorRegistrationStatusResponse.Steps s = steps(r);
        if (!s.emailVerified()) return "verify the email address";
        if (!s.mobileVerified()) return "verify the mobile number";
        if (!s.aadhaarVerified()) return "save KYC and verify the Aadhaar OTP";
        if (!s.panVerified()) return "verify the PAN";
        if (!s.bank()) return "save and verify the bank details";
        if (!s.velocity()) return "save the velocity limits";
        if (!s.commission()) return "save the commission settings";
        if (!s.agreement()) return "accept the agreement";
        return r.getStatus().editable() ? "submit" : "none";
    }

    private DistributorRegistrationStatusResponse statusOf(DistributorRegistration r) {
        return new DistributorRegistrationStatusResponse(r.getId(), r.getRegistrationRef(), r.getStatus(), steps(r),
                switch (r.getStatus()) {
                    case SUBMITTED -> "wait for Platform Admin approval";
                    case APPROVED, REJECTED -> "none";
                    default -> nextStep(r);
                },
                r.getDistributorCode(),
                history.findByRegistrationIdOrderByIdAsc(r.getId()).stream().map(DistributorRegistrationMapper::history).toList());
    }

    private DistributorRegistrationDetails details(DistributorRegistration r) {
        return DistributorRegistrationMapper.details(r, kycs.findByRegistration_Id(r.getId()).orElse(null),
                banks.findByRegistration_Id(r.getId()).orElse(null), agreements.findByRegistration_Id(r.getId()).orElse(null),
                documents.findByRegistration_IdAndDocumentType(r.getId(), DistributorDocument.PROFILE_PHOTO).isPresent());
    }

    private void record(DistributorRegistration r, DistributorRegistrationStatus from, DistributorRegistrationStatus to, String note, Long by) {
        history.save(new DistributorRegistrationHistory(r.getId(), from, to, note, by));
    }

    private static DistributorVelocityLimit velocity(DistributorRegistration r, String direction) {
        return r.getVelocityLimits().stream().filter(v -> v.getDirection().equals(direction)).findFirst().orElseThrow();
    }

    /** The percentage for the onboarding summary; a FLAT commission is kept in full on the registration. */
    private static BigDecimal percent(DistributorRegistration r, String service) {
        return r.getCommissions().stream()
                .filter(c -> c.getServiceCode().equals(service) && c.getCommissionType().equals("PERCENT"))
                .map(DistributorCommissionSetting::getCommissionValue).findFirst().orElse(BigDecimal.ZERO);
    }

    private static String clean(String value) {
        return value.trim().replaceAll("\\s+", " ");
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private record Photo(String contentType, byte[] data) {
    }
}
