package com.primepay.controller;

import com.primepay.model.OnboardDistributorRequest;
import com.primepay.model.OnboardingResponse;
import com.primepay.model.OtpRequest;
import com.primepay.model.OtpResponse;
import com.primepay.model.OtpVerificationRequest;
import com.primepay.service.ApprovalService;
import com.primepay.service.DistributorOnboardingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/onboarding/distributors")
public class DistributorOnboardingController {
    private final DistributorOnboardingService onboardingService;
    private final ApprovalService approvals;
    private final com.primepay.security.CurrentActor currentActor;

    public DistributorOnboardingController(DistributorOnboardingService onboardingService, ApprovalService approvals,
                                           com.primepay.security.CurrentActor currentActor) {
        this.onboardingService = onboardingService;
        this.approvals = approvals;
        this.currentActor = currentActor;
    }

    @org.springframework.web.bind.annotation.GetMapping("/applications")
    public com.primepay.model.ApiResponse<java.util.List<ApprovalService.Application>> applications() {
        return com.primepay.model.ApiResponse.ok(approvals.list(currentActor.require()));
    }

    public record DecisionBody(@jakarta.validation.constraints.Size(max = 500) String note) {
    }

    @PostMapping("/applications/{id}/approve")
    public com.primepay.model.ApiResponse<ApprovalService.Application> approve(@org.springframework.web.bind.annotation.PathVariable Long id,
            @RequestBody(required = false) DecisionBody body) {
        return com.primepay.model.ApiResponse.ok(approvals.decide(currentActor.require(), id, true, body == null ? null : body.note()), "Application approved");
    }

    @PostMapping("/applications/{id}/reject")
    public com.primepay.model.ApiResponse<ApprovalService.Application> reject(@org.springframework.web.bind.annotation.PathVariable Long id,
            @RequestBody DecisionBody body) {
        return com.primepay.model.ApiResponse.ok(approvals.decide(currentActor.require(), id, false, body.note()), "Application rejected");
    }

    @PostMapping("/otp/request")
    public OtpResponse requestOtp(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody OtpRequest request) {
        return onboardingService.requestOtp(jwt, request);
    }

    /** Which of these contacts are still verified, so the wizard can show it again after a page reload. */
    @PostMapping("/otp/status")
    public com.primepay.model.OtpStatusResponse otpStatus(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody com.primepay.model.OtpStatusRequest request) {
        return onboardingService.otpStatus(jwt, request);
    }

    @PostMapping("/otp/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verifyOtp(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody OtpVerificationRequest request) {
        onboardingService.verifyOtp(jwt, request);
    }

    public record EmailOtpRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Email String email) {
    }

    @PostMapping("/otp/email/request")
    public OtpResponse requestEmailOtp(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody EmailOtpRequest request) {
        return onboardingService.requestEmailOtp(jwt, request.email());
    }

    public record EmailOtpVerify(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Email String email,
                                 @jakarta.validation.constraints.Pattern(regexp = "[0-9]{4,8}") String code) {
    }

    @PostMapping("/otp/email/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verifyEmailOtp(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody EmailOtpVerify request) {
        onboardingService.verifyEmailOtp(jwt, request.email(), request.code());
    }

    public record AadhaarOtpRequest(@jakarta.validation.constraints.Pattern(regexp = "[0-9]{4}") String aadhaarLastFour,
                                    @jakarta.validation.constraints.Pattern(regexp = "\\+?[0-9]{7,15}") String mobile,
                                    @jakarta.validation.constraints.Email String email) {
    }

    @PostMapping("/otp/aadhaar/request")
    public OtpResponse requestAadhaarOtp(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AadhaarOtpRequest request) {
        return onboardingService.requestAadhaarOtp(jwt, request.aadhaarLastFour(), request.mobile(), request.email());
    }

    public record AadhaarOtpVerify(@jakarta.validation.constraints.Pattern(regexp = "[0-9]{4}") String aadhaarLastFour,
                                   @jakarta.validation.constraints.Pattern(regexp = "[0-9]{4,8}") String code) {
    }

    @PostMapping("/otp/aadhaar/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verifyAadhaarOtp(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AadhaarOtpVerify request) {
        onboardingService.verifyAadhaarOtp(jwt, request.aadhaarLastFour(), request.code());
    }

    public record PanVerifyRequest(@jakarta.validation.constraints.NotBlank String pan, @jakarta.validation.constraints.Size(max = 160) String name) {
    }

    @PostMapping("/verify-pan")
    public com.primepay.model.ApiResponse<com.primepay.service.PanVerifier.Result> verifyPan(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PanVerifyRequest request) {
        return com.primepay.model.ApiResponse.ok(onboardingService.verifyPan(jwt, request.pan(), request.name()));
    }

    public record IfscVerifyRequest(@jakarta.validation.constraints.NotBlank String ifsc) {
    }

    @PostMapping("/verify-ifsc")
    public com.primepay.model.ApiResponse<com.primepay.service.IfscVerifier.Result> verifyIfsc(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody IfscVerifyRequest request) {
        return com.primepay.model.ApiResponse.ok(onboardingService.verifyIfsc(jwt, request.ifsc()));
    }

    @PostMapping(consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public OnboardingResponse submit(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestPart("request") OnboardDistributorRequest request,
            @RequestPart("photo") MultipartFile photo) {
        return onboardingService.submit(jwt, request, photo);
    }
}
