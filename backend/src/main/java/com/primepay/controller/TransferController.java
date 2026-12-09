package com.primepay.controller;

import com.primepay.entity.AgentAccount;
import com.primepay.exception.BusinessException;
import com.primepay.model.ApiResponse;
import com.primepay.model.TransactionView;
import com.primepay.security.CurrentActor;
import com.primepay.service.AuditService;
import com.primepay.service.TransactionQueryService;
import com.primepay.service.TransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Direct wallet-to-wallet transfers from an account to the accounts immediately below it. */
@Tag(name = "Wallet transfers")
@RestController
@RequestMapping("/api/v1/transfers")
public class TransferController {
    private final TransferService transfers;
    private final CurrentActor currentActor;
    private final TransactionQueryService query;
    private final AuditService audit;

    public TransferController(TransferService transfers, CurrentActor currentActor, TransactionQueryService query, AuditService audit) {
        this.transfers = transfers;
        this.currentActor = currentActor;
        this.query = query;
        this.audit = audit;
    }

    @Operation(summary = "The accounts directly below you that you can transfer funds to")
    @GetMapping("/recipients")
    public ApiResponse<List<TransferService.Recipient>> recipients() {
        return ApiResponse.ok(transfers.directChildren(currentActor.require()));
    }

    public record TransferBody(@NotNull Long childId,
                               @NotNull @DecimalMin("1.00") @Digits(integer = 17, fraction = 2) BigDecimal amount) {
    }

    @Operation(summary = "Transfer funds from your main wallet to a direct subordinate. Requires an Idempotency-Key header.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<TransactionView> transfer(@RequestHeader("Idempotency-Key") String idempotencyKey, @Valid @RequestBody TransferBody body) {
        AgentAccount me = currentActor.require();
        try {
            return ApiResponse.ok(TransactionView.of(transfers.transferToChild(me, body.childId(), body.amount(), idempotencyKey), query.accountMap()),
                    "Funds transferred");
        } catch (BusinessException e) {
            audit.recordIndependent(me.getId(), me.getAccountCode(), "WALLET_TRANSFER", "TRANSACTION", null, AuditService.FAILED, e.code() + ": " + e.getMessage());
            throw e;
        }
    }
}
