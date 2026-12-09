package com.primepay.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Unit tests for the simulated KYC verifiers used by distributor onboarding (no Spring context, no DB). */
class OnboardingVerifierTest {

    private final PanVerifier pan = new PanVerifier.MockPanVerifier();
    private final IfscVerifier ifsc = new IfscVerifier.MockIfscVerifier();

    @Test
    @DisplayName("PAN: a well-formed PAN verifies and returns the name upper-cased")
    void panValid() {
        PanVerifier.Result r = pan.verify("ABCDE1234F", "Priya Nair");
        assertThat(r.valid()).isTrue();
        assertThat(r.registeredName()).isEqualTo("PRIYA NAIR");
    }

    @Test
    @DisplayName("PAN: a bad format is rejected")
    void panBadFormat() {
        assertThat(pan.verify("12345", "X").valid()).isFalse();
    }

    @Test
    @DisplayName("PAN: the deterministic failure case (ending Z) is reported not verified")
    void panSimulatedDecline() {
        PanVerifier.Result r = pan.verify("ABCDE1234Z", "X");
        assertThat(r.valid()).isFalse();
        assertThat(r.reason()).contains("simulated");
    }

    @Test
    @DisplayName("IFSC: a known prefix resolves the bank name")
    void ifscValid() {
        IfscVerifier.Result r = ifsc.verify("HDFC0001234");
        assertThat(r.valid()).isTrue();
        assertThat(r.bankName()).isEqualTo("HDFC Bank");
    }

    @Test
    @DisplayName("IFSC: a bad format is rejected")
    void ifscBadFormat() {
        assertThat(ifsc.verify("NOTANIFSC").valid()).isFalse();
    }

    @Test
    @DisplayName("IFSC: the deterministic not-found case (ending 0000) is reported not verified")
    void ifscNotFound() {
        assertThat(ifsc.verify("SBIN0010000").valid()).isFalse();
    }
}
