package com.primepay.controller;

import com.primepay.entity.AgentAccount;
import com.primepay.model.ApiResponse;
import com.primepay.security.CurrentActor;
import com.primepay.service.CommissionManagementService;
import com.primepay.service.CommissionManagementService.Dashboard;
import com.primepay.service.CommissionManagementService.DateSummary;
import com.primepay.service.CommissionManagementService.ExportTxn;
import com.primepay.service.CommissionManagementService.Filter;
import com.primepay.service.CommissionManagementService.RoleRow;
import com.primepay.service.CommissionManagementService.TxnPage;
import com.primepay.service.CommissionManagementService.UserDetail;
import com.primepay.service.CommissionManagementService.UserPage;
import com.primepay.service.CommissionManagementService.UserRow;
import com.primepay.util.CsvWriter;
import com.primepay.util.PdfReport;
import com.primepay.util.XlsxWriter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Commission Management console: pick any user, role, distributor or date range in your scope and see the commission
 * earned and every transaction that generated it. Read-only over the existing commission data; the Platform Admin
 * sees the whole platform, a distributor only its own subtree.
 */
@Tag(name = "Commission management")
@RestController
@RequestMapping("/api/v1/commissions/management")
public class CommissionManagementController {
    private final CurrentActor currentActor;
    private final CommissionManagementService service;
    private final ZoneId zone;

    public CommissionManagementController(CurrentActor currentActor, CommissionManagementService service,
                                          @Value("${app.business-timezone:Asia/Kolkata}") String zone) {
        this.currentActor = currentActor;
        this.service = service;
        this.zone = ZoneId.of(zone);
    }

    private Filter filter(String role, String userId, String name, String distributorName, String masterDistributorName,
                          LocalDate dateFrom, LocalDate dateTo, String transactionId, String status) {
        return new Filter(role, userId, name, distributorName, masterDistributorName, dateFrom, dateTo, transactionId, status);
    }

    @Operation(summary = "Commission summary cards for the current scope and filters")
    @GetMapping("/dashboard")
    public ApiResponse<Dashboard> dashboard(@RequestParam(required = false) String role, @RequestParam(required = false) String userId,
                                            @RequestParam(required = false) String name, @RequestParam(required = false) String distributorName,
                                            @RequestParam(required = false) String masterDistributorName,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                            @RequestParam(required = false) String transactionId, @RequestParam(required = false) String status) {
        return ApiResponse.ok(service.dashboard(currentActor.require(),
                filter(role, userId, name, distributorName, masterDistributorName, dateFrom, dateTo, transactionId, status)));
    }

    @Operation(summary = "User-wise commission table (server-side sorted and paginated; page sizes up to 1000)")
    @GetMapping("/users")
    public ApiResponse<UserPage> users(@RequestParam(required = false) String role, @RequestParam(required = false) String userId,
                                       @RequestParam(required = false) String name, @RequestParam(required = false) String distributorName,
                                       @RequestParam(required = false) String masterDistributorName,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                       @RequestParam(required = false) String transactionId, @RequestParam(required = false) String status,
                                       @RequestParam(required = false) String commissionStatus, @RequestParam(required = false) String sort,
                                       @RequestParam(required = false) String dir, @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "10") int size) {
        Filter f = filter(role, userId, name, distributorName, masterDistributorName, dateFrom, dateTo, transactionId, status);
        return ApiResponse.ok(service.usersPage(currentActor.require(), f, commissionStatus, sort, dir, Math.max(page, 0), Math.min(Math.max(size, 1), 1000)));
    }

    @Operation(summary = "Commission drill-down for one user")
    @GetMapping("/users/{id}")
    public ApiResponse<UserDetail> userDetail(@PathVariable Long id) {
        return ApiResponse.ok(service.userDetail(currentActor.require(), id));
    }

    @Operation(summary = "Transaction-wise commission breakdown for one user (paginated)")
    @GetMapping("/users/{id}/transactions")
    public ApiResponse<TxnPage> userTransactions(@PathVariable Long id,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                                 @RequestParam(required = false) String transactionId, @RequestParam(required = false) String status,
                                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size,
                                                 @RequestParam(required = false) String sort) {
        Filter f = filter(null, null, null, null, null, dateFrom, dateTo, transactionId, status);
        return ApiResponse.ok(service.userTransactions(currentActor.require(), id, f, page, Math.min(Math.max(size, 1), 200), sort));
    }

    // ---- exports (respect the current filters) ----

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm");

    @GetMapping(value = "/export.csv", produces = "text/csv")
    public ResponseEntity<byte[]> exportCsv(@RequestParam(defaultValue = "users") String report, @RequestParam(required = false) Long accountId,
                                            @RequestParam(required = false) String role, @RequestParam(required = false) String userId,
                                            @RequestParam(required = false) String name, @RequestParam(required = false) String distributorName,
                                            @RequestParam(required = false) String masterDistributorName,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                            @RequestParam(required = false) String transactionId, @RequestParam(required = false) String status) {
        AgentAccount me = currentActor.require();
        Filter f = filter(role, userId, name, distributorName, masterDistributorName, dateFrom, dateTo, transactionId, status);
        switch (report) {
            case "transactions" -> {
                CsvWriter csv = new CsvWriter("Earner code", "Earner", "Role", "Date", "Transaction", "Customer", "Type",
                        "Transaction amount", "Transaction status", "Commission %", "Commission", "Net", "Commission status", "Level");
                for (ExportTxn r : service.transactionReport(me, f, accountId)) {
                    csv.row(r.earnerCode(), r.earnerName(), r.earnerRole(), r.createdAt(), r.transactionRef(), r.customer(), r.transactionType(),
                            r.transactionAmount(), r.transactionStatus(), r.commissionPercent(), r.commissionAmount(), r.netCommission(),
                            r.commissionStatus(), r.levelRole());
                }
                return csv.download("primepay-commission-transactions.csv");
            }
            case "role" -> {
                CsvWriter csv = new CsvWriter("Role", "Users", "Total commission", "Paid", "Pending");
                for (RoleRow r : service.roleReport(me, f)) {
                    csv.row(r.role(), r.users(), r.totalCommission(), r.paid(), r.pending());
                }
                return csv.download("primepay-commission-by-role.csv");
            }
            case "date" -> {
                CsvWriter csv = new CsvWriter("Date", "Transactions", "Commission");
                for (DateSummary r : service.dateReport(me, f)) {
                    csv.row(r.date(), r.transactions(), r.commission());
                }
                return csv.download("primepay-commission-by-date.csv");
            }
            default -> {
                CsvWriter csv = userCsvHeader();
                for (UserRow r : service.users(me, f)) {
                    userCsvRow(csv, r);
                }
                return csv.download("primepay-commission-by-user.csv");
            }
        }
    }

    @GetMapping(value = "/export.xlsx")
    public ResponseEntity<byte[]> exportXlsx(@RequestParam(defaultValue = "users") String report, @RequestParam(required = false) Long accountId,
                                             @RequestParam(required = false) String role, @RequestParam(required = false) String userId,
                                             @RequestParam(required = false) String name, @RequestParam(required = false) String distributorName,
                                             @RequestParam(required = false) String masterDistributorName,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                             @RequestParam(required = false) String transactionId, @RequestParam(required = false) String status) {
        AgentAccount me = currentActor.require();
        Filter f = filter(role, userId, name, distributorName, masterDistributorName, dateFrom, dateTo, transactionId, status);
        switch (report) {
            case "transactions" -> {
                XlsxWriter x = new XlsxWriter("Commission transactions", "Earner code", "Earner", "Role", "Date", "Transaction", "Customer",
                        "Type", "Transaction amount", "Transaction status", "Commission %", "Commission", "Net", "Commission status", "Level");
                for (ExportTxn r : service.transactionReport(me, f, accountId)) {
                    x.row(r.earnerCode(), r.earnerName(), r.earnerRole(), fmt(r.createdAt()), r.transactionRef(), r.customer(), r.transactionType(),
                            r.transactionAmount(), r.transactionStatus(), r.commissionPercent(), r.commissionAmount(), r.netCommission(),
                            r.commissionStatus(), r.levelRole());
                }
                return x.download("primepay-commission-transactions.xlsx");
            }
            case "role" -> {
                XlsxWriter x = new XlsxWriter("Commission by role", "Role", "Users", "Total commission", "Paid", "Pending");
                for (RoleRow r : service.roleReport(me, f)) {
                    x.row(r.role(), r.users(), r.totalCommission(), r.paid(), r.pending());
                }
                return x.download("primepay-commission-by-role.xlsx");
            }
            case "date" -> {
                XlsxWriter x = new XlsxWriter("Commission by date", "Date", "Transactions", "Commission");
                for (DateSummary r : service.dateReport(me, f)) {
                    x.row(r.date().toString(), r.transactions(), r.commission());
                }
                return x.download("primepay-commission-by-date.xlsx");
            }
            default -> {
                XlsxWriter x = new XlsxWriter("Commission by user", "User ID", "User name", "Business", "Role", "Parent", "Total txns",
                        "Successful txns", "Transaction amount", "Commission rate", "Total commission", "Paid", "Pending", "Status");
                for (UserRow r : service.users(me, f)) {
                    x.row(r.accountCode(), r.name(), r.businessName(), r.role(), r.parentName(), r.totalTransactions(), r.successfulTransactions(),
                            r.totalTransactionAmount(), r.commissionRate(), r.totalCommission(), r.paidCommission(), r.pendingCommission(), r.commissionStatus());
                }
                return x.download("primepay-commission-by-user.xlsx");
            }
        }
    }

    @GetMapping(value = "/export.pdf")
    public ResponseEntity<byte[]> exportPdf(@RequestParam(defaultValue = "users") String report, @RequestParam(required = false) Long accountId,
                                            @RequestParam(required = false) String role, @RequestParam(required = false) String userId,
                                            @RequestParam(required = false) String name, @RequestParam(required = false) String distributorName,
                                            @RequestParam(required = false) String masterDistributorName,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                            @RequestParam(required = false) String transactionId, @RequestParam(required = false) String status) {
        AgentAccount me = currentActor.require();
        Filter f = filter(role, userId, name, distributorName, masterDistributorName, dateFrom, dateTo, transactionId, status);
        String window = "Generated " + fmt(OffsetDateTime.now(zone)) + (dateFrom != null || dateTo != null
                ? " · " + (dateFrom == null ? "…" : dateFrom) + " to " + (dateTo == null ? "…" : dateTo) : "");
        switch (report) {
            case "transactions" -> {
                List<String[]> rows = new ArrayList<>();
                for (ExportTxn r : service.transactionReport(me, f, accountId)) {
                    rows.add(new String[]{fmt(r.createdAt()), r.transactionRef(), str(r.earnerName()), str(r.customer()), r.transactionType(),
                            money(r.transactionAmount()), pct(r.commissionPercent()), money(r.commissionAmount()), str(r.commissionStatus())});
                }
                return new PdfReport("Commission — transaction-wise").meta(window)
                        .table(new String[]{"Date", "Transaction", "Earner", "Customer", "Type", "Amount", "Comm %", "Commission", "Status"}, rows)
                        .note("Simulated data — development only.").download("primepay-commission-transactions.pdf");
            }
            case "role" -> {
                List<String[]> rows = new ArrayList<>();
                for (RoleRow r : service.roleReport(me, f)) {
                    rows.add(new String[]{r.role(), String.valueOf(r.users()), money(r.totalCommission()), money(r.paid()), money(r.pending())});
                }
                return new PdfReport("Commission — role-wise").meta(window)
                        .table(new String[]{"Role", "Users", "Total", "Paid", "Pending"}, rows)
                        .note("Simulated data — development only.").download("primepay-commission-by-role.pdf");
            }
            case "date" -> {
                List<String[]> rows = new ArrayList<>();
                for (DateSummary r : service.dateReport(me, f)) {
                    rows.add(new String[]{r.date().toString(), String.valueOf(r.transactions()), money(r.commission())});
                }
                return new PdfReport("Commission — date-wise").meta(window)
                        .table(new String[]{"Date", "Transactions", "Commission"}, rows)
                        .note("Simulated data — development only.").download("primepay-commission-by-date.pdf");
            }
            default -> {
                List<String[]> rows = new ArrayList<>();
                for (UserRow r : service.users(me, f)) {
                    rows.add(new String[]{r.accountCode(), str(r.name()), r.role(), str(r.parentName()), String.valueOf(r.successfulTransactions()),
                            money(r.totalTransactionAmount()), money(r.totalCommission()), money(r.paidCommission()), money(r.pendingCommission()), r.commissionStatus()});
                }
                return new PdfReport("Commission — user-wise").meta(window)
                        .table(new String[]{"User ID", "Name", "Role", "Parent", "Success txns", "Txn amount", "Total", "Paid", "Pending", "Status"}, rows)
                        .note("Simulated data — development only.").download("primepay-commission-by-user.pdf");
            }
        }
    }

    private static CsvWriter userCsvHeader() {
        return new CsvWriter("User ID", "User name", "Business", "Role", "Parent", "Total txns", "Successful txns",
                "Transaction amount", "Commission rate", "Total commission", "Paid", "Pending", "Status");
    }

    private static void userCsvRow(CsvWriter csv, UserRow r) {
        csv.row(r.accountCode(), r.name(), r.businessName(), r.role(), r.parentName(), r.totalTransactions(), r.successfulTransactions(),
                r.totalTransactionAmount(), r.commissionRate(), r.totalCommission(), r.paidCommission(), r.pendingCommission(), r.commissionStatus());
    }

    private String fmt(OffsetDateTime t) {
        return t == null ? "" : t.atZoneSameInstant(zone).format(DT);
    }

    private static String str(String s) {
        return s == null ? "" : s;
    }

    private static String money(BigDecimal v) {
        return v == null ? "0.00" : v.toPlainString();
    }

    private static String pct(BigDecimal v) {
        return v == null ? "" : v.toPlainString() + "%";
    }
}
