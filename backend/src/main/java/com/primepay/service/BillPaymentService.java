package com.primepay.service;

import com.primepay.entity.AgentAccount;
import com.primepay.entity.BillFetch;
import com.primepay.entity.BillTestRecord;
import com.primepay.entity.Biller;
import com.primepay.entity.FinancialTransaction;
import com.primepay.entity.ServiceDefinition;
import com.primepay.entity.Wallet;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountRole;
import com.primepay.model.TxnStatus;
import com.primepay.model.TxnType;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.BillFetchRepository;
import com.primepay.repository.BillTestRecordRepository;
import com.primepay.repository.BillerRepository;
import com.primepay.repository.FinancialTransactionRepository;
import com.primepay.repository.ServiceDefinitionRepository;
import com.primepay.util.Money;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Credit card bill payment from the main wallet: fetch bill → pay → SUCCESS / FAILED / PENDING.
 * Amount + charge are debited when the payment is sent; a FAILED result refunds both with a ledger entry;
 * PENDING stays debited until a status recheck settles it. Commission is paid only on SUCCESS.
 */
@Service
public class BillPaymentService {
    private static final java.time.Duration FETCH_VALIDITY = java.time.Duration.ofMinutes(15);

    private final BillerRepository billers;
    private final BillFetchRepository fetches;
    private final BillTestRecordRepository testRecords;
    private final BillPaymentProvider provider;
    private final AgentAccountRepository accounts;
    private final WalletService walletService;
    private final LedgerService ledger;
    private final TransactionRecorder recorder;
    private final FinancialTransactionRepository transactions;
    private final LimitService limits;
    private final ServiceDefinitionRepository services;
    private final CommissionEngine commission;
    private final NotificationService notifications;
    private final AuditService audit;

    public BillPaymentService(BillerRepository billers, BillFetchRepository fetches, BillTestRecordRepository testRecords,
                              BillPaymentProvider provider,
                              AgentAccountRepository accounts, WalletService walletService, LedgerService ledger,
                              TransactionRecorder recorder, FinancialTransactionRepository transactions, LimitService limits,
                              ServiceDefinitionRepository services, CommissionEngine commission, NotificationService notifications,
                              AuditService audit) {
        this.billers = billers;
        this.fetches = fetches;
        this.testRecords = testRecords;
        this.provider = provider;
        this.accounts = accounts;
        this.walletService = walletService;
        this.ledger = ledger;
        this.recorder = recorder;
        this.transactions = transactions;
        this.limits = limits;
        this.services = services;
        this.commission = commission;
        this.notifications = notifications;
        this.audit = audit;
    }

    public record BillerView(Long id, String category, String code, String name, boolean enabled,
                             String customerFieldLabel, String customerFieldHint, BigDecimal feeAmount) {
    }

    public record CategoryView(String code, String name) {
    }

    public record FetchedBillView(String fetchRef, Long billerId, String billerName, String cardLast4, String mobileMasked,
                                  String consumerNumber, String customerName, BigDecimal totalDue, BigDecimal minimumDue,
                                  java.time.LocalDate dueDate, BigDecimal charge, OffsetDateTime expiresAt) {
    }

    /** Distinct enabled bill-payment categories (service_type = BILL), for the category picker. */
    @Transactional(readOnly = true)
    public List<CategoryView> categories() {
        return billers.findDistinctEnabledCategoriesByServiceType("BILL").stream().map(c -> new CategoryView(c, categoryLabel(c))).toList();
    }

    @Transactional(readOnly = true)
    public List<BillerView> billers(String category) {
        return billers.findByCategoryAndServiceTypeAndEnabledTrueOrderByNameAsc(category, "BILL").stream()
                .map(b -> new BillerView(b.getId(), b.getCategory(), b.getBillerCode(), b.getName(), b.isEnabled(),
                        b.getCustomerFieldLabel(), b.getCustomerFieldHint(), b.getFeeAmount())).toList();
    }

    /** Distinct enabled recharge categories (service_type = RECHARGE: prepaid mobile, DTH, data card). */
    @Transactional(readOnly = true)
    public List<CategoryView> rechargeCategories() {
        return billers.findDistinctEnabledCategoriesByServiceType("RECHARGE").stream().map(c -> new CategoryView(c, categoryLabel(c))).toList();
    }

    @Transactional(readOnly = true)
    public List<BillerView> rechargeBillers(String category) {
        return billers.findByCategoryAndServiceTypeAndEnabledTrueOrderByNameAsc(category, "RECHARGE").stream()
                .map(b -> new BillerView(b.getId(), b.getCategory(), b.getBillerCode(), b.getName(), b.isEnabled(),
                        b.getCustomerFieldLabel(), b.getCustomerFieldHint(), b.getFeeAmount())).toList();
    }

    @Transactional
    public FetchedBillView fetch(AgentAccount retailer, Long billerId, String cardLast4, String mobile) {
        requireRetailer(retailer);
        ServiceDefinition service = services.requireEnabled(ServiceDefinition.BILL_PAYMENT);
        Biller biller = billers.findById(billerId).filter(Biller::isEnabled)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Choose a bank from the list."));
        BillPaymentProvider.FetchedBill bill = provider.fetch(biller.getBillerCode(), cardLast4, mobile);
        if (bill == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "No bill found for this card and mobile number. Check the last 4 digits and the card's registered mobile.");
        }
        BillFetch saved = fetches.save(new BillFetch("BF" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(),
                retailer.getId(), biller.getId(), cardLast4, mask(mobile), bill.customerName(), bill.totalDue(), bill.minimumDue(),
                bill.dueDate(), bill.providerRef(), OffsetDateTime.now().plus(FETCH_VALIDITY)));
        return view(saved, biller, service.getFeeAmount());
    }

    /**
     * Bill enquiry for a non-credit-card category (electricity, water, DTH, …): looks the consumer number up in the
     * local accepted test records. An unknown number returns no bill (an error), never a random one; an already-paid
     * or expired record is rejected. The record's pay_outcome is stashed in the fetch's provider ref so the later
     * payment is deterministic. No real provider is contacted.
     */
    @Transactional
    public FetchedBillView fetchByConsumer(AgentAccount actor, Long billerId, String consumerNumber) {
        AgentAccount retailer = accounts.findById(actor.getId()).orElseThrow();
        requireRetailer(retailer);
        ServiceDefinition service = services.requireEnabled(ServiceDefinition.BILL_PAYMENT);
        Biller biller = billers.findById(billerId).filter(Biller::isEnabled)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Choose an operator from the list."));
        String consumer = consumerNumber == null ? "" : consumerNumber.trim();
        String fieldName = biller.getCustomerFieldLabel() == null ? "number" : biller.getCustomerFieldLabel().toLowerCase();
        BillTestRecord record = testRecords.findByBillerIdAndConsumerNumber(biller.getId(), consumer)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "No bill found for " + fieldName + " " + consumer + " at " + biller.getName() + ". Check the " + fieldName + " and try again."));
        if ("PAID".equals(record.getStatus())) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "This bill is already paid. Nothing is due for " + fieldName + " " + consumer + ".");
        }
        if ("EXPIRED".equals(record.getStatus())) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "This bill has expired. Please contact " + biller.getName() + ".");
        }
        BillFetch saved = fetches.save(new BillFetch("BF" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(),
                retailer.getId(), biller.getId(), consumer, record.getCustomerName(), Money.of(record.getAmount()),
                record.getDueDate(), record.getPayOutcome(), OffsetDateTime.now().plus(FETCH_VALIDITY)));
        return view(saved, biller, billFee(biller, service));
    }

    @Transactional
    public FinancialTransaction pay(AgentAccount actor, String fetchRef, BigDecimal rawAmount, String idempotencyKey) {
        AgentAccount retailer = accounts.findById(actor.getId()).orElseThrow();
        requireRetailer(retailer);
        BigDecimal amount = Money.of(rawAmount);
        ServiceDefinition service = services.requireEnabled(ServiceDefinition.BILL_PAYMENT);
        BillFetch bill = fetches.findByFetchRef(fetchRef).filter(f -> f.getAccountId().equals(retailer.getId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Fetch the bill again before paying."));
        if (bill.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "This bill was fetched more than 15 minutes ago. Fetch it again.");
        }
        if (amount.compareTo(bill.getTotalDue()) > 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "The amount can't be more than the total due of " + Money.format(bill.getTotalDue()) + ".");
        }
        Biller biller = billers.findById(bill.getBillerId()).orElseThrow();
        BigDecimal fee = billFee(biller, service);
        boolean card = bill.getConsumerNumber() == null;
        String target = card ? biller.getName() + " · card ••" + bill.getCardLast4()
                             : biller.getName() + " · " + bill.getConsumerNumber();

        Map<Long, Wallet> locked = lockChain(retailer);
        Wallet wallet = locked.get(walletService.getOrCreate(retailer).getId());
        String hash = TransactionRecorder.hash("BILL", fetchRef, amount);
        Optional<FinancialTransaction> replay = recorder.findReplay(retailer.getId(), idempotencyKey, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        limits.check(retailer, ServiceDefinition.BILL_PAYMENT, amount);
        if (wallet.getAvailableBalance().compareTo(amount.add(fee)) < 0) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE, "This payment needs " + Money.format(amount.add(fee))
                    + " including the " + Money.format(fee) + " charge, but your main wallet has " + Money.format(wallet.getAvailableBalance()) + ".");
        }

        FinancialTransaction txn = recorder.create(TxnType.BILL_PAYMENT, ServiceDefinition.BILL_PAYMENT, retailer.getId(), amount, fee,
                idempotencyKey, hash, "Bill payment requested; limits and balance checked");
        txn.setSourceAccountId(retailer.getId());
        txn.setBillerName(biller.getName());
        txn.setCustomerName(bill.getCustomerName());
        if (card) {
            txn.setCardLast4(bill.getCardLast4());
            txn.setCustomerMobileMasked(bill.getMobileMasked());
        }
        txn.setRemarks(target);
        ledger.debit(wallet, txn, amount, "BILL_PAYMENT", "Bill payment " + target);
        if (fee.signum() > 0) {
            ledger.debit(wallet, txn, fee, "FEE", "Bill payment charge");
        }
        recorder.move(txn, TxnStatus.PENDING, "Wallet debited; sent to biller (simulated)", retailer.getId());

        // Credit card goes through the mock provider; other categories use the accepted test record's outcome
        // (stashed in the fetch's provider ref), keeping the simulation deterministic.
        BillPaymentProvider.PaymentResult result = card
                ? provider.pay(biller.getBillerCode(), bill.getProviderRef(), bill.getCardLast4(), amount)
                : simulatedResult(bill.getProviderRef());
        txn.setExternalRef(result.providerRef());
        settle(txn, retailer, wallet, result);
        audit.record(retailer, "BILL_PAYMENT", "TRANSACTION", txn.getReferenceNo(), "status=" + txn.getStatus() + " amount=" + amount.toPlainString(),
                txn.getStatus() == TxnStatus.FAILED ? AuditService.FAILED : AuditService.SUCCESS);
        return txn;
    }

    /**
     * Recharge (prepaid mobile, DTH, data card). Unlike a bill there is no amount to fetch: the customer enters a
     * number and chooses the amount. The number is validated against the accepted test records (an unknown number
     * is an error, never a random success) and the record's pay_outcome drives the simulated result. The amount +
     * any charge are debited on send; FAILED refunds; PENDING stays debited until a recheck settles it. Same
     * commission as a bill payment (the payer earns none).
     */
    @Transactional
    public FinancialTransaction rechargePay(AgentAccount actor, Long billerId, String number, BigDecimal rawAmount, String idempotencyKey) {
        AgentAccount retailer = accounts.findById(actor.getId()).orElseThrow();
        requireRetailer(retailer);
        BigDecimal amount = Money.of(rawAmount);
        ServiceDefinition service = services.requireEnabled(ServiceDefinition.BILL_PAYMENT);
        Biller biller = billers.findById(billerId).filter(Biller::isEnabled).filter(b -> "RECHARGE".equals(b.getServiceType()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Choose an operator from the list."));
        String num = number == null ? "" : number.trim();
        String fieldName = biller.getCustomerFieldLabel() == null ? "number" : biller.getCustomerFieldLabel().toLowerCase();
        BillTestRecord record = testRecords.findByBillerIdAndConsumerNumber(biller.getId(), num)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "No account found for " + fieldName + " " + num + " at " + biller.getName() + ". Check the " + fieldName + " and try again."));
        BigDecimal fee = billFee(biller, service);
        String target = biller.getName() + " · " + num;

        Map<Long, Wallet> locked = lockChain(retailer);
        Wallet wallet = locked.get(walletService.getOrCreate(retailer).getId());
        String hash = TransactionRecorder.hash("RECHARGE", num, amount);
        Optional<FinancialTransaction> replay = recorder.findReplay(retailer.getId(), idempotencyKey, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        limits.check(retailer, ServiceDefinition.BILL_PAYMENT, amount);
        if (wallet.getAvailableBalance().compareTo(amount.add(fee)) < 0) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE, "This recharge needs " + Money.format(amount.add(fee))
                    + (fee.signum() > 0 ? " including the " + Money.format(fee) + " charge" : "") + ", but your main wallet has " + Money.format(wallet.getAvailableBalance()) + ".");
        }

        FinancialTransaction txn = recorder.create(TxnType.RECHARGE, ServiceDefinition.BILL_PAYMENT, retailer.getId(), amount, fee,
                idempotencyKey, hash, "Recharge requested; limits and balance checked");
        txn.setSourceAccountId(retailer.getId());
        txn.setBillerName(biller.getName());
        txn.setCustomerName(record.getCustomerName());
        txn.setRemarks(target);
        ledger.debit(wallet, txn, amount, "RECHARGE", "Recharge " + target);
        if (fee.signum() > 0) {
            ledger.debit(wallet, txn, fee, "FEE", "Recharge charge");
        }
        recorder.move(txn, TxnStatus.PENDING, "Wallet debited; sent to operator (simulated)", retailer.getId());

        BillPaymentProvider.PaymentResult result = simulatedResult(record.getPayOutcome());
        txn.setExternalRef(result.providerRef());
        settle(txn, retailer, wallet, result, "Recharge");
        audit.record(retailer, "RECHARGE", "TRANSACTION", txn.getReferenceNo(), "status=" + txn.getStatus() + " amount=" + amount.toPlainString(),
                txn.getStatus() == TxnStatus.FAILED ? AuditService.FAILED : AuditService.SUCCESS);
        return txn;
    }

    /** Status enquiry for a PENDING bill payment or recharge (the account that made it, or Platform Admin). */
    @Transactional
    public FinancialTransaction recheck(AgentAccount actor, Long txnId) {
        FinancialTransaction txn = transactions.findById(txnId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Transaction not found."));
        if (txn.getType() != TxnType.BILL_PAYMENT && txn.getType() != TxnType.RECHARGE) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "Only bill payments and recharges can be rechecked.");
        }
        if (actor.getRole() != AccountRole.ADMIN && !txn.getInitiatorAccountId().equals(actor.getId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Transaction not found.");
        }
        if (txn.getStatus() != TxnStatus.PENDING) {
            return txn;
        }
        AgentAccount retailer = accounts.findById(txn.getInitiatorAccountId()).orElseThrow();
        Map<Long, Wallet> locked = lockChain(retailer);
        Wallet wallet = locked.get(walletService.getOrCreate(retailer).getId());
        String noun = txn.getType() == TxnType.RECHARGE ? "Recharge" : "Bill payment";
        settle(txn, retailer, wallet, provider.status(txn.getExternalRef()), noun);
        audit.record(actor, (txn.getType() == TxnType.RECHARGE ? "RECHARGE" : "BILL_PAYMENT") + "_RECHECK", "TRANSACTION", txn.getReferenceNo(), "status=" + txn.getStatus());
        return txn;
    }

    private void settle(FinancialTransaction txn, AgentAccount retailer, Wallet wallet, BillPaymentProvider.PaymentResult result) {
        settle(txn, retailer, wallet, result, "Bill payment");
    }

    /** noun is "Bill payment" or "Recharge": shared settlement with service-appropriate notification wording. */
    private void settle(FinancialTransaction txn, AgentAccount retailer, Wallet wallet, BillPaymentProvider.PaymentResult result, String noun) {
        boolean recharge = "Recharge".equals(noun);
        switch (result.status()) {
            case "SUCCESS" -> {
                recorder.move(txn, TxnStatus.SUCCESS, (recharge ? "Operator" : "Biller") + " confirmed payment · ref " + result.providerRef(), null);
                // The account that pays never earns commission on its own transaction: only the platform
                // (and any upline whose level the service's rule rewards) is paid. uplinesOnly excludes the payer.
                commission.distribute(txn, retailer, true);
                notifications.notify(retailer.getId(), NotificationService.MONEY, recharge ? "Recharge successful" : "Bill paid",
                        Money.format(txn.getAmount()) + (recharge ? " recharge to " : " paid to ") + txn.getBillerName()
                                + (txn.getCardLast4() != null ? " card ••" + txn.getCardLast4() : "") + ". Ref " + txn.getReferenceNo() + ".",
                        "/transactions/" + txn.getId());
            }
            case "FAILED" -> {
                txn.setFailureReason(result.reason());
                ledger.credit(wallet, txn, txn.totalDebit(), recharge ? "REFUND" : "BILL_REFUND", "Refund: " + result.reason());
                recorder.move(txn, TxnStatus.FAILED, result.reason() + "; amount and charge refunded", null);
                notifications.notify(retailer.getId(), NotificationService.MONEY, noun + " failed",
                        Money.format(txn.getAmount()) + " to " + txn.getBillerName() + " failed: " + result.reason()
                                + ". " + Money.format(txn.totalDebit()) + " was refunded to your main wallet.", "/transactions/" + txn.getId());
            }
            default -> notifications.notify(retailer.getId(), NotificationService.MONEY, noun + " pending",
                    Money.format(txn.getAmount()) + " to " + txn.getBillerName() + " is awaiting confirmation. Recheck it from the transaction page.",
                    "/transactions/" + txn.getId());
        }
    }

    private Map<Long, Wallet> lockChain(AgentAccount retailer) {
        List<Wallet> toLock = new ArrayList<>();
        toLock.add(walletService.getOrCreate(retailer));
        for (AgentAccount up = retailer.getParent(); up != null; up = up.getParent()) {
            if (up.getRole() != AccountRole.ADMIN) toLock.add(walletService.getOrCreate(up));
        }
        return walletService.lockAll(toLock);
    }

    private static void requireRetailer(AgentAccount account) {
        if (account.getRole() == AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Platform Admins don't do business; bill payments are made by Super, Master, Distributor and Retailer accounts.");
        }
    }

    static String mask(String mobile) {
        String digits = mobile.replaceAll("\\D", "");
        return digits.length() < 4 ? "••••" : "••••••" + digits.substring(digits.length() - 4);
    }

    private static FetchedBillView view(BillFetch f, Biller biller, BigDecimal fee) {
        return new FetchedBillView(f.getFetchRef(), biller.getId(), biller.getName(), f.getCardLast4(), f.getMobileMasked(),
                f.getConsumerNumber(), f.getCustomerName(), f.getTotalDue(), f.getMinimumDue(), f.getDueDate(), Money.of(fee), f.getExpiresAt());
    }

    private static BigDecimal billFee(Biller biller, ServiceDefinition service) {
        return Money.of(biller.getFeeAmount() != null ? biller.getFeeAmount() : service.getFeeAmount());
    }

    /** Human label for a category code, e.g. MOBILE_POSTPAID -> "Mobile postpaid". */
    static String categoryLabel(String code) {
        String s = code.toLowerCase().replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /**
     * Build a simulated payment result from a test record's outcome. The provider-ref prefix lets {@link #recheck}
     * reuse the mock provider's status rules: SIMPEND -> success on recheck, SIMPNDF -> fails on recheck.
     */
    private static BillPaymentProvider.PaymentResult simulatedResult(String payOutcome) {
        String ref = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        return switch (payOutcome == null ? "SUCCESS" : payOutcome) {
            case "FAILED" -> new BillPaymentProvider.PaymentResult("FAILED", "SIMFAIL" + ref, "Biller declined the payment (simulated)");
            case "PENDING" -> new BillPaymentProvider.PaymentResult("PENDING", "SIMPEND" + ref, "Awaiting confirmation from the biller (simulated)");
            case "PENDING_FAIL" -> new BillPaymentProvider.PaymentResult("PENDING", "SIMPNDF" + ref, "Awaiting confirmation from the biller (simulated)");
            default -> new BillPaymentProvider.PaymentResult("SUCCESS", "SIMPAID" + ref, null);
        };
    }
}
