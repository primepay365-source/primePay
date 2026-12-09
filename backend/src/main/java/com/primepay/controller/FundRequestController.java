package com.primepay.controller;

import com.primepay.model.ApiResponse;
import com.primepay.security.CurrentActor;
import com.primepay.service.FundRequestService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Peer fund requests: a child asks its parent for funds; the parent approves (money moves) or rejects. */
@Tag(name = "Fund requests")
@RestController
@RequestMapping("/api/v1/fund-requests")
public class FundRequestController {
    private final FundRequestService service;
    private final CurrentActor currentActor;

    public FundRequestController(FundRequestService service, CurrentActor currentActor) {
        this.service = service;
        this.currentActor = currentActor;
    }

    public record CreateBody(@NotNull @DecimalMin("1.00") @Digits(integer = 17, fraction = 2) BigDecimal amount,
                             @Size(max = 300) String note) {
    }

    @Operation(summary = "Raise a fund request to the account directly above you")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<FundRequestService.FundRequestView> create(@Valid @RequestBody CreateBody body) {
        return ApiResponse.ok(service.create(currentActor.require(), body.amount(), body.note()), "Fund request raised");
    }

    @Operation(summary = "Fund requests you have raised")
    @GetMapping("/mine")
    public ApiResponse<List<FundRequestService.FundRequestView>> mine() {
        return ApiResponse.ok(service.listMine(currentActor.require()));
    }

    @Operation(summary = "Fund requests awaiting your decision")
    @GetMapping("/incoming")
    public ApiResponse<List<FundRequestService.FundRequestView>> incoming() {
        return ApiResponse.ok(service.listIncoming(currentActor.require()));
    }

    @PostMapping("/{id}/approve")
    public ApiResponse<FundRequestService.FundRequestView> approve(@PathVariable Long id) {
        return ApiResponse.ok(service.approve(currentActor.require(), id), "Fund request approved");
    }

    public record RejectBody(@Size(max = 300) String note) {
    }

    @PostMapping("/{id}/reject")
    public ApiResponse<FundRequestService.FundRequestView> reject(@PathVariable Long id, @RequestBody(required = false) RejectBody body) {
        return ApiResponse.ok(service.reject(currentActor.require(), id, body == null ? null : body.note()), "Fund request rejected");
    }
}
