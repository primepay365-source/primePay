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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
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

    /** An agent anywhere below the actor, for the Add fund search (by code, name, business or email). */
    public record NetworkAgent(Long id, String accountCode, String displayName, String businessName, String role,
                               String email, String mobile) {
    }

    /** Bank-deposit details recorded against an Add-fund credit (all simulated — no bank is contacted). */
    public record DepositDetails(String mode, String depositToBank, String depositFromBank, String bankBranch,
                                 String accountNumber, String chequeNumber, String chequeDate, String depositDateTime,
                                 String transReference, String remarks, boolean applyIncentive) {
    }

    /**
     * Every account anywhere below the actor (its whole subtree, not just direct children) that can hold a wallet.
     * This is the "total agent" list the Add-fund screen searches; the actor itself and Platform Admins are excluded.
     */
    @Transactional(readOnly = true)
    public List<NetworkAgent> networkAgents(AgentAccount actor) {
        if (actor.getRole() == AccountRole.ADMIN) {
            return List.of();
        }
        return accounts.findAllById(subtreeIds(actor.getId())).stream()
                .filter(a -> !a.getId().equals(actor.getId()) && a.getRole() != AccountRole.ADMIN)
                .sorted((x, y) -> x.getDisplayName().compareToIgnoreCase(y.getDisplayName()))
                .map(a -> new NetworkAgent(a.getId(), a.getAccountCode(), a.getDisplayName(), a.getBusinessName(),
                        a.getRole().name(), a.getEmail(), a.getMobile()))
                .toList();
    }

    /** The actor plus every account below it (breadth-first over the parent links). */
    private Set<Long> subtreeIds(Long rootId) {
        Set<Long> result = new HashSet<>();
        result.add(rootId);
        Set<Long> frontier = Set.of(rootId);
        while (!frontier.isEmpty()) {
            frontier = accounts.findByParent_IdIn(frontier).stream().map(AgentAccount::getId)
                    .filter(result::add).collect(Collectors.toSet());
        }
        return result;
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

    /**
     * Add fund to any agent below the actor (the whole subtree, not only direct children), recording the bank-deposit
     * details against the credit. The actor's main wallet is debited and the target's credited as one transaction;
     * balance-checked and idempotent. Simulated: no bank is contacted and no real money moves.
     */
    @Transactional
    public FinancialTransaction fundAgent(AgentAccount actor, Long targetId, BigDecimal rawAmount, DepositDetails details,
                                          String idempotencyKey) {
        BigDecimal amount = Money.of(rawAmount);
        if (actor.getRole() == AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Platform Admin accounts don't hold a wallet to fund from. Use Adjustments.");
        }
        if (amount.signum() <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter an amount greater than zero.");
        }
        if (targetId == null || targetId.equals(actor.getId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Pick an agent below you to fund.");
        }
        AgentAccount target = accounts.findById(targetId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Account not found."));
        if (!subtreeIds(actor.getId()).contains(target.getId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "You can only fund an agent in your own network.");
        }
        if (target.getRole() == AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "A Platform Admin account can't be funded.");
        }
        Wallet actorWallet0 = walletService.getOrCreate(actor);
        Wallet targetWallet0 = walletService.getOrCreate(target);
        Map<Long, Wallet> locked = walletService.lockAll(List.of(actorWallet0, targetWallet0));
        Wallet actorWallet = locked.get(actorWallet0.getId());
        Wallet targetWallet = locked.get(targetWallet0.getId());
        String hash = TransactionRecorder.hash("FUNDAGENT", actor.getId(), target.getId(), amount);
        Optional<FinancialTransaction> replay = recorder.findReplay(actor.getId(), idempotencyKey, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        if (actorWallet.getAvailableBalance().compareTo(amount) < 0) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE, "This add fund needs " + Money.format(amount)
                    + ", but your main wallet has " + Money.format(actorWallet.getAvailableBalance()) + ".");
        }
        FinancialTransaction txn = recorder.create(TxnType.WALLET_TRANSFER, ServiceDefinition.WALLET_TRANSFER, actor.getId(), amount,
                BigDecimal.ZERO, idempotencyKey, hash, "Add fund to " + target.getAccountCode());
        txn.setSourceAccountId(actor.getId());
        txn.setTargetAccountId(target.getId());
        if (details != null) {
            txn.setPayoutMode(clip(details.mode(), 10));
            txn.setBeneficiaryBank(clip(details.depositToBank(), 120));
            txn.setBeneficiaryName(clip(details.depositFromBank(), 160));
            txn.setBeneficiaryAccountLast4(last4(details.accountNumber()));
            txn.setExternalRef(clip(details.transReference(), 80));
            txn.setRemarks(clip(depositRemarks(target, details), 300));
        } else {
            txn.setRemarks(clip("Add fund to " + target.getDisplayName() + " (" + target.getAccountCode() + ")", 300));
        }
        ledger.debit(actorWallet, txn, amount, "FUNDAGENT", "Add fund to " + target.getAccountCode());
        ledger.credit(targetWallet, txn, amount, "FUNDAGENT", "Add fund from " + actor.getAccountCode());
        recorder.move(txn, TxnStatus.SUCCESS, "Add fund completed", actor.getId());
        notifications.notify(actor.getId(), NotificationService.MONEY, "Fund added to agent",
                Money.format(amount) + " added to " + target.getDisplayName() + " (" + txn.getReferenceNo() + ").", "/wallet");
        notifications.notify(target.getId(), NotificationService.MONEY, "Wallet credited",
                Money.format(amount) + " added by " + actor.getDisplayName() + " (" + txn.getReferenceNo() + ").", "/wallet");
        audit.record(actor, "ADD_FUND", "TRANSACTION", txn.getReferenceNo(),
                "to=" + target.getAccountCode() + " amount=" + amount.toPlainString()
                        + (details != null && details.applyIncentive() ? " incentive=apply" : ""));
        return txn;
    }

    /** A short, human-readable summary of the deposit details stored on the transaction (no full account/cheque kept). */
    private static String depositRemarks(AgentAccount target, DepositDetails d) {
        StringBuilder b = new StringBuilder("Add fund to ").append(target.getDisplayName())
                .append(" (").append(target.getAccountCode()).append(')');
        if (notBlank(d.mode())) b.append(" · ").append(d.mode());
        if (notBlank(d.depositToBank())) b.append(" · to ").append(d.depositToBank());
        if (notBlank(d.depositFromBank())) b.append(" · from ").append(d.depositFromBank());
        if (notBlank(d.bankBranch())) b.append(' ').append(d.bankBranch());
        String l4 = last4(d.accountNumber());
        if (l4 != null) b.append(" a/c ••").append(l4);
        if (notBlank(d.chequeNumber())) b.append(" · cheque ").append(d.chequeNumber());
        if (notBlank(d.chequeDate())) b.append(" (").append(d.chequeDate()).append(')');
        if (notBlank(d.depositDateTime())) b.append(" · deposited ").append(d.depositDateTime());
        if (notBlank(d.transReference())) b.append(" · ref ").append(d.transReference());
        if (d.applyIncentive()) b.append(" · deposit incentive applied");
        if (notBlank(d.remarks())) b.append(" · ").append(d.remarks().trim());
        return b.toString();
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String clip(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : (t.length() <= max ? t : t.substring(0, max));
    }

    private static String last4(String accountNumber) {
        if (accountNumber == null) return null;
        String digits = accountNumber.replaceAll("\\D", "");
        return digits.length() < 4 ? null : digits.substring(digits.length() - 4);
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
