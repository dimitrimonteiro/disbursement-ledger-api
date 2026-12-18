package com.dimitrimonteiro.disbursement.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "ledger_accounts")
public class LedgerAccount {

    public enum Type {
        ASSET,
        LIABILITY,
        EXPENSE,
        EQUITY;

        /** Assets/expenses grow with debits; liabilities/equity with credits. */
        public boolean isDebitNormal() {
            return this == ASSET || this == EXPENSE;
        }
    }

    @Id private UUID id;

    @Column(nullable = false, unique = true)
    private String code;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type type;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerAccount() {}

    public LedgerAccount(UUID id, String code, String name, Type type) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
    }

    public UUID getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public Type getType() {
        return type;
    }
}
