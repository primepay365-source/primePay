package com.primepay.service;

import com.primepay.entity.AccountUser;
import com.primepay.entity.AgentAccount;
import com.primepay.entity.RegistrationOtp;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountRole;
import com.primepay.model.AccountStatus;
import com.primepay.model.OtpChannel;
import com.primepay.model.RegistrationChallenge;
import com.primepay.model.RegistrationResult;
import com.primepay.repository.AccountUserRepository;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.RegistrationOtpRepository;
import com.primepay.util.ContactNormalizer;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public self-registration with mobile OTP. The flow is: start (name + mobile [+ email]) -> a one-time code is
 * generated, hashed and sent; verify the code; then complete creates the account. The account is created ONLY
 * after a code has been verified for that challenge, so verification can never be bypassed through the API.
 * A self-registered user becomes a RETAILER in PENDING_APPROVAL status (no upline) for a Platform Admin to approve.
 */
@Service
public class RegistrationService {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RegistrationOtpRepository otps;
    private final OtpDeliveryService delivery;
    private final AgentAccountRepository accounts;
    private final AccountUserRepository users;
    private final UserService userService;
    private final PasswordEncoder passwordEncoder;

    private final int codeLength;
    private final Duration ttl;
    private final Duration resendInterval;
    private final int maxResends;
    private final int maxAttempts;

    public RegistrationService(RegistrationOtpRepository otps, OtpDeliveryService delivery,
                               AgentAccountRepository accounts, AccountUserRepository users, UserService userService,
                               PasswordEncoder passwordEncoder,
                               @Value("${app.otp.length:6}") int codeLength,
                               @Value("${app.otp.ttl:PT5M}") Duration ttl,
                               @Value("${app.otp.resend-interval:PT60S}") Duration resendInterval,
                               @Value("${app.otp.max-resends:3}") int maxResends,
                               @Value("${app.otp.max-attempts:5}") int maxAttempts) {
        this.otps = otps;
        this.delivery = delivery;
        this.accounts = accounts;
        this.users = users;
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
        this.codeLength = codeLength;
        this.ttl = ttl;
        this.resendInterval = resendInterval;
        this.maxResends = maxResends;
        this.maxAttempts = maxAttempts;
    }

    /** Step 1: validate, reject duplicates, generate + send a code, and return the challenge. */
    @Transactional
    public RegistrationChallenge start(String fullName, String rawMobile, String rawEmail, String ip) {
        String name = requireName(fullName);
        String mobile = ContactNormalizer.mobile(rawMobile);          // throws on an invalid number
        String email = ContactNormalizer.emailOrNull(rawEmail);
        rejectDuplicates(mobile, email);

        String challengeRef = newChallengeRef();
        Channel target = resolveChannel(mobile, email);
        String code = newCode();
        RegistrationOtp otp = new RegistrationOtp(name, mobile, email, challengeRef, target.channel().name(),
                target.masked(), passwordEncoder.encode(code), OffsetDateTime.now().plus(ttl), ip);
        otps.save(otp);
        delivery.deliver(target.channel(), target.destination(), code, "Registration", ttl);
        return view(otp);
    }

    /** Send a fresh code for the same challenge (rate limited; capped). */
    @Transactional
    public RegistrationChallenge resend(String challengeRef) {
        RegistrationOtp otp = require(challengeRef);
        if (otp.getConsumedAt() != null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "This registration is already complete.");
        }
        if (otp.getResendCount() >= maxResends) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "No more codes can be sent for this registration. Start again.");
        }
        if (otp.getCreatedAt().plus(resendInterval).isAfter(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Please wait before requesting another code.");
        }
        Channel target = resolveChannel(otp.getMobile(), otp.getEmail());
        String code = newCode();
        otp.reissue(target.channel().name(), target.masked(), passwordEncoder.encode(code), OffsetDateTime.now().plus(ttl));
        delivery.deliver(target.channel(), target.destination(), code, "Registration", ttl);
        return view(otp);
    }

    /** Step 2: verify the entered code against the stored hash. Marks the challenge verified on success. */
    @Transactional
    public void verify(String challengeRef, String code) {
        RegistrationOtp otp = require(challengeRef);
        if (!otp.usable(OffsetDateTime.now(), maxAttempts)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "This code has expired or is locked. Request a new one.");
        }
        if (!passwordEncoder.matches(code, otp.getCodeHash())) {
            otp.failedAttempt();
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "That code is incorrect. Please try again.");
        }
        otp.markVerified();
    }

    /** Step 3: create the account. Allowed only when the code for this challenge has been verified. */
    @Transactional
    public RegistrationResult complete(String challengeRef, String rawPassword) {
        RegistrationOtp otp = require(challengeRef);
        if (otp.getConsumedAt() != null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "This registration is already complete.");
        }
        if (!otp.isVerified() || otp.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Verify the code sent to you before completing registration.");
        }
        if (rawPassword == null || rawPassword.length() < 8 || rawPassword.length() > 200) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Choose a password of at least 8 characters.");
        }
        rejectDuplicates(otp.getMobile(), otp.getEmail());       // guard against a race between start and complete

        AgentAccount account = accounts.save(new AgentAccount(nextRetailerCode(), otp.getFullName(), AccountRole.RETAILER, null));
        account.changeStatus(AccountStatus.PENDING_APPROVAL);
        userService.assignContacts(account, otp.getEmail(), otp.getMobile());
        String username = otp.getEmail() != null ? otp.getEmail() : otp.getMobile();
        users.save(new AccountUser(username, passwordEncoder.encode(rawPassword), account));
        userService.recordStatus(account.getId(), null, AccountStatus.PENDING_APPROVAL, "Self-registration", account.getId());
        otp.consume();
        return new RegistrationResult(account.getAccountCode(), AccountStatus.PENDING_APPROVAL.name());
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private void rejectDuplicates(String mobile, String email) {
        if (accounts.existsByMobile(mobile)) {
            throw new BusinessException(ErrorCode.DUPLICATE, "This mobile number is already registered. Try signing in instead.");
        }
        if (email != null && accounts.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.DUPLICATE, "This email address is already registered. Try signing in instead.");
        }
        if (users.existsByUsername(email != null ? email : mobile)) {
            throw new BusinessException(ErrorCode.DUPLICATE, "An account with these details already exists.");
        }
    }

    /** Prefer SMS to the mobile; fall back to email when SMS has no provider; else rely on the dev log fallback. */
    private Channel resolveChannel(String mobile, String email) {
        if (delivery.hasProvider(OtpChannel.SMS)) {
            return new Channel(OtpChannel.SMS, mobile, OtpDeliveryService.mask(OtpChannel.SMS, mobile));
        }
        if (email != null && delivery.hasProvider(OtpChannel.EMAIL)) {
            return new Channel(OtpChannel.EMAIL, email, OtpDeliveryService.mask(OtpChannel.EMAIL, email));
        }
        if (delivery.canDeliver(OtpChannel.SMS)) {                 // dev log fallback (local only)
            return new Channel(OtpChannel.SMS, mobile, OtpDeliveryService.mask(OtpChannel.SMS, mobile));
        }
        if (email != null && delivery.canDeliver(OtpChannel.EMAIL)) {
            return new Channel(OtpChannel.EMAIL, email, OtpDeliveryService.mask(OtpChannel.EMAIL, email));
        }
        throw new BusinessException(ErrorCode.OTP_DELIVERY_FAILED,
                "Codes can't be sent right now. Please try again later or contact support.");
    }

    private RegistrationChallenge view(RegistrationOtp otp) {
        long resendAfter = Math.max(0, Duration.between(OffsetDateTime.now(), otp.getCreatedAt().plus(resendInterval)).getSeconds());
        return new RegistrationChallenge(otp.getChallengeRef(), otp.getChannel(), otp.getDestinationMasked(),
                codeLength, otp.getExpiresAt().toString(), resendAfter, Math.max(0, maxResends - otp.getResendCount()));
    }

    private RegistrationOtp require(String challengeRef) {
        return otps.findByChallengeRef(challengeRef)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "This registration session has expired. Start again."));
    }

    private String requireName(String fullName) {
        String name = fullName == null ? "" : fullName.trim();
        if (name.length() < 2 || name.length() > 160) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter your full name.");
        }
        return name;
    }

    private String nextRetailerCode() {
        for (int i = 0; i < 20; i++) {
            String code = "PP-RT-" + (10_000_000 + RANDOM.nextInt(90_000_000));
            if (!accounts.existsByAccountCode(code)) {
                return code;
            }
        }
        throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Could not allocate an account code. Please try again.");
    }

    private String newCode() {
        int bound = (int) Math.pow(10, codeLength);
        return String.format("%0" + codeLength + "d", RANDOM.nextInt(bound));
    }

    private String newChallengeRef() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private record Channel(OtpChannel channel, String destination, String masked) {
    }
}
