package com.dimitrimonteiro.disbursement.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * One append-only audit record per transition, written in the same transaction as the transition
 * itself: either both commit or neither does. A database trigger rejects UPDATE/DELETE on this
 * table.
 */
@Entity
@Table(name = "audit_events")
public class AuditEvent {

    public enum Action {
        CREATED,
        SUBMITTED,
        VERIFIED,
        APPROVED,
        SETTLED,
        REJECTED,
        CANCELLED,
        REVERSED,
        ESCALATED
    }

    @Id private UUID id;

    @Column(name = "payment_order_id", nullable = false)
    private UUID paymentOrderId;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Action action;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status")
    private OrderStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false)
    private OrderStatus toStatus;

    @Column private String detail;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditEvent() {}

    public AuditEvent(
            UUID paymentOrderId,
            UUID actorId,
            Action action,
            OrderStatus fromStatus,
            OrderStatus toStatus,
            String detail) {
        this.id = UUID.randomUUID();
        this.paymentOrderId = paymentOrderId;
        this.actorId = actorId;
        this.action = action;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.detail = detail;
    }

    public UUID getId() {
        return id;
    }

    public UUID getActorId() {
        return actorId;
    }

    public Action getAction() {
        return action;
    }

    public OrderStatus getFromStatus() {
        return fromStatus;
    }

    public OrderStatus getToStatus() {
        return toStatus;
    }

    public String getDetail() {
        return detail;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
