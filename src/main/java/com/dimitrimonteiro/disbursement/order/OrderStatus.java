package com.dimitrimonteiro.disbursement.order;

/**
 * Lifecycle of a public disbursement, mirroring the Brazilian budget cycle: commitment (empenho)
 * -&gt; verification/liquidation (liquidacao) -&gt; approval -&gt; settlement/payment (pagamento).
 * Terminal states never leave; a settled order is undone only by a compensating reversal entry.
 */
public enum OrderStatus {
    DRAFT,
    COMMITTED,
    VERIFIED,
    APPROVED,
    SETTLED,
    REJECTED,
    CANCELLED,
    REVERSED;

    public boolean isTerminal() {
        return this == SETTLED || this == REJECTED || this == CANCELLED || this == REVERSED;
    }
}
