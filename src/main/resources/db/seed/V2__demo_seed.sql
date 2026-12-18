-- SYNTHETIC DEMO DATA ONLY. No real people, payees, tax ids or money.
-- Every demo user below has password: Demo123!  (BCrypt hash)
-- Disable this seed outside local/demo use:
--   FLYWAY_LOCATIONS=classpath:db/migration

INSERT INTO app_users (id, email, password_hash, full_name, role) VALUES
    ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1', 'requester@demo.example',
     '$2a$10$LFToyQIxhNdjnPKi870Knede9zH9Dfbulh/EdfY7WJoeP04c9Qepa', 'Demo Requester', 'REQUESTER'),
    ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2', 'verifier@demo.example',
     '$2a$10$LFToyQIxhNdjnPKi870Knede9zH9Dfbulh/EdfY7WJoeP04c9Qepa', 'Demo Verifier', 'VERIFIER'),
    ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa3', 'approver@demo.example',
     '$2a$10$LFToyQIxhNdjnPKi870Knede9zH9Dfbulh/EdfY7WJoeP04c9Qepa', 'Demo Approver', 'APPROVER'),
    ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa4', 'treasury@demo.example',
     '$2a$10$LFToyQIxhNdjnPKi870Knede9zH9Dfbulh/EdfY7WJoeP04c9Qepa', 'Demo Treasury', 'TREASURY'),
    ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa5', 'auditor@demo.example',
     '$2a$10$LFToyQIxhNdjnPKi870Knede9zH9Dfbulh/EdfY7WJoeP04c9Qepa', 'Demo Auditor', 'AUDITOR')
ON CONFLICT (id) DO NOTHING;

INSERT INTO ledger_accounts (id, code, name, type) VALUES
    ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb1', '1100', 'Cash and Equivalents', 'ASSET'),
    ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb2', '2100', 'Commitments Payable', 'LIABILITY'),
    ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb3', '2200', 'Accounts Payable', 'LIABILITY'),
    ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb4', '5100', 'Program Expense', 'EXPENSE')
ON CONFLICT (id) DO NOTHING;

-- One fully settled order (commitment -> verification -> settlement),
-- one committed order past its verification SLA, and one draft.
INSERT INTO payment_orders
    (id, protocol, payee_name, payee_tax_id, description, budget_line, amount, currency,
     status, created_by, verified_by, approved_by, settled_by, idempotency_key, sla_due_at)
VALUES
    ('cccccccc-cccc-cccc-cccc-ccccccccccc1', 'PO-2026-000001', 'Synthetic Supplier Ltd',
     '00.000.000/0001-00', 'Synthetic office supplies contract', 'BL-2026-ADMIN-01',
     12500.00, 'BRL', 'SETTLED',
     'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2',
     'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa3', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa4',
     'seed-settled-1', NULL),
    ('cccccccc-cccc-cccc-cccc-ccccccccccc2', 'PO-2026-000002', 'Example Services Co',
     '11.111.111/0001-11', 'Synthetic maintenance services', 'BL-2026-OPS-07',
     4800.50, 'BRL', 'COMMITTED',
     'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1', NULL, NULL, NULL,
     'seed-committed-1', now() - interval '2 days'),
    ('cccccccc-cccc-cccc-cccc-ccccccccccc3', 'PO-2026-000003', 'Demo Logistics Inc',
     '22.222.222/0001-22', 'Synthetic transport services (draft)', 'BL-2026-OPS-09',
     990.00, 'BRL', 'DRAFT',
     'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1', NULL, NULL, NULL,
     'seed-draft-1', NULL)
ON CONFLICT (id) DO NOTHING;

INSERT INTO journal_entries (id, payment_order_id, entry_type, memo, posted_by) VALUES
    ('dddddddd-dddd-dddd-dddd-ddddddddddd1', 'cccccccc-cccc-cccc-cccc-ccccccccccc1',
     'COMMITMENT', 'Budget commitment (empenho) for PO-2026-000001', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1'),
    ('dddddddd-dddd-dddd-dddd-ddddddddddd2', 'cccccccc-cccc-cccc-cccc-ccccccccccc1',
     'VERIFICATION', 'Delivery verified (liquidacao) for PO-2026-000001', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2'),
    ('dddddddd-dddd-dddd-dddd-ddddddddddd3', 'cccccccc-cccc-cccc-cccc-ccccccccccc1',
     'SETTLEMENT', 'Payment settled (pagamento) for PO-2026-000001', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa4'),
    ('dddddddd-dddd-dddd-dddd-ddddddddddd4', 'cccccccc-cccc-cccc-cccc-ccccccccccc2',
     'COMMITMENT', 'Budget commitment (empenho) for PO-2026-000002', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1')
ON CONFLICT (id) DO NOTHING;

INSERT INTO journal_lines (journal_entry_id, account_id, debit, credit) VALUES
    -- Commitment: Dr Program Expense / Cr Commitments Payable
    ('dddddddd-dddd-dddd-dddd-ddddddddddd1', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb4', 12500.00, 0),
    ('dddddddd-dddd-dddd-dddd-ddddddddddd1', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb2', 0, 12500.00),
    -- Verification: Dr Commitments Payable / Cr Accounts Payable
    ('dddddddd-dddd-dddd-dddd-ddddddddddd2', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb2', 12500.00, 0),
    ('dddddddd-dddd-dddd-dddd-ddddddddddd2', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb3', 0, 12500.00),
    -- Settlement: Dr Accounts Payable / Cr Cash
    ('dddddddd-dddd-dddd-dddd-ddddddddddd3', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb3', 12500.00, 0),
    ('dddddddd-dddd-dddd-dddd-ddddddddddd3', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb1', 0, 12500.00),
    -- Committed (not yet verified) order
    ('dddddddd-dddd-dddd-dddd-ddddddddddd4', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb4', 4800.50, 0),
    ('dddddddd-dddd-dddd-dddd-ddddddddddd4', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb2', 0, 4800.50);

INSERT INTO audit_events (payment_order_id, actor_id, action, from_status, to_status, detail) VALUES
    ('cccccccc-cccc-cccc-cccc-ccccccccccc1', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1',
     'CREATED', NULL, 'DRAFT', 'Synthetic seed order'),
    ('cccccccc-cccc-cccc-cccc-ccccccccccc1', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1',
     'SUBMITTED', 'DRAFT', 'COMMITTED', 'Budget committed'),
    ('cccccccc-cccc-cccc-cccc-ccccccccccc1', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2',
     'VERIFIED', 'COMMITTED', 'VERIFIED', 'Delivery verified'),
    ('cccccccc-cccc-cccc-cccc-ccccccccccc1', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa3',
     'APPROVED', 'VERIFIED', 'APPROVED', 'Approved for payment'),
    ('cccccccc-cccc-cccc-cccc-ccccccccccc1', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa4',
     'SETTLED', 'APPROVED', 'SETTLED', 'Payment settled'),
    ('cccccccc-cccc-cccc-cccc-ccccccccccc2', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1',
     'CREATED', NULL, 'DRAFT', 'Synthetic seed order'),
    ('cccccccc-cccc-cccc-cccc-ccccccccccc2', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1',
     'SUBMITTED', 'DRAFT', 'COMMITTED', 'Budget committed; awaiting verification');
