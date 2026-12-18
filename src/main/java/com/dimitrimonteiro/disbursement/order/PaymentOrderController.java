package com.dimitrimonteiro.disbursement.order;

import com.dimitrimonteiro.disbursement.auth.AuthenticatedUser;
import com.dimitrimonteiro.disbursement.common.PageResponse;
import com.dimitrimonteiro.disbursement.ledger.LedgerDtos;
import com.dimitrimonteiro.disbursement.ledger.LedgerService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Role checks live here (@PreAuthorize); segregation-of-duties and state checks live in the
 * domain/service, with database constraints as backstop. AUDITOR is read-only by construction: no
 * write endpoint accepts the role.
 */
@RestController
@RequestMapping("/api/v1/payment-orders")
@SecurityRequirement(name = "bearerAuth")
public class PaymentOrderController {

    private final PaymentOrderService service;
    private final LedgerService ledger;

    public PaymentOrderController(PaymentOrderService service, LedgerService ledger) {
        this.service = service;
        this.ledger = ledger;
    }

    @PostMapping
    @PreAuthorize("hasRole('REQUESTER')")
    ResponseEntity<OrderDtos.OrderResponse> create(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody OrderDtos.CreateOrderRequest request) {
        var created = service.create(actor, request, idempotencyKey);
        HttpStatus status = created.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .body(OrderDtos.OrderResponse.from(created.order(), service.now()));
    }

    @GetMapping
    PageResponse<OrderDtos.OrderResponse> list(
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(defaultValue = "false") boolean overdue,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(
                service.search(status, overdue, pageable)
                        .map(order -> OrderDtos.OrderResponse.from(order, service.now())));
    }

    @GetMapping("/{id}")
    OrderDtos.OrderResponse get(@PathVariable UUID id) {
        return OrderDtos.OrderResponse.from(service.get(id), service.now());
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasRole('REQUESTER')")
    OrderDtos.OrderResponse submit(
            @AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID id) {
        return respond(service.submit(actor, id));
    }

    @PostMapping("/{id}/verify")
    @PreAuthorize("hasRole('VERIFIER')")
    OrderDtos.OrderResponse verify(
            @AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID id) {
        return respond(service.verify(actor, id));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('APPROVER')")
    OrderDtos.OrderResponse approve(
            @AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID id) {
        return respond(service.approve(actor, id));
    }

    @PostMapping("/{id}/settle")
    @PreAuthorize("hasRole('TREASURY')")
    OrderDtos.OrderResponse settle(
            @AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID id) {
        return respond(service.settle(actor, id));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('VERIFIER', 'APPROVER')")
    OrderDtos.OrderResponse reject(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) OrderDtos.ReasonRequest request) {
        return respond(service.reject(actor, id, reason(request)));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasRole('REQUESTER')")
    OrderDtos.OrderResponse cancel(
            @AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID id) {
        return respond(service.cancel(actor, id));
    }

    @PostMapping("/{id}/reverse")
    @PreAuthorize("hasRole('TREASURY')")
    OrderDtos.OrderResponse reverse(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) OrderDtos.ReasonRequest request) {
        return respond(service.reverse(actor, id, reason(request)));
    }

    @PostMapping("/{id}/escalate")
    @PreAuthorize("hasAnyRole('APPROVER', 'TREASURY')")
    OrderDtos.OrderResponse escalate(
            @AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID id) {
        return respond(service.escalate(actor, id));
    }

    @GetMapping("/{id}/audit-trail")
    List<OrderDtos.AuditEventResponse> auditTrail(@PathVariable UUID id) {
        return service.auditTrail(id).stream().map(OrderDtos.AuditEventResponse::from).toList();
    }

    @GetMapping("/{id}/journal-entries")
    List<LedgerDtos.JournalEntryResponse> journalEntries(@PathVariable UUID id) {
        service.get(id);
        return ledger.entriesForOrder(id).stream()
                .map(LedgerDtos.JournalEntryResponse::from)
                .toList();
    }

    private OrderDtos.OrderResponse respond(PaymentOrder order) {
        return OrderDtos.OrderResponse.from(order, service.now());
    }

    private String reason(OrderDtos.ReasonRequest request) {
        return request == null ? null : request.reason();
    }
}
