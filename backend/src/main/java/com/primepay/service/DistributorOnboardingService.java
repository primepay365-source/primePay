package com.primepay.service;

import com.primepay.entity.AccountUser;
import com.primepay.entity.AgentAccount;
import com.primepay.entity.DistributorOnboarding;
import com.primepay.model.AccountResponse;
import com.primepay.model.AccountRole;
import com.primepay.model.AccountStatus;
import com.primepay.model.CreateAccountRequest;
import com.primepay.model.OnboardDistributorRequest;
import com.primepay.model.OnboardingResponse;
import com.primepay.model.OtpRequest;
import com.primepay.model.OtpResponse;
import com.primepay.model.OtpChannel;
import com.primepay.model.OtpVerificationRequest;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.util.ContactNormalizer;
import com.primepay.repository.AccountUserRepository;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.DistributorOnboardingRepository;
import java.io.IOException;
import java.security.SecureRandom;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DistributorOnboardingService {
    public static final String AGREEMENT_VERSION = "MASTER-DISTRIBUTOR-V1";
    private static final long MAX_PHOTO_BYTES = 5L * 1024 * 1024;

    private final AgentAccountRepository accounts;
    private final AccountUserRepository users;
    private final DistributorOnboardingRepository onboardings;
    private final OtpService otpService;
    private final PasswordEncoder passwordEncoder;
    private final UserService userService;
    private final AccountService accountService;
    private final NotificationService notifications;

    public DistributorOnboardingService(
            AgentAccountRepository accounts,
            AccountUserRepository users,
            DistributorOnboardingRepository onboardings,
            OtpService otpService,
            PasswordEncoder passwordEncoder,
            UserService userService,
            AccountService accountService,
            NotificationService notifications) {
        this.accounts = accounts;
        this.users = users;
        this.onboardings = onboardings;
        this.otpService = otpService;
        this.passwordEncoder = passwordEncoder;
        this.userService = userService;
        this.accountService = accountService;
        this.notifications = notifications;
    }

    /** Sends a code to the applicant's mobile (channel SMS) or email (channel EMAIL). Both must be verified. */
    public OtpResponse requestOtp(Jwt jwt, OtpRequest request) {
        AgentAccount actor = requireActor(jwt);
        OtpChannel channel = request.channelOrDefault();
        // Refuse a contact that already belongs to an account before sending a code, not after all five steps.
        if (channel == OtpChannel.EMAIL) {
            if (accounts.existsByEmail(ContactNormalizer.email(request.email()))) {
                throw new BusinessException(ErrorCode.DUPLICATE, "This email address is already used by another account.");
            }
        } else if (accounts.existsByMobile(ContactNormalizer.mobile(request.mobile()))) {
            throw new BusinessException(ErrorCode.DUPLICATE, "This mobile number is already used by another account.");
        }
        return otpService.request(actor.getId(), channel, request.mobile(), request.email());
    }

    public com.primepay.model.OtpStatusResponse otpStatus(Jwt jwt, com.primepay.model.OtpStatusRequest request) {
        AgentAccount actor = requireActor(jwt);
        return new com.primepay.model.OtpStatusResponse(
                otpService.isVerified(actor.getId(), OtpChannel.SMS, request.mobile()),
                otpService.isVerified(actor.getId(), OtpChannel.EMAIL, request.email()));
    }

    public void verifyOtp(Jwt jwt, OtpVerificationRequest request) {
        AgentAccount actor = requireActor(jwt);
        otpService.verify(actor.getId(), request.channelOrDefault(), request.mobile(), request.email(), request.code());
    }

    @Transactional
    public OnboardingResponse submit(Jwt jwt, OnboardDistributorRequest request, MultipartFile photo) {
        AgentAccount actor = requireActor(jwt);
        validateSubmission(request, photo);
        // Both contacts must have been verified with a code (they stay verified for 30 minutes after verifying).
        otpService.requireVerified(actor.getId(), request.mobile(), request.email());

        byte[] image;
        try {
            image = photo.getBytes();
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read the uploaded photo", exception);
        }
        OnboardingResponse response = createPendingApplication(actor, request, photo.getContentType().toLowerCase(Locale.ROOT), image);
        otpService.consume(actor.getId(), request.mobile(), request.email());
        return response;
    }

    /**
     * Creates the account (PENDING_APPROVAL), its onboarding application and the notifications, from an already
     * validated and contact-verified request. Shared by the Add user wizard and the step-by-step Distributor
     * registration; callers must run it inside their transaction.
     */
    @Transactional
    public OnboardingResponse createPendingApplication(AgentAccount actor, OnboardDistributorRequest request,
                                                       String photoContentType, byte[] image) {
        String accountCode = request.accountCode().trim();
        String username = accountCode.toLowerCase(Locale.ROOT);
        String initialPassword = generateInitialPassword();
        // Reuse the standard account-creation path: it enforces who-can-create-what, the parent's role and network,
        // and unique code/username, and creates the sign-in. Onboarding then holds the account for approval.
        AccountResponse created = accountService.createAccount(actor,
                new CreateAccountRequest(accountCode, request.fullName().trim(), request.role(), request.parentId(), username, initialPassword));
        AgentAccount account = accounts.findById(created.id()).orElseThrow();

        // Applications wait for a Platform Admin: no sign-in and no money movement until approved.
        account.changeStatus(AccountStatus.PENDING_APPROVAL);
        userService.assignContacts(account, request.email(), request.mobile());
        account.setAddress(request.address().trim());
        account.setBusinessName(request.fullName().trim());
        userService.recordStatus(account.getId(), null, AccountStatus.PENDING_APPROVAL,
                "Onboarding submitted by " + actor.getAccountCode(), actor.getId());
        DistributorOnboarding onboarding = onboardings.save(new DistributorOnboarding(
                account,
                actor,
                request,
                photoContentType,
                image,
                OffsetDateTime.now()));
        notifySubmitted(actor, account, request.role());
        return OnboardingResponse.from(onboarding, initialPassword);
    }

    /** Tells the submitter the application is waiting, and every active Platform Admin that there is one to review. */
    private void notifySubmitted(AgentAccount actor, AgentAccount account, AccountRole role) {
        String who = account.getAccountCode() + " · " + account.getDisplayName() + " (" + AccountService.label(role) + ")";
        notifications.notify(actor.getId(), NotificationService.ACCOUNT, "Application submitted",
                who + " is waiting for Platform Admin approval.", "/users/" + account.getId());
        for (AgentAccount admin : accounts.findByRoleAndStatus(AccountRole.ADMIN, AccountStatus.ACTIVE)) {
            if (!admin.getId().equals(actor.getId())) {
                notifications.notify(admin.getId(), NotificationService.ACCOUNT, "New application to review",
                        who + " was submitted by " + actor.getAccountCode() + ".", "/approvals");
            }
        }
    }

    private AgentAccount requireActor(Jwt jwt) {
        Object claim = jwt.getClaim("account_id");
        if (claim == null) {
            throw new AccessDeniedException("Token is missing the account_id claim");
        }

        final Long id;
        try {
            id = Long.valueOf(claim.toString());
        } catch (NumberFormatException exception) {
            throw new AccessDeniedException("Token account_id claim must be numeric");
        }

        AgentAccount actor = accounts.findById(id)
                .orElseThrow(() -> new AccessDeniedException("No account is associated with this token"));
        // Any active account may run onboarding; whether it can create the requested role under the chosen parent
        // is enforced by AccountService.createAccount (a Retailer, for example, can create no one).
        if (!actor.isActive()) {
            throw new AccessDeniedException("Only an active account may onboard users");
        }
        return actor;
    }

    private void validateSubmission(OnboardDistributorRequest request, MultipartFile photo) {
        if (request.velocityDaily().compareTo(request.velocityPerTransaction()) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Daily velocity limit must be at least the per-transaction limit");
        }
        if (!expectedAgreement(request.role()).equals(request.agreementVersion())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Agreement version is not current");
        }
        if (photo == null || photo.isEmpty() || photo.getSize() > MAX_PHOTO_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A photo of 5 MB or less is required");
        }
        String contentType = photo.getContentType();
        if (!StringUtils.hasText(contentType)
                || !(contentType.equalsIgnoreCase("image/jpeg")
                || contentType.equalsIgnoreCase("image/png")
                || contentType.equalsIgnoreCase("image/webp"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Photo must be JPEG, PNG, or WebP");
        }
    }

    /** The current agreement version for a role, e.g. DISTRIBUTOR-V1 or MASTER-DISTRIBUTOR-V1. The frontend sends this. */
    public static String expectedAgreement(AccountRole role) {
        return role.name().replace('_', '-') + "-V1";
    }

    private String generateInitialPassword() {
        byte[] random = new byte[24];
        new SecureRandom().nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }
}
