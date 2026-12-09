package com.primepay.service;

import com.primepay.entity.AgentAccount;
import com.primepay.entity.FinancialTransaction;
import com.primepay.entity.ServiceDefinition;
import com.primepay.entity.Wallet;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountRole;
import com.primepay.model.TxnStatus;
import com.primepay.model.TxnType;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.FinancialTransactionRepository;
import com.primepay.repository.ServiceDefinitionRepository;
import com.primepay.util.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Wallet-to-wallet transfers down the hierarchy, and wallet load requests with admin approval. */
@Service
public class TransferService {
    private final AgentAccountRepository accounts;
    private final WalletService walletService;
    private final LedgerService ledger;
    private final TransactionRecorder recorder;
    private final FinancialTransactionRepository transactions;
    private final LimitService limits;
    private final ServiceDefinitionRepository services;
    private final NotificationService notifications;
    private final AuditService audit;

    public TransferService(AgentAccountRepository accounts, WalletService walletService, LedgerService ledger,
                           TransactionRecorder recorder, FinancialTransactionRepository transactions, LimitService limits,
                           ServiceDefinitionRepository services, NotificationService notifications, AuditService audit) {
        this.accounts = accounts;
        this.walletService = walletService;
        this.ledger = ledger;
        this.recorder = recorder;
        this.transactions = transactions;
        this.limits = limits;
        this.services = services;
        this.notifications = notifications;
        this.audit = audit;
    }
    /**
     * Self-service wallet top-up: the funds are credited to the requester's wallet immediately. There is no
     * Platform Admin approval step — the admin never funds a user's wallet, so a load needs no one else to act.
     */
    @Transactional
    public FinancialTransaction requestLoad(AgentAccount requester, BigDecimal rawAmount, String mode, String utr, String idempotencyKey) {
        BigDecimal amount = Money.of(rawAmount);
        if (requester.getRole() == AccountRole.ADMIN || requester.getRole() == AccountRole.RETAILER) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Your role can't request wallet loads. Use Add funds to top up your wallet.");
        }
        services.requireEnabled(ServiceDefinition.WALLET_LOAD);
        Wallet wallet = walletService.lockOne(walletService.getOrCreate(requester));
        String hash = TransactionRecorder.hash("LOAD", amount, mode, utr);
        Optional<FinancialTransaction> replay = recorder.findReplay(requester.getId(), idempotencyKey, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        limits.check(requester, ServiceDefinition.WALLET_LOAD, amount);
        FinancialTransaction txn = recorder.create(TxnType.WALLET_LOAD, ServiceDefinition.WALLET_LOAD, requester.getId(), amount,
                BigDecimal.ZERO, idempotencyKey, hash, "Load requested");
        txn.setTargetAccountId(requester.getId());
        txn.setPayoutMode(mode);
        txn.setExternalRef(utr);
        txn.setRemarks(mode + " · UTR " + utr);
        // Credit the wallet straight away: no admin approval step.
        ledger.credit(wallet, txn, amount, "LOAD", "Wallet load " + txn.getRemarks());
        recorder.move(txn, TxnStatus.SUCCESS, "Wallet loaded", requester.getId());
        notifications.notify(requester.getId(), NotificationService.MONEY, "Wallet credited",
                Money.format(amount) + " was added to your wallet (" + txn.getReferenceNo() + ").", "/wallet");
        audit.record(requester, "WALLET_LOAD", "TRANSACTION", txn.getReferenceNo(), "amount=" + amount.toPlainString() + " wallet=" + wallet.getWalletCode());
        return txn;
    }

    public record Recipient(Long id, String accountCode, String displayName, String role) {
    }

    /** The accounts directly below the actor — the only ones it can transfer to. */
    @Transactional(readOnly = true)
    public List<Recipient> directChildren(AgentAccount parent) {
        if (parent.getRole() == AccountRole.ADMIN) {
            return List.of();
        }
        return accounts.findByParent_IdIn(List.of(parent.getId())).stream()
                .map(c -> new Recipient(c.getId(), c.getAccountCode(), c.getDisplayName(), c.getRole().name()))
                .toList();
    }

    /**
     * Direct wallet-to-wallet transfer from a parent to the account immediately below it: the parent's main
     * wallet is debited and the child's credited as one transaction (two ledger lines). Authorised only for a
     * direct child, balance-checked and idempotent. No commission (money just moves down the chain).
     */
    @Transactional
    public FinancialTransaction transferToChild(AgentAccount parent, Long childId, BigDecimal rawAmount, String idempotencyKey) {
        BigDecimal amount = Money.of(rawAmount);
        if (parent.getRole() == AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Platform Admin accounts don't hold a wallet to transfer from.");
        }
        if (amount.signum() <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter an amount greater than zero.");
        }
        AgentAccount child = accounts.findById(childId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Account not found."));
        if (child.getParent() == null || !child.getParent().getId().equals(parent.getId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "You can only transfer to an account directly below you.");
        }
        Wallet parentWallet0 = walletService.getOrCreate(parent);
        Wallet childWallet0 = walletService.getOrCreate(child);
        Map<Long, Wallet> locked = walletService.lockAll(List.of(parentWallet0, childWallet0));
        Wallet parentWallet = locked.get(parentWallet0.getId());
        Wallet childWallet = locked.get(childWallet0.getId());
        String hash = TransactionRecorder.hash("TRANSFER", parent.getId(), child.getId(), amount);
        Optional<FinancialTransaction> replay = recorder.findReplay(parent.getId(), idempotencyKey, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        if (parentWallet.getAvailableBalance().compareTo(amount) < 0) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE, "This transfer needs " + Money.format(amount)
                    + ", but your main wallet has " + Money.format(parentWallet.getAvailableBalance()) + ".");
        }
        FinancialTransaction txn = recorder.create(TxnType.WALLET_TRANSFER, ServiceDefinition.WALLET_TRANSFER, parent.getId(), amount,
                BigDecimal.ZERO, idempotencyKey, hash, "Transfer to " + child.getAccountCode());
        txn.setSourceAccountId(parent.getId());
        txn.setTargetAccountId(child.getId());
        txn.setRemarks("Transfer to " + child.getDisplayName() + " (" + child.getAccountCode() + ")");
        ledger.debit(parentWallet, txn, amount, "TRANSFER", "Transfer to " + child.getAccountCode());
        ledger.credit(childWallet, txn, amount, "TRANSFER", "Transfer from " + parent.getAccountCode());
        recorder.move(txn, TxnStatus.SUCCESS, "Wallet transfer completed", parent.getId());
        notifications.notify(parent.getId(), NotificationService.MONEY, "Funds transferred",
                Money.format(amount) + " sent to " + child.getDisplayName() + " (" + txn.getReferenceNo() + ").", "/wallet");
        notifications.notify(child.getId(), NotificationService.MONEY, "Wallet credited",
                Money.format(amount) + " received from " + parent.getDisplayName() + " (" + txn.getReferenceNo() + ").", "/wallet");
        audit.record(parent, "WALLET_TRANSFER", "TRANSACTION", txn.getReferenceNo(),
                "to=" + child.getAccountCode() + " amount=" + amount.toPlainString());
        return txn;
    }

    @Transactional
    public FinancialTransaction decideLoad(AgentAccount admin, Long txnId, boolean approve, String note) {
        if (admin.getRole() != AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Only a Platform Admin can approve wallet loads.");
        }
        FinancialTransaction txn = transactions.findById(txnId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Transaction not found."));
        if (txn.getType() != TxnType.WALLET_LOAD || txn.getStatus() != TxnStatus.PENDING) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "Only pending wallet loads can be approved or rejected.");
        }
        AgentAccount owner = accounts.findById(txn.getTargetAccountId()).orElseThrow();
        txn.setDecidedByAccountId(admin.getId());
        if (approve) {
            Wallet wallet = walletService.lockOne(walletService.getOrCreate(owner));
            ledger.credit(wallet, txn, txn.getAmount(), "LOAD", "Wallet load " + txn.getRemarks());
            recorder.move(txn, TxnStatus.SUCCESS, note == null || note.isBlank() ? "Bank payment matched" : note, admin.getId());
            notifications.notify(owner.getId(), NotificationService.MONEY, "Wallet credited",
                    Money.format(txn.getAmount()) + " from your load request " + txn.getReferenceNo() + " is now available.", "/wallet");
        } else {
            txn.setFailureReason(note);
            recorder.move(txn, TxnStatus.FAILED, note == null || note.isBlank() ? "Rejected by admin" : note, admin.getId());
            notifications.notify(owner.getId(), NotificationService.MONEY, "Wallet load rejected",
                    "Load request " + txn.getReferenceNo() + " was rejected: " + (note == null ? "no reason given" : note) + ".", "/wallet");
        }
        audit.record(admin, approve ? "WALLET_LOAD_APPROVE" : "WALLET_LOAD_REJECT", "TRANSACTION", txn.getReferenceNo(), note);
        return txn;
    }
}
