package com.dimitrimonteiro.disbursement.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dimitrimonteiro.disbursement.common.ConflictException;
import com.dimitrimonteiro.disbursement.common.ForbiddenException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Pure domain tests: state graph + segregation of duties, no Spring. */
class PaymentOrderTest {

    private final UUID creator = UUID.randomUUID();
    private final UUID verifier = UUID.randomUUID();
    private final UUID approver = UUID.randomUUID();
    private final Instant sla = Instant.now().plus(5, ChronoUnit.DAYS);

    private PaymentOrder draft() {
        return new PaymentOrder(
                UUID.randomUUID(),
                "PO-2026-TEST01",
                "Synthetic Supplier Ltd",
                "00.000.000/0001-00",
                "Synthetic services",
                "BL-2026-OPS-01",
                new BigDecimal("1000.00"),
                "BRL",
                creator,
                "key-1");
    }

    @Test
    void happyPathReachesSettledWithThreeDistinctPeople() {
        PaymentOrder order = draft();
        order.submit(creator, sla);
        order.verify(verifier, sla);
        order.approve(approver, sla);
        order.settle(UUID.randomUUID());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.SETTLED);
        assertThat(order.getSlaDueAt()).isNull();
    }

    @Test
    void creatorCannotVerifyOwnOrder() {
        PaymentOrder order = draft();
        order.submit(creator, sla);
        assertThatThrownBy(() -> order.verify(creator, sla))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining("Segregation of duties");
    }

    @Test
    void verifierCannotAlsoApprove() {
        PaymentOrder order = draft();
        order.submit(creator, sla);
        order.verify(verifier, sla);
        assertThatThrownBy(() -> order.approve(verifier, sla))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> order.approve(creator, sla))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void illegalTransitionsAreConflicts() {
        PaymentOrder order = draft();
        assertThatThrownBy(() -> order.verify(verifier, sla)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> order.settle(UUID.randomUUID()))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> order.reverse()).isInstanceOf(ConflictException.class);
    }

    @Test
    void onlyCreatorCanSubmitOrCancel() {
        PaymentOrder order = draft();
        assertThatThrownBy(() -> order.submit(verifier, sla))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> order.cancel(verifier)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void escalationRequiresBreachedSlaAndHappensOnce() {
        PaymentOrder order = draft();
        Instant past = Instant.now().minus(1, ChronoUnit.DAYS);
        order.submit(creator, past);
        assertThat(order.isOverdue(Instant.now())).isTrue();
        order.escalate(Instant.now());
        assertThat(order.getEscalatedAt()).isNotNull();
        assertThatThrownBy(() -> order.escalate(Instant.now()))
                .isInstanceOf(ConflictException.class);
    }
}
