package com.dimitrimonteiro.disbursement.order;

import com.dimitrimonteiro.disbursement.auth.AuthenticatedUser;
import com.dimitrimonteiro.disbursement.common.ConflictException;
import com.dimitrimonteiro.disbursement.common.InvalidRequestException;
import com.dimitrimonteiro.disbursement.common.NotFoundException;
import com.dimitrimonteiro.disbursement.config.WorkflowProperties;
import com.dimitrimonteiro.disbursement.ledger.LedgerService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrates one transition = state change + journal posting + audit event, all in a single
 * transaction. If any part fails, none of it happened — there is no state where money moved but the
 * audit trail did not.
 */
@Service
public class PaymentOrderService {

    private final PaymentOrderRepository orders;
    private final AuditEventRepository audit;
    private final LedgerService ledger;
    private final WorkflowProperties workflow;
    private final Clock clock;

    public PaymentOrderService(
            PaymentOrderRepository orders,
            AuditEventRepository audit,
            LedgerService ledger,
            WorkflowProperties workflow,
            Clock clock) {
        this.orders = orders;
        this.audit = audit;
        this.ledger = ledger;
        this.workflow = workflow;
        this.clock = clock;
    }

    public record CreatedOrder(PaymentOrder order, boolean replayed) {}

    /**
     * Idempotent creation: a retry with the same Idempotency-Key returns the original order
     * (replayed=true) instead of creating a duplicate. Reusing the key with a different payload is
     * a conflict, not a silent replay. The UNIQUE (created_by, idempotency_key) constraint is the
     * backstop for two concurrent first attempts.
     */
    @Transactional
    public CreatedOrder create(
            AuthenticatedUser actor, OrderDtos.CreateOrderRequest request, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidRequestException("Idempotency-Key header is required");
        }
        var existing = orders.findByCreatedByAndIdempotencyKey(actor.userId(), idempotencyKey);
        if (existing.isPresent()) {
            PaymentOrder order = existing.get();
            if (order.getAmount().compareTo(request.amount()) != 0
                    || !order.getPayeeName().equals(request.payeeName())) {
                throw new ConflictException(
                        "Idempotency-Key was already used with a different payload");
            }
            return new CreatedOrder(order, true);
        }
        PaymentOrder order =
                new PaymentOrder(
                        UUID.randomUUID(),
                        nextProtocol(),
                        request.payeeName(),
                        request.payeeTaxId(),
                        request.description(),
                        request.budgetLine(),
                        request.amount(),
                        request.currencyOrDefault(),
                        actor.userId(),
                        idempotencyKey);
        orders.save(order);
        record(order, actor, AuditEvent.Action.CREATED, null, "Order created");
        return new CreatedOrder(order, false);
    }

    @Transactional
    public PaymentOrder submit(AuthenticatedUser actor, UUID orderId) {
        PaymentOrder order = get(orderId);
        OrderStatus from = order.getStatus();
        order.submit(actor.userId(), slaFromNow(workflow.verificationSlaDays()));
        ledger.postCommitment(
                order.getId(), order.getProtocol(), order.getAmount(), actor.userId());
        record(order, actor, AuditEvent.Action.SUBMITTED, from, "Budget committed (empenho)");
        return order;
    }

    @Transactional
    public PaymentOrder verify(AuthenticatedUser actor, UUID orderId) {
        PaymentOrder order = get(orderId);
        OrderStatus from = order.getStatus();
        order.verify(actor.userId(), slaFromNow(workflow.approvalSlaDays()));
        ledger.postVerification(
                order.getId(), order.getProtocol(), order.getAmount(), actor.userId());
        record(order, actor, AuditEvent.Action.VERIFIED, from, "Delivery verified (liquidacao)");
        return order;
    }

    @Transactional
    public PaymentOrder approve(AuthenticatedUser actor, UUID orderId) {
        PaymentOrder order = get(orderId);
        OrderStatus from = order.getStatus();
        order.approve(actor.userId(), slaFromNow(workflow.settlementSlaDays()));
        record(order, actor, AuditEvent.Action.APPROVED, from, "Approved for payment");
        return order;
    }

    @Transactional
    public PaymentOrder settle(AuthenticatedUser actor, UUID orderId) {
        PaymentOrder order = get(orderId);
        OrderStatus from = order.getStatus();
        order.settle(actor.userId());
        ledger.postSettlement(
                order.getId(), order.getProtocol(), order.getAmount(), actor.userId());
        record(order, actor, AuditEvent.Action.SETTLED, from, "Payment settled (pagamento)");
        return order;
    }

    @Transactional
    public PaymentOrder reject(AuthenticatedUser actor, UUID orderId, String reason) {
        PaymentOrder order = get(orderId);
        OrderStatus from = order.getStatus();
        boolean wasVerified = from == OrderStatus.VERIFIED;
        order.reject(actor.userId(), reason);
        ledger.postCommitmentReversal(
                order.getId(), order.getProtocol(), order.getAmount(), actor.userId(), wasVerified);
        record(order, actor, AuditEvent.Action.REJECTED, from, reason);
        return order;
    }

    @Transactional
    public PaymentOrder cancel(AuthenticatedUser actor, UUID orderId) {
        PaymentOrder order = get(orderId);
        OrderStatus from = order.getStatus();
        order.cancel(actor.userId());
        record(order, actor, AuditEvent.Action.CANCELLED, from, "Cancelled by creator");
        return order;
    }

    @Transactional
    public PaymentOrder reverse(AuthenticatedUser actor, UUID orderId, String reason) {
        PaymentOrder order = get(orderId);
        OrderStatus from = order.getStatus();
        order.reverse();
        ledger.postSettlementReversal(
                order.getId(), order.getProtocol(), order.getAmount(), actor.userId());
        record(order, actor, AuditEvent.Action.REVERSED, from, reason);
        return order;
    }

    @Transactional
    public PaymentOrder escalate(AuthenticatedUser actor, UUID orderId) {
        PaymentOrder order = get(orderId);
        order.escalate(Instant.now(clock));
        record(
                order,
                actor,
                AuditEvent.Action.ESCALATED,
                order.getStatus(),
                "SLA breached; escalated");
        return order;
    }

    @Transactional(readOnly = true)
    public PaymentOrder get(UUID orderId) {
        return orders.findById(orderId)
                .orElseThrow(() -> new NotFoundException("Payment order not found: " + orderId));
    }

    @Transactional(readOnly = true)
    public Page<PaymentOrder> search(OrderStatus status, boolean overdue, Pageable pageable) {
        return orders.search(status, overdue, Instant.now(clock), pageable);
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> auditTrail(UUID orderId) {
        get(orderId);
        return audit.findByPaymentOrderIdOrderByCreatedAtAsc(orderId);
    }

    public Instant now() {
        return Instant.now(clock);
    }

    private Instant slaFromNow(int days) {
        return Instant.now(clock).plus(days, ChronoUnit.DAYS);
    }

    private void record(
            PaymentOrder order,
            AuthenticatedUser actor,
            AuditEvent.Action action,
            OrderStatus from,
            String detail) {
        audit.save(
                new AuditEvent(
                        order.getId(), actor.userId(), action, from, order.getStatus(), detail));
    }

    private String nextProtocol() {
        int year = Instant.now(clock).atZone(java.time.ZoneOffset.UTC).getYear();
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        return "PO-" + year + "-" + suffix;
    }
}
