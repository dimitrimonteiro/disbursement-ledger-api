# ADR-0003: Stateless JWT authentication and the five-role model

## Status

Accepted

## Context

The workflow has five distinct jobs — requester, verifier, approver,
treasury, auditor — and the API will be consumed by a web frontend
(Angular/React). Authorization has two layers: *role* (may this kind of user
perform this step at all?) and *segregation of duties* (may this specific
person perform this step on this specific order?). The second layer depends
on the order's history, so it cannot live in the token.

## Decision

- `POST /api/v1/auth/login` verifies email + BCrypt-hashed password and
  issues a short-lived (1 hour) HS256 JWT with `sub` (email), `uid` and
  `role` claims. Sessions are stateless; CSRF is disabled because no cookies
  are used.
- Role checks are declarative (`@PreAuthorize`) on controller endpoints.
  `AUDITOR` appears in no write endpoint, making it read-only by
  construction rather than by convention.
- Segregation-of-duties and state-graph checks live in the domain entity
  (`PaymentOrder` transition methods), with database CHECK constraints as
  the backstop (ADR-0001). The principal always comes from the verified
  token, never from request parameters.
- The signing secret comes from `JWT_SECRET`, bound through typed, validated
  `@ConfigurationProperties` (`JwtProperties`); the app refuses to start
  with a secret shorter than 32 characters. Dev-only defaults exist so
  `docker compose up` works out of the box and are labeled as such.

## Consequences

- No session store to operate; any instance can verify any token.
- Tokens cannot be revoked before expiry. With a 1-hour lifetime this is
  acceptable for the MVP; refresh tokens / a denylist are future work.
- Role changes take effect on next login, not immediately.
- One role per user in the MVP. A person who both requests and verifies (on
  *different* orders) would need two accounts today; multi-role users are a
  deliberate non-goal until a real need appears, because segregation of
  duties is per-order and already enforced regardless of roles.
