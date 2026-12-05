package com.primepay.wallet;

import com.primepay.audit.AuditService;
import com.primepay.common.Money;
import com.primepay.common.error.BusinessException;
import com.primepay.common.error.ErrorCode;
import com.primepay.ledger.LedgerService;
import com.primepay.notification.NotificationService;
import com.primepay.transaction.FinancialTransaction;
import com.primepay.transaction.TransactionRecorder;
import com.primepay.transaction.TxnStatus;
import com.primepay.transaction.TxnType;
import com.primepay.user.AccountRole;
import com.primepay.user.AgentAccount;
import com.primepay.user.AgentAccountRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Operations between an account's COMMISSION wallet and its MAIN wallet (earned commission is credited to COMMISSION). */
@Service
public class CommissionWalletService {
    private final WalletService walletService;
    private final LedgerService ledger;
    private final TransactionRecorder recorder;
    private final AgentAccountRepository accounts;
    private final NotificationService notifications;
    private final AuditService audit;

    public CommissionWalletService(WalletService walletService, LedgerService ledger, TransactionRecorder recorder,
                                   AgentAccountRepository accounts, NotificationService notifications, AuditService audit) {
        this.walletService = walletService;
        this.ledger = ledger;
        this.recorder = recorder;
        this.accounts = accounts;
        this.notifications = notifications;
        this.audit = audit;
    }

    /** Move earned commission from the COMMISSION wallet into the MAIN wallet (same account). */
    @Transactional
    public FinancialTransaction moveToMain(AgentAccount actor, BigDecimal rawAmount) {
        AgentAccount account = accounts.findById(actor.getId()).orElseThrow();
        if (account.getRole() == AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Platform Admin accounts don't have a wallet.");
        }
        BigDecimal amount = Money.of(rawAmount);
        if (amount.signum() <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter an amount greater than zero.");
        }
        Wallet commission = walletService.getOrCreate(account, WalletType.COMMISSION);
        Wallet main = walletService.getOrCreate(account, WalletType.MAIN);
        Map<Long, Wallet> locked = walletService.lockAll(List.of(commission, main));
        Wallet lockedCommission = locked.get(commission.getId());
        Wallet lockedMain = locked.get(main.getId());
        if (lockedCommission.getAvailableBalance().compareTo(amount) < 0) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE,
                    "Your commission balance is " + Money.format(lockedCommission.getAvailableBalance()) + ".");
        }
        FinancialTransaction txn = recorder.create(TxnType.WALLET_CREDIT, "COMMISSION", account.getId(), amount, BigDecimal.ZERO,
                null, null, "Move commission to main wallet");
        txn.setSourceAccountId(account.getId());
        txn.setTargetAccountId(account.getId());
        txn.setWalletSource("COMMISSION");
        txn.setRemarks("Commission wallet to main wallet");
        ledger.debit(lockedCommission, txn, amount, "COMMISSION_TRANSFER", "Moved to main wallet");
        ledger.credit(lockedMain, txn, amount, "COMMISSION_TRANSFER", "Moved from commission wallet");
        recorder.move(txn, TxnStatus.SUCCESS, "Commission moved to main wallet", account.getId());
        notifications.notify(account.getId(), NotificationService.MONEY, "Commission moved",
                Money.format(amount) + " moved from your commission wallet to your main wallet.", "/wallet");
        audit.record(account, "COMMISSION_TO_MAIN", "TRANSACTION", txn.getReferenceNo(), "amount=" + amount.toPlainString(), AuditService.SUCCESS);
        return txn;
    }
}
