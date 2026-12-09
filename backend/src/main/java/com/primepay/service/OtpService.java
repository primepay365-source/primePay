package com.primepay.service;

import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.OtpChannel;
import com.primepay.model.OtpResponse;
import com.primepay.util.ContactNormalizer;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Service;

/**
 * One-time codes that verify the contact details of a user being onboarded: the mobile number (by SMS) and the email
 * address (by email). Both must be verified before an application can be submitted, for every role.
 *
 * <ul>
 *   <li>A code is valid for {@link #CODE_LIFETIME} after it is sent and allows {@link #MAX_ATTEMPTS} wrong tries.</li>
 *   <li>Once verified, the contact stays verified for {@link #VERIFIED_WINDOW} from the moment of verification, long
 *       enough to finish the remaining onboarding steps. Earlier the verification ran out 5 minutes after the code was
 *       <em>sent</em>, so most applicants were rejected at submit even though the page showed "Verified".</li>
 *   <li>Mobile numbers and emails are normalised (+91XXXXXXXXXX, lower-case email) so "98765 43210" and
 *       "+919876543210" are the same contact, and invalid numbers are refused before a code is sent.</li>
 * </ul>
 *
 * The code is never returned in the API response. Mobile codes go by SMS; when no SMS provider is configured they fall
 * back to the applicant's email (as before), and to the dev log only when log delivery is explicitly allowed.
 */
@Service
public class OtpService {
    static final Duration CODE_LIFETIME = Duration.ofMinutes(5);
    static final Duration VERIFIED_WINDOW = Duration.ofMinutes(30);
    static final Duration REQUEST_INTERVAL = Duration.ofSeconds(60);
    static final int MAX_ATTEMPTS = 5;

    private final ConcurrentMap<String, Challenge> challenges = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final OtpDeliveryService delivery;

    public OtpService(OtpDeliveryService delivery) {
        this.delivery = delivery;
    }

    /** Sends a code to the applicant's mobile ({@link OtpChannel#SMS}) or email ({@link OtpChannel#EMAIL}). */
    public OtpResponse request(Long accountId, OtpChannel channel, String mobile, String email) {
        String destination = normalise(channel, mobile, email);
        String key = key(accountId, channel, destination);
        Instant now = Instant.now();
        Challenge current = challenges.get(key);
        if (current != null && current.requestedAt().plus(REQUEST_INTERVAL).isAfter(now)) {
            long wait = Duration.between(now, current.requestedAt().plus(REQUEST_INTERVAL)).toSeconds() + 1;
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Wait " + wait + " seconds before requesting another code.");
        }
        Target target = resolve(channel, destination, email);
        String code = "%06d".formatted(random.nextInt(1_000_000));
        challenges.put(key, new Challenge(code, now, now.plus(CODE_LIFETIME), 0, null));
        delivery.deliver(target.channel(), target.destination(), code,
                channel == OtpChannel.EMAIL ? "Onboarding email verification" : "Onboarding verification", CODE_LIFETIME);
        return new OtpResponse("A verification code was sent to " + target.masked() + ".", null);
    }

    public void verify(Long accountId, OtpChannel channel, String mobile, String email, String code) {
        String destination = normalise(channel, mobile, email);
        String key = key(accountId, channel, destination);
        Challenge challenge = challenges.get(key);
        Instant now = Instant.now();
        if (challenge == null || challenge.expiresAt().isBefore(now) || challenge.attempts() >= MAX_ATTEMPTS) {
            challenges.remove(key);
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "This code has expired or was used up. Send a new code.");
        }
        if (!challenge.code().equals(code)) {
            int attempts = challenge.attempts() + 1;
            if (attempts >= MAX_ATTEMPTS) {
                challenges.remove(key);
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many wrong codes. Send a new code.");
            }
            challenges.put(key, new Challenge(challenge.code(), challenge.requestedAt(), challenge.expiresAt(), attempts, null));
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "The code is incorrect. " + (MAX_ATTEMPTS - attempts) + " attempts left.");
        }
        challenges.put(key, new Challenge(challenge.code(), challenge.requestedAt(), challenge.expiresAt(), challenge.attempts(),
                now.plus(VERIFIED_WINDOW)));
    }

    /**
     * Checks that both the mobile and the email were verified recently. Does not use up the verification, so a submit
     * that fails for another reason (a duplicate user ID, say) can be corrected and sent again without new codes;
     * call {@link #consume} once the application is saved.
     */
    public void requireVerified(Long accountId, String mobile, String email) {
        requireVerified(accountId, OtpChannel.SMS, ContactNormalizer.mobile(mobile),
                "Your mobile verification has expired or is missing. Verify the mobile number again.");
        requireVerified(accountId, OtpChannel.EMAIL, ContactNormalizer.email(email),
                "Your email verification has expired or is missing. Verify the email address again.");
    }

    /** True while this contact's verification is still valid; false for a blank or invalid contact. Never throws. */
    public boolean isVerified(Long accountId, OtpChannel channel, String contact) {
        if (contact == null || contact.isBlank()) return false;
        String destination;
        try {
            destination = channel == OtpChannel.EMAIL ? ContactNormalizer.email(contact) : ContactNormalizer.mobile(contact);
        } catch (BusinessException e) {
            return false;
        }
        Challenge challenge = challenges.get(key(accountId, channel, destination));
        return challenge != null && challenge.verifiedUntil() != null && challenge.verifiedUntil().isAfter(Instant.now());
    }

    /** Forgets both verifications after a successful submit, so they can't be reused for a second application. */
    public void consume(Long accountId, String mobile, String email) {
        challenges.remove(key(accountId, OtpChannel.SMS, ContactNormalizer.mobile(mobile)));
        challenges.remove(key(accountId, OtpChannel.EMAIL, ContactNormalizer.email(email)));
    }

    private void requireVerified(Long accountId, OtpChannel channel, String destination, String message) {
        Challenge challenge = challenges.get(key(accountId, channel, destination));
        if (challenge == null || challenge.verifiedUntil() == null || challenge.verifiedUntil().isBefore(Instant.now())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, message);
        }
    }

    private static String normalise(OtpChannel channel, String mobile, String email) {
        return channel == OtpChannel.EMAIL ? ContactNormalizer.email(email) : ContactNormalizer.mobile(mobile);
    }

    /** Email codes go to the email. Mobile codes go by SMS, falling back to the applicant's email when SMS can't be sent. */
    private Target resolve(OtpChannel channel, String destination, String email) {
        if (channel == OtpChannel.EMAIL) {
            if (!delivery.canDeliver(OtpChannel.EMAIL)) {
                throw new BusinessException(ErrorCode.OTP_DELIVERY_FAILED, "Email codes can't be sent right now. Connect an email provider.");
            }
            return new Target(OtpChannel.EMAIL, destination, OtpDeliveryService.mask(OtpChannel.EMAIL, destination));
        }
        if (delivery.hasProvider(OtpChannel.SMS)) {
            return new Target(OtpChannel.SMS, destination, OtpDeliveryService.mask(OtpChannel.SMS, destination));
        }
        String fallbackEmail = email == null || email.isBlank() ? null : ContactNormalizer.email(email);
        if (fallbackEmail != null && delivery.hasProvider(OtpChannel.EMAIL)) {
            return new Target(OtpChannel.EMAIL, fallbackEmail, OtpDeliveryService.mask(OtpChannel.EMAIL, fallbackEmail));
        }
        if (delivery.canDeliver(OtpChannel.SMS)) {
            return new Target(OtpChannel.SMS, destination, OtpDeliveryService.mask(OtpChannel.SMS, destination));
        }
        throw new BusinessException(ErrorCode.OTP_DELIVERY_FAILED,
                "Can't send the verification code right now. Connect an SMS provider, or add an email for the applicant.");
    }

    private static String key(Long accountId, OtpChannel channel, String destination) {
        return accountId + ":" + channel + ":" + destination;
    }

    private record Target(OtpChannel channel, String destination, String masked) {
    }

    /** verifiedUntil is null until the code is entered correctly. */
    private record Challenge(String code, Instant requestedAt, Instant expiresAt, int attempts, Instant verifiedUntil) {
    }
}
