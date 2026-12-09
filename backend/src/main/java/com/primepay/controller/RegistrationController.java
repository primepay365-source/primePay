package com.primepay.controller;

import com.primepay.model.ApiResponse;
import com.primepay.model.RegistrationChallenge;
import com.primepay.model.RegistrationResult;
import com.primepay.service.RegistrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public self-registration. No authentication: these endpoints create a new, unapproved account after the
 * applicant's mobile number is verified by one-time code. See {@link RegistrationService}.
 */
@Tag(name = "Registration")
@RestController
@RequestMapping("/api/v1/registration")
public class RegistrationController {
    private final RegistrationService service;

    public RegistrationController(RegistrationService service) {
        this.service = service;
    }

    public record StartBody(
            @NotBlank @Size(max = 160) String fullName,
            @NotBlank @Size(max = 20) String mobile,
            @Size(max = 160) String email) {
    }

    @Operation(summary = "Step 1: start registration (name + mobile [+ email]). Sends a one-time code; no account yet.")
    @PostMapping("/start")
    public ApiResponse<RegistrationChallenge> start(@Valid @RequestBody StartBody body, HttpServletRequest http) {
        RegistrationChallenge challenge = service.start(body.fullName(), body.mobile(), body.email(), http.getRemoteAddr());
        return ApiResponse.ok(challenge, "Code sent to " + challenge.destinationMasked());
    }

    public record VerifyBody(
            @NotBlank @Size(max = 64) String challengeRef,
            @NotBlank @Pattern(regexp = "[0-9]{4,8}", message = "Enter the code you received") String code) {
    }

    @Operation(summary = "Step 2: verify the one-time code. Does not create the account yet.")
    @PostMapping("/verify")
    public ApiResponse<Void> verify(@Valid @RequestBody VerifyBody body) {
        service.verify(body.challengeRef(), body.code());
        return ApiResponse.<Void>ok(null, "Mobile number verified. Set a password to finish.");
    }

    public record ResendBody(@NotBlank @Size(max = 64) String challengeRef) {
    }

    @Operation(summary = "Send a new code for the same registration (rate limited; capped).")
    @PostMapping("/resend")
    public ApiResponse<RegistrationChallenge> resend(@Valid @RequestBody ResendBody body) {
        RegistrationChallenge challenge = service.resend(body.challengeRef());
        return ApiResponse.ok(challenge, "New code sent to " + challenge.destinationMasked());
    }

    public record CompleteBody(
            @NotBlank @Size(max = 64) String challengeRef,
            @NotBlank @Size(min = 8, max = 200) String password) {
    }

    @Operation(summary = "Step 3: complete registration (requires a verified code). Creates a PENDING_APPROVAL retailer.")
    @PostMapping("/complete")
    public ApiResponse<RegistrationResult> complete(@Valid @RequestBody CompleteBody body) {
        RegistrationResult result = service.complete(body.challengeRef(), body.password());
        return ApiResponse.ok(result, "Registration submitted. Your account is pending approval.");
    }
}
