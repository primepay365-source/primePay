package com.primepay.controller;

import com.primepay.model.ApiResponse;
import com.primepay.security.CurrentActor;
import com.primepay.service.SupportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Help & Support")
@RestController
@RequestMapping("/api/v1/support")
public class SupportController {
    private final SupportService service;
    private final CurrentActor currentActor;

    public SupportController(SupportService service, CurrentActor currentActor) {
        this.service = service;
        this.currentActor = currentActor;
    }

    @Operation(summary = "Your support tickets (all tickets for a Platform Admin)")
    @GetMapping("/tickets")
    public ApiResponse<List<SupportService.TicketView>> tickets() {
        return ApiResponse.ok(service.list(currentActor.require()));
    }

    public record RaiseBody(@NotBlank @Size(min = 3, max = 160) String subject,
                            @NotBlank @Size(min = 5, max = 2000) String message,
                            Long transactionId) {
    }

    @Operation(summary = "Raise a support ticket")
    @PostMapping("/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<SupportService.TicketView> raise(@Valid @RequestBody RaiseBody body) {
        return ApiResponse.ok(service.raise(currentActor.require(), body.subject(), body.message(), body.transactionId()));
    }

    public record StatusBody(@NotBlank String status, @Size(max = 2000) String note) {
    }

    @Operation(summary = "Platform Admin: move a ticket to IN_PROGRESS or RESOLVED, with an optional note")
    @PatchMapping("/tickets/{id}")
    public ApiResponse<SupportService.TicketView> update(@PathVariable Long id, @Valid @RequestBody StatusBody body) {
        return ApiResponse.ok(service.updateStatus(currentActor.require(), id, body.status(), body.note()));
    }
}
