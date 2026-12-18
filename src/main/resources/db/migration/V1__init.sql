-- Disbursement Ledger schema.
--
-- The core invariants live in the database, not only in Java (ADR-0001):
--   1. Segregation of duties: creator, verifier and approver of a payment
--      order must be three different people (CHECK constraints).
--   2. Double-entry balance: every journal entry's debits equal its credits
--      (deferred constraint trigger, checked at COMMIT).
--   3. Append-only history: audit events and journal entries/lines reject
--      UPDATE and DELETE (trigger). Corrections are compensating entries.
--   4. Idempotency / no double posting: UNIQUE constraints on
--      (created_by, idempotency_key) and (payment_order_id, entry_type).

CREATE EXTENSION IF NOT EXISTS pgcrypto; -- gen_random_uuid()

CREATE TABLE app_users (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    full_name     VARCHAR(160) NOT NULL,
    role          VARCHAR(32)  NOT NULL
                  CHECK (role IN ('REQUESTER', 'VERIFIER', 'APPROVER', 'TREASURY', 'AUDITOR')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Chart of accounts (synthetic). Balances are always derived from journal
-- lines; there is deliberately no stored balance column to drift.
CREATE TABLE ledger_accounts (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code       VARCHAR(16)  NOT NULL UNIQUE,
    name       VARCHAR(160) NOT NULL,
    type       VARCHAR(16)  NOT NULL CHECK (type IN ('ASSET', 'LIABILITY', 'EXPENSE', 'EQUITY')),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE payment_orders (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Human-facing protocol number, e.g. PO-2026-000001. Assigned by the app.
    protocol        VARCHAR(24)   NOT NULL UNIQUE,
    payee_name      VARCHAR(160)  NOT NULL,
    -- Synthetic payee tax id placeholder (never a real CPF/CNPJ).
    payee_tax_id    VARCHAR(32)   NOT NULL,
    description     VARCHAR(500)  NOT NULL,
    budget_line     VARCHAR(64)   NOT NULL,
    amount          NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    currency        CHAR(3)       NOT NULL DEFAULT 'BRL' CHECK (currency ~ '^[A-Z]{3}$'),
    status          VARCHAR(32)   NOT NULL DEFAULT 'DRAFT'
                    CHECK (status IN ('DRAFT', 'COMMITTED', 'VERIFIED', 'APPROVED',
                                      'SETTLED', 'REJECTED', 'CANCELLED', 'REVERSED')),
    created_by      UUID NOT NULL REFERENCES app_users (id),
    verified_by     UUID REFERENCES app_users (id),
    approved_by     UUID REFERENCES app_users (id),
    settled_by      UUID REFERENCES app_users (id),
    idempotency_key VARCHAR(128) NOT NULL,
    -- SLA deadline for the current stage; NULL in terminal states.
    sla_due_at      TIMESTAMPTZ,
    escalated_at    TIMESTAMPTZ,
    rejection_reason VARCHAR(500),
    version         BIGINT NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Segregation of duties, enforced even if application code is bypassed:
    -- the person who created an order can neither verify nor approve it,
    -- and verifier and approver must also differ (three distinct people).
    CONSTRAINT chk_sod_verifier CHECK (verified_by IS NULL OR verified_by <> created_by),
    CONSTRAINT chk_sod_approver CHECK (
        approved_by IS NULL
        OR (approved_by <> created_by
            AND (verified_by IS NULL OR approved_by <> verified_by))),
    -- A client retry with the same Idempotency-Key can never create a
    -- second order for the same requester.
    CONSTRAINT uq_order_idempotency UNIQUE (created_by, idempotency_key)
);
CREATE INDEX idx_orders_status_sla ON payment_orders (status, sla_due_at);
CREATE INDEX idx_orders_created_by ON payment_orders (created_by, created_at DESC);

CREATE TABLE journal_entries (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_order_id UUID NOT NULL REFERENCES payment_orders (id),
    entry_type       VARCHAR(32) NOT NULL
                     CHECK (entry_type IN ('COMMITMENT', 'VERIFICATION', 'SETTLEMENT',
                                           'COMMITMENT_REVERSAL', 'SETTLEMENT_REVERSAL')),
    memo             VARCHAR(500) NOT NULL,
    posted_by        UUID NOT NULL REFERENCES app_users (id),
    posted_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Each lifecycle step posts at most once per order: a racing double
    -- settle/verify fails here even if both requests pass the service check.
    CONSTRAINT uq_journal_once_per_step UNIQUE (payment_order_id, entry_type)
);
CREATE INDEX idx_journal_order ON journal_entries (payment_order_id, posted_at);

CREATE TABLE journal_lines (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    journal_entry_id UUID NOT NULL REFERENCES journal_entries (id),
    account_id       UUID NOT NULL REFERENCES ledger_accounts (id),
    debit            NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (debit >= 0),
    credit           NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (credit >= 0),
    -- Exactly one side of a line carries the amount.
    CONSTRAINT chk_line_one_side CHECK ((debit > 0) <> (credit > 0))
);
CREATE INDEX idx_lines_entry ON journal_lines (journal_entry_id);
CREATE INDEX idx_lines_account ON journal_lines (account_id);

-- Deferred so a multi-line entry can be inserted line by line inside one
-- transaction; the balance is judged at COMMIT, when the entry is whole.
CREATE OR REPLACE FUNCTION check_journal_balanced() RETURNS trigger AS $$
DECLARE
    total_debit  NUMERIC(19,2);
    total_credit NUMERIC(19,2);
    line_count   INTEGER;
BEGIN
    SELECT COALESCE(SUM(debit), 0), COALESCE(SUM(credit), 0), COUNT(*)
      INTO total_debit, total_credit, line_count
      FROM journal_lines
     WHERE journal_entry_id = NEW.journal_entry_id;
    IF line_count < 2 OR total_debit <> total_credit OR total_debit <= 0 THEN
        RAISE EXCEPTION 'journal entry % is not balanced (lines=%, debit=%, credit=%)',
            NEW.journal_entry_id, line_count, total_debit, total_credit
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE CONSTRAINT TRIGGER trg_journal_balanced
    AFTER INSERT ON journal_lines
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_journal_balanced();

CREATE TABLE audit_events (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_order_id UUID NOT NULL REFERENCES payment_orders (id),
    actor_id         UUID NOT NULL REFERENCES app_users (id),
    action           VARCHAR(32) NOT NULL
                     CHECK (action IN ('CREATED', 'SUBMITTED', 'VERIFIED', 'APPROVED',
                                       'SETTLED', 'REJECTED', 'CANCELLED', 'REVERSED',
                                       'ESCALATED')),
    from_status      VARCHAR(32),
    to_status        VARCHAR(32) NOT NULL,
    detail           VARCHAR(500),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_order ON audit_events (payment_order_id, created_at);

-- Append-only: history is corrected with compensating entries, never edited.
CREATE OR REPLACE FUNCTION reject_history_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only; post a compensating entry instead', TG_TABLE_NAME
        USING ERRCODE = 'raise_exception';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_audit_append_only
    BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW EXECUTE FUNCTION reject_history_mutation();
CREATE TRIGGER trg_journal_entries_append_only
    BEFORE UPDATE OR DELETE ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION reject_history_mutation();
CREATE TRIGGER trg_journal_lines_append_only
    BEFORE UPDATE OR DELETE ON journal_lines
    FOR EACH ROW EXECUTE FUNCTION reject_history_mutation();
