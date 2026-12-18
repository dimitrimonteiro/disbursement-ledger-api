package com.dimitrimonteiro.disbursement.ledger;

/** One journal entry per lifecycle step; reversals compensate, never edit. */
public enum EntryType {
    COMMITMENT,
    VERIFICATION,
    SETTLEMENT,
    COMMITMENT_REVERSAL,
    SETTLEMENT_REVERSAL
}
