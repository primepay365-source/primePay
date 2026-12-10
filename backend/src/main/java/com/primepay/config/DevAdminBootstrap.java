package com.primepay.config;

import com.primepay.entity.AccountUser;
import com.primepay.entity.AgentAccount;
import com.primepay.entity.FinancialTransaction;
import com.primepay.model.AccountRole;
import com.primepay.model.CreateAccountRequest;
import com.primepay.repository.AccountUserRepository;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.service.AddFundsService;
import com.primepay.service.BeneficiaryService;
import com.primepay.service.BillPaymentService;
import com.primepay.service.FundRequestService;
import com.primepay.service.ReversalService;
import com.primepay.service.TransferService;
import com.primepay.service.UserService;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * DEVELOPMENT ONLY. Creates fictional test accounts for all five roles (plus a second admin for
 * maker-checker approvals) and a little simulated activity, by calling the same services the API uses, so
 * every screen has real data. Passwords are generated per start and printed once to the log, unless
 * DEV_ADMIN_PASSWORD / DEV_SEED_PASSWORD are set. Runs only when app.dev.bootstrap.enabled=true.
 */
@Component
@ConditionalOnProperty(name = "app.dev.bootstrap.enabled", havingValue = "true")
public class DevAdminBootstrap implements ApplicationRunner {
    private static final Logger logger = LoggerFactory.getLogger(DevAdminBootstrap.class);
    private static final String ACCOUNT_CODE = "LOCAL-ADMIN-001";
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final String SYMBOLS = "@#%&*!";

    private final AgentAccountRepository accounts;
    private final AccountUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final UserService userService;
    private final TransferService transfers;
    private final AddFundsService addFunds;
    private final BeneficiaryService beneficiaries;
    private final BillPaymentService bills;
    private final FundRequestService fundRequests;
    private final ReversalService reversals;
    private final TransactionTemplate tx;
    private final String username;
    private final String configuredPassword;
    private final String seedPassword;
    private final boolean seedSampleData;

    public DevAdminBootstrap(
            AgentAccountRepository accounts,
            AccountUserRepository users,
            PasswordEncoder passwordEncoder,
            UserService userService,
            TransferService transfers,
            AddFundsService addFunds,
            BeneficiaryService beneficiaries,
            BillPaymentService bills,
            FundRequestService fundRequests,
            ReversalService reversals,
            TransactionTemplate tx,
            @Value("${app.dev.bootstrap.username:admin@primepay.local}") String username,
            @Value("${app.dev.bootstrap.password:}") String configuredPassword,
            @Value("${app.dev.seed.password:}") String seedPassword,
            @Value("${app.dev.seed.sample-data:true}") boolean seedSampleData) {
        this.accounts = accounts;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.userService = userService;
        this.transfers = transfers;
        this.addFunds = addFunds;
        this.beneficiaries = beneficiaries;
        this.bills = bills;
        this.fundRequests = fundRequests;
        this.reversals = reversals;
        this.tx = tx;
        this.username = username.trim().toLowerCase(Locale.ROOT);
        this.configuredPassword = configuredPassword;
        this.seedPassword = seedPassword;
        this.seedSampleData = seedSampleData;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> printed = new ArrayList<>();
        AgentAccount admin = tx.execute(status -> ensureAdmin(ACCOUNT_CODE, "Development Admin", username, configuredPassword, printed));
        tx.executeWithoutResult(status -> ensureAdmin("LOCAL-ADMIN-002", "Second Admin (checker)", "admin2@primepay.local", seedPassword, printed));

        if (seedSampleData && accounts.findByAccountCode("PP-SD-1001").isEmpty()) {
            // Branch A: Super 1 -> Master 1 -> two Distributors, each with Retailers.
            AgentAccount sd1 = create(admin, "PP-SD-1001", "Rohan Mehta", AccountRole.SUPER_DISTRIBUTOR, "super@primepay.local", "Mehta Payments", printed);
            AgentAccount md1 = create(sd1, "PP-MD-2014", "Meera Iyer", AccountRole.MASTER_DISTRIBUTOR, "master@primepay.local", "Shree Ganesh Traders", printed);
            AgentAccount dt1 = create(md1, "PP-DT-3307", "Arjun Rao", AccountRole.DISTRIBUTOR, "distributor@primepay.local", "Om Sai Distributors", printed);
            AgentAccount rt1 = create(dt1, "PP-RT-48210", "Priya Nair", AccountRole.RETAILER, "retailer@primepay.local", "City Mobile Point", printed);
            AgentAccount rt2 = create(dt1, "PP-RT-48177", "Vikram Singh", AccountRole.RETAILER, "retailer2@primepay.local", "Lakshmi Kirana", printed);
            AgentAccount dt2 = create(md1, "PP-DT-3308", "Sana Khan", AccountRole.DISTRIBUTOR, "distributor2@primepay.local", "Khan Digital Services", printed);
            AgentAccount rt3 = create(dt2, "PP-RT-48301", "Deepak Verma", AccountRole.RETAILER, "retailer3@primepay.local", "Verma Mobile World", printed);
            create(dt2, "PP-RT-48302", "Anjali Gupta", AccountRole.RETAILER, "retailer4@primepay.local", "Gupta Communications", printed);
            // Branch B: Super 2 -> Master 2 -> two Distributors, each with Retailers.
            AgentAccount sd2 = create(admin, "PP-SD-1002", "Kavya Reddy", AccountRole.SUPER_DISTRIBUTOR, "super2@primepay.local", "Reddy Fintech", printed);
            AgentAccount md2 = create(sd2, "PP-MD-2015", "Rahul Nair", AccountRole.MASTER_DISTRIBUTOR, "master2@primepay.local", "Nair Traders", printed);
            AgentAccount dt3 = create(md2, "PP-DT-3309", "Imran Qureshi", AccountRole.DISTRIBUTOR, "distributor3@primepay.local", "Qureshi Enterprises", printed);
            create(dt3, "PP-RT-48303", "Pooja Shah", AccountRole.RETAILER, "retailer5@primepay.local", "Shah Recharge Point", printed);
            create(dt3, "PP-RT-48304", "Karthik Menon", AccountRole.RETAILER, "retailer6@primepay.local", "Menon Mobiles", printed);
            AgentAccount dt4 = create(md2, "PP-DT-3310", "Neha Joshi", AccountRole.DISTRIBUTOR, "distributor4@primepay.local", "Joshi Agencies", printed);
            create(dt4, "PP-RT-48305", "Suresh Iyer", AccountRole.RETAILER, "retailer7@primepay.local", "Iyer Stores", printed);
            create(dt4, "PP-RT-48306", "Divya Pillai", AccountRole.RETAILER, "retailer8@primepay.local", "Pillai Telecom", printed);
            seedActivity(admin, sd1, md1, dt1, rt1, rt2, dt2, rt3);
        }

        logger.warn("""

                ==================== DEV ONLY: test logins (fictional data, simulated money) ====================
                {}
                ==================================================================================================""",
                String.join("\n", printed));
        printed.forEach(line -> logger.warn("DEV ONLY: {}", line));
    }

    private AgentAccount ensureAdmin(String code, String name, String login, String fixedPassword, List<String> printed) {
        String password = blank(fixedPassword) ? generatePassword() : fixedPassword;
        AgentAccount admin = accounts.findByAccountCode(code)
                .orElseGet(() -> accounts.save(new AgentAccount(code, name, AccountRole.ADMIN, null)));
        AccountUser user = users.findByUsername(login).orElse(null);
        if (admin.getEmail() == null && login.contains("@")) {
            userService.assignContacts(admin, login, demoMobile(code));
        }
        if (user == null) {
            users.save(new AccountUser(login, passwordEncoder.encode(password), admin));
        } else {
            user.updatePassword(passwordEncoder.encode(password));
        }
        printed.add(String.format("%-20s username='%s' password='%s'", "Platform Admin", login, blank(fixedPassword) ? password : "(from environment)"));
        return admin;
    }

    private AgentAccount create(AgentAccount parent, String code, String name, AccountRole role, String login, String business, List<String> printed) {
        String password = blank(seedPassword) ? generatePassword() : seedPassword;
        var row = userService.create(parent, new CreateAccountRequest(code, name, role, parent.getId(), login, password),
                login, demoMobile(code),
                business, "Sample address, India", false); // fictional addresses: no welcome email
        printed.add(String.format("%-20s username='%s' password='%s'", role.name(), login, blank(seedPassword) ? password : "(from environment)"));
        return accounts.findById(row.id()).orElseThrow();
    }

    /**
     * A spread of real activity through the real services so every screen and report has data: loads, gateway
     * top-ups down the chain, payouts (incl. a declined one), bill payments across categories, recharges (one
     * pending), peer fund requests (one approved, one open), a direct transfer, and an admin reversal.
     */
    private void seedActivity(AgentAccount admin, AgentAccount sd1, AgentAccount md1, AgentAccount dt1,
                              AgentAccount rt1, AgentAccount rt2, AgentAccount dt2, AgentAccount rt3) {
        // Every step is wrapped individually so one failure (e.g. a limit hit) never blocks the rest — in
        // particular, a failed top-up up the chain must not leave the retailers below it unfunded.
        // Top-up amounts stay within the gateway category's per-payment cap (Education: ₹100 – ₹200,000).
        safe("load-sd1-neft", () -> transfers.requestLoad(sd1, new BigDecimal("1000000.00"), "NEFT", "SEEDUTR0001", key()));
        safe("load-sd1-rtgs", () -> transfers.requestLoad(sd1, new BigDecimal("250000.00"), "RTGS", "SEEDUTR0002", key()));
        safe("topup-md1", () -> topUp(md1, new BigDecimal("180000.00")));
        safe("topup-dt1", () -> topUp(dt1, new BigDecimal("120000.00")));
        safe("topup-dt2", () -> topUp(dt2, new BigDecimal("100000.00")));
        safe("topup-rt1", () -> topUp(rt1, new BigDecimal("50000.00")));
        safe("topup-rt2", () -> topUp(rt2, new BigDecimal("40000.00")));
        safe("topup-rt3", () -> topUp(rt3, new BigDecimal("30000.00")));

        // Saved bank accounts (verified by the simulated bank), then withdrawals (a/c ending 0000 is declined).
        // Each beneficiary + its withdrawal is its own step so a decline doesn't skip the others.
        safe("payout-suresh", () -> {
            Long suresh = beneficiaries.add(rt1, "123456784410", "SBIN0001234", "Suresh Kumar").beneficiary().id();
            beneficiaries.withdraw(rt1, suresh, new BigDecimal("5000.00"), "IMPS", key());
        });
        safe("payout-anita", () -> {
            Long anita = beneficiaries.add(rt1, "998877660921", "FDRL0001234", "Anita George").beneficiary().id();
            beneficiaries.withdraw(rt1, anita, new BigDecimal("12000.00"), "NEFT", key());
        });
        safe("payout-joseph", () -> {
            Long joseph = beneficiaries.add(rt1, "445566770000", "CNRB0001234", "Joseph Mathew").beneficiary().id();
            beneficiaries.withdraw(rt1, joseph, new BigDecimal("3200.00"), "IMPS", key());
        });

        // Bill payments: a credit card bill and an electricity bill (by consumer number).
        safe("bill-creditcard", () -> {
            Long hdfc = bills.billers("CREDIT_CARD").get(0).id();
            bills.pay(rt1, bills.fetch(rt1, hdfc, "4321", "9876543210").fetchRef(), new BigDecimal("2500.00"), key());
        });
        safe("bill-electricity", () -> {
            Long power = billerIdByCode(bills.billers("ELECTRICITY"), "EL-TSSPDCL");
            if (power != null) {
                bills.pay(rt2, bills.fetchByConsumer(rt2, power, "100000001").fetchRef(), new BigDecimal("1450.00"), key());
            }
        });

        // Recharges: one success, one left PENDING (awaiting operator confirmation).
        safe("recharge-rt1", () -> {
            Long airtel = firstRechargeBiller("MOBILE_PREPAID");
            if (airtel != null) bills.rechargePay(rt1, airtel, "9000000011", new BigDecimal("239.00"), key());
        });
        safe("recharge-rt3", () -> {
            Long airtel = firstRechargeBiller("MOBILE_PREPAID");
            if (airtel != null) bills.rechargePay(rt3, airtel, "9000000013", new BigDecimal("299.00"), key());
        });

        // Peer fund requests: one approved (money moves), one left OPEN for the approver to action.
        safe("fund-request-approved", () -> {
            FundRequestService.FundRequestView approved = fundRequests.create(rt1, new BigDecimal("5000.00"), "Float for the day");
            fundRequests.approve(dt1, approved.id());
        });
        safe("fund-request-open", () -> fundRequests.create(rt3, new BigDecimal("3000.00"), "Need working balance"));

        // A direct parent -> child transfer, and a second transfer reversed by the admin (demo of a reversal).
        safe("transfer-dt1-rt2", () -> transfers.transferToChild(dt1, rt2.getId(), new BigDecimal("2000.00"), key()));
        safe("transfer-and-reversal", () -> {
            FinancialTransaction toReverse = transfers.transferToChild(dt2, rt3.getId(), new BigDecimal("1500.00"), key());
            reversals.reverse(admin, toReverse.getId(), "Seed: demonstrating a reversal");
        });
    }

    private void safe(String step, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            logger.warn("DEV ONLY: seed step '{}' skipped: {}", step, e.getMessage());
        }
    }

    private Long billerIdByCode(List<BillPaymentService.BillerView> list, String code) {
        return list.stream().filter(b -> code.equals(b.code())).map(BillPaymentService.BillerView::id).findFirst().orElse(null);
    }

    private Long firstRechargeBiller(String category) {
        List<BillPaymentService.BillerView> list = bills.rechargeBillers(category);
        return list.isEmpty() ? null : list.get(0).id();
    }

    private void topUp(AgentAccount account, BigDecimal amount) {
        String ref = addFunds.start(account, "EDU", "VISA", account.getDisplayName(), amount).sessionRef();
        addFunds.choosePaymentMode(account, ref, "UPI", null, "seed.topup@okbank");
        addFunds.complete(account, ref, null, "seed.topup@okbank");
    }

    /** A valid, unique, fictional Indian mobile per demo account (+919XXXXXXXXX), stable across restarts. */
    private static String demoMobile(String code) {
        return "+919" + String.format("%09d", Math.floorMod(code.hashCode(), 1_000_000_000));
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    static String generatePassword() {
        SecureRandom random = new SecureRandom();
        StringBuilder password = new StringBuilder();
        for (int i = 0; i < 14; i++) {
            password.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        password.insert(random.nextInt(password.length()), SYMBOLS.charAt(random.nextInt(SYMBOLS.length())));
        password.insert(random.nextInt(password.length()), (char) ('2' + random.nextInt(8)));
        return password.toString();
    }
}
