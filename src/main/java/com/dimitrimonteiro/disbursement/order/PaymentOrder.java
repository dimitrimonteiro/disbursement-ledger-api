package com.dimitrimonteiro.disbursement.order;

import com.dimitrimonteiro.disbursement.common.ConflictException;
import com.dimitrimonteiro.disbursement.common.ForbiddenException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A payment order and its state machine. Transition methods enforce both the legal state graph and
 * segregation of duties; the same segregation rules exist as database CHECK constraints, so
 * bypassing this class (another service, a script, a bug) still cannot make creator ==
 * verifier/approver.
 */
@Entity
@Table(name = "payment_orders")
public class PaymentOrder {

    @Id private UUID id;

    @Column(nullable = false, unique = true)
    private String protocol;

    @Column(name = "payee_name", nullable = false)
    private String payeeName;

    @Column(name = "payee_tax_id", nullable = false)
    private String payeeTaxId;

    @Column(nullable = false)
    private String description;

    @Column(name = "budget_line", nullable = false)
    private String budgetLine;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status = OrderStatus.DRAFT;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "verified_by")
    private UUID verifiedBy;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "settled_by")
    private UUID settledBy;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(name = "sla_due_at")
    private Instant slaDueAt;

    @Column(name = "escalated_at")
    private Instant escalatedAt;

    @Column(name = "rejection_reason")
    private String rejectionReason;

    @Version
    @Column(nullable = false)
    private long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PaymentOrder() {}

    public PaymentOrder(
            UUID id,
            String protocol,
            String payeeName,
            String payeeTaxId,
            String description,
            String budgetLine,
            BigDecimal amount,
            String currency,
            UUID createdBy,
            String idempotencyKey) {
        this.id = id;
        this.protocol = protocol;
        this.payeeName = payeeName;
        this.payeeTaxId = payeeTaxId;
        this.description = description;
        this.budgetLine = budgetLine;
        this.amount = amount;
        this.currency = currency;
        this.createdBy = createdBy;
        this.idempotencyKey = idempotencyKey;
    }

    /** DRAFT -&gt; COMMITTED (empenho): budget is reserved, ledger is posted. */
    public void submit(UUID actorId, Instant slaDueAt) {
        requireStatus(OrderStatus.DRAFT, "submit");
        requireCreator(actorId, "submit");
        this.status = OrderStatus.COMMITTED;
        this.slaDueAt = slaDueAt;
    }

    /** COMMITTED -&gt; VERIFIED (liquidacao): delivery/service confirmed. */
    public void verify(UUID actorId, Instant slaDueAt) {
        requireStatus(OrderStatus.COMMITTED, "verify");
        if (actorId.equals(createdBy)) {
            throw new ForbiddenException(
                    "Segregation of duties: the creator cannot verify their own order");
        }
        this.verifiedBy = actorId;
        this.status = OrderStatus.VERIFIED;
        this.slaDueAt = slaDueAt;
        this.escalatedAt = null;
    }

    /** VERIFIED -&gt; APPROVED: a third person authorizes payment. */
    public void approve(UUID actorId, Instant slaDueAt) {
        requireStatus(OrderStatus.VERIFIED, "approve");
        if (actorId.equals(createdBy) || actorId.equals(verifiedBy)) {
            throw new ForbiddenException(
                    "Segregation of duties: approver must differ from creator and verifier");
        }
        this.approvedBy = actorId;
        this.status = OrderStatus.APPROVED;
        this.slaDueAt = slaDueAt;
        this.escalatedAt = null;
    }

    /** APPROVED -&gt; SETTLED (pagamento): treasury pays, ledger is posted. */
    public void settle(UUID actorId) {
        requireStatus(OrderStatus.APPROVED, "settle");
        this.settledBy = actorId;
        this.status = OrderStatus.SETTLED;
        this.slaDueAt = null;
    }

    public void reject(UUID actorId, String reason) {
        if (status != OrderStatus.COMMITTED && status != OrderStatus.VERIFIED) {
            throw new ConflictException("Cannot reject an order in status " + status);
        }
        if (actorId.equals(createdBy)) {
            throw new ForbiddenException(
                    "Segregation of duties: the creator cannot reject their own order");
        }
        this.status = OrderStatus.REJECTED;
        this.rejectionReason = reason;
        this.slaDueAt = null;
    }

    public void cancel(UUID actorId) {
        requireStatus(OrderStatus.DRAFT, "cancel");
        requireCreator(actorId, "cancel");
        this.status = OrderStatus.CANCELLED;
        this.slaDueAt = null;
    }

    /** SETTLED -&gt; REVERSED via a compensating journal entry, never a delete. */
    public void reverse() {
        requireStatus(OrderStatus.SETTLED, "reverse");
        this.status = OrderStatus.REVERSED;
    }

    public void escalate(Instant now) {
        if (status.isTerminal() || slaDueAt == null) {
            throw new ConflictException("Order in status " + status + " has no SLA to escalate");
        }
        if (!slaDueAt.isBefore(now)) {
            throw new ConflictException("Order is not past its SLA deadline yet");
        }
        if (escalatedAt != null) {
            throw new ConflictException("Order was already escalated");
        }
        this.escalatedAt = now;
    }

    public boolean isOverdue(Instant now) {
        return !status.isTerminal() && slaDueAt != null && slaDueAt.isBefore(now);
    }

    private void requireStatus(OrderStatus expected, String action) {
        if (status != expected) {
            throw new ConflictException(
                    "Cannot "
                            + action
                            + " an order in status "
                            + status
                            + " (requires "
                            + expected
                            + ")");
        }
    }

    private void requireCreator(UUID actorId, String action) {
        if (!actorId.equals(createdBy)) {
            throw new ForbiddenException("Only the creator can " + action + " this order");
        }
    }

    public UUID getId() {
        return id;
    }

    public String getProtocol() {
        return protocol;
    }

    public String getPayeeName() {
        return payeeName;
    }

    public String getPayeeTaxId() {
        return payeeTaxId;
    }

    public String getDescription() {
        return description;
    }

    public String getBudgetLine() {
        return budgetLine;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public UUID getVerifiedBy() {
        return verifiedBy;
    }

    public UUID getApprovedBy() {
        return approvedBy;
    }

    public UUID getSettledBy() {
        return settledBy;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getSlaDueAt() {
        return slaDueAt;
    }

    public Instant getEscalatedAt() {
        return escalatedAt;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
