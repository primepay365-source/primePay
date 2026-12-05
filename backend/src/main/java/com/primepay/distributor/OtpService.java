package com.primepay.distributor;

import com.primepay.auth.otp.OtpChannel;
import com.primepay.auth.otp.OtpDeliveryService;
import com.primepay.common.error.BusinessException;
import com.primepay.common.error.ErrorCode;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * One-time codes that verify the mobile number of a distributor being onboarded. The code is generated here and
 * sent through the shared {@link OtpDeliveryService} — by SMS to the mobile, falling back to the applicant's email
 * when no SMS provider is configured (and to the dev log only when log delivery is explicitly allowed). The code is
 * never returned in the API response, so it can't be read by the caller.
 */
@Service
public class OtpService {
    private static final Duration OTP_LIFETIME = Duration.ofMinutes(5);
    private static final Duration REQUEST_INTERVAL = Duration.ofSeconds(60);
    private static final int MAX_ATTEMPTS = 5;

    private final ConcurrentMap<String, Challenge> challenges = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final OtpDeliveryService delivery;

    public OtpService(OtpDeliveryService delivery) {
        this.delivery = delivery;
    }

    public OtpResponse request(Long accountId, String mobile, String email) {
        String key = key(accountId, mobile);
        Instant now = Instant.now();
        Challenge current = challenges.get(key);
        if (current != null && current.requestedAt().plus(REQUEST_INTERVAL).isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Wait one minute before requesting another OTP");
        }
        String code = "%06d".formatted(random.nextInt(1_000_000));
        challenges.put(key, new Challenge(code, now, now.plus(OTP_LIFETIME), 0, false));

        Target target = resolve(mobile, email);
        delivery.deliver(target.channel(), target.destination(), code, "Onboarding verification", OTP_LIFETIME);
        return new OtpResponse("A verification code was sent to " + target.masked() + ".", null);
    }

    public void verify(Long accountId, String mobile, String code) {
        String key = key(accountId, mobile);
        Challenge challenge = challenges.get(key);
        if (challenge == null || challenge.expiresAt().isBefore(Instant.now()) || challenge.attempts() >= MAX_ATTEMPTS) {
            challenges.remove(key);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "OTP is missing, expired, or locked");
        }
        if (!challenge.code().equals(code)) {
            int attempts = challenge.attempts() + 1;
            if (attempts >= MAX_ATTEMPTS) {
                challenges.remove(key);
            } else {
                challenges.put(key, new Challenge(challenge.code(), challenge.requestedAt(), challenge.expiresAt(), attempts, false));
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "OTP is incorrect");
        }
        challenges.put(key, new Challenge(challenge.code(), challenge.requestedAt(), challenge.expiresAt(), challenge.attempts(), true));
    }

    public void requireVerified(Long accountId, String mobile) {
        String key = key(accountId, mobile);
        Challenge challenge = challenges.get(key);
        if (challenge == null || !challenge.verified() || challenge.expiresAt().isBefore(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Verify this mobile number with OTP before submitting");
        }
        challenges.remove(key);
    }

    /** Prefer SMS to the mobile; fall back to the applicant's email when SMS has no provider; else the dev log. */
    private Target resolve(String mobile, String email) {
        boolean hasEmail = email != null && !email.isBlank();
        if (delivery.hasProvider(OtpChannel.SMS)) {
            return new Target(OtpChannel.SMS, mobile, OtpDeliveryService.mask(OtpChannel.SMS, mobile));
        }
        if (hasEmail && delivery.hasProvider(OtpChannel.EMAIL)) {
            return new Target(OtpChannel.EMAIL, email, OtpDeliveryService.mask(OtpChannel.EMAIL, email));
        }
        if (delivery.canDeliver(OtpChannel.SMS)) {
            return new Target(OtpChannel.SMS, mobile, OtpDeliveryService.mask(OtpChannel.SMS, mobile));
        }
        if (hasEmail && delivery.canDeliver(OtpChannel.EMAIL)) {
            return new Target(OtpChannel.EMAIL, email, OtpDeliveryService.mask(OtpChannel.EMAIL, email));
        }
        throw new BusinessException(ErrorCode.OTP_DELIVERY_FAILED,
                "Can't send the verification code right now. Connect an SMS provider, or add an email for the applicant.");
    }

    private String key(Long accountId, String mobile) {
        return accountId + ":" + mobile.trim();
    }

    private record Target(OtpChannel channel, String destination, String masked) {
    }

    private record Challenge(String code, Instant requestedAt, Instant expiresAt, int attempts, boolean verified) {
    }
}
