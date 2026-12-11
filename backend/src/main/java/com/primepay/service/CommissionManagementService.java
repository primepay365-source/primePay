package com.primepay.service;

import com.primepay.entity.AgentAccount;
import com.primepay.entity.CommissionEntry;
import com.primepay.entity.CommissionRule;
import com.primepay.entity.CommissionShare;
import com.primepay.entity.FinancialTransaction;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountRole;
import com.primepay.model.TxnStatus;
import com.primepay.model.TxnType;
import com.primepay.repository.AgentAccountRepository;
import com.primepay.repository.CommissionEntryRepository;
import com.primepay.repository.CommissionRuleRepository;
import com.primepay.repository.FinancialTransactionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read model for the Commission Management console: pick any user or role in your scope and see what they earned,
 * how each commission was generated, and every contributing transaction. Everything is derived from the existing
 * commission entries, rules, transactions and hierarchy — no new tables, no parallel commission system. The
 * {@link CommissionEngine} stays the single source of truth for how commission is split.
 */
@Service
public class CommissionManagementService {
    /** Transaction types that represent real business a user initiates (so commission can arise). */
    private static final Set<TxnType> BUSINESS = EnumSet.of(TxnType.PAYOUT, TxnType.BILL_PAYMENT, TxnType.RECHARGE,
            TxnType.ADD_FUNDS, TxnType.WALLET_TRANSFER, TxnType.WALLET_LOAD);
    private static final Set<AccountRole> ALLOWED = EnumSet.of(AccountRole.ADMIN, AccountRole.SUPER_DISTRIBUTOR,
            AccountRole.MASTER_DISTRIBUTOR, AccountRole.DISTRIBUTOR);

    private final CommissionEntryRepository entries;
    private final CommissionRuleRepository rules;
    private final FinancialTransactionRepository transactions;
    private final AgentAccountRepository accounts;
    private final HierarchyService hierarchy;
    private final CommissionEngine engine;
    private final ZoneId zone;

    public CommissionManagementService(CommissionEntryRepository entries, CommissionRuleRepository rules,
                                       FinancialTransactionRepository transactions, AgentAccountRepository accounts,
                                       HierarchyService hierarchy, CommissionEngine engine,
                                       @Value("${app.business-timezone:Asia/Kolkata}") String zone) {
        this.entries = entries;
        this.rules = rules;
        this.transactions = transactions;
        this.accounts = accounts;
        this.hierarchy = hierarchy;
        this.engine = engine;
        this.zone = ZoneId.of(zone);
    }

    // ---- public filter + view records ----

    public record Filter(String role, String userId, String name, String distributorName, String masterDistributorName,
                         LocalDate dateFrom, LocalDate dateTo, String transactionId, String status) {
    }

    public record Dashboard(BigDecimal totalEarned, BigDecimal today, BigDecimal thisMonth, long successfulTransactions,
                            BigDecimal paid, BigDecimal pending, BigDecimal unpaid, long users) {
    }

    public record UserRow(Long accountId, String accountCode, String name, String businessName, String role, String parentName,
                          String parentCode, long totalTransactions, long successfulTransactions, BigDecimal totalTransactionAmount,
                          String commissionRate, BigDecimal totalCommission, BigDecimal paidCommission, BigDecimal pendingCommission,
                          String commissionStatus) {
    }

    public record UserPage(List<UserRow> rows, long total, int page, int size) {
    }

    public record TxnRow(Long transactionId, String transactionRef, OffsetDateTime createdAt, String customer, String transactionType,
                         BigDecimal transactionAmount, String transactionStatus, BigDecimal commissionPercent, BigDecimal commissionAmount,
                         BigDecimal parentLevelCommission, BigDecimal netCommission, String commissionStatus, OffsetDateTime settlementDate,
                         String levelRole) {
    }

    public record RateInfo(String serviceCode, String calcType, BigDecimal rate, BigDecimal fixedAmount) {
    }

    public record DateSummary(LocalDate date, long transactions, BigDecimal commission) {
    }

    public record SettlementRow(String reference, OffsetDateTime at, BigDecimal amount, String note) {
    }

    public record Ref(Long id, String code, String name, String role) {
    }

    public record UserDetail(Long accountId, String accountCode, String name, String businessName, String role, String email,
                             String mobile, String status, Ref parent, List<Ref> children, long totalTransactions,
                             long successfulTransactions, BigDecimal totalTransactionAmount, BigDecimal totalCommission,
                             BigDecimal paidCommission, BigDecimal pendingCommission, String commissionStatus, List<RateInfo> rates,
                             List<DateSummary> dateSummary, List<SettlementRow> settlements) {
    }

    public record TxnPage(List<TxnRow> rows, long total, int page, int size) {
    }

    // ---- access + scope ----

    public void requireAccess(AgentAccount actor) {
        if (!ALLOWED.contains(actor.getRole())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Your role can't view commission management.");
        }
    }

    private Set<Long> scope(AgentAccount actor) {
        return actor.getRole() == AccountRole.ADMIN
                ? accounts.findAll().stream().map(AgentAccount::getId).collect(Collectors.toSet())
                : hierarchy.descendantsIncludingSelf(actor.getId());
    }

    private AgentAccount requireInScope(AgentAccount actor, Long targetId) {
        if (!scope(actor).contains(targetId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Account not found in your network.");
        }
        return accounts.findById(targetId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Account not found."));
    }

    // ---- shared data load ----

    private record Loaded(Map<Long, AgentAccount> byId, List<CommissionEntry> entries, Map<Long, FinancialTransaction> txnById) {
    }

    private Loaded load() {
        Map<Long, AgentAccount> byId = accounts.findAll().stream().collect(Collectors.toMap(AgentAccount::getId, Function.identity()));
        List<CommissionEntry> all = entries.findAll();
        Map<Long, FinancialTransaction> txnById = transactions.findAll().stream()
                .collect(Collectors.toMap(FinancialTransaction::getId, Function.identity()));
        return new Loaded(byId, all, txnById);
    }

    private boolean inWindow(OffsetDateTime at, Filter f) {
        if (f == null) return true;
        if (f.dateFrom() != null && at.atZoneSameInstant(zone).toLocalDate().isBefore(f.dateFrom())) return false;
        if (f.dateTo() != null && at.atZoneSameInstant(zone).toLocalDate().isAfter(f.dateTo())) return false;
        return true;
    }

    // ---- dashboard ----

    @Transactional(readOnly = true)
    public Dashboard dashboard(AgentAccount actor, Filter f) {
        requireAccess(actor);
        Loaded d = load();
        Set<Long> scope = scope(actor);
        List<AgentAccount> earners = earners(actor, d.byId(), scope, f);
        Set<Long> earnerIds = earners.stream().map(AgentAccount::getId).collect(Collectors.toSet());

        LocalDate todayDate = LocalDate.now(zone);
        LocalDate monthStart = todayDate.withDayOfMonth(1);

        BigDecimal paid = BigDecimal.ZERO;
        BigDecimal today = BigDecimal.ZERO;
        BigDecimal month = BigDecimal.ZERO;
        for (CommissionEntry c : d.entries()) {
            if (c.getEarnerAccountId() == null || !earnerIds.contains(c.getEarnerAccountId())) continue;
            if (!inWindow(c.getCreatedAt(), f)) continue;
            BigDecimal signed = signed(c);
            paid = paid.add(signed);
            LocalDate day = c.getCreatedAt().atZoneSameInstant(zone).toLocalDate();
            if (day.isEqual(todayDate)) today = today.add(signed);
            if (!day.isBefore(monthStart)) month = month.add(signed);
        }

        long successful = d.txnById().values().stream()
                .filter(t -> t.getStatus() == TxnStatus.SUCCESS && BUSINESS.contains(t.getType()))
                .filter(t -> t.getInitiatorAccountId() != null && earnerIds.contains(t.getInitiatorAccountId()))
                .filter(t -> inWindow(t.getCreatedAt(), f)).count();

        BigDecimal pending = pendingForEarners(earnerIds, d);

        return new Dashboard(paid, today, month, successful, paid, pending, BigDecimal.ZERO, earners.size());
    }

    // ---- user-wise table ----

    @Transactional(readOnly = true)
    public List<UserRow> users(AgentAccount actor, Filter f) {
        requireAccess(actor);
        Loaded d = load();
        Set<Long> scope = scope(actor);
        List<AgentAccount> earners = earners(actor, d.byId(), scope, f);
        Set<Long> earnerIds = earners.stream().map(AgentAccount::getId).collect(Collectors.toSet());

        // Per-earner credited (net of reversed) in the window.
        Map<Long, BigDecimal> paidBy = new LinkedHashMap<>();
        for (CommissionEntry c : d.entries()) {
            if (c.getEarnerAccountId() == null || !earnerIds.contains(c.getEarnerAccountId())) continue;
            if (!inWindow(c.getCreatedAt(), f)) continue;
            paidBy.merge(c.getEarnerAccountId(), signed(c), BigDecimal::add);
        }
        // Per-earner business transactions (their own activity) in the window.
        Map<Long, long[]> txnStats = new LinkedHashMap<>(); // [total, successful]
        Map<Long, BigDecimal> amountBy = new LinkedHashMap<>();
        for (FinancialTransaction t : d.txnById().values()) {
            if (t.getInitiatorAccountId() == null || !earnerIds.contains(t.getInitiatorAccountId())) continue;
            if (!BUSINESS.contains(t.getType()) || !inWindow(t.getCreatedAt(), f)) continue;
            long[] s = txnStats.computeIfAbsent(t.getInitiatorAccountId(), k -> new long[2]);
            s[0]++;
            if (t.getStatus() == TxnStatus.SUCCESS) {
                s[1]++;
                amountBy.merge(t.getInitiatorAccountId(), t.getAmount(), BigDecimal::add);
            }
        }
        Map<Long, BigDecimal> pendingBy = pendingByEarner(earnerIds, d);
        Map<String, List<RateInfo>> ratesByRole = new LinkedHashMap<>();

        List<UserRow> rows = new ArrayList<>();
        for (AgentAccount a : earners) {
            AgentAccount parent = a.getParent();
            BigDecimal paid = paidBy.getOrDefault(a.getId(), BigDecimal.ZERO);
            BigDecimal pending = pendingBy.getOrDefault(a.getId(), BigDecimal.ZERO);
            long[] s = txnStats.getOrDefault(a.getId(), new long[2]);
            List<RateInfo> rates = ratesByRole.computeIfAbsent(a.getRole().name(), this::ratesForRole);
            rows.add(new UserRow(a.getId(), a.getAccountCode(), a.getDisplayName(), a.getBusinessName(), a.getRole().name(),
                    parent == null ? null : parent.getDisplayName(), parent == null ? null : parent.getAccountCode(),
                    s[0], s[1], amountBy.getOrDefault(a.getId(), BigDecimal.ZERO), rateLabel(rates),
                    paid.add(pending), paid, pending, status(paid, pending)));
        }
        rows.sort(Comparator.comparing(UserRow::totalCommission).reversed());
        return rows;
    }

    /** User-wise table, server-side sorted and paginated (page sizes up to 1000). */
    @Transactional(readOnly = true)
    public UserPage usersPage(AgentAccount actor, Filter f, String commissionStatus, String sort, String dir, int page, int size) {
        List<UserRow> all = new ArrayList<>(users(actor, f));
        if (commissionStatus != null && !commissionStatus.isBlank()) {
            all = all.stream().filter(u -> commissionStatus.equalsIgnoreCase(u.commissionStatus())).collect(Collectors.toList());
        }
        all.sort(userComparator(sort, dir));
        long total = all.size();
        int from = Math.max(0, page * size);
        int to = Math.min(all.size(), from + size);
        List<UserRow> rows = from >= all.size() ? List.of() : all.subList(from, to);
        return new UserPage(rows, total, page, size);
    }

    private Comparator<UserRow> userComparator(String sort, String dir) {
        Comparator<UserRow> c = switch (sort == null ? "" : sort) {
            case "accountCode" -> Comparator.comparing(UserRow::accountCode, String.CASE_INSENSITIVE_ORDER);
            case "name" -> Comparator.comparing((UserRow u) -> u.name() == null ? "" : u.name(), String.CASE_INSENSITIVE_ORDER);
            case "role" -> Comparator.comparing(UserRow::role);
            case "totalTransactions" -> Comparator.comparingLong(UserRow::totalTransactions);
            case "successfulTransactions" -> Comparator.comparingLong(UserRow::successfulTransactions);
            case "totalTransactionAmount" -> Comparator.comparing(UserRow::totalTransactionAmount);
            case "paidCommission" -> Comparator.comparing(UserRow::paidCommission);
            case "pendingCommission" -> Comparator.comparing(UserRow::pendingCommission);
            case "commissionStatus" -> Comparator.comparing(UserRow::commissionStatus);
            default -> Comparator.comparing(UserRow::totalCommission);
        };
        return "asc".equalsIgnoreCase(dir) ? c : c.reversed();
    }

    // ---- drill-down ----

    @Transactional(readOnly = true)
    public UserDetail userDetail(AgentAccount actor, Long targetId) {
        requireAccess(actor);
        AgentAccount a = requireInScope(actor, targetId);
        Loaded d = load();

        List<CommissionEntry> mine = d.entries().stream()
                .filter(c -> targetId.equals(c.getEarnerAccountId()))
                .sorted((x, y) -> y.getCreatedAt().compareTo(x.getCreatedAt())).toList();
        BigDecimal paid = mine.stream().map(this::signed).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal pending = pendingForEarners(Set.of(targetId), d);

        long total = 0;
        long successful = 0;
        BigDecimal amount = BigDecimal.ZERO;
        for (FinancialTransaction t : d.txnById().values()) {
            if (!targetId.equals(t.getInitiatorAccountId()) || !BUSINESS.contains(t.getType())) continue;
            total++;
            if (t.getStatus() == TxnStatus.SUCCESS) {
                successful++;
                amount = amount.add(t.getAmount());
            }
        }

        List<Ref> children = d.byId().values().stream()
                .filter(c -> c.getParent() != null && c.getParent().getId().equals(targetId))
                .sorted(Comparator.comparing(AgentAccount::getAccountCode))
                .map(c -> new Ref(c.getId(), c.getAccountCode(), c.getDisplayName(), c.getRole().name())).toList();
        AgentAccount p = a.getParent();
        Ref parent = p == null ? null : new Ref(p.getId(), p.getAccountCode(), p.getDisplayName(), p.getRole().name());

        // Date-wise commission summary (credited net), newest first.
        Map<LocalDate, BigDecimal> byDate = new LinkedHashMap<>();
        Map<LocalDate, Long> countByDate = new LinkedHashMap<>();
        for (CommissionEntry c : mine) {
            LocalDate day = c.getCreatedAt().atZoneSameInstant(zone).toLocalDate();
            byDate.merge(day, signed(c), BigDecimal::add);
            countByDate.merge(day, 1L, Long::sum);
        }
        List<DateSummary> dateSummary = byDate.entrySet().stream()
                .map(e -> new DateSummary(e.getKey(), countByDate.get(e.getKey()), e.getValue()))
                .sorted(Comparator.comparing(DateSummary::date).reversed()).toList();

        // Settlement history: COMMISSION -> MAIN wallet moves (WALLET_CREDIT, service COMMISSION) by this account.
        List<SettlementRow> settlements = d.txnById().values().stream()
                .filter(t -> t.getType() == TxnType.WALLET_CREDIT && "COMMISSION".equals(t.getServiceCode())
                        && targetId.equals(t.getInitiatorAccountId()))
                .sorted((x, y) -> y.getCreatedAt().compareTo(x.getCreatedAt()))
                .map(t -> new SettlementRow(t.getReferenceNo(), t.getCreatedAt(), t.getAmount(), "Moved to main wallet")).toList();

        return new UserDetail(a.getId(), a.getAccountCode(), a.getDisplayName(), a.getBusinessName(), a.getRole().name(),
                a.getEmail(), a.getMobile(), a.getStatus().name(), parent, children, total, successful, amount,
                paid.add(pending), paid, pending, status(paid, pending), ratesForRole(a.getRole().name()), dateSummary, settlements);
    }

    // ---- transaction-wise breakdown (paginated) ----

    @Transactional(readOnly = true)
    public TxnPage userTransactions(AgentAccount actor, Long targetId, Filter f, int page, int size, String sort) {
        requireAccess(actor);
        requireInScope(actor, targetId);
        Loaded d = load();
        List<TxnRow> all = new ArrayList<>();
        for (CommissionEntry c : d.entries()) {
            if (!targetId.equals(c.getEarnerAccountId())) continue;
            if (!inWindow(c.getCreatedAt(), f)) continue;
            if (f != null && f.status() != null && !f.status().isBlank() && !f.status().equalsIgnoreCase(c.getStatus())) continue;
            FinancialTransaction t = d.txnById().get(c.getSourceTxnId());
            if (t == null) continue;
            if (f != null && f.transactionId() != null && !f.transactionId().isBlank()
                    && (t.getReferenceNo() == null || !t.getReferenceNo().toLowerCase().contains(f.transactionId().toLowerCase()))) {
                continue;
            }
            AgentAccount customer = t.getInitiatorAccountId() == null ? null : d.byId().get(t.getInitiatorAccountId());
            BigDecimal percent = c.getBaseAmount() != null && c.getBaseAmount().signum() > 0
                    ? c.getCommissionAmount().multiply(BigDecimal.valueOf(100)).divide(c.getBaseAmount(), 2, RoundingMode.HALF_UP)
                    : null;
            BigDecimal net = signed(c);
            all.add(new TxnRow(t.getId(), t.getReferenceNo(), c.getCreatedAt(),
                    customer == null ? null : customer.getDisplayName() + " · " + customer.getAccountCode(), t.getType().label(),
                    c.getBaseAmount(), t.getStatus().name(), percent, c.getCommissionAmount(), null, net, c.getStatus(),
                    c.getCreditTxnId() == null ? null : c.getCreatedAt(), c.getLevelRole()));
        }
        Comparator<TxnRow> cmp = "amount".equalsIgnoreCase(sort) ? Comparator.comparing(TxnRow::commissionAmount)
                : Comparator.comparing(TxnRow::createdAt);
        if (sort == null || !sort.endsWith("_asc")) cmp = cmp.reversed();
        all.sort(cmp);

        long totalCount = all.size();
        int from = Math.max(0, page * size);
        int to = Math.min(all.size(), from + size);
        List<TxnRow> pageRows = from >= all.size() ? List.of() : all.subList(from, to);
        return new TxnPage(pageRows, totalCount, page, size);
    }

    // ---- helpers ----

    /** The earner accounts in scope that match the people-filters (role / id / name / parent distributor or master). */
    private List<AgentAccount> earners(AgentAccount actor, Map<Long, AgentAccount> byId, Set<Long> scope, Filter f) {
        return byId.values().stream()
                .filter(a -> scope.contains(a.getId()) && a.getRole() != AccountRole.ADMIN)
                .filter(a -> f == null || f.role() == null || f.role().isBlank() || a.getRole().name().equalsIgnoreCase(f.role()))
                .filter(a -> matches(f == null ? null : f.userId(), a.getAccountCode()))
                .filter(a -> f == null || f.name() == null || f.name().isBlank()
                        || contains(a.getDisplayName(), f.name()) || contains(a.getBusinessName(), f.name()))
                .filter(a -> ancestorMatches(a, AccountRole.DISTRIBUTOR, f == null ? null : f.distributorName()))
                .filter(a -> ancestorMatches(a, AccountRole.MASTER_DISTRIBUTOR, f == null ? null : f.masterDistributorName()))
                .sorted(Comparator.comparing(AgentAccount::getAccountCode))
                .toList();
    }

    private static boolean matches(String query, String value) {
        return query == null || query.isBlank() || (value != null && value.toLowerCase().contains(query.toLowerCase()));
    }

    private static boolean contains(String value, String query) {
        return value != null && value.toLowerCase().contains(query.toLowerCase());
    }

    /** True when the filter is empty, or an ancestor of {@code a} with the given role matches the name query. */
    private static boolean ancestorMatches(AgentAccount a, AccountRole role, String query) {
        if (query == null || query.isBlank()) return true;
        for (AgentAccount cur = a; cur != null; cur = cur.getParent()) {
            if (cur.getRole() == role && (contains(cur.getDisplayName(), query) || contains(cur.getBusinessName(), query))) {
                return true;
            }
        }
        return false;
    }

    private BigDecimal signed(CommissionEntry c) {
        return "REVERSED".equals(c.getStatus()) ? c.getCommissionAmount().negate() : c.getCommissionAmount();
    }

    private static String status(BigDecimal paid, BigDecimal pending) {
        boolean hasPaid = paid.signum() > 0;
        boolean hasPending = pending.signum() > 0;
        if (hasPaid && hasPending) return "Partial";
        if (hasPaid) return "Paid";
        if (hasPending) return "Pending";
        return "None";
    }

    /** Expected commission from still-PENDING transactions, per earner (its own share). */
    private Map<Long, BigDecimal> pendingByEarner(Set<Long> earnerIds, Loaded d) {
        Map<Long, BigDecimal> out = new LinkedHashMap<>();
        for (FinancialTransaction t : transactions.findByStatus(TxnStatus.PENDING)) {
            if (t.getType() == TxnType.WALLET_LOAD) continue;
            AgentAccount initiator = d.byId().get(t.getInitiatorAccountId());
            if (initiator == null) continue;
            for (Long earnerId : earnerIds) {
                AgentAccount earner = d.byId().get(earnerId);
                if (earner == null) continue;
                BigDecimal share = engine.expectedShare(t, initiator, earner);
                if (share.signum() > 0) out.merge(earnerId, share, BigDecimal::add);
            }
        }
        return out;
    }

    private BigDecimal pendingForEarners(Set<Long> earnerIds, Loaded d) {
        return pendingByEarner(earnerIds, d).values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Active commission shares configured for a level, across services (used for the "Commission Rate" column). */
    private List<RateInfo> ratesForRole(String role) {
        LocalDate today = LocalDate.now(zone);
        List<RateInfo> out = new ArrayList<>();
        for (CommissionRule r : rules.findAllByOrderByServiceCodeAscEffectiveFromDesc()) {
            boolean active = "ACTIVE".equals(r.getStatus()) && !r.getEffectiveFrom().isAfter(today)
                    && (r.getEffectiveTo() == null || !r.getEffectiveTo().isBefore(today));
            if (!active) continue;
            for (CommissionShare s : r.getShares()) {
                if (s.getLevelRole().equals(role)) {
                    out.add(new RateInfo(r.getServiceCode(), r.getCalcType(), s.getRate(), s.getFixedAmount()));
                }
            }
        }
        return out;
    }

    private static String rateLabel(List<RateInfo> rates) {
        if (rates.isEmpty()) return "—";
        return rates.stream().map(r -> "PERCENT".equals(r.calcType()) && r.rate() != null
                ? trim(r.rate()) + "%"
                : (r.fixedAmount() != null ? "₹" + trim(r.fixedAmount()) : "—"))
                .distinct().limit(4).collect(Collectors.joining(", "));
    }

    private static String trim(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    // ---- export report builders (respect the same filters) ----

    public record ExportTxn(String earnerCode, String earnerName, String earnerRole, OffsetDateTime createdAt, String transactionRef,
                            String customer, String transactionType, BigDecimal transactionAmount, String transactionStatus,
                            BigDecimal commissionPercent, BigDecimal commissionAmount, BigDecimal netCommission, String commissionStatus,
                            String levelRole) {
    }

    public record RoleRow(String role, long users, BigDecimal totalCommission, BigDecimal paid, BigDecimal pending) {
    }

    /** Transaction-wise commission across the whole scope (or one account when {@code accountId} is given). */
    @Transactional(readOnly = true)
    public List<ExportTxn> transactionReport(AgentAccount actor, Filter f, Long accountId) {
        requireAccess(actor);
        Loaded d = load();
        Set<Long> scope = scope(actor);
        Set<Long> earnerIds = earners(actor, d.byId(), scope, f).stream().map(AgentAccount::getId).collect(Collectors.toSet());
        if (accountId != null) {
            requireInScope(actor, accountId);
            earnerIds = Set.of(accountId);
        }
        List<ExportTxn> rows = new ArrayList<>();
        for (CommissionEntry c : d.entries()) {
            if (c.getEarnerAccountId() == null || !earnerIds.contains(c.getEarnerAccountId())) continue;
            if (!inWindow(c.getCreatedAt(), f)) continue;
            if (f != null && f.status() != null && !f.status().isBlank() && !f.status().equalsIgnoreCase(c.getStatus())) continue;
            FinancialTransaction t = d.txnById().get(c.getSourceTxnId());
            if (t == null) continue;
            if (f != null && f.transactionId() != null && !f.transactionId().isBlank()
                    && (t.getReferenceNo() == null || !t.getReferenceNo().toLowerCase().contains(f.transactionId().toLowerCase()))) {
                continue;
            }
            AgentAccount earner = d.byId().get(c.getEarnerAccountId());
            AgentAccount customer = t.getInitiatorAccountId() == null ? null : d.byId().get(t.getInitiatorAccountId());
            BigDecimal percent = c.getBaseAmount() != null && c.getBaseAmount().signum() > 0
                    ? c.getCommissionAmount().multiply(BigDecimal.valueOf(100)).divide(c.getBaseAmount(), 2, RoundingMode.HALF_UP) : null;
            rows.add(new ExportTxn(earner == null ? null : earner.getAccountCode(), earner == null ? null : earner.getDisplayName(),
                    earner == null ? null : earner.getRole().name(), c.getCreatedAt(), t.getReferenceNo(),
                    customer == null ? null : customer.getDisplayName() + " · " + customer.getAccountCode(), t.getType().label(),
                    c.getBaseAmount(), t.getStatus().name(), percent, c.getCommissionAmount(), signed(c), c.getStatus(), c.getLevelRole()));
        }
        rows.sort(Comparator.comparing(ExportTxn::createdAt).reversed());
        return rows;
    }

    /** Role-wise totals across the scope. */
    @Transactional(readOnly = true)
    public List<RoleRow> roleReport(AgentAccount actor, Filter f) {
        Map<String, RoleRow> byRole = new LinkedHashMap<>();
        for (UserRow u : users(actor, f)) {
            RoleRow r = byRole.get(u.role());
            if (r == null) {
                byRole.put(u.role(), new RoleRow(u.role(), 1, u.totalCommission(), u.paidCommission(), u.pendingCommission()));
            } else {
                byRole.put(u.role(), new RoleRow(u.role(), r.users() + 1, r.totalCommission().add(u.totalCommission()),
                        r.paid().add(u.paidCommission()), r.pending().add(u.pendingCommission())));
            }
        }
        return new ArrayList<>(byRole.values());
    }

    /** Date-wise commission totals (credited net) across the scope. */
    @Transactional(readOnly = true)
    public List<DateSummary> dateReport(AgentAccount actor, Filter f) {
        requireAccess(actor);
        Loaded d = load();
        Set<Long> scope = scope(actor);
        Set<Long> earnerIds = earners(actor, d.byId(), scope, f).stream().map(AgentAccount::getId).collect(Collectors.toSet());
        Map<LocalDate, BigDecimal> byDate = new LinkedHashMap<>();
        Map<LocalDate, Long> countByDate = new LinkedHashMap<>();
        for (CommissionEntry c : d.entries()) {
            if (c.getEarnerAccountId() == null || !earnerIds.contains(c.getEarnerAccountId())) continue;
            if (!inWindow(c.getCreatedAt(), f)) continue;
            LocalDate day = c.getCreatedAt().atZoneSameInstant(zone).toLocalDate();
            byDate.merge(day, signed(c), BigDecimal::add);
            countByDate.merge(day, 1L, Long::sum);
        }
        return byDate.entrySet().stream()
                .map(e -> new DateSummary(e.getKey(), countByDate.get(e.getKey()), e.getValue()))
                .sorted(Comparator.comparing(DateSummary::date).reversed()).toList();
    }
}
