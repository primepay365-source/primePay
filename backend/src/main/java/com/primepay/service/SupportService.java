package com.primepay.service;

import com.primepay.entity.AgentAccount;
import com.primepay.entity.SupportTicket;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountRole;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.SupportTicketRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Help & Support tickets: agents raise issues; a Platform Admin triages and resolves them. */
@Service
public class SupportService {
    private static final Set<String> STATUSES = Set.of("OPEN", "IN_PROGRESS", "RESOLVED");

    private final SupportTicketRepository tickets;
    private final AgentAccountRepository accounts;
    private final NotificationService notifications;
    private final AuditService audit;

    public SupportService(SupportTicketRepository tickets, AgentAccountRepository accounts,
                          NotificationService notifications, AuditService audit) {
        this.tickets = tickets;
        this.accounts = accounts;
        this.notifications = notifications;
        this.audit = audit;
    }

    public record TicketView(Long id, String ticketRef, String subject, String message, String status, String adminNote,
                             String raiserCode, String raiserName, Long transactionId, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    }

    @Transactional
    public TicketView raise(AgentAccount actor, String subject, String message, Long transactionId) {
        if (subject == null || subject.trim().length() < 3) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enter a short subject for the issue.");
        }
        if (message == null || message.trim().length() < 5) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Describe the issue in a little more detail.");
        }
        String ref = "TKT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        SupportTicket ticket = tickets.save(new SupportTicket(ref, actor.getId(), subject.trim(), message.trim(), transactionId));
        audit.record(actor, "SUPPORT_TICKET_RAISE", "SUPPORT_TICKET", ref, "subject=" + subject.trim());
        notifications.notify(actor.getId(), NotificationService.ACCOUNT, "Support ticket raised",
                "Ticket " + ref + " was raised. We'll get back to you here.", "/support");
        return view(ticket);
    }

    @Transactional(readOnly = true)
    public List<TicketView> list(AgentAccount actor) {
        List<SupportTicket> list = actor.getRole() == AccountRole.ADMIN
                ? tickets.findAllByOrderByIdDesc()
                : tickets.findByAccountIdOrderByIdDesc(actor.getId());
        return list.stream().map(this::view).toList();
    }

    @Transactional
    public TicketView updateStatus(AgentAccount admin, Long id, String status, String note) {
        if (admin.getRole() != AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Only a Platform Admin can update support tickets.");
        }
        String next = status == null ? "" : status.trim().toUpperCase();
        if (!STATUSES.contains(next)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Status must be OPEN, IN_PROGRESS or RESOLVED.");
        }
        SupportTicket ticket = tickets.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Ticket not found."));
        ticket.updateStatus(next, note);
        audit.record(admin, "SUPPORT_TICKET_UPDATE", "SUPPORT_TICKET", ticket.getTicketRef(), "status=" + next);
        notifications.notify(ticket.getAccountId(), NotificationService.ACCOUNT, "Support ticket " + next.toLowerCase().replace('_', ' '),
                "Ticket " + ticket.getTicketRef() + " is now " + next.toLowerCase().replace('_', ' ')
                        + (note != null && !note.isBlank() ? ": " + note.trim() : "") + ".", "/support");
        return view(ticket);
    }

    private TicketView view(SupportTicket t) {
        AgentAccount raiser = accounts.findById(t.getAccountId()).orElse(null);
        return new TicketView(t.getId(), t.getTicketRef(), t.getSubject(), t.getMessage(), t.getStatus(), t.getAdminNote(),
                raiser == null ? null : raiser.getAccountCode(), raiser == null ? null : raiser.getDisplayName(),
                t.getTransactionId(), t.getCreatedAt(), t.getUpdatedAt());
    }
}
