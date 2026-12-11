package com.primepay.controller;

import com.primepay.model.AccountRole;
import com.primepay.model.ApiResponse;
import com.primepay.model.TxnStatus;
import com.primepay.model.TxnType;
import com.primepay.security.CurrentActor;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Arrays;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reference lists the UI used to hardcode: transaction types/statuses and roles come straight from the backend
 * enums (so a new type like RECHARGE shows up automatically), plus the reason/network/report-catalog lists.
 * One place, one source of truth — the frontend fetches these instead of duplicating them.
 */
@Tag(name = "Metadata")
@RestController
@RequestMapping("/api/v1/meta")
public class MetaController {
    private final CurrentActor currentActor;

    public MetaController(CurrentActor currentActor) {
        this.currentActor = currentActor;
    }

    public record Option(String value, String label) {
    }

    public record ReportDef(String key, String label, String group) {
    }

    public record Meta(List<Option> transactionTypes, List<Option> transactionStatuses, List<Option> roles,
                       List<String> cardNetworks, List<String> adjustmentReasons, List<String> reversalReasons,
                       List<ReportDef> reports) {
    }

    private static final List<String> CARD_NETWORKS = List.of("VISA", "MASTERCARD", "RUPAY");
    private static final List<String> ADJUSTMENT_REASONS = List.of(
            "Bank charge refund", "Duplicate debit correction", "Settlement difference", "Goodwill credit", "Other");
    private static final List<String> REVERSAL_REASONS = List.of(
            "Sent to wrong account", "Duplicate request", "Customer dispute", "Other");

    // Report catalog: key, label, group, and the roles that may see it (null = all roles).
    private record Report(String key, String label, String group, AccountRole[] roles) {
    }

    private static final AccountRole[] NETWORK = {AccountRole.ADMIN, AccountRole.SUPER_DISTRIBUTOR, AccountRole.MASTER_DISTRIBUTOR, AccountRole.DISTRIBUTOR};
    private static final List<Report> REPORTS = List.of(
            new Report("wallet-load", "Wallet load", "Wallet", NETWORK),
            new Report("transactions", "Transactions", "Transactions", null),
            new Report("bill-payment", "Bill payments", "Services", null),
            new Report("recharge", "Recharges", "Services", null),
            new Report("add-funds", "Add funds", "Services", null),
            new Report("payout", "Withdrawals", "Services", null),
            new Report("failed", "Failed transactions", "Transactions", null),
            new Report("commission", "Commission", "Commission", NETWORK),
            new Report("retailer", "Retailers", "Network", NETWORK),
            new Report("distributor", "Distributors", "Network", new AccountRole[]{AccountRole.ADMIN, AccountRole.SUPER_DISTRIBUTOR, AccountRole.MASTER_DISTRIBUTOR}),
            new Report("master", "Master Distributors", "Network", new AccountRole[]{AccountRole.ADMIN, AccountRole.SUPER_DISTRIBUTOR}),
            new Report("super", "Super Distributors", "Network", new AccountRole[]{AccountRole.ADMIN}),
            new Report("business", "Daily business", "Business", null),
            new Report("balances", "Wallet balances", "Wallet", null),
            new Report("audit", "Audit", "Compliance", new AccountRole[]{AccountRole.ADMIN}));

    @GetMapping
    public ApiResponse<Meta> meta() {
        AccountRole role = currentActor.require().getRole();
        List<Option> types = Arrays.stream(TxnType.values()).map(t -> new Option(t.name(), t.label())).toList();
        List<Option> statuses = Arrays.stream(TxnStatus.values()).map(s -> new Option(s.name(), title(s.name()))).toList();
        List<Option> roles = Arrays.stream(AccountRole.values()).map(r -> new Option(r.name(), title(r.name()))).toList();
        List<ReportDef> reports = REPORTS.stream()
                .filter(r -> r.roles() == null || Arrays.asList(r.roles()).contains(role))
                .map(r -> new ReportDef(r.key(), r.label(), r.group()))
                .toList();
        return ApiResponse.ok(new Meta(types, statuses, roles, CARD_NETWORKS, ADJUSTMENT_REASONS, REVERSAL_REASONS, reports));
    }

    /** WALLET_TRANSFER -> "Wallet transfer". */
    private static String title(String enumName) {
        String s = enumName.toLowerCase().replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
