package com.primepay.controller;

import com.primepay.model.ApiResponse;
import com.primepay.model.TransactionView;
import com.primepay.security.CurrentActor;
import com.primepay.service.AddFundsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** POS (card-machine) collections — a pay-in channel. Simulated: a recorded swipe credits the main wallet. */
@Tag(name = "POS collection")
@RestController
@RequestMapping("/api/v1/pos")
@ConditionalOnProperty(name = "app.services.pos.enabled", havingValue = "true")
public class PosController {
    private final AddFundsService service;
    private final CurrentActor currentActor;

    public PosController(AddFundsService service, CurrentActor currentActor) {
        this.service = service;
        this.currentActor = currentActor;
    }

    @Operation(summary = "The agent's POS terminal id and the current POS charge/limits")
    @GetMapping
    public ApiResponse<AddFundsService.ChannelInfo> info() {
        return ApiResponse.ok(service.channelInfo(currentActor.require(), "POS"));
    }

    public record CollectBody(@NotNull @DecimalMin("1.00") @Digits(integer = 17, fraction = 2) BigDecimal amount,
                              @NotBlank @Size(max = 160) String customerName,
                              @Pattern(regexp = "|[0-9]{10}", message = "Enter a 10-digit mobile number") String mobile,
                              @NotBlank @Pattern(regexp = "VISA|MASTERCARD|RUPAY", message = "Card type must be Visa, Mastercard or RuPay") String cardNetwork,
                              @NotBlank @Pattern(regexp = "[0-9]{4}", message = "Enter the last 4 digits of the card") String cardLast4) {
    }

    @Operation(summary = "Record a simulated POS card collection; the net is credited to the main wallet")
    @PostMapping("/collect")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AddFundsService.InstantResult> collect(@Valid @RequestBody CollectBody body) {
        return ApiResponse.ok(service.collect(currentActor.require(), "POS", body.amount(), body.customerName(), body.mobile(), body.cardNetwork(), body.cardLast4(), null));
    }

    @Operation(summary = "The agent's recent POS collections")
    @GetMapping("/history")
    public ApiResponse<List<TransactionView>> history() {
        return ApiResponse.ok(service.channelHistory(currentActor.require(), "POS"));
    }
}
