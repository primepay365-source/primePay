package com.primepay.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A public self-registration one-time code, stored only as a BCrypt hash and keyed by the opaque
 * {@code challengeRef} the browser holds between steps. No account exists yet, so the applicant's name/email
 * are held here until the account is created after the code is verified.
 */
@Getter
@Entity
@Table(name = "pp_registration_otps")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RegistrationOtp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 160)
    private String fullName;

    @Column(nullable = false, length = 20)
    private String mobile;

    @Column(length = 160)
    private String email;

    @Column(name = "challenge_ref", nullable = false, length = 64, unique = true)
    private String challengeRef;

    @Column(length = 10)
    private String channel;

    @Column(name = "destination_masked", length = 80)
    private String destinationMasked;

    @Column(name = "code_hash", nullable = false, length = 100)
    private String codeHash;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "resend_count", nullable = false)
    private int resendCount;

    @Column(nullable = false)
    private boolean verified;

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "consumed_at")
    private OffsetDateTime consumedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public RegistrationOtp(String fullName, String mobile, String email, String challengeRef, String channel,
                    String destinationMasked, String codeHash, OffsetDateTime expiresAt, String ipAddress) {
        this.fullName = fullName;
        this.mobile = mobile;
        this.email = email;
        this.challengeRef = challengeRef;
        this.channel = channel;
        this.destinationMasked = destinationMasked;
        this.codeHash = codeHash;
        this.expiresAt = expiresAt;
        this.ipAddress = ipAddress;
        this.createdAt = OffsetDateTime.now();
    }

    /** Usable for a verify attempt: not yet consumed, not expired, under the wrong-attempt ceiling. */
    public boolean usable(OffsetDateTime now, int maxAttempts) {
        return consumedAt == null && expiresAt.isAfter(now) && attempts < maxAttempts;
    }

    public void failedAttempt() {
        attempts++;
    }

    public void markVerified() {
        this.verified = true;
    }

    /** The code was accepted and the account created: close this challenge so it can never be reused. */
    public void consume() {
        this.consumedAt = OffsetDateTime.now();
    }

    /** A fresh code for the same challenge (possibly a different channel): attempts and expiry start again. */
    public void reissue(String newChannel, String newDestinationMasked, String newCodeHash, OffsetDateTime newExpiry) {
        this.channel = newChannel;
        this.destinationMasked = newDestinationMasked;
        this.codeHash = newCodeHash;
        this.expiresAt = newExpiry;
        this.attempts = 0;
        this.verified = false;
        this.resendCount++;
        this.createdAt = OffsetDateTime.now();
    }
}
