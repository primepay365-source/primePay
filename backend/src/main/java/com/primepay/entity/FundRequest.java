package com.primepay.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A fund request from a child account to the account directly above it (its parent). The parent approves — its
 * wallet is debited and the child's credited as one wallet-to-wallet transfer — or rejects. status OPEN ->
 * APPROVED | REJECTED. The money movement lives in the wallet ledger; transaction_id links to it on approval.
 */
@Getter
@Entity
@Table(name = "pp_fund_requests")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FundRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_ref", nullable = false, unique = true, length = 30)
    private String requestRef;

    @Column(name = "requester_account_id", nullable = false)
    private Long requesterAccountId;

    @Column(name = "approver_account_id", nullable = false)
    private Long approverAccountId;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(length = 300)
    private String note;

    @Column(name = "decision_note", length = 300)
    private String decisionNote;

    @Column(name = "transaction_id")
    private Long transactionId;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public FundRequest(String requestRef, Long requesterAccountId, Long approverAccountId, BigDecimal amount, String note) {
        this.requestRef = requestRef;
        this.requesterAccountId = requesterAccountId;
        this.approverAccountId = approverAccountId;
        this.amount = amount;
        this.note = note;
        this.status = "OPEN";
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = this.createdAt;
    }

    public void approve(Long transactionId, String decisionNote) {
        this.status = "APPROVED";
        this.transactionId = transactionId;
        this.decisionNote = decisionNote == null || decisionNote.isBlank() ? null : decisionNote.trim();
        this.updatedAt = OffsetDateTime.now();
    }

    public void reject(String decisionNote) {
        this.status = "REJECTED";
        this.decisionNote = decisionNote == null || decisionNote.isBlank() ? null : decisionNote.trim();
        this.updatedAt = OffsetDateTime.now();
    }
}
