package com.dimitrimonteiro.disbursement.ledger;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.springframework.data.domain.Persistable;

/**
 * A balanced double-entry posting. Lines are owned by the entry and saved in the same transaction;
 * a deferred database trigger re-checks that debits equal credits at COMMIT (ADR-0001).
 */
@Entity
@Table(name = "journal_entries")
public class JournalEntry implements Persistable<UUID> {

    @Id private UUID id;

    @Column(name = "payment_order_id", nullable = false)
    private UUID paymentOrderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false)
    private EntryType entryType;

    @Column(nullable = false)
    private String memo;

    @Column(name = "posted_by", nullable = false)
    private UUID postedBy;

    @CreationTimestamp
    @Column(name = "posted_at", nullable = false, updatable = false)
    private Instant postedAt;

    @OneToMany(mappedBy = "journalEntry", cascade = CascadeType.PERSIST, orphanRemoval = false)
    private List<JournalLine> lines = new ArrayList<>();

    // Ids are assigned in the constructor, so Spring Data cannot infer
    // newness from a null id; without this flag save() would merge() and
    // look up the (not yet persisted) lines in the database.
    @Transient private boolean newEntity = true;

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PostPersist
    @PostLoad
    void markPersisted() {
        this.newEntity = false;
    }

    protected JournalEntry() {}

    public JournalEntry(UUID paymentOrderId, EntryType entryType, String memo, UUID postedBy) {
        this.id = UUID.randomUUID();
        this.paymentOrderId = paymentOrderId;
        this.entryType = entryType;
        this.memo = memo;
        this.postedBy = postedBy;
    }

    public void addLine(JournalLine line) {
        line.setJournalEntry(this);
        lines.add(line);
    }

    public UUID getId() {
        return id;
    }

    public UUID getPaymentOrderId() {
        return paymentOrderId;
    }

    public EntryType getEntryType() {
        return entryType;
    }

    public String getMemo() {
        return memo;
    }

    public UUID getPostedBy() {
        return postedBy;
    }

    public Instant getPostedAt() {
        return postedAt;
    }

    public List<JournalLine> getLines() {
        return lines;
    }
}
