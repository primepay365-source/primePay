package com.primepay.service;

import com.primepay.entity.OtpVerification;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.OtpChannel;
import com.primepay.model.OtpResponse;
import com.primepay.repository.OtpVerificationRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One-time codes that verify a distributor applicant's mobile, email or Aadhaar during onboarding. Codes are
 * generated here, stored only as a BCrypt hash in {@code pp_otp_verifications} (durable, not in memory), and sent
 * through the shared {@link OtpDeliveryService} (SMS/email, or the dev log when no provider is configured). A code is
 * verified in one step and required (consumed) at submit, so the row carries a "verified but not yet consumed" state.
 */
@Service
public class OtpService {
    public static final String MOBILE = "ONBOARD_MOBILE";
    public static final String EMAIL = "ONBOARD_EMAIL";
    public static final String AADHAAR = "ONBOARD_AADHAAR";

    private final OtpVerificationRepository otps;
    private final OtpDeliveryService delivery;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();
    private final int length;
    private final Duration ttl;
    private final Duration resendInterval;
    private final int maxAttempts;

    public OtpService(OtpVerificationRepository otps, OtpDeliveryService delivery, PasswordEncoder encoder,
                      @Value("${app.otp.length:6}") int length,
                      @Value("${app.otp.ttl:PT5M}") Duration ttl,
                      @Value("${app.otp.resend-interval:PT60S}") Duration resendInterval,
                      @Value("${app.otp.max-attempts:5}") int maxAttempts) {
        this.otps = otps;
        this.delivery = delivery;
        this.encoder = encoder;
        this.length = length;
        this.ttl = ttl;
        this.resendInterval = resendInterval;
        this.maxAttempts = maxAttempts;
    }

    /** Send a code for one purpose. refKey is the subject being verified (mobile/email/Aadhaar); mobile/email are where it's sent. */
    @Transactional
    public OtpResponse request(Long accountId, String purpose, String refKey, String mobile, String email) {
        String ref = ref(accountId, purpose, refKey);
        OffsetDateTime now = OffsetDateTime.now();
        OtpVerification existing = otps.findByChallengeRefAndPurpose(ref, purpose).orElse(null);
        if (existing != null && existing.getCreatedAt().plus(resendInterval).isAfter(now)) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Wait a minute before requesting another code.");
        }
        Target target = resolve(purpose, mobile, email);
        String code = generateCode();
        String hash = encoder.encode(code);
        if (existing == null) {
            otps.save(OtpVerification.verificationChallenge(accountId, purpose, ref, target.channel().name(), target.masked(), hash, now.plus(ttl)));
        } else {
            existing.reissue(target.channel().name(), target.masked(), hash, now.plus(ttl));
        }
        delivery.deliver(target.channel(), target.destination(), code, "onboarding verification", ttl);
        return new OtpResponse("A verification code was sent to " + target.masked() + ".", null);
    }

    @Transactional
    public void verify(Long accountId, String purpose, String refKey, String code) {
        OtpVerification otp = otps.findByChallengeRefAndPurpose(ref(accountId, purpose, refKey), purpose)
                .filter(o -> o.usable(OffsetDateTime.now(), maxAttempts))
                .orElseThrow(() -> new BusinessException(ErrorCode.VALIDATION_FAILED, "The code is missing, expired or locked. Request a new one."));
        if (!encoder.matches(code, otp.getCodeHash())) {
            otp.failedAttempt();
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "The code is incorrect.");
        }
        otp.markVerified();
    }

    @Transactional(readOnly = true)
    public boolean isVerified(Long accountId, String purpose, String refKey) {
        return otps.findByChallengeRefAndPurpose(ref(accountId, purpose, refKey), purpose)
                .filter(o -> o.isVerified() && o.getConsumedAt() == null && o.getExpiresAt().isAfter(OffsetDateTime.now()))
                .isPresent();
    }

    /** Throws unless the subject was verified and not yet consumed; consumes it so it can't be reused. */
    @Transactional
    public void requireVerified(Long accountId, String purpose, String refKey) {
        OtpVerification otp = otps.findByChallengeRefAndPurpose(ref(accountId, purpose, refKey), purpose)
                .filter(o -> o.isVerified() && o.getConsumedAt() == null && o.getExpiresAt().isAfter(OffsetDateTime.now()))
                .orElseThrow(() -> new BusinessException(ErrorCode.VALIDATION_FAILED, "Verify this with the one-time code before submitting."));
        otp.consume();
    }

    private Target resolve(String purpose, String mobile, String email) {
        boolean hasEmail = email != null && !email.isBlank();
        boolean hasMobile = mobile != null && !mobile.isBlank();
        boolean emailFirst = EMAIL.equals(purpose);
        if (emailFirst && hasEmail && delivery.canDeliver(OtpChannel.EMAIL)) {
            return new Target(OtpChannel.EMAIL, email, OtpDeliveryService.mask(OtpChannel.EMAIL, email));
        }
        if (hasMobile && delivery.canDeliver(OtpChannel.SMS)) {
            return new Target(OtpChannel.SMS, mobile, OtpDeliveryService.mask(OtpChannel.SMS, mobile));
        }
        if (hasEmail && delivery.canDeliver(OtpChannel.EMAIL)) {
            return new Target(OtpChannel.EMAIL, email, OtpDeliveryService.mask(OtpChannel.EMAIL, email));
        }
        throw new BusinessException(ErrorCode.OTP_DELIVERY_FAILED,
                "Can't send the verification code right now. Connect an SMS/email provider, or allow the dev log.");
    }

    private String generateCode() {
        int bound = (int) Math.pow(10, length);
        return String.format("%0" + length + "d", random.nextInt(bound));
    }

    /** Stable 64-char challenge ref per (account, purpose, subject), so request/verify address the same row. */
    private static String ref(Long accountId, String purpose, String refKey) {
        try {
            String raw = accountId + ":" + purpose + ":" + (refKey == null ? "" : refKey.trim().toLowerCase());
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Target(OtpChannel channel, String destination, String masked) {
    }
}
