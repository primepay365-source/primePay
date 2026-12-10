package com.primepay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.primepay.service.DistributorOtpService.Purpose;
import com.primepay.service.DistributorValidationService;
import com.primepay.support.CapturingOtpSender;
import com.primepay.support.CapturingRegistrationOtpDelivery;
import com.primepay.support.TestLogin;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Master Distributor registers a Distributor step by step through the HTTP API against PostgreSQL: personal info with
 * email + mobile OTP, KYC with Aadhaar OTP + PAN, bank with IFSC, velocity, commission, agreement, submit; then the
 * Platform Admin approves. Also: duplicates, wrong roles, other owners, invalid data and what is stored at rest.
 */
@SpringBootTest(properties = {
        "app.dev.bootstrap.username=admin@primepay.local",
        "app.dev.bootstrap.password=Dreg-Admin-Pass-1",
        "app.dev.seed.password=Dreg-Seed-Pass-1",
        "app.dev.seed.sample-data=false"
})
@ActiveProfiles({"dev", "test"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DistributorRegistrationFlowTest {
    private static final String PW = "Dreg-User-Pass-12345";
    private static final String API = "/api/v1/distributors";
    // Synthetic, checksum-valid numbers in the official formats; not real people's.
    private static final String AADHAAR = aadhaar("23456789012");
    private static final String PAN = "ABCPE1234F";
    private static final String ACCOUNT = "501002345678";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CapturingOtpSender signInOtps;
    @Autowired CapturingRegistrationOtpDelivery codes;
    @Autowired JdbcTemplate jdbc;

    String admin, md, md2, sd;
    long adminId, mdId, regId, onboardingId, accountId;

    static String aadhaar(String eleven) {
        return eleven + DistributorValidationService.verhoeffCheckDigit(eleven);
    }

    @Test @Order(1)
    void setUp() throws Exception {
        admin = TestLogin.login(mvc, json, signInOtps, "admin@primepay.local", "Dreg-Admin-Pass-1");
        adminId = call(get("/api/v1/auth/me"), admin, 200).at("/data/accountId").asLong();
        mdId = createUser("DR-MD-1", "MASTER_DISTRIBUTOR", adminId, "dr.md1", "dr.md1@example.com");
        createUser("DR-MD-2", "MASTER_DISTRIBUTOR", adminId, "dr.md2", "dr.md2@example.com");
        createUser("DR-SD-1", "SUPER_DISTRIBUTOR", adminId, "dr.sd1", "dr.sd1@example.com");
        md = TestLogin.login(mvc, json, signInOtps, "dr.md1", PW);
        md2 = TestLogin.login(mvc, json, signInOtps, "dr.md2", PW);
        sd = TestLogin.login(mvc, json, signInOtps, "dr.sd1", PW);
    }

    @Test @Order(2)
    void eachLevelRegistersOnlyTheRolesBelowItAndInvalidDataIsRefused() throws Exception {
        // A Master Distributor can't register its own level or above; a Platform Admin is never registered here.
        call(personalInfo(personalAs("Ravi", "ravi.dt@example.com", "9876501001", "SUPER_DISTRIBUTOR"), png()), md, 403);
        call(personalInfo(personalAs("Ravi", "ravi.dt@example.com", "9876501001", "MASTER_DISTRIBUTOR"), png()), md, 403);
        call(personalInfo(personalAs("Ravi", "ravi.dt@example.com", "9876501001", "ADMIN"), png()), admin, 403);
        // A Super Distributor registers a Master Distributor through the same steps, with its own agreement.
        JsonNode mdReg = call(personalInfo(personalAs("Meena", "meena.md@example.com", "9876502001", "MASTER_DISTRIBUTOR"), png()), sd, 201);
        assertThat(mdReg.at("/data/role").asText()).isEqualTo("MASTER_DISTRIBUTOR");
        assertThat(call(get(API + "/agreement?role=MASTER_DISTRIBUTOR"), sd, 200).at("/data/version").asText()).isEqualTo("MASTER-DISTRIBUTOR-V1");
        // A Platform Admin can register a Retailer directly.
        JsonNode rtReg = call(personalInfo(personalAs("Rani", "rani.rt@example.com", "9876503001", "RETAILER"), png()), admin, 201);
        assertThat(rtReg.at("/data/role").asText()).isEqualTo("RETAILER");
        call(personalInfo(personal("Ravi", "not-an-email", "9876501001"), png()), md, 400);
        call(personalInfo(personal("Ravi", "ravi.dt@example.com", "12345"), png()), md, 400);
        call(personalInfo(personal("Ravi", "ravi.dt@example.com", "9876501001"),
                new MockMultipartFile("photo", "x.png", "image/png", "not an image".getBytes())), md, 400);
        // An email that already belongs to an account.
        call(personalInfo(personal("Ravi", "dr.md2@example.com", "9876501001"), png()), md, 409);
    }

    @Test @Order(3)
    void step1PersonalInformationWithEmailAndMobileOtp() throws Exception {
        JsonNode created = call(personalInfo(personal("Ravi", "ravi.dt@example.com", "98765 01001"), png()), md, 201);
        regId = created.at("/data/id").asLong();
        assertThat(created.at("/data/status").asText()).isEqualTo("DRAFT");
        assertThat(created.at("/data/parentAccountId").asLong()).isEqualTo(mdId);
        assertThat(created.at("/data/personal/mobile").asText()).isEqualTo("+919876501001");
        assertThat(created.at("/data/personal/hasProfilePhoto").asBoolean()).isTrue();
        assertThat(created.at("/data/registrationRef").asText()).matches("DREG-\\d{6}-[A-Z0-9]{6}");

        // A second open registration with the same mobile is refused.
        call(personalInfo(personal("Ravi", "other@example.com", "9876501001"), png()), md, 409);
        // Other Master Distributors can't see or touch it; it looks like it doesn't exist.
        call(get(API + "/" + regId), md2, 404);
        call(post(API + "/" + regId + "/send-email-otp"), md2, 404);

        // KYC can't be saved before the contacts are verified.
        call(jsonPost(API + "/" + regId + "/kyc", kyc(AADHAAR, PAN)), md, 409);

        assertThat(call(post(API + "/" + regId + "/send-email-otp"), md, 200).at("/data/message").asText()).contains("r•••@example.com");
        call(post(API + "/" + regId + "/send-email-otp"), md, 429);
        String wrong = codes.code(Purpose.EMAIL).equals("000000") ? "111111" : "000000";
        assertThat(call(otp("verify-email-otp", wrong), md, 400).at("/error/message").asText()).contains("4 tries left");
        call(otp("verify-email-otp", codes.code(Purpose.EMAIL)), md, 200);

        call(post(API + "/" + regId + "/send-mobile-otp"), md, 200);
        JsonNode status = call(otp("verify-mobile-otp", codes.code(Purpose.MOBILE)), md, 200);
        assertThat(status.at("/data/status").asText()).isEqualTo("PERSONAL_INFO_COMPLETED");
        assertThat(status.at("/data/nextStep").asText()).contains("Aadhaar");
    }

    @Test @Order(4)
    void step2KycWithAadhaarOtpAndPan() throws Exception {
        call(jsonPost(API + "/" + regId + "/kyc", kyc(AADHAAR.substring(0, 11) + ((AADHAAR.charAt(11) - '0' + 1) % 10), PAN)), md, 400);
        call(jsonPost(API + "/" + regId + "/kyc", kyc(AADHAAR, "ABCPE12345")), md, 400);
        JsonNode saved = call(jsonPost(API + "/" + regId + "/kyc", kyc(AADHAAR, PAN)), md, 200);
        assertThat(saved.at("/data/kyc/aadhaarMasked").asText()).isEqualTo("XXXX XXXX " + AADHAAR.substring(8));
        assertThat(saved.at("/data/kyc/panMasked").asText()).isEqualTo("XXXXX1234F");
        assertThat(saved.at("/data/kyc/verificationMode").asText()).isEqualTo("SIMULATED");
        assertThat(saved.toString()).doesNotContain(AADHAAR).doesNotContain(PAN);

        assertThat(call(post(API + "/" + regId + "/send-aadhaar-otp"), md, 200).at("/data/message").asText()).contains("simulated");
        call(otp("verify-aadhaar-otp", codes.code(Purpose.AADHAAR)), md, 200);
        JsonNode status = call(post(API + "/" + regId + "/verify-pan"), md, 200);
        assertThat(status.at("/data/status").asText()).isEqualTo("KYC_COMPLETED");
    }

    @Test @Order(5)
    void step3BankWithIfscVerification() throws Exception {
        JsonNode ifsc = call(jsonPost(API + "/verify-ifsc", "{\"ifsc\":\"hdfc0001234\"}"), md, 200);
        assertThat(ifsc.at("/data/bankName").asText()).isEqualTo("HDFC Bank");
        assertThat(ifsc.at("/data/verificationMode").asText()).isEqualTo("SIMULATED");
        call(jsonPost(API + "/verify-ifsc", "{\"ifsc\":\"ZZZZ0001234\"}"), md, 422);
        call(jsonPost(API + "/verify-ifsc", "{\"ifsc\":\"HDFC1001234\"}"), md, 400);

        call(jsonPost(API + "/" + regId + "/bank-information", bank(ACCOUNT, "501002345679")), md, 400);
        JsonNode saved = call(jsonPost(API + "/" + regId + "/bank-information", bank(ACCOUNT, ACCOUNT)), md, 200);
        assertThat(saved.at("/data/bank/accountMasked").asText()).isEqualTo("XXXXXX5678");
        assertThat(saved.at("/data/bank/branch").asText()).contains("Simulated");
        assertThat(saved.at("/data/status").asText()).isEqualTo("BANK_DETAILS_COMPLETED");
    }

    @Test @Order(6)
    void step4VelocityAndCommission() throws Exception {
        call(jsonPost(API + "/" + regId + "/commission-settings", commission("0.50", "0.40")), md, 409);
        call(jsonPost(API + "/" + regId + "/velocity-checks", velocity("100", "60000", "50000", "1000000")), md, 400);
        call(jsonPost(API + "/" + regId + "/velocity-checks", velocity("-5", "50000", "200000", "1000000")), md, 400);
        // Above the Master Distributor's own pay-in limit (its role default allows at most 200,000 per transaction).
        call(jsonPost(API + "/" + regId + "/velocity-checks", velocity("100", "900000", "900000", "1000000")), md, 422);
        assertThat(call(jsonPost(API + "/" + regId + "/velocity-checks", velocity("100", "50000", "200000", "2000000")), md, 200)
                .at("/data/status").asText()).isEqualTo("VELOCITY_SETTINGS_COMPLETED");

        call(jsonPost(API + "/" + regId + "/commission-settings", commission("150", "0.40")), md, 400);
        assertThat(call(jsonPost(API + "/" + regId + "/commission-settings", commission("0.50", "0.40")), md, 200)
                .at("/data/status").asText()).isEqualTo("AGREEMENT_PENDING");
    }

    @Test @Order(7)
    void step5AgreementAndSubmitWaitForTheAdmin() throws Exception {
        JsonNode agreement = call(get(API + "/agreement"), md, 200);
        String version = agreement.at("/data/version").asText();
        assertThat(version).isEqualTo("DISTRIBUTOR-V1");
        call(jsonPost(API + "/" + regId + "/agreement", "{\"agreementVersion\":\"" + version + "\",\"accepted\":false}"), md, 400);
        call(jsonPost(API + "/" + regId + "/agreement", "{\"agreementVersion\":\"OLD-V0\",\"accepted\":true}"), md, 400);
        assertThat(call(jsonPost(API + "/" + regId + "/agreement", "{\"agreementVersion\":\"" + version + "\",\"accepted\":true}"), md, 200)
                .at("/data/status").asText()).isEqualTo("AGREEMENT_ACCEPTED");

        call(post(API + "/" + regId + "/submit"), md2, 404);
        JsonNode submitted = call(post(API + "/" + regId + "/submit"), md, 201);
        assertThat(submitted.at("/data/distributorCode").asText()).matches("DT-6\\d{5}");
        assertThat(submitted.at("/data/status").asText()).isEqualTo("SUBMITTED");
        assertThat(submitted.at("/data/initialPassword").asText()).hasSizeGreaterThanOrEqualTo(12);
        onboardingId = submitted.at("/data/onboardingId").asLong();
        accountId = submitted.at("/data/accountId").asLong();

        // Submitting does not approve: the account waits, and the registration can no longer be edited or resubmitted.
        assertThat(jdbc.queryForObject("select status from agent_account where id = ?", String.class, accountId)).isEqualTo("PENDING_APPROVAL");
        call(post(API + "/" + regId + "/submit"), md, 409);
        call(jsonPost(API + "/" + regId + "/commission-settings", commission("1", "1")), md, 409);
    }

    @Test @Order(8)
    void sensitiveNumbersAreNeverStoredInPlainText() {
        Map<String, Object> kyc = jdbc.queryForMap("select * from pp_distributor_kyc where registration_id = ?", regId);
        assertThat(kyc.toString()).doesNotContain(AADHAAR).doesNotContain(PAN);
        assertThat(jdbc.queryForMap("select * from pp_distributor_bank where registration_id = ?", regId).toString()).doesNotContain(ACCOUNT);
        assertThat(jdbc.queryForList("select code_hash from pp_otp_verifications where purpose like 'DREG_%'", String.class))
                .hasSize(3).allMatch(h -> h.startsWith("$2"));
        assertThat(jdbc.queryForList("select to_status from pp_distributor_registration_history where registration_id = ? order by id",
                String.class, regId)).containsExactly("DRAFT", "PERSONAL_INFO_COMPLETED", "KYC_COMPLETED", "BANK_DETAILS_COMPLETED",
                "VELOCITY_SETTINGS_COMPLETED", "AGREEMENT_PENDING", "AGREEMENT_ACCEPTED", "SUBMITTED");
        assertThat(jdbc.queryForObject("select created_by from pp_distributor_registrations where id = ?", String.class, regId)).isNotBlank();
    }

    @Test @Order(9)
    void theAdminApprovesOnTheExistingApprovalsPage() throws Exception {
        assertThat(call(get("/api/v1/onboarding/distributors/applications"), admin, 200).at("/data").toString()).contains("Ravi Kumar");
        call(post("/api/v1/onboarding/distributors/applications/" + onboardingId + "/approve"), admin, 200);

        JsonNode status = call(get(API + "/" + regId + "/registration-status"), md, 200);
        assertThat(status.at("/data/status").asText()).isEqualTo("APPROVED");
        assertThat(status.at("/data/history").size()).isEqualTo(9);
        assertThat(jdbc.queryForObject("select status from agent_account where id = ?", String.class, accountId)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select max_txn from pp_transaction_limits where scope = 'USER' and account_id = ? and service_code = 'PAYOUT'",
                java.math.BigDecimal.class, accountId)).isEqualByComparingTo("50000");

        // The admin and the Master Distributor see it in the list; another Master Distributor doesn't.
        assertThat(call(get(API + "?status=APPROVED"), admin, 200).at("/data/totalItems").asLong()).isEqualTo(1);
        assertThat(call(get(API), md, 200).at("/data/items/0/distributorCode").asText()).startsWith("DT-6");
        assertThat(call(get(API), md2, 200).at("/data/totalItems").asLong()).isZero();
    }

    // ---------------------------------------------------------------- helpers

    private long createUser(String code, String role, long parentId, String username, String email) throws Exception {
        return call(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"accountCode":"%s","displayName":"%s","role":"%s","parentId":%d,"username":"%s","initialPassword":"%s",
                 "email":"%s","businessName":"%s"}""".formatted(code, code, role, parentId, username, PW, email, code)), admin, 201)
                .at("/data/id").asLong();
    }

    private static String personal(String first, String email, String mobile) {
        return """
                {"firstName":"%s","lastName":"Kumar","email":"%s","mobile":"%s","alternateMobile":"9876509999",
                 "businessName":"Ravi Telecom","businessAddress":"4-12 Station Road, Secunderabad 500003"}""".formatted(first, email, mobile);
    }

    private static String personalAs(String first, String email, String mobile, String role) {
        return personal(first, email, mobile).replace("}", ",\"role\":\"" + role + "\"}");
    }

    private static String kyc(String aadhaar, String pan) {
        return """
                {"aadhaarNumber":"%s","nameOnAadhaar":"Ravi Kumar","dateOfBirth":"1990-04-15","panNumber":"%s","nameOnPan":"Ravi Kumar"}"""
                .formatted(aadhaar, pan);
    }

    private static String bank(String account, String confirm) {
        return """
                {"accountNumber":"%s","confirmAccountNumber":"%s","ifsc":"HDFC0001234","accountType":"CURRENT","holderName":"Ravi Kumar"}"""
                .formatted(account, confirm);
    }

    private static String velocity(String min, String max, String day, String month) {
        String limits = """
                {"minTransactionAmount":%s,"maxTransactionLimit":%s,"dailyVolumeLimit":%s,"monthlyVolumeLimit":%s}"""
                .formatted(min, max, day, month);
        String payouts = """
                {"minTransactionAmount":100,"maxTransactionLimit":50000,"dailyVolumeLimit":200000,"monthlyVolumeLimit":3000000}""";
        return "{\"payins\":" + limits + ",\"payouts\":" + payouts + "}";
    }

    private static String commission(String payin, String payout) {
        return """
                {"settings":[{"serviceCode":"PAYIN","commissionType":"PERCENT","value":%s},
                             {"serviceCode":"PAYOUT","commissionType":"PERCENT","value":%s},
                             {"serviceCode":"BILL_PAYMENT","commissionType":"FLAT","value":2}]}""".formatted(payin, payout);
    }

    private static MockMultipartFile png() {
        return new MockMultipartFile("photo", "photo.png", "image/png",
                new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13});
    }

    private MockHttpServletRequestBuilder personalInfo(String body, MockMultipartFile photo) {
        return multipart(HttpMethod.POST, API + "/personal-info")
                .file(new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE, body.getBytes(StandardCharsets.UTF_8)))
                .file(photo);
    }

    private MockHttpServletRequestBuilder otp(String action, String code) {
        return jsonPost(API + "/" + regId + "/" + action, "{\"code\":\"" + code + "\"}");
    }

    private static MockHttpServletRequestBuilder jsonPost(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode call(MockHttpServletRequestBuilder request, String token, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request.header("Authorization", "Bearer " + token)).andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as(body).isEqualTo(expectedStatus);
        return body.isEmpty() ? json.createObjectNode() : json.readTree(body);
    }
}
