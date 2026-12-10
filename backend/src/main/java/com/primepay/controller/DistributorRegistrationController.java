package com.primepay.controller;

import com.primepay.model.AccountRole;
import com.primepay.model.AgreementAcceptanceRequest;
import com.primepay.model.AgreementDocumentResponse;
import com.primepay.model.ApiResponse;
import com.primepay.model.BankInformationRequest;
import com.primepay.model.CommissionSettingsRequest;
import com.primepay.model.DistributorRegistrationDetails;
import com.primepay.model.DistributorRegistrationStatus;
import com.primepay.model.DistributorRegistrationStatusResponse;
import com.primepay.model.DistributorRegistrationSummary;
import com.primepay.model.DistributorSubmitResponse;
import com.primepay.model.IfscDetailsResponse;
import com.primepay.model.IfscVerificationRequest;
import com.primepay.model.KycDetailsRequest;
import com.primepay.model.OtpCodeRequest;
import com.primepay.model.OtpResponse;
import com.primepay.model.PageResponse;
import com.primepay.model.PersonalInformationRequest;
import com.primepay.model.VelocityChecksRequest;
import com.primepay.service.DistributorOtpService.Purpose;
import com.primepay.service.DistributorRegistrationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Step-by-step registration of a Super Distributor, Master Distributor, Distributor or Retailer by the level above it
 * (the role is chosen in step 1). Step 1 creates the registration and returns its id;
 * every later step is addressed by that id. All verifications are simulated (see DistributorRegistrationService).
 */
@RestController
@RequestMapping("/api/v1/distributors")
public class DistributorRegistrationController {
    private final DistributorRegistrationService registrations;

    public DistributorRegistrationController(DistributorRegistrationService registrations) {
        this.registrations = registrations;
    }

    // Step 1: personal information (multipart: "request" JSON + "photo" image)

    @PostMapping(value = "/personal-info", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<DistributorRegistrationDetails> personalInfo(@Valid @RequestPart("request") PersonalInformationRequest request,
                                                                    @RequestPart("photo") MultipartFile photo) {
        return ApiResponse.ok(registrations.createPersonalInfo(request, photo), "Registration started");
    }

    @PutMapping(value = "/{id}", consumes = "multipart/form-data")
    public ApiResponse<DistributorRegistrationDetails> update(@PathVariable Long id,
                                                              @Valid @RequestPart("request") PersonalInformationRequest request,
                                                              @RequestPart(value = "photo", required = false) MultipartFile photo) {
        return ApiResponse.ok(registrations.updatePersonalInfo(id, request, photo), "Personal information updated");
    }

    @PostMapping("/{id}/send-email-otp")
    public ApiResponse<OtpResponse> sendEmailOtp(@PathVariable Long id) {
        return ApiResponse.ok(registrations.sendContactOtp(id, Purpose.EMAIL));
    }

    @PostMapping("/{id}/send-mobile-otp")
    public ApiResponse<OtpResponse> sendMobileOtp(@PathVariable Long id) {
        return ApiResponse.ok(registrations.sendContactOtp(id, Purpose.MOBILE));
    }

    @PostMapping("/{id}/verify-email-otp")
    public ApiResponse<DistributorRegistrationStatusResponse> verifyEmailOtp(@PathVariable Long id, @Valid @RequestBody OtpCodeRequest request) {
        return ApiResponse.ok(registrations.verifyContactOtp(id, Purpose.EMAIL, request.code()), "Email verified");
    }

    @PostMapping("/{id}/verify-mobile-otp")
    public ApiResponse<DistributorRegistrationStatusResponse> verifyMobileOtp(@PathVariable Long id, @Valid @RequestBody OtpCodeRequest request) {
        return ApiResponse.ok(registrations.verifyContactOtp(id, Purpose.MOBILE, request.code()), "Mobile number verified");
    }

    // Step 2: KYC

    @PostMapping("/{id}/kyc")
    public ApiResponse<DistributorRegistrationDetails> kyc(@PathVariable Long id, @Valid @RequestBody KycDetailsRequest request) {
        return ApiResponse.ok(registrations.saveKyc(id, request), "KYC details saved");
    }

    @PostMapping("/{id}/send-aadhaar-otp")
    public ApiResponse<OtpResponse> sendAadhaarOtp(@PathVariable Long id) {
        return ApiResponse.ok(registrations.sendAadhaarOtp(id));
    }

    @PostMapping("/{id}/verify-aadhaar-otp")
    public ApiResponse<DistributorRegistrationStatusResponse> verifyAadhaarOtp(@PathVariable Long id, @Valid @RequestBody OtpCodeRequest request) {
        return ApiResponse.ok(registrations.verifyAadhaarOtp(id, request.code()), "Aadhaar verified (simulated)");
    }

    @PostMapping("/{id}/verify-pan")
    public ApiResponse<DistributorRegistrationStatusResponse> verifyPan(@PathVariable Long id) {
        return ApiResponse.ok(registrations.verifyPan(id), "PAN verified (simulated)");
    }

    // Step 3: bank

    @PostMapping("/verify-ifsc")
    public ApiResponse<IfscDetailsResponse> verifyIfsc(@Valid @RequestBody IfscVerificationRequest request) {
        return ApiResponse.ok(registrations.verifyIfsc(request.ifsc()));
    }

    @PostMapping("/{id}/bank-information")
    public ApiResponse<DistributorRegistrationDetails> bank(@PathVariable Long id, @Valid @RequestBody BankInformationRequest request) {
        return ApiResponse.ok(registrations.saveBank(id, request), "Bank details saved");
    }

    // Step 4: velocity checks and commission

    @PostMapping("/{id}/velocity-checks")
    public ApiResponse<DistributorRegistrationDetails> velocity(@PathVariable Long id, @Valid @RequestBody VelocityChecksRequest request) {
        return ApiResponse.ok(registrations.saveVelocity(id, request), "Velocity limits saved");
    }

    @PostMapping("/{id}/commission-settings")
    public ApiResponse<DistributorRegistrationDetails> commission(@PathVariable Long id, @Valid @RequestBody CommissionSettingsRequest request) {
        return ApiResponse.ok(registrations.saveCommission(id, request), "Commission settings saved");
    }

    // Step 5: agreement and submit

    @GetMapping("/agreement")
    public ApiResponse<AgreementDocumentResponse> agreement(@RequestParam(required = false) AccountRole role) {
        return ApiResponse.ok(registrations.agreement(role));
    }

    @PostMapping("/{id}/agreement")
    public ApiResponse<DistributorRegistrationStatusResponse> acceptAgreement(@PathVariable Long id,
                                                                             @Valid @RequestBody AgreementAcceptanceRequest request,
                                                                             HttpServletRequest http) {
        return ApiResponse.ok(registrations.acceptAgreement(id, request, http.getRemoteAddr(), http.getHeader("User-Agent")),
                "Agreement accepted");
    }

    @PostMapping("/{id}/submit")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<DistributorSubmitResponse> submit(@PathVariable Long id) {
        return ApiResponse.ok(registrations.submit(id), "Submitted for Platform Admin approval");
    }

    // Reads

    @GetMapping("/{id}")
    public ApiResponse<DistributorRegistrationDetails> get(@PathVariable Long id) {
        return ApiResponse.ok(registrations.get(id));
    }

    @GetMapping("/{id}/registration-status")
    public ApiResponse<DistributorRegistrationStatusResponse> status(@PathVariable Long id) {
        return ApiResponse.ok(registrations.status(id));
    }

    @GetMapping
    public ApiResponse<PageResponse<DistributorRegistrationSummary>> list(@RequestParam(required = false) DistributorRegistrationStatus status,
                                                                          @RequestParam(defaultValue = "0") int page,
                                                                          @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(registrations.list(status, page, size));
    }
}
