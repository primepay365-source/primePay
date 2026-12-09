package com.primepay.service;

import com.primepay.entity.CommissionEntry;
import com.primepay.entity.FinancialTransaction;
import com.primepay.repository.CommissionEntryRepository;
import com.primepay.repository.FinancialTransactionRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only commission figures for dashboards, reports and reconciliation. */
@Service
public class CommissionStats {
    private final CommissionEntryRepository entries;
    private final FinancialTransactionRepository transactions;

    public CommissionStats(CommissionEntryRepository entries, FinancialTransactionRepository transactions) {
        this.entries = entries;
        this.transactions = transactions;
    }

    public record Totals(BigDecimal paid, BigDecimal platform, BigDecimal reversed, long count) {
    }

    /**
     * Commission this earner was credited, grouped by the source transaction's initiating account — i.e. how much
     * the viewer earned from each downline account's business. Used by the Team Business rollup.
     */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> creditedBySourceInitiator(Long earnerId) {
        List<CommissionEntry> list = entries.findByEarnerAccountIdAndStatus(earnerId, "CREDITED");
        if (list.isEmpty()) {
            return Map.of();
        }
        List<Long> sourceIds = list.stream().map(CommissionEntry::getSourceTxnId).distinct().toList();
        Map<Long, Long> initiatorByTxn = transactions.findAllById(sourceIds).stream()
                .collect(Collectors.toMap(FinancialTransaction::getId, FinancialTransaction::getInitiatorAccountId, (a, b) -> a));
        Map<Long, BigDecimal> out = new java.util.HashMap<>();
        for (CommissionEntry e : list) {
            Long initiator = initiatorByTxn.get(e.getSourceTxnId());
            if (initiator != null) {
                out.merge(initiator, e.getCommissionAmount(), BigDecimal::add);
            }
        }
        return out;
    }

    public record Row(Long transactionId, String transactionRef, OffsetDateTime createdAt, Long earnerAccountId, String levelRole,
                      BigDecimal baseAmount, BigDecimal amount, String status) {
    }

    @Transactional(readOnly = true)
    public Totals platformTotals(OffsetDateTime from) {
        return new Totals(entries.sumAll("CREDITED", from), entries.sumAll("PLATFORM", from), entries.sumAll("REVERSED", from), 0);
    }

    @Transactional(readOnly = true)
    public Totals earnerTotals(Long accountId, OffsetDateTime from) {
        long count = entries.findAll().stream()
                .filter(e -> accountId.equals(e.getEarnerAccountId()) && !e.getCreatedAt().isBefore(from)).count();
        return new Totals(entries.sumForEarner(accountId, "CREDITED", from), BigDecimal.ZERO,
                entries.sumForEarner(accountId, "REVERSED", from).negate(), count);
    }

    /** Commission rows in a period; {@code earners} null means everyone (Platform Admin). */
    @Transactional(readOnly = true)
    public List<Row> rows(Collection<Long> earners, OffsetDateTime from, OffsetDateTime to) {
        List<CommissionEntry> list = entries.findAll().stream()
                .filter(e -> !e.getCreatedAt().isBefore(from) && e.getCreatedAt().isBefore(to))
                .filter(e -> earners == null || (e.getEarnerAccountId() != null && earners.contains(e.getEarnerAccountId())))
                .sorted((a, b) -> Long.compare(b.getId(), a.getId()))
                .toList();
        Map<Long, FinancialTransaction> txns = transactions.findAllById(list.stream().map(CommissionEntry::getSourceTxnId).distinct().toList())
                .stream().collect(Collectors.toMap(FinancialTransaction::getId, Function.identity()));
        return list.stream().map(e -> new Row(e.getSourceTxnId(), txns.get(e.getSourceTxnId()).getReferenceNo(), e.getCreatedAt(),
                e.getEarnerAccountId(), e.getLevelRole(), e.getBaseAmount(), e.getCommissionAmount(), e.getStatus())).toList();
    }

    /** Sum of commission currently credited to wallets (not reversed, not platform). */
    @Transactional(readOnly = true)
    public BigDecimal creditedNet() {
        return entries.totalCredited();
    }
}
