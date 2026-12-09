package com.primepay.service;

import com.primepay.entity.AgentAccount;
import com.primepay.entity.DistributorOnboarding;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountResponse;
import com.primepay.model.AccountRole;
import com.primepay.model.AccountStatus;
import com.primepay.model.CreateAccountRequest;
import com.primepay.model.OnboardDistributorRequest;
import com.primepay.model.OnboardingResponse;
import com.primepay.model.OtpRequest;
import com.primepay.model.OtpResponse;
import com.primepay.model.OtpVerificationRequest;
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
    private final DistributorOnboardingRepository onboardings;
    private final OtpService otpService;
    private final UserService userService;
    private final AccountService accountService;
    private final PanVerifier panVerifier;
    private final IfscVerifier ifscVerifier;

    public DistributorOnboardingService(
            AgentAccountRepository accounts,
            DistributorOnboardingRepository onboardings,
            OtpService otpService,
            UserService userService,
            AccountService accountService,
            PanVerifier panVerifier,
            IfscVerifier ifscVerifier) {
        this.accounts = accounts;
        this.onboardings = onboardings;
        this.otpService = otpService;
        this.userService = userService;
        this.accountService = accountService;
        this.panVerifier = panVerifier;
        this.ifscVerifier = ifscVerifier;
    }

    // ---- Step OTPs: mobile (existing), email and Aadhaar (new). ----

    public OtpResponse requestOtp(Jwt jwt, OtpRequest request) {
        AgentAccount actor = requireActor(jwt);
        return otpService.request(actor.getId(), OtpService.MOBILE, request.mobile(), request.mobile(), request.email());
    }

    public void verifyOtp(Jwt jwt, OtpVerificationRequest request) {
        AgentAccount actor = requireActor(jwt);
        otpService.verify(actor.getId(), OtpService.MOBILE, request.mobile(), request.code());
    }

    public OtpResponse requestEmailOtp(Jwt jwt, String email) {
        AgentAccount actor = requireActor(jwt);
        return otpService.request(actor.getId(), OtpService.EMAIL, norm(email), null, norm(email));
    }

    public void verifyEmailOtp(Jwt jwt, String email, String code) {
        AgentAccount actor = requireActor(jwt);
        otpService.verify(actor.getId(), OtpService.EMAIL, norm(email), code);
    }

    public OtpResponse requestAadhaarOtp(Jwt jwt, String aadhaarLastFour, String mobile, String email) {
        AgentAccount actor = requireActor(jwt);
        // Simulates the UIDAI OTP sent to the Aadhaar-registered contact (here, the applicant's mobile/email).
        return otpService.request(actor.getId(), OtpService.AADHAAR, aadhaarLastFour, mobile, norm(email));
    }

    public void verifyAadhaarOtp(Jwt jwt, String aadhaarLastFour, String code) {
        AgentAccount actor = requireActor(jwt);
        otpService.verify(actor.getId(), OtpService.AADHAAR, aadhaarLastFour, code);
    }

    public PanVerifier.Result verifyPan(Jwt jwt, String pan, String name) {
        requireActor(jwt);
        return panVerifier.verify(pan, name);
    }

    public IfscVerifier.Result verifyIfsc(Jwt jwt, String ifsc) {
        requireActor(jwt);
        return ifscVerifier.verify(ifsc);
    }

    private static String norm(String s) {
        return s == null ? null : s.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public OnboardingResponse submit(Jwt jwt, OnboardDistributorRequest request, MultipartFile photo) {
        AgentAccount actor = requireActor(jwt);
        validateSubmission(request, photo);
        // Hard gates: the mobile and email must have been verified by one-time code (consumed here so they can't be reused).
        otpService.requireVerified(actor.getId(), OtpService.MOBILE, request.mobile());
        otpService.requireVerified(actor.getId(), OtpService.EMAIL, norm(request.email()));
        // Aadhaar OTP is optional; PAN was pre-checked in the wizard (last-four only here); IFSC is re-verified now.
        boolean aadhaarOk = otpService.isVerified(actor.getId(), OtpService.AADHAAR, request.aadhaarLastFour());
        IfscVerifier.Result ifsc = ifscVerifier.verify(request.bankIfsc());
        if (!ifsc.valid()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, ifsc.reason());
        }
        DistributorOnboarding.Verifications verifications = new DistributorOnboarding.Verifications(true, true, aadhaarOk, true, true);

        byte[] image;
        try {
            image = photo.getBytes();
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read the uploaded photo", exception);
        }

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
                photo.getContentType().toLowerCase(Locale.ROOT),
                image,
                ifsc.bankName(),
                verifications,
                OffsetDateTime.now()));
        return OnboardingResponse.from(onboarding, initialPassword);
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
        if (request.velocityPayinDaily().compareTo(request.velocityPayinPerTxn()) < 0
                || request.velocityPayoutDaily().compareTo(request.velocityPayoutPerTxn()) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Each daily velocity limit must be at least its per-transaction limit");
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
