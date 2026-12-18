package com.dimitrimonteiro.disbursement.ledger;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, UUID> {

    List<JournalEntry> findByPaymentOrderIdOrderByPostedAtAsc(UUID paymentOrderId);

    /** Per-account debit/credit totals; balances are derived, never stored. */
    @Query(
            """
            SELECT a.code, a.name, a.type,
                   COALESCE(SUM(l.debit), 0), COALESCE(SUM(l.credit), 0)
            FROM LedgerAccount a
            LEFT JOIN JournalLine l ON l.accountId = a.id
            GROUP BY a.code, a.name, a.type
            ORDER BY a.code
            """)
    List<Object[]> totalsByAccount();

    @Query("SELECT COALESCE(SUM(l.debit), 0) FROM JournalLine l")
    BigDecimal totalDebits();

    @Query("SELECT COALESCE(SUM(l.credit), 0) FROM JournalLine l")
    BigDecimal totalCredits();
}
