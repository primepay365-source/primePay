package com.primepay.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.primepay.entity.OtpVerification;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.repository.OtpVerificationRepository;
import com.primepay.security.FieldEncryptor;
import com.primepay.service.DistributorOtpService.Purpose;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Email / mobile / Aadhaar codes: hashed storage, expiry, attempt limit, resend interval, bound to the contact. */
@ExtendWith(MockitoExtension.class)
class DistributorOtpServiceTest {
    @Mock OtpVerificationRepository repository;
    @Mock FieldEncryptor encryptor;
    @Mock RegistrationOtpDelivery delivery;

    DistributorOtpService service;
    final Map<String, OtpVerification> store = new HashMap<>();
    final OffsetDateTime now = OffsetDateTime.parse("2026-12-09T10:00:00+05:30");

    @BeforeEach
    void setUp() {
        service = new DistributorOtpService(repository, new BCryptPasswordEncoder(4), encryptor, delivery);
        when(encryptor.hash(anyString())).thenAnswer(i -> (Integer.toHexString(i.getArgument(0).hashCode()) + "0".repeat(64)).substring(0, 64));
        when(repository.findByChallengeRefAndPurpose(anyString(), anyString()))
                .thenAnswer(i -> Optional.ofNullable(store.get(i.getArgument(0))));
        org.mockito.Mockito.lenient().when(repository.save(any(OtpVerification.class))).thenAnswer(i -> {
            OtpVerification otp = i.getArgument(0);
            store.put(otp.getChallengeRef(), otp);
            return otp;
        });
    }

    private String send(String destination) {
        service.send(7L, 1L, Purpose.EMAIL, destination, "a•••@example.com", now);
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(delivery, org.mockito.Mockito.atLeastOnce()).deliver(eq(Purpose.EMAIL), eq(destination), code.capture(), any(Duration.class));
        return code.getValue();
    }

    @Test
    void storesOnlyAHashAndAcceptsTheRightCodeOnce() {
        String code = send("a@example.com");
        OtpVerification saved = store.values().iterator().next();
        assertThat(code).matches("[0-9]{6}");
        assertThat(saved.getCodeHash()).isNotEqualTo(code).startsWith("$2");
        assertThat(saved.getPurpose()).isEqualTo("DREG_EMAIL");

        service.verify(1L, Purpose.EMAIL, "a@example.com", code, now.plusMinutes(1));
        assertThat(saved.getConsumedAt()).isNotNull();
        assertThatThrownBy(() -> service.verify(1L, Purpose.EMAIL, "a@example.com", code, now.plusMinutes(2)))
                .hasMessageContaining("already used");
    }

    @Test
    void wrongCodesAreCountedAndTheSixthTryIsRefused() {
        String code = send("a@example.com");
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 4; i >= 1; i--) {
            String left = i + (i == 1 ? " try" : " tries");
            assertThatThrownBy(() -> service.verify(1L, Purpose.EMAIL, "a@example.com", wrong, now)).hasMessageContaining(left);
        }
        assertThatThrownBy(() -> service.verify(1L, Purpose.EMAIL, "a@example.com", wrong, now)).hasMessageContaining("Request a new code");
        assertThatThrownBy(() -> service.verify(1L, Purpose.EMAIL, "a@example.com", code, now))
                .satisfies(e -> assertThat(((BusinessException) e).code()).isEqualTo(ErrorCode.RATE_LIMITED));
    }

    @Test
    void anExpiredCodeIsRefused() {
        String code = send("a@example.com");
        assertThatThrownBy(() -> service.verify(1L, Purpose.EMAIL, "a@example.com", code, now.plusMinutes(5)))
                .hasMessageContaining("expired");
    }

    @Test
    void aNewCodeOnlyAfter60Seconds() {
        send("a@example.com");
        assertThatThrownBy(() -> service.send(7L, 1L, Purpose.EMAIL, "a@example.com", "m", now.plusSeconds(30)))
                .hasMessageContaining("Wait 30 seconds");
        service.send(7L, 1L, Purpose.EMAIL, "a@example.com", "m", now.plusSeconds(61));
        assertThat(store.values().iterator().next().getResendCount()).isEqualTo(1);
    }

    @Test
    void aCodeSentToOneAddressCannotVerifyAnother() {
        String code = send("a@example.com");
        assertThatThrownBy(() -> service.verify(1L, Purpose.EMAIL, "b@example.com", code, now)).hasMessageContaining("Request a code first");
    }
}
