package com.primepay.service;

import com.primepay.entity.AgentAccount;
import com.primepay.entity.FinancialTransaction;
import com.primepay.entity.FundRequest;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountRole;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.FundRequestRepository;
import com.primepay.util.Money;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Peer fund requests: a child account asks the account directly above it (its parent) for funds. The parent
 * approves — reusing {@link TransferService#transferToChild} to debit its own wallet and credit the child's as
 * one wallet-to-wallet transfer — or rejects. A request can only be decided once (OPEN -> APPROVED | REJECTED).
 */
@Service
public class FundRequestService {
    private final FundRequestRepository requests;
    private final AgentAccountRepository accounts;
    private final TransferService transfers;
    private final TransactionRecorder recorder;
    private final NotificationService notifications;
    private final AuditService audit;

    public FundRequestService(FundRequestRepository requests, AgentAccountRepository accounts, TransferService transfers,
                              TransactionRecorder recorder, NotificationService notifications, AuditService audit) {
        this.requests = requests;
        this.accounts = accounts;
        this.transfers = transfers;
        this.recorder = recorder;
        this.notifications = notifications;
        this.audit = audit;
    }

    public record FundRequestView(Long id, String requestRef, BigDecimal amount, String status, String note, String decisionNote,
                                  Long transactionId, String transactionRef, String requesterCode, String requesterName,
                                  String approverCode, String approverName, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    }

    @Transactional
    public FundRequestView create(AgentAccount actor, BigDecimal rawAmount, String note) {
        // Re-fetch so the parent relation is loaded within this transaction (the caller's entity may be detached).
        AgentAccount requester = accounts.findById(actor.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Account not found."));
        if (requester.getRole() == AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Platform Admin accounts don't request funds.");
        }
        BigDecimal amount = Money.of(rawAmount);
        if (amount.signum() <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter an amount greater than zero.");
        }
        AgentAccount parent = requester.getParent();
        if (parent == null || parent.getRole() == AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "There is no distributor above you to request funds from. Use Add funds to top up your wallet.");
        }
        String ref = "FR-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        FundRequest fr = requests.save(new FundRequest(ref, requester.getId(), parent.getId(), amount, note == null ? null : note.trim()));
        notifications.notify(parent.getId(), NotificationService.MONEY, "Fund request",
                requester.getDisplayName() + " requested " + Money.format(amount) + " (" + ref + "). Review it under Fund requests.", "/fund-requests");
        audit.record(requester, "FUND_REQUEST_CREATE", "FUND_REQUEST", ref, "amount=" + amount.toPlainString() + " approver=" + parent.getAccountCode());
        return view(fr);
    }

    @Transactional(readOnly = true)
    public List<FundRequestView> listMine(AgentAccount requester) {
        return requests.findByRequesterAccountIdOrderByIdDesc(requester.getId()).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<FundRequestView> listIncoming(AgentAccount approver) {
        return requests.findByApproverAccountIdOrderByIdDesc(approver.getId()).stream().map(this::view).toList();
    }

    @Transactional
    public FundRequestView approve(AgentAccount approver, Long id) {
        FundRequest fr = requireOpenForApprover(approver, id);
        AgentAccount requester = accounts.findById(fr.getRequesterAccountId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Requesting account not found."));
        // Moves the money (debit approver, credit requester); idempotent on the request ref so a retry is safe.
        FinancialTransaction txn = transfers.transferToChild(approver, requester.getId(), fr.getAmount(), "FR-" + fr.getRequestRef());
        fr.approve(txn.getId(), null);
        notifications.notify(requester.getId(), NotificationService.MONEY, "Fund request approved",
                Money.format(fr.getAmount()) + " from your request " + fr.getRequestRef() + " is now in your main wallet.", "/wallet");
        audit.record(approver, "FUND_REQUEST_APPROVE", "FUND_REQUEST", fr.getRequestRef(), "txn=" + txn.getReferenceNo());
        return view(fr);
    }

    @Transactional
    public FundRequestView reject(AgentAccount approver, Long id, String note) {
        FundRequest fr = requireOpenForApprover(approver, id);
        fr.reject(note);
        notifications.notify(fr.getRequesterAccountId(), NotificationService.MONEY, "Fund request rejected",
                "Request " + fr.getRequestRef() + " was rejected" + (note != null && !note.isBlank() ? ": " + note.trim() : "") + ".", "/fund-requests");
        audit.record(approver, "FUND_REQUEST_REJECT", "FUND_REQUEST", fr.getRequestRef(), note);
        return view(fr);
    }

    private FundRequest requireOpenForApprover(AgentAccount approver, Long id) {
        FundRequest fr = requests.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Fund request not found."));
        if (!fr.getApproverAccountId().equals(approver.getId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fund request not found.");
        }
        if (!"OPEN".equals(fr.getStatus())) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "This request has already been " + fr.getStatus().toLowerCase() + ".");
        }
        return fr;
    }

    private FundRequestView view(FundRequest fr) {
        AgentAccount requester = accounts.findById(fr.getRequesterAccountId()).orElse(null);
        AgentAccount approver = accounts.findById(fr.getApproverAccountId()).orElse(null);
        String txnRef = fr.getTransactionId() == null ? null : recorder.referenceOf(fr.getTransactionId());
        return new FundRequestView(fr.getId(), fr.getRequestRef(), fr.getAmount(), fr.getStatus(), fr.getNote(), fr.getDecisionNote(),
                fr.getTransactionId(), txnRef,
                requester == null ? null : requester.getAccountCode(), requester == null ? null : requester.getDisplayName(),
                approver == null ? null : approver.getAccountCode(), approver == null ? null : approver.getDisplayName(),
                fr.getCreatedAt(), fr.getUpdatedAt());
    }
}
