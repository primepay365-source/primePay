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
import jakarta.validation.constraints.Size;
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

    @Operation(summary = "Every agent anywhere below you — the 'total agent' list the Add fund screen searches")
    @GetMapping("/agents")
    public ApiResponse<List<TransferService.NetworkAgent>> agents() {
        return ApiResponse.ok(transfers.networkAgents(currentActor.require()));
    }

    public record FundBody(@NotNull Long targetId,
                           @NotNull @DecimalMin("1.00") @Digits(integer = 17, fraction = 2) BigDecimal amount,
                           @Size(max = 10) String mode,
                           @Size(max = 120) String depositToBank,
                           @Size(max = 160) String depositFromBank,
                           @Size(max = 120) String bankBranch,
                           @Size(max = 40) String accountNumber,
                           @Size(max = 40) String chequeNumber,
                           @Size(max = 20) String chequeDate,
                           @Size(max = 32) String depositDateTime,
                           @Size(max = 80) String transReference,
                           @Size(max = 240) String remarks,
                           boolean applyIncentive) {
    }

    @Operation(summary = "Add fund to an agent in your network, recording the (simulated) bank-deposit details. Requires an Idempotency-Key header.")
    @PostMapping("/fund")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<TransactionView> fund(@RequestHeader("Idempotency-Key") String idempotencyKey, @Valid @RequestBody FundBody body) {
        AgentAccount me = currentActor.require();
        try {
            TransferService.DepositDetails details = new TransferService.DepositDetails(body.mode(), body.depositToBank(),
                    body.depositFromBank(), body.bankBranch(), body.accountNumber(), body.chequeNumber(), body.chequeDate(),
                    body.depositDateTime(), body.transReference(), body.remarks(), body.applyIncentive());
            return ApiResponse.ok(TransactionView.of(transfers.fundAgent(me, body.targetId(), body.amount(), details, idempotencyKey), query.accountMap()),
                    "Fund added");
        } catch (BusinessException e) {
            audit.recordIndependent(me.getId(), me.getAccountCode(), "ADD_FUND", "TRANSACTION", null, AuditService.FAILED, e.code() + ": " + e.getMessage());
            throw e;
        }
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
