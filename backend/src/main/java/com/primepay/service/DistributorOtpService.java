package com.primepay.service;

import com.primepay.entity.OtpVerification;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.repository.OtpVerificationRepository;
import com.primepay.security.FieldEncryptor;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * One-time codes for Distributor registration: the applicant's email, mobile and Aadhaar. Codes are stored only as
 * BCrypt hashes in pp_otp_verifications, valid 5 minutes, 5 wrong tries, one new code per 60 seconds. Each code is
 * tied to the registration and to the exact contact it was sent to (by keyed hash), so changing the email after
 * requesting a code can't verify the new address with the old code.
 *
 * <p>Deliberately not {@code @Transactional}: callers own the transaction and must not roll back a wrong attempt.
 */
@Service
public class DistributorOtpService {
    static final Duration CODE_LIFETIME = Duration.ofMinutes(5);
    static final Duration RESEND_INTERVAL = Duration.ofSeconds(60);
    static final int MAX_ATTEMPTS = 5;

    public enum Purpose {
        EMAIL("DREG_EMAIL", "EMAIL"), MOBILE("DREG_MOBILE", "SMS"), AADHAAR("DREG_AADHAAR", "SMS");

        final String code;
        final String channel;

        Purpose(String code, String channel) {
            this.code = code;
            this.channel = channel;
        }
    }

    private final OtpVerificationRepository otps;
    private final PasswordEncoder encoder;
    private final FieldEncryptor encryptor;
    private final RegistrationOtpDelivery delivery;
    private final SecureRandom random = new SecureRandom();

    public DistributorOtpService(OtpVerificationRepository otps, PasswordEncoder encoder, FieldEncryptor encryptor,
                                 RegistrationOtpDelivery delivery) {
        this.otps = otps;
        this.encoder = encoder;
        this.encryptor = encryptor;
        this.delivery = delivery;
    }

    /** Issues a new code. {@code destination} is the normalised email / mobile / Aadhaar; {@code masked} is shown. */
    public void send(Long actorId, Long registrationId, Purpose purpose, String destination, String masked, OffsetDateTime now) {
        String ref = ref(registrationId, purpose, destination);
        OtpVerification existing = otps.findByChallengeRefAndPurpose(ref, purpose.code).orElse(null);
        // When the last code was sent, from its expiry (same clock as the caller's "now").
        OffsetDateTime lastSent = existing == null ? null : existing.getExpiresAt().minus(CODE_LIFETIME);
        if (lastSent != null && lastSent.plus(RESEND_INTERVAL).isAfter(now)) {
            long wait = Math.max(1, Duration.between(now, lastSent.plus(RESEND_INTERVAL)).toSeconds());
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Wait " + wait + " seconds before requesting another code.");
        }
        String code = "%06d".formatted(random.nextInt(1_000_000));
        String hash = encoder.encode(code);
        if (existing == null) {
            otps.save(OtpVerification.forChallenge(actorId, purpose.code, ref, purpose.channel, masked, hash, now.plus(CODE_LIFETIME)));
        } else {
            existing.reissue(purpose.channel, masked, hash, now.plus(CODE_LIFETIME));
            otps.save(existing);
        }
        delivery.deliver(purpose, destination, code, CODE_LIFETIME);
    }

    /** Consumes the code if right; otherwise counts the attempt (persisted) and throws. */
    public void verify(Long registrationId, Purpose purpose, String destination, String code, OffsetDateTime now) {
        OtpVerification otp = otps.findByChallengeRefAndPurpose(ref(registrationId, purpose, destination), purpose.code)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_STATE, "Request a code first."));
        if (otp.getConsumedAt() != null) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "This code was already used. Request a new code.");
        }
        if (!otp.getExpiresAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "The code has expired. Request a new code.");
        }
        if (otp.getAttempts() >= MAX_ATTEMPTS) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Too many wrong attempts. Request a new code.");
        }
        if (!encoder.matches(code, otp.getCodeHash())) {
            otp.failedAttempt();
            otps.save(otp);
            int left = MAX_ATTEMPTS - otp.getAttempts();
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    left > 0 ? "Wrong code. " + left + (left == 1 ? " try" : " tries") + " left." : "Wrong code. Request a new code.");
        }
        otp.consume();
        otps.save(otp);
    }

    String ref(Long registrationId, Purpose purpose, String destination) {
        return "DREG-" + registrationId + "-" + purpose.name() + "-" + encryptor.hash(destination).substring(0, 16);
    }
}
