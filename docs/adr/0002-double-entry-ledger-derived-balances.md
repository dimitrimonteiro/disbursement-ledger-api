# ADR-0002: Double-entry ledger with derived balances (no stored balance)

## Status

Accepted

## Context

A disbursement workflow needs to answer "where did the money go?" at every
stage, not just at payment time. The Brazilian public-budget cycle already
implies three accounting moments: commitment (*empenho*) reserves budget,
verification (*liquidação*) recognizes the payable once delivery is
confirmed, and settlement (*pagamento*) moves cash. A single `status` column
cannot represent that; a ledger can.

## Decision

Every lifecycle step posts one balanced double-entry journal entry against a
small chart of accounts:

| Step | Debit | Credit |
|------|-------|--------|
| Commitment | 5100 Program Expense | 2100 Commitments Payable |
| Verification | 2100 Commitments Payable | 2200 Accounts Payable |
| Settlement | 2200 Accounts Payable | 1100 Cash |
| Rejection | payable leg (2100 or 2200) | 5100 Program Expense |
| Settlement reversal | 1100 Cash | 2200 Accounts Payable |

- **Balances are always derived** by summing journal lines; there is no
  stored balance column that can drift from history. The trial-balance
  endpoint exposes per-account totals and whether total debits equal total
  credits — the ledger proving itself.
- **Reversals are compensating entries.** Rejecting or reversing posts the
  mirror image as a new entry; originals are immutable (ADR-0001).
- **One entry per step per order** (`UNIQUE (payment_order_id, entry_type)`),
  so a racing double-settle cannot double-post.
- Money is `NUMERIC(19,2)` / `BigDecimal` end to end — never floating point.

Alternatives rejected: a stored balance updated in place (fast reads, but a
second source of truth that can disagree with history); full event sourcing
(powerful, but the audit table + journal already give a complete, queryable
history without event-store operational cost — see roadmap).

## Consequences

- Reads of balances cost an aggregate query. At this scale that is trivial;
  if it ever hurts, a materialized view or snapshot table can be added as a
  cache *derived from* the journal, never as the source of truth.
- The chart of accounts is intentionally tiny (4 accounts). Extending it
  (per-budget-line expense accounts, tax withholding legs) is additive:
  new accounts and new posting rules, no schema change to entries/lines.
- Accountants can read the journal directly; the API exposes entries per
  order and the trial balance for auditors.
