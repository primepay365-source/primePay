package com.primepay.addfunds;

import com.primepay.admin.ServiceDefinition;
import com.primepay.admin.ServiceDefinitionRepository;
import com.primepay.audit.AuditService;
import com.primepay.commission.CommissionEngine;
import com.primepay.common.Money;
import com.primepay.common.error.BusinessException;
import com.primepay.common.error.ErrorCode;
import com.primepay.ledger.LedgerService;
import com.primepay.notification.NotificationService;
import com.primepay.transaction.FinancialTransaction;
import com.primepay.transaction.FinancialTransactionRepository;
import com.primepay.transaction.TransactionRecorder;
import com.primepay.transaction.TransactionView;
import com.primepay.transaction.TxnStatus;
import com.primepay.transaction.TxnType;
import com.primepay.user.AccountRole;
import com.primepay.user.AgentAccount;
import com.primepay.user.AgentAccountRepository;
import com.primepay.velocity.LimitService;
import com.primepay.wallet.Wallet;
import com.primepay.wallet.WalletService;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Add funds (pay-in) to the main wallet through a payment gateway:
 * choose gateway category → card type, holder, amount (within the category's limits) → payment mode
 * (card or UPI) → OTP for card / approval for UPI → SUCCESS credits amount minus the category charge.
 * A declined or abandoned attempt moves no money but is recorded for history.
 */
@Service
public class AddFundsService {
    private static final Set<String> NETWORKS = Set.of("VISA", "MASTERCARD", "RUPAY");
    private static final Duration SESSION_LIFETIME = Duration.ofMinutes(10);
    private static final int MAX_OTP_ATTEMPTS = 3;

    private final GatewayCategoryRepository categories;
    private final PaymentSessionRepository sessions;
    private final PaymentGateway gateway;
    private final AgentAccountRepository accounts;
    private final FinancialTransactionRepository transactions;
    private final WalletService walletService;
    private final LedgerService ledger;
    private final TransactionRecorder recorder;
    private final LimitService limits;
    private final ServiceDefinitionRepository services;
    private final PasswordEncoder encoder;
    private final NotificationService notifications;
    private final AuditService audit;
    private final CommissionEngine commission;
    private final boolean devOtp;
    private final SecureRandom random = new SecureRandom();

    public AddFundsService(GatewayCategoryRepository categories, PaymentSessionRepository sessions, PaymentGateway gateway,
                           AgentAccountRepository accounts, FinancialTransactionRepository transactions, WalletService walletService,
                           LedgerService ledger, TransactionRecorder recorder,
                           LimitService limits, ServiceDefinitionRepository services, PasswordEncoder encoder,
                           NotificationService notifications, AuditService audit, CommissionEngine commission,
                           @Value("${app.onboarding.otp.dev-mode:false}") boolean devOtp) {
        this.categories = categories;
        this.sessions = sessions;
        this.gateway = gateway;
        this.accounts = accounts;
        this.transactions = transactions;
        this.walletService = walletService;
        this.ledger = ledger;
        this.recorder = recorder;
        this.limits = limits;
        this.services = services;
        this.encoder = encoder;
        this.notifications = notifications;
        this.audit = audit;
        this.commission = commission;
        this.devOtp = devOtp;
    }

    public record CategoryView(Long id, String code, String name, BigDecimal minAmount, BigDecimal maxAmount, BigDecimal chargePercent, boolean enabled) {
    }

    public record SessionView(String sessionRef, String categoryCode, String categoryName, String cardNetwork, String cardHolder,
                              String cardLast4, String paymentMode, String upiMasked, BigDecimal amount, BigDecimal charge,
                              BigDecimal netAmount, String status, String failureReason, Long transactionId, String referenceNo,
                              OffsetDateTime expiresAt, String devOtp) {
    }

    /** One deduction from a top-up: the gateway, or a level above the loading account (PLATFORM = Platform Admin). */
    public record ChargeLine(String label, String levelRole, String accountCode, BigDecimal percent, BigDecimal amount) {
    }

    /** What happens to a top-up: the gateway charge, each upline level's margin, and what reaches the wallet. */
    public record Breakdown(BigDecimal amount, List<ChargeLine> lines, BigDecimal totalCharges, BigDecimal credited) {
    }

    /** Result of an instant test top-up: the generated transaction id/reference and the same charge breakdown. */
    public record InstantResult(Long transactionId, String referenceNo, BigDecimal amount, Breakdown breakdown) {
    }

    /**
     * Instant test top-up: adds dummy funds straight to the wallet with no gateway, card, UPI or OTP. It applies
     * exactly the same charges and commission split as a real top-up, records a transaction and ledger entries,
     * and distributes commission up the chain. For testing only — no real payment is taken.
     */
    @Transactional
    public InstantResult instantAdd(AgentAccount actor, String categoryCode, BigDecimal rawAmount) {
        AgentAccount retailer = requireRetailer(actor);
        Wallet wallet = walletService.lockOne(walletService.getOrCreate(retailer));
        services.requireEnabled(ServiceDefinition.ADD_FUNDS);
        GatewayCategory category = categories.findByCode(categoryCode).filter(GatewayCategory::isEnabled)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Choose a category."));
        BigDecimal amount = Money.of(rawAmount);
        if (amount.signum() <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter an amount greater than zero.");
        }
        if (amount.compareTo(category.getMinAmount()) < 0 || amount.compareTo(category.getMaxAmount()) > 0) {
            throw new BusinessException(ErrorCode.LIMIT_EXCEEDED, category.getName() + " allows " + Money.format(category.getMinAmount())
                    + " to " + Money.format(category.getMaxAmount()) + " per add.");
        }
        limits.check(retailer, ServiceDefinition.ADD_FUNDS, amount);
        Breakdown split = breakdown(retailer, category, amount);
        String ref = "TEST" + UUID.randomUUID().toString().replace("-", "").substring(0, 18).toUpperCase();
        FinancialTransaction txn = recorder.create(TxnType.ADD_FUNDS, ServiceDefinition.ADD_FUNDS, retailer.getId(), amount, split.totalCharges(),
                "ADDF-" + ref, TransactionRecorder.hash("ADDF", ref), "Instant test add funds " + ref);
        txn.setTargetAccountId(retailer.getId());
        txn.setPayoutMode("TEST");
        txn.setGatewayCategory(category.getCode());
        txn.setRemarks(category.getName() + " · instant test add · net " + split.credited().toPlainString());
        ledger.credit(wallet, txn, split.credited(), "ADD_FUNDS", "Instant test add funds (" + category.getName() + "), after "
                + Money.format(split.totalCharges()) + " charges and upline margins");
        recorder.move(txn, TxnStatus.SUCCESS, "Instant test add (no gateway)", retailer.getId());
        commission.distribute(txn, retailer, true); // same split as a real top-up: up the chain only
        audit.record(retailer, "ADD_FUNDS", "TRANSACTION", txn.getReferenceNo(),
                "instant amount=" + amount + " charge=" + split.totalCharges() + " net=" + split.credited());
        notifications.notify(retailer.getId(), NotificationService.MONEY, "Funds added",
                Money.format(split.credited()) + " was added to your main wallet (instant test). Ref " + txn.getReferenceNo() + ".",
                "/transactions/" + txn.getId());
        return new InstantResult(txn.getId(), txn.getReferenceNo(), amount, split);
    }

    /** Preview of the charges for this account, category and amount (no money moves). */
    @Transactional(readOnly = true)
    public Breakdown preview(AgentAccount actor, String categoryCode, BigDecimal rawAmount) {
        AgentAccount me = requireRetailer(actor);
        GatewayCategory category = categories.findByCode(categoryCode).filter(GatewayCategory::isEnabled)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Choose a gateway category."));
        return breakdown(me, category, Money.of(rawAmount));
    }

    /**
     * Gateway charge first, then the commission chain upwards: every level above the loading account keeps its
     * configured share (rule for ADD_FUNDS) and the Platform Admin keeps the platform share. The loading account
     * gets the rest; nothing moves to accounts below it.
     */
    private Breakdown breakdown(AgentAccount me, GatewayCategory category, BigDecimal amount) {
        List<ChargeLine> lines = new java.util.ArrayList<>();
        BigDecimal gw = category.chargeFor(amount);
        lines.add(new ChargeLine("Payment gateway (" + category.getName() + ")", "GATEWAY", null, category.getChargePercent(), gw));
        BigDecimal total = gw;
        for (CommissionEngine.Split sp : commission.uplineSplit(ServiceDefinition.ADD_FUNDS, amount, me)) {
            BigDecimal pct = amount.signum() == 0 ? BigDecimal.ZERO
                    : sp.amount().multiply(BigDecimal.valueOf(100)).divide(amount, 4, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
            String label = "PLATFORM".equals(sp.levelRole()) ? "Platform Admin" : levelLabel(sp.levelRole());
            lines.add(new ChargeLine(label, sp.levelRole(), sp.earner() == null ? null : sp.earner().getAccountCode(), pct, sp.amount()));
            total = total.add(sp.amount());
        }
        return new Breakdown(amount, lines, total, amount.subtract(total));
    }

    private static String levelLabel(String role) {
        return switch (role) {
            case "SUPER_DISTRIBUTOR" -> "Super Distributor";
            case "MASTER_DISTRIBUTOR" -> "Master Distributor";
            case "DISTRIBUTOR" -> "Distributor";
            default -> role;
        };
    }

    @Transactional(readOnly = true)
    public List<CategoryView> categories(boolean includeDisabled) {
        // QR and POS are collection channels with their own screens, not Add funds categories.
        return categories.findAllByOrderByIdAsc().stream().filter(c -> !"QR".equals(c.getCode()) && !"POS".equals(c.getCode()))
                .filter(c -> includeDisabled || c.isEnabled()).map(AddFundsService::view).toList();
    }

    // -------------------------------------------- Pay-in collection channels (QR, POS): simulated, net credited

    public record ChannelInfo(String terminalId, BigDecimal chargePercent, BigDecimal minAmount, BigDecimal maxAmount, boolean enabled) {
    }

    /** The agent's channel terminal id and the current charge/limits, for a collection screen (QR, POS). */
    @Transactional(readOnly = true)
    public ChannelInfo channelInfo(AgentAccount actor, String channelCode) {
        AgentAccount me = requireRetailer(actor);
        GatewayCategory c = categories.findByCode(channelCode)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "This collection channel is not configured."));
        return new ChannelInfo(me.getAccountCode(), c.getChargePercent(), c.getMinAmount(), c.getMaxAmount(), c.isEnabled());
    }

    /**
     * Record a simulated pay-in collection (QR scan or POS card swipe): the net (amount minus the channel charge and
     * upline margins) is credited straight to the main wallet, with commission up the chain, exactly like a card
     * pay-in. No real payment is captured. cardNetwork/cardLast4 are for POS; null for QR.
     */
    @Transactional
    public InstantResult collect(AgentAccount actor, String channelCode, BigDecimal rawAmount, String customerName,
                                 String mobile, String cardNetwork, String cardLast4, String utr) {
        AgentAccount retailer = requireRetailer(actor);
        Wallet wallet = walletService.lockOne(walletService.getOrCreate(retailer));
        GatewayCategory category = categories.findByCode(channelCode).filter(GatewayCategory::isEnabled)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "This collection channel is not available."));
        BigDecimal amount = Money.of(rawAmount);
        if (amount.signum() <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter an amount greater than zero.");
        }
        if (amount.compareTo(category.getMinAmount()) < 0 || amount.compareTo(category.getMaxAmount()) > 0) {
            throw new BusinessException(ErrorCode.LIMIT_EXCEEDED, category.getName() + " allows " + Money.format(category.getMinAmount())
                    + " to " + Money.format(category.getMaxAmount()) + " per collection.");
        }
        if (customerName == null || customerName.trim().length() < 2) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter the customer's name.");
        }
        limits.check(retailer, ServiceDefinition.ADD_FUNDS, amount);
        Breakdown split = breakdown(retailer, category, amount);
        String ref = channelCode + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
        FinancialTransaction txn = recorder.create(TxnType.ADD_FUNDS, ServiceDefinition.ADD_FUNDS, retailer.getId(), amount, split.totalCharges(),
                channelCode + "-" + ref, TransactionRecorder.hash(channelCode, ref), category.getName() + " " + ref);
        txn.setTargetAccountId(retailer.getId());
        txn.setPayoutMode(channelCode);
        txn.setGatewayCategory(channelCode);
        txn.setCustomerName(customerName.trim());
        if (mobile != null && !mobile.isBlank()) {
            txn.setCustomerMobileMasked(maskMobile(mobile));
        }
        if (cardNetwork != null && !cardNetwork.isBlank()) {
            txn.setCardNetwork(cardNetwork);
        }
        if (cardLast4 != null && !cardLast4.isBlank()) {
            txn.setCardLast4(cardLast4);
        }
        if (utr != null && !utr.isBlank()) {
            txn.setExternalRef(utr.trim());
        }
        txn.setRemarks(category.getName() + " from " + customerName.trim() + " · net " + split.credited().toPlainString());
        ledger.credit(wallet, txn, split.credited(), channelCode + "_COLLECTION", category.getName() + ", after "
                + Money.format(split.totalCharges()) + " charge and upline margins");
        recorder.move(txn, TxnStatus.SUCCESS, category.getName() + " (simulated)", retailer.getId());
        commission.distribute(txn, retailer, true);
        audit.record(retailer, channelCode + "_COLLECT", "TRANSACTION", txn.getReferenceNo(),
                "amount=" + amount + " charge=" + split.totalCharges() + " net=" + split.credited());
        notifications.notify(retailer.getId(), NotificationService.MONEY, category.getName() + " received",
                Money.format(split.credited()) + " from " + customerName.trim() + " was added to your main wallet. Ref " + txn.getReferenceNo() + ".",
                "/transactions/" + txn.getId());
        return new InstantResult(txn.getId(), txn.getReferenceNo(), amount, split);
    }

    /** The agent's recent collections for a channel (QR or POS). */
    @Transactional(readOnly = true)
    public List<TransactionView> channelHistory(AgentAccount actor, String channelCode) {
        AgentAccount me = requireRetailer(actor);
        return transactions.findTop100ByInitiatorAccountIdAndGatewayCategoryOrderByIdDesc(me.getId(), channelCode).stream()
                .map(t -> TransactionView.of(t, accounts)).toList();
    }

    private static String maskMobile(String mobile) {
        String digits = mobile.replaceAll("\\D", "");
        return digits.length() < 4 ? "••••" : "••••••" + digits.substring(digits.length() - 4);
    }

    @Transactional
    public CategoryView updateCategory(AgentAccount admin, Long id, BigDecimal min, BigDecimal max, BigDecimal chargePercent, boolean enabled) {
        if (admin.getRole() != AccountRole.ADMIN) throw new BusinessException(ErrorCode.ACCESS_DENIED, "Only a Platform Admin can change gateway categories.");
        if (max.compareTo(min) < 0) throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Maximum must be at least the minimum.");
        if (chargePercent.signum() < 0 || chargePercent.compareTo(BigDecimal.TEN) > 0) throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Charge must be between 0% and 10%.");
        GatewayCategory c = categories.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Category not found."));
        c.setMinAmount(Money.of(min));
        c.setMaxAmount(Money.of(max));
        c.setChargePercent(chargePercent);
        c.setEnabled(enabled);
        audit.record(admin, "GATEWAY_CATEGORY_UPDATE", "GATEWAY_CATEGORY", c.getCode(), "min=" + min + " max=" + max + " charge%=" + chargePercent + " enabled=" + enabled);
        return view(c);
    }

    /** Step 1: category, card type, card holder and amount. Returns the charge and the amount that will reach the wallet. */
    @Transactional
    public SessionView start(AgentAccount actor, String categoryCode, String cardNetwork, String cardHolder, BigDecimal rawAmount) {
        AgentAccount retailer = requireRetailer(actor);
        services.requireEnabled(ServiceDefinition.ADD_FUNDS);
        GatewayCategory category = categories.findByCode(categoryCode).filter(GatewayCategory::isEnabled)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Choose a gateway category."));
        if (!NETWORKS.contains(cardNetwork)) throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Card type must be Visa, Mastercard or RuPay.");
        BigDecimal amount = Money.of(rawAmount);
        if (amount.compareTo(category.getMinAmount()) < 0 || amount.compareTo(category.getMaxAmount()) > 0) {
            throw new BusinessException(ErrorCode.LIMIT_EXCEEDED, category.getName() + " allows " + Money.format(category.getMinAmount())
                    + " to " + Money.format(category.getMaxAmount()) + " per payment.");
        }
        BigDecimal charge = breakdown(retailer, category, amount).totalCharges();
        PaymentSession session = sessions.save(new PaymentSession("PS" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(),
                retailer.getId(), category.getCode(), cardNetwork, cardHolder.trim(), amount, charge, OffsetDateTime.now().plus(SESSION_LIFETIME)));
        return view(session, category, null, null);
    }

    /**
     * Step 2: payment mode on the (simulated) gateway page. CARD sends an OTP to the cardholder;
     * UPI sends a collect request to approve in the UPI app.
     */
    @Transactional
    public SessionView choosePaymentMode(AgentAccount actor, String sessionRef, String mode, String cardLast4, String upiId) {
        PaymentSession s = requireOpen(actor, sessionRef);
        String plainOtp = null;
        if ("CARD".equals(mode)) {
            if (cardLast4 == null || !cardLast4.matches("[0-9]{4}")) throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Card details are incomplete.");
            s.setPaymentMode("CARD");
            s.setCardLast4(cardLast4);
            plainOtp = String.format("%06d", random.nextInt(1_000_000));
            s.setOtpHash(encoder.encode(plainOtp));
            s.setOtpAttempts(0);
            s.setStatus("OTP_SENT");
        } else if ("UPI".equals(mode)) {
            if (upiId == null || !upiId.matches("[A-Za-z0-9._-]{2,64}@[A-Za-z]{2,32}")) throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter a valid UPI ID, e.g. name@bank.");
            s.setPaymentMode("UPI");
            s.setUpiMasked(maskUpi(upiId));
            s.setStatus("AWAITING_UPI");
        } else {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Payment mode must be CARD or UPI.");
        }
        return view(s, categories.findByCode(s.getCategoryCode()).orElseThrow(), null, devOtp ? plainOtp : null);
    }

    /** Step 3: OTP (card) or UPI approval → gateway result → wallet credit on success. Safe to call again. */
    @Transactional(noRollbackFor = BusinessException.class)
    public SessionView complete(AgentAccount actor, String sessionRef, String otp, String upiId) {
        AgentAccount retailer = requireRetailer(actor);
        // Lock the wallet before reading the session so two concurrent completions cannot both credit.
        Wallet wallet = walletService.lockOne(walletService.getOrCreate(retailer));
        PaymentSession s = sessions.findBySessionRef(sessionRef).filter(x -> x.getAccountId().equals(retailer.getId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Payment not found."));
        GatewayCategory category = categories.findByCode(s.getCategoryCode()).orElseThrow();
        if ("SUCCESS".equals(s.getStatus()) || "FAILED".equals(s.getStatus())) {
            return view(s, category, reference(s), null);
        }
        if (!s.isOpen()) {
            s.setStatus("EXPIRED");
            throw new BusinessException(ErrorCode.INVALID_STATE, "This payment session expired. Start again.");
        }
        if ("OTP_SENT".equals(s.getStatus())) {
            if (otp == null || !encoder.matches(otp, s.getOtpHash())) {
                s.setOtpAttempts(s.getOtpAttempts() + 1);
                if (s.getOtpAttempts() >= MAX_OTP_ATTEMPTS) {
                    fail(retailer, s, "Too many wrong OTPs");
                    return view(s, category, reference(s), null);
                }
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "The OTP is incorrect. " + (MAX_OTP_ATTEMPTS - s.getOtpAttempts()) + " attempts left.");
            }
        } else if (!"AWAITING_UPI".equals(s.getStatus())) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "Choose a payment mode first.");
        }

        // Limits are checked before the gateway is asked to charge, so a refused top-up never charges the card.
        limits.check(retailer, ServiceDefinition.ADD_FUNDS, s.getAmount());
        PaymentGateway.Charge result = gateway.charge(s.getSessionRef(), s.getPaymentMode(), s.getCardNetwork(), s.getCardLast4(), upiId, s.getAmount());
        s.setGatewayRef(result.gatewayRef());
        if (!result.success()) {
            fail(retailer, s, result.reason());
            return view(s, category, reference(s), null);
        }

        // Charges are settled at today's rule: gateway charge plus each upline level's margin.
        Breakdown split = breakdown(retailer, category, s.getAmount());
        s.setCharge(split.totalCharges());
        s.setNetAmount(split.credited());
        FinancialTransaction txn = newTxn(retailer, s, category);
        ledger.credit(wallet, txn, s.getNetAmount(), "ADD_FUNDS", "Add funds via " + category.getName() + " gateway (" + describe(s) + "), after "
                + Money.format(s.getCharge()) + " gateway charge and upline margins");
        recorder.move(txn, TxnStatus.SUCCESS, "Gateway approved · ref " + result.gatewayRef(), retailer.getId());
        // The margins go up the chain only: every level above the loading account, and the platform share.
        commission.distribute(txn, retailer, true);
        s.setStatus("SUCCESS");
        s.setTransactionId(txn.getId());
        s.setOtpHash(null);
        audit.record(retailer, "ADD_FUNDS", "TRANSACTION", txn.getReferenceNo(), "amount=" + s.getAmount() + " charge=" + s.getCharge() + " net=" + s.getNetAmount());
        notifications.notify(retailer.getId(), NotificationService.MONEY, "Funds added",
                Money.format(s.getNetAmount()) + " was added to your main wallet (" + Money.format(s.getAmount()) + " paid, "
                        + Money.format(s.getCharge()) + " charge). Ref " + txn.getReferenceNo() + ".", "/transactions/" + txn.getId());
        return view(s, category, txn.getReferenceNo(), null);
    }

    private void fail(AgentAccount retailer, PaymentSession s, String reason) {
        GatewayCategory category = categories.findByCode(s.getCategoryCode()).orElseThrow();
        FinancialTransaction txn = newTxn(retailer, s, category);
        txn.setFailureReason(reason);
        recorder.move(txn, TxnStatus.FAILED, reason + "; nothing was added to the wallet", retailer.getId());
        s.setStatus("FAILED");
        s.setFailureReason(reason);
        s.setTransactionId(txn.getId());
        s.setOtpHash(null);
        audit.record(retailer, "ADD_FUNDS", "TRANSACTION", txn.getReferenceNo(), "declined: " + reason, AuditService.FAILED);
        notifications.notify(retailer.getId(), NotificationService.MONEY, "Add funds failed",
                Money.format(s.getAmount()) + " was not added: " + reason + ". Your card or UPI account was not charged.", "/transactions/" + txn.getId());
    }

    private FinancialTransaction newTxn(AgentAccount retailer, PaymentSession s, GatewayCategory category) {
        FinancialTransaction txn = recorder.create(TxnType.ADD_FUNDS, ServiceDefinition.ADD_FUNDS, retailer.getId(), s.getAmount(), s.getCharge(),
                "ADDF-" + s.getSessionRef(), TransactionRecorder.hash("ADDF", s.getSessionRef()), "Gateway payment " + s.getSessionRef());
        txn.setTargetAccountId(retailer.getId());
        txn.setPayoutMode(s.getPaymentMode());
        txn.setCardNetwork(s.getCardNetwork());
        txn.setCardLast4(s.getCardLast4());
        txn.setGatewayCategory(category.getCode());
        txn.setCustomerName(s.getCardHolder());
        txn.setExternalRef(s.getGatewayRef());
        txn.setRemarks(category.getName() + " gateway · " + describe(s) + " · net " + s.getNetAmount().toPlainString());
        return txn;
    }

    private String reference(PaymentSession s) {
        return s.getTransactionId() == null ? null : recorderReference(s.getTransactionId());
    }

    private String recorderReference(Long txnId) {
        return recorder.referenceOf(txnId);
    }

    private PaymentSession requireOpen(AgentAccount actor, String ref) {
        AgentAccount retailer = requireRetailer(actor);
        PaymentSession s = sessions.findBySessionRef(ref).filter(x -> x.getAccountId().equals(retailer.getId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Payment not found."));
        if (!s.isOpen()) throw new BusinessException(ErrorCode.INVALID_STATE, "This payment session is closed or expired. Start again.");
        return s;
    }

    private AgentAccount requireRetailer(AgentAccount actor) {
        AgentAccount account = accounts.findById(actor.getId()).orElseThrow();
        if (account.getRole() == AccountRole.ADMIN) throw new BusinessException(ErrorCode.ACCESS_DENIED, "Platform Admins don't do business.");
        if (!account.isActive()) throw new BusinessException(ErrorCode.ACCOUNT_INACTIVE, "Your account is not active.");
        return account;
    }

    private static String describe(PaymentSession s) {
        return "UPI".equals(s.getPaymentMode()) ? "UPI " + s.getUpiMasked() : s.getCardNetwork() + " card ••" + s.getCardLast4();
    }

    static String maskUpi(String upi) {
        int at = upi.indexOf('@');
        String name = upi.substring(0, at);
        return (name.length() <= 2 ? name.charAt(0) + "•" : name.substring(0, 2) + "•••") + upi.substring(at);
    }

    private static CategoryView view(GatewayCategory c) {
        return new CategoryView(c.getId(), c.getCode(), c.getName(), c.getMinAmount(), c.getMaxAmount(), c.getChargePercent(), c.isEnabled());
    }

    private static SessionView view(PaymentSession s, GatewayCategory c, String referenceNo, String devOtp) {
        return new SessionView(s.getSessionRef(), c.getCode(), c.getName(), s.getCardNetwork(), s.getCardHolder(), s.getCardLast4(),
                s.getPaymentMode(), s.getUpiMasked(), s.getAmount(), s.getCharge(), s.getNetAmount(), s.getStatus(), s.getFailureReason(),
                s.getTransactionId(), referenceNo, s.getExpiresAt(), devOtp);
    }
}
