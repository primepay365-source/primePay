package com.primepay.controller;

import com.primepay.entity.AgentAccount;
import com.primepay.exception.BusinessException;
import com.primepay.model.ApiResponse;
import com.primepay.model.TransactionView;
import com.primepay.security.CurrentActor;
import com.primepay.service.AuditService;
import com.primepay.service.BillPaymentService;
import com.primepay.service.TransactionQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Recharge (prepaid mobile, DTH, data card) built on the bill-payment engine. The customer enters a number and
 * chooses the amount; the number is validated against accepted test records and the result is simulated.
 */
@Tag(name = "Recharge")
@RestController
@RequestMapping("/api/v1/recharge")
public class RechargeController {
    private final BillPaymentService bills;
    private final CurrentActor currentActor;
    private final TransactionQueryService query;
    private final AuditService audit;

    public RechargeController(BillPaymentService bills, CurrentActor currentActor, TransactionQueryService query, AuditService audit) {
        this.bills = bills;
        this.currentActor = currentActor;
        this.query = query;
        this.audit = audit;
    }

    @GetMapping("/categories")
    public ApiResponse<List<BillPaymentService.CategoryView>> categories() {
        currentActor.require();
        return ApiResponse.ok(bills.rechargeCategories());
    }

    @GetMapping("/operators")
    public ApiResponse<List<BillPaymentService.BillerView>> operators(@RequestParam(defaultValue = "MOBILE_PREPAID") String category) {
        currentActor.require();
        return ApiResponse.ok(bills.rechargeBillers(category));
    }

    public record PayBody(@NotNull Long billerId,
                          @NotBlank @Pattern(regexp = "[A-Za-z0-9]{6,20}", message = "Enter the number to recharge") String number,
                          @NotNull @DecimalMin("1.00") @Digits(integer = 17, fraction = 2) BigDecimal amount) {
    }

    @Operation(summary = "Do a recharge from the main wallet. Requires an Idempotency-Key header.")
    @PostMapping("/pay")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<TransactionView> pay(@RequestHeader("Idempotency-Key") String idempotencyKey, @Valid @RequestBody PayBody body) {
        AgentAccount me = currentActor.require();
        try {
            return ApiResponse.ok(TransactionView.of(bills.rechargePay(me, body.billerId(), body.number(), body.amount(), idempotencyKey), query.accountMap()));
        } catch (BusinessException e) {
            audit.recordIndependent(me.getId(), me.getAccountCode(), "RECHARGE", "TRANSACTION", null, AuditService.FAILED, e.code() + ": " + e.getMessage());
            throw e;
        }
    }

    @Operation(summary = "Ask the operator again for the status of a PENDING recharge")
    @PostMapping("/{transactionId}/recheck")
    public ApiResponse<TransactionView> recheck(@PathVariable Long transactionId) {
        return ApiResponse.ok(TransactionView.of(bills.recheck(currentActor.require(), transactionId), query.accountMap()));
    }
}
