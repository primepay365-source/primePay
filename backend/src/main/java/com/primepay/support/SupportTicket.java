package com.primepay.support;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** A support ticket an agent raises; a Platform Admin moves it OPEN -> IN_PROGRESS -> RESOLVED and may add a note. */
@Getter
@Entity
@Table(name = "pp_support_tickets")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SupportTicket {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ticket_ref", nullable = false, unique = true, length = 30)
    private String ticketRef;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(nullable = false, length = 160)
    private String subject;

    @Column(nullable = false, length = 2000)
    private String message;

    @Column(name = "transaction_id")
    private Long transactionId;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "admin_note", length = 2000)
    private String adminNote;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public SupportTicket(String ticketRef, Long accountId, String subject, String message, Long transactionId) {
        this.ticketRef = ticketRef;
        this.accountId = accountId;
        this.subject = subject;
        this.message = message;
        this.transactionId = transactionId;
        this.status = "OPEN";
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = this.createdAt;
    }

    public void updateStatus(String newStatus, String note) {
        this.status = newStatus;
        if (note != null && !note.isBlank()) {
            this.adminNote = note.trim();
        }
        this.updatedAt = OffsetDateTime.now();
    }
}
