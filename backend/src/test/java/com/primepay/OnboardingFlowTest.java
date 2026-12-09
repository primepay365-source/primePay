package com.primepay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.primepay.support.CapturingOtpSender;
import com.primepay.support.TestLogin;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The Add user onboarding wizard through the HTTP API, for every role that can onboard: mobile and email are both
 * verified with a one-time code, the application waits for a Platform Admin, and everyone involved is notified.
 */
@SpringBootTest(properties = {
        "app.dev.bootstrap.username=admin@primepay.local",
        "app.dev.bootstrap.password=Onboard-Admin-Pass-1",
        "app.dev.seed.password=Onboard-Seed-Pass-1",
        "app.dev.seed.sample-data=false"
})
@ActiveProfiles({"dev", "test"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OnboardingFlowTest {
    private static final String PW = "Onboard-User-Pass-123";
    private static final String OTP = "/api/v1/onboarding/distributors/otp/";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CapturingOtpSender otps;

    String admin, sd;
    long adminId, sdId;

    @Test @Order(1)
    void setUp() throws Exception {
        admin = TestLogin.login(mvc, json, otps, "admin@primepay.local", "Onboard-Admin-Pass-1");
        adminId = call(get("/api/v1/auth/me"), admin, 200).at("/data/accountId").asLong();
        sdId = call(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"accountCode":"OB-SD-1","displayName":"Onboard Super","role":"SUPER_DISTRIBUTOR","parentId":%d,
                 "username":"ob.super","initialPassword":"%s","email":"ob.super@example.com","businessName":"OB Super"}"""
                .formatted(adminId, PW)), admin, 201).at("/data/id").asLong();
        sd = TestLogin.login(mvc, json, otps, "ob.super", PW);
    }

    @Test @Order(2)
    void contactsAreValidatedBeforeACodeIsSent() throws Exception {
        // A 9-digit number used to be accepted by the form and only failed later.
        call(otpRequest("SMS", "987654321", null), sd, 400);
        call(otpRequest("EMAIL", null, "not-an-email"), sd, 400);
        // A contact that already belongs to an account is refused up front.
        call(otpRequest("EMAIL", null, "ob.super@example.com"), sd, 409);
    }

    @Test @Order(3)
    void mobileAndEmailAreBothVerified() throws Exception {
        // Different spellings of the same number are the same contact.
        assertThat(call(otpRequest("SMS", "98765 43210", "new.md@example.com"), sd, 200).at("/message").asText())
                .contains("••••••3210");
        assertThat(call(otpRequest("SMS", "+919876543210", null), sd, 429).at("/error/message").asText()).contains("seconds");
        String mobileCode = otps.codeFor("+919876543210");

        String wrong = mobileCode.equals("000000") ? "111111" : "000000";
        assertThat(call(otpVerify("SMS", "9876543210", null, wrong), sd, 400).at("/error/message").asText())
                .contains("4 attempts left");
        call(otpVerify("SMS", "+91 98765 43210", null, mobileCode), sd, 204);

        // After a page reload the wizard asks which contacts are still verified.
        JsonNode status = call(post(OTP + "status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mobile\":\"9876543210\",\"email\":\"new.md@example.com\"}"), sd, 200);
        assertThat(status.at("/mobileVerified").asBoolean()).isTrue();
        assertThat(status.at("/emailVerified").asBoolean()).isFalse();
        // Another user never sees this user's verifications.
        assertThat(call(post(OTP + "status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mobile\":\"9876543210\"}"), admin, 200).at("/mobileVerified").asBoolean()).isFalse();

        // Without the email code the application is refused.
        assertThat(call(submit(application("OB-MD-1", "MASTER_DISTRIBUTOR", sdId)), sd, 400).at("/error/message").asText())
                .contains("email verification");

        call(otpRequest("EMAIL", null, "New.MD@Example.com"), sd, 200);
        String emailCode = otps.codeFor("new.md@example.com");
        assertThat(otps.channelFor("new.md@example.com").name()).isEqualTo("EMAIL");
        call(otpVerify("EMAIL", null, "new.md@example.com", emailCode), sd, 204);
    }

    @Test @Order(4)
    void superDistributorSubmitsAndEveryoneIsNotified() throws Exception {
        JsonNode created = call(submit(application("OB-MD-1", "MASTER_DISTRIBUTOR", sdId)), sd, 201);
        assertThat(created.at("/accountCode").asText()).isEqualTo("OB-MD-1");
        assertThat(created.at("/status").asText()).isEqualTo("SUBMITTED");
        long newMdId = created.at("/distributorAccountId").asLong();
        assertThat(call(get("/api/v1/users/" + newMdId), sd, 200).at("/data/status").asText()).isEqualTo("PENDING_APPROVAL");

        JsonNode mine = call(get("/api/v1/notifications"), sd, 200).at("/data/items");
        assertThat(mine.toString()).contains("Application submitted").contains("OB-MD-1").contains("Master Distributor");
        JsonNode admins = call(get("/api/v1/notifications"), admin, 200).at("/data/items");
        assertThat(admins.toString()).contains("New application to review").contains("OB-MD-1");

        // The verification is used up: it can't be reused for a second application.
        assertThat(call(submit(application("OB-MD-2", "MASTER_DISTRIBUTOR", sdId)), sd, 400).at("/error/message").asText())
                .contains("mobile verification");
    }

    @Test @Order(5)
    void approvalActivatesAndWelcomesWithTheRightRole() throws Exception {
        JsonNode apps = call(get("/api/v1/onboarding/distributors/applications"), admin, 200).at("/data");
        long appId = -1;
        for (JsonNode a : apps) if ("OB-MD-1".equals(a.at("/accountCode").asText())) appId = a.at("/id").asLong();
        assertThat(appId).isPositive();
        call(post("/api/v1/onboarding/distributors/applications/" + appId + "/approve"), admin, 200);

        String md = TestLogin.login(mvc, json, otps, "new.md@example.com", initialPasswords.get("OB-MD-1"));
        JsonNode welcome = call(get("/api/v1/notifications"), md, 200).at("/data/items");
        assertThat(welcome.toString()).contains("Your Master Distributor account OB-MD-1 was approved");
        assertThat(call(get("/api/v1/notifications"), sd, 200).at("/data/items").toString()).contains("Application approved");
    }

    @Test @Order(6)
    void adminOnboardsASuperDistributorAndAnotherAdmin() throws Exception {
        verifyBoth(admin, "9123456780", "new.super@example.com");
        call(submit(application("OB-SD-2", "SUPER_DISTRIBUTOR", adminId, "9123456780", "new.super@example.com")), admin, 201);

        verifyBoth(admin, "9123456781", "second.admin@example.com");
        call(submit(application("OB-AD-2", "ADMIN", null, "9123456781", "second.admin@example.com")), admin, 201);

        // The admin is told its own submissions are waiting, but isn't asked to review them as a reviewer.
        JsonNode own = call(get("/api/v1/notifications?size=50"), admin, 200).at("/data/items");
        for (JsonNode n : own) {
            if (n.at("/body").asText().contains("OB-SD-2") || n.at("/body").asText().contains("OB-AD-2")) {
                assertThat(n.at("/title").asText()).isEqualTo("Application submitted");
            }
        }
        assertThat(own.toString()).contains("OB-SD-2").contains("OB-AD-2").contains("Platform Admin");
    }

    // ---------------------------------------------------------------- helpers

    private final java.util.Map<String, String> initialPasswords = new java.util.HashMap<>();

    private void verifyBoth(String token, String mobile, String email) throws Exception {
        call(otpRequest("SMS", mobile, email), token, 200);
        call(otpVerify("SMS", mobile, null, otps.codeFor("+91" + mobile)), token, 204);
        call(otpRequest("EMAIL", null, email), token, 200);
        call(otpVerify("EMAIL", null, email, otps.codeFor(email)), token, 204);
    }

    private MockHttpServletRequestBuilder otpRequest(String channel, String mobile, String email) {
        return post(OTP + "request").contentType(MediaType.APPLICATION_JSON).content(body(channel, mobile, email, null));
    }

    private MockHttpServletRequestBuilder otpVerify(String channel, String mobile, String email, String code) {
        return post(OTP + "verify").contentType(MediaType.APPLICATION_JSON).content(body(channel, mobile, email, code));
    }

    private static String body(String channel, String mobile, String email, String code) {
        StringBuilder b = new StringBuilder("{\"channel\":\"").append(channel).append('"');
        if (mobile != null) b.append(",\"mobile\":\"").append(mobile).append('"');
        if (email != null) b.append(",\"email\":\"").append(email).append('"');
        if (code != null) b.append(",\"code\":\"").append(code).append('"');
        return b.append('}').toString();
    }

    private String application(String code, String role, Long parentId) {
        return application(code, role, parentId, "9876543210", "new.md@example.com");
    }

    private String application(String code, String role, Long parentId, String mobile, String email) {
        return """
                {"role":"%s","parentId":%s,"accountCode":"%s","fullName":"Test %s","mobile":"%s","email":"%s",
                 "address":"1 Test Street","kycDocumentType":"PAN","kycLastFour":"1234","bankAccountHolder":"Test Holder",
                 "bankName":"Test Bank","bankIfsc":"TEST0000001","bankAccountLastFour":"4321","velocityPerTransaction":200000,
                 "velocityDaily":1000000,"commissionPayin":0,"commissionPayout":0.2,"commissionBillPayment":0.1,
                 "agreementVersion":"%s-V1"}""".formatted(role, parentId == null ? "null" : parentId.toString(), code, code,
                mobile, email, role.replace('_', '-'));
    }

    private MockHttpServletRequestBuilder submit(String requestJson) {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
        return multipart("/api/v1/onboarding/distributors")
                .file(new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE, requestJson.getBytes(StandardCharsets.UTF_8)))
                .file(new MockMultipartFile("photo", "photo.png", "image/png", png));
    }

    private JsonNode call(MockHttpServletRequestBuilder request, String token, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request.header("Authorization", "Bearer " + token)).andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as(body).isEqualTo(expectedStatus);
        JsonNode node = body.isEmpty() ? json.createObjectNode() : json.readTree(body);
        if (expectedStatus == 201 && node.has("initialPassword")) {
            initialPasswords.put(node.at("/accountCode").asText(), node.at("/initialPassword").asText());
        }
        return node;
    }
}
