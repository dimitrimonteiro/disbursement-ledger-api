# ADR-0001: Core invariants enforced in PostgreSQL, not only in Java

## Status

Accepted

## Context

The rules that matter most in a disbursement system — segregation of duties
(creator ≠ verifier ≠ approver), double-entry balance (debits = credits),
append-only history, no double posting of a lifecycle step — are exactly the
rules an attacker, a buggy second service, or a manual SQL fix would bypass
if they lived only in application code. Application checks also race:
two concurrent requests can both pass a "not settled yet" check.

## Decision

Enforce each invariant twice: once in the domain/service layer for fast,
clear errors (403/409 with a readable message), and once in PostgreSQL as
the backstop that cannot be raced or bypassed:

- **Segregation of duties** — `CHECK (verified_by <> created_by)` and
  `CHECK (approved_by <> created_by AND approved_by <> verified_by)`.
- **Balanced journal entries** — a `DEFERRABLE INITIALLY DEFERRED`
  constraint trigger on `journal_lines` sums debits/credits per entry at
  COMMIT (so lines can be inserted one by one inside the transaction) and
  raises if the entry is unbalanced, has fewer than two lines, or totals zero.
- **Append-only history** — `BEFORE UPDATE OR DELETE` triggers on
  `audit_events`, `journal_entries` and `journal_lines` raise an exception.
  Corrections are compensating entries, never edits.
- **Idempotency / single posting** — `UNIQUE (created_by, idempotency_key)`
  on orders and `UNIQUE (payment_order_id, entry_type)` on journal entries.
- **Shape checks** — `amount > 0`, a journal line is debit XOR credit,
  status/role/entry-type enums as `CHECK`s.

The Testcontainers ITs (`DatabaseInvariantsIT`) prove these with raw SQL,
deliberately bypassing the Java layer. They run in CI, where Docker exists;
on a machine without Docker they are skipped, and the H2 MockMvc suite covers
the application-layer behavior (H2 cannot reproduce the triggers).

## Consequences

- A second writer (script, future service, hotfix) cannot silently break the
  ledger or the audit trail; the worst it can do is fail loudly.
- Error mapping must translate integrity violations into a generic 409
  without leaking constraint internals (see `GlobalExceptionHandler`).
- Schema changes to these rules require a migration and a conscious decision,
  which is the point: the rules are part of the system's contract.
- Triggers are PostgreSQL-specific. That is an accepted trade-off: the
  production database is PostgreSQL, and portability to another RDBMS would
  mean re-proving the same invariants there anyway.
