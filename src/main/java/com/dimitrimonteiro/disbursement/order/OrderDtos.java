package com.dimitrimonteiro.disbursement.order;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class OrderDtos {

    private OrderDtos() {}

    public record CreateOrderRequest(
            @NotBlank @Size(max = 160) String payeeName,
            @NotBlank @Size(max = 32) String payeeTaxId,
            @NotBlank @Size(max = 500) String description,
            @NotBlank @Size(max = 64) String budgetLine,
            @NotNull @DecimalMin(value = "0.01", message = "amount must be positive")
                    BigDecimal amount,
            @Pattern(regexp = "^[A-Z]{3}$", message = "currency must be an ISO 4217 code")
                    String currency) {

        public String currencyOrDefault() {
            return currency == null || currency.isBlank() ? "BRL" : currency;
        }
    }

    public record ReasonRequest(@Size(max = 500) String reason) {}

    public record OrderResponse(
            UUID id,
            String protocol,
            String payeeName,
            String payeeTaxId,
            String description,
            String budgetLine,
            BigDecimal amount,
            String currency,
            String status,
            UUID createdBy,
            UUID verifiedBy,
            UUID approvedBy,
            UUID settledBy,
            Instant slaDueAt,
            boolean overdue,
            Instant escalatedAt,
            String rejectionReason,
            Instant createdAt,
            Instant updatedAt) {

        public static OrderResponse from(PaymentOrder order, Instant now) {
            return new OrderResponse(
                    order.getId(),
                    order.getProtocol(),
                    order.getPayeeName(),
                    order.getPayeeTaxId(),
                    order.getDescription(),
                    order.getBudgetLine(),
                    order.getAmount(),
                    order.getCurrency(),
                    order.getStatus().name(),
                    order.getCreatedBy(),
                    order.getVerifiedBy(),
                    order.getApprovedBy(),
                    order.getSettledBy(),
                    order.getSlaDueAt(),
                    order.isOverdue(now),
                    order.getEscalatedAt(),
                    order.getRejectionReason(),
                    order.getCreatedAt(),
                    order.getUpdatedAt());
        }
    }

    public record AuditEventResponse(
            UUID id,
            UUID actorId,
            String action,
            String fromStatus,
            String toStatus,
            String detail,
            Instant createdAt) {

        public static AuditEventResponse from(AuditEvent event) {
            return new AuditEventResponse(
                    event.getId(),
                    event.getActorId(),
                    event.getAction().name(),
                    event.getFromStatus() == null ? null : event.getFromStatus().name(),
                    event.getToStatus().name(),
                    event.getDetail(),
                    event.getCreatedAt());
        }
    }
}
