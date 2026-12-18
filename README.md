# Disbursement Ledger API

[![CI](https://github.com/dimitrimonteiro/disbursement-ledger-api/actions/workflows/ci.yml/badge.svg)](https://github.com/dimitrimonteiro/disbursement-ledger-api/actions/workflows/ci.yml)

A public-sector disbursement workflow API with **segregation of duties**, an
**append-only audit trail**, and a **double-entry ledger** — where the rules
that matter are enforced by PostgreSQL itself, not just by Java code.

> **Synthetic data only.** This is a portfolio project inspired by how public
> disbursement works. It contains no real people, payees, tax ids, money, or
> code/rules from any real government system, and it does not integrate with
> any banking or government platform.

## The problem

Paying a supplier with public money is not a CRUD update. In the Brazilian
budget cycle (the domain this models), a payment passes through distinct,
auditable stages — **commitment** (*empenho*, budget reserved) →
**verification** (*liquidação*, delivery confirmed) → **approval** →
**settlement** (*pagamento*, cash moves) — and the controls around it are
the product:

- The person who creates a payment order must not verify or approve it.
  Creator, verifier and approver are **three different people**.
- Every stage has an **SLA deadline**; breaching it allows escalation.
- Every transition is **audited** (who, when, from/to, why) in the same
  transaction as the transition itself.
- Money is tracked as a **double-entry ledger**: each stage posts a balanced
  journal entry, balances are derived from history, and corrections are
  compensating entries — history is never edited or deleted.
- Clients retry; creation is **idempotent** (`Idempotency-Key`), and a
  lifecycle step can never post twice, even under racing requests.

## Architecture

```
                ┌─────────────┐   JWT (role)    ┌──────────────────────────────┐
  Requester ───▶│             │────────────────▶│  Spring Boot 3 / Java 21     │
  Verifier  ───▶│  REST API   │                 │  state machine + SoD checks  │
  Approver  ───▶│  RFC 7807   │                 │  ledger posting + audit      │
  Treasury  ───▶│  OpenAPI    │                 │  (one transaction per step)  │
  Auditor   ───▶│             │                 └──────────────┬───────────────┘
                └─────────────┘                                │ Flyway
                                                ┌──────────────▼───────────────┐
                                                │  PostgreSQL 16               │
                                                │  SoD CHECK constraints       │
                                                │  deferred balance trigger    │
                                                │  append-only triggers        │
                                                │  unique idempotency/posting  │
                                                └──────────────────────────────┘
```

**Stack:** Java 21 · Spring Boot 3.4 · Spring Security (stateless JWT) ·
Spring Data JPA · PostgreSQL 16 · Flyway · springdoc OpenAPI · Testcontainers ·
Docker Compose · GitHub Actions · Spotless (google-java-format).

### Invariants enforced in the database ([ADR-0001](docs/adr/0001-invariants-in-the-database.md))

| Invariant | Mechanism |
|---|---|
| Creator ≠ verifier ≠ approver | `CHECK` constraints on `payment_orders` |
| Debits = credits per journal entry | Deferred constraint trigger, checked at `COMMIT` |
| Audit trail & journal are append-only | `BEFORE UPDATE/DELETE` triggers raise |
| No duplicate order on client retry | `UNIQUE (created_by, idempotency_key)` |
| No double posting of a lifecycle step | `UNIQUE (payment_order_id, entry_type)` |
| Amount > 0, debit XOR credit, enum states | `CHECK` constraints |

The application checks the same rules first for clear `403`/`409` errors; the
database is the backstop that cannot be raced or bypassed. The
Testcontainers ITs prove it with raw SQL, bypassing the Java layer entirely.

### Ledger ([ADR-0002](docs/adr/0002-double-entry-ledger-derived-balances.md))

| Step | Debit | Credit |
|---|---|---|
| Commitment | 5100 Program Expense | 2100 Commitments Payable |
| Verification | 2100 Commitments Payable | 2200 Accounts Payable |
| Settlement | 2200 Accounts Payable | 1100 Cash |
| Rejection / reversal | mirror image, as a new compensating entry | |

Balances are always derived by summing journal lines — there is no stored
balance column to drift. `GET /api/v1/ledger/trial-balance` lets an auditor
verify total debits = total credits at any moment.

## Run it

```bash
docker compose up --build        # app on :8080, PostgreSQL on :5432
```

Or locally (needs PostgreSQL 16 and JDK 21):

```bash
./mvnw spring-boot:run
```

Swagger UI: <http://localhost:8080/swagger-ui.html> ·
Health: <http://localhost:8080/actuator/health>

Configuration is via environment variables (see `.env.example`): `DB_URL`,
`DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` (≥ 32 chars), `JWT_EXPIRATION`,
and `FLYWAY_LOCATIONS` — set it to `classpath:db/migration` to run **without**
the synthetic demo seed. Dev-only defaults exist so Compose works out of the
box; always override secrets outside local development.

### Demo users (synthetic seed, password `Demo123!` for all)

| Email | Role | Can do |
|---|---|---|
| `requester@demo.example` | REQUESTER | create, submit, cancel own orders |
| `verifier@demo.example` | VERIFIER | verify (liquidate), reject |
| `approver@demo.example` | APPROVER | approve, reject, escalate |
| `treasury@demo.example` | TREASURY | settle, reverse, escalate |
| `auditor@demo.example` | AUDITOR | read-only: orders, audit trail, ledger |

The seed also contains one settled order, one committed order past its SLA
(try the overdue filter + escalate), and one draft.

## API examples

```bash
# Log in as the requester
TOKEN=$(curl -s localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"requester@demo.example","password":"Demo123!"}' | jq -r .accessToken)

# Create an order (idempotent: retrying with the same key returns the same order)
curl -s localhost:8080/api/v1/payment-orders -H "Authorization: Bearer $TOKEN" \
  -H 'Idempotency-Key: 7f3a-demo-1' -H 'Content-Type: application/json' -d '{
    "payeeName": "Synthetic Supplier Ltd",
    "payeeTaxId": "00.000.000/0001-00",
    "description": "Synthetic office supplies contract",
    "budgetLine": "BL-2026-ADMIN-01",
    "amount": 12500.00,
    "currency": "BRL"
  }'
```

Then walk it through the cycle — each step needs the matching role's token,
and segregation of duties means the requester cannot verify their own order:

```bash
curl -s -X POST localhost:8080/api/v1/payment-orders/$ID/submit  -H "Authorization: Bearer $REQUESTER"
curl -s -X POST localhost:8080/api/v1/payment-orders/$ID/verify  -H "Authorization: Bearer $VERIFIER"
curl -s -X POST localhost:8080/api/v1/payment-orders/$ID/approve -H "Authorization: Bearer $APPROVER"
curl -s -X POST localhost:8080/api/v1/payment-orders/$ID/settle  -H "Authorization: Bearer $TREASURY"

curl -s "localhost:8080/api/v1/payment-orders?overdue=true"        -H "Authorization: Bearer $AUDITOR"
curl -s  localhost:8080/api/v1/payment-orders/$ID/audit-trail     -H "Authorization: Bearer $AUDITOR"
curl -s  localhost:8080/api/v1/payment-orders/$ID/journal-entries -H "Authorization: Bearer $AUDITOR"
curl -s  localhost:8080/api/v1/ledger/trial-balance               -H "Authorization: Bearer $AUDITOR"
```

Errors are RFC 7807 `application/problem+json` everywhere (validation errors
include a `fieldErrors` map). Illegal transitions return `409`, segregation
violations `403`.

### Endpoints

| Method & path | Role | Description |
|---|---|---|
| `POST /api/v1/auth/login` | public | Issue JWT |
| `GET /api/v1/auth/me` | any | Current principal |
| `POST /api/v1/payment-orders` | REQUESTER | Create draft (requires `Idempotency-Key`) |
| `GET /api/v1/payment-orders?status=&overdue=` | any | List/filter, paged |
| `GET /api/v1/payment-orders/{id}` | any | One order (incl. `overdue`, SLA) |
| `POST /api/v1/payment-orders/{id}/submit` | REQUESTER | Draft → Committed, posts commitment entry |
| `POST /api/v1/payment-orders/{id}/verify` | VERIFIER | Committed → Verified, posts verification entry |
| `POST /api/v1/payment-orders/{id}/approve` | APPROVER | Verified → Approved |
| `POST /api/v1/payment-orders/{id}/settle` | TREASURY | Approved → Settled, posts settlement entry |
| `POST /api/v1/payment-orders/{id}/reject` | VERIFIER/APPROVER | Reject + compensating entry |
| `POST /api/v1/payment-orders/{id}/cancel` | REQUESTER | Cancel own draft |
| `POST /api/v1/payment-orders/{id}/reverse` | TREASURY | Reverse settlement via compensating entry |
| `POST /api/v1/payment-orders/{id}/escalate` | APPROVER/TREASURY | Escalate an SLA-breached order (once) |
| `GET /api/v1/payment-orders/{id}/audit-trail` | any | Append-only transition history |
| `GET /api/v1/payment-orders/{id}/journal-entries` | any | Ledger entries for the order |
| `GET /api/v1/ledger/accounts` | any | Chart of accounts |
| `GET /api/v1/ledger/accounts/{code}/balance` | any | Derived balance |
| `GET /api/v1/ledger/trial-balance` | any | Per-account totals + balanced flag |

## Tests

```bash
./mvnw verify
```

- **Domain unit tests** — state graph, segregation of duties, SLA escalation.
- **MockMvc API tests (H2)** — full cycle over HTTP, idempotent replay,
  role enforcement, reject/reverse compensation, overdue + escalation,
  trial balance. Runs anywhere, no Docker needed.
- **Testcontainers ITs (real PostgreSQL + Flyway)** — raw-SQL proof that the
  database rejects SoD violations, unbalanced entries, history rewrites and
  double posting. Skipped automatically without Docker; **CI runs them**.

## Design decisions & trade-offs

- [ADR-0001](docs/adr/0001-invariants-in-the-database.md) — invariants in
  PostgreSQL (CHECKs/triggers), not only in Java.
- [ADR-0002](docs/adr/0002-double-entry-ledger-derived-balances.md) —
  double-entry ledger, derived balances, compensating reversals.
- [ADR-0003](docs/adr/0003-stateless-jwt-and-role-model.md) — stateless JWT,
  five-role model, auditor read-only by construction.
- **One transaction per transition**: state change + journal entry + audit
  event commit or roll back together. There is no state where money moved
  but the audit trail did not.
- **Optimistic locking** (`@Version`) on orders: two actors racing the same
  transition get a `409`, not a lost update.
- **Deliberate non-goals for the MVP:** multi-tenancy (see the sibling
  [clinicflow-api](https://github.com/dimitrimonteiro/clinicflow-api)),
  refresh tokens, multi-role users, partial payments, tax withholding legs.

## Roadmap

- Transactional outbox + events (`order.settled`) for downstream systems,
  with an idempotent consumer demo.
- Approval limits by amount (four-eyes above a threshold, delegation with
  expiry) and business-day SLA calendars.
- Per-budget-line expense accounts and budget-balance checks at commitment.
- Hash-chained audit events (each event commits to the previous hash) for
  tamper evidence beyond append-only triggers.
- Frontend (Angular) work queues per role: my pending verifications,
  approvals, overdue escalations.

## License

MIT — see [LICENSE](LICENSE).
