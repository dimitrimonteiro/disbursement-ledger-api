package com.dimitrimonteiro.disbursement.order;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentOrderRepository extends JpaRepository<PaymentOrder, UUID> {

    Optional<PaymentOrder> findByCreatedByAndIdempotencyKey(UUID createdBy, String idempotencyKey);

    @Query(
            """
            SELECT o FROM PaymentOrder o
            WHERE (:status IS NULL OR o.status = :status)
              AND (:overdue = FALSE
                   OR (o.slaDueAt IS NOT NULL AND o.slaDueAt < :now
                       AND o.status NOT IN ('SETTLED', 'REJECTED', 'CANCELLED', 'REVERSED')))
            ORDER BY o.createdAt DESC
            """)
    Page<PaymentOrder> search(
            @Param("status") OrderStatus status,
            @Param("overdue") boolean overdue,
            @Param("now") Instant now,
            Pageable pageable);
}
