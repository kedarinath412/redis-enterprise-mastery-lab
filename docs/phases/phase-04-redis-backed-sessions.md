# Phase 4 — Redis-Backed Session Storage

## Status

Complete on 2026-06-25 after the concept review gate.

Docker-backed integration verification passes for login, current-user lookup, logout, and Redis Hash-backed session storage.

## Learning objectives

- Explain why in-memory HTTP sessions break down behind a load balancer
- Compare sticky sessions with Redis-backed shared sessions
- Distinguish Redis-backed server-side sessions from JWTs
- Understand why sessions are naturally represented as Redis Hashes
- Configure Spring Session Data Redis namespace and timeout
- Implement login, current-user lookup, and logout with `HttpSession`

## Problem definition

When an application runs multiple instances, local JVM session storage couples a user to whichever instance handled login. A later request routed to another instance may not see the session. Sticky sessions can reduce that problem, but they make load balancing, deployments, and instance failure behavior worse.

Phase 4 moves HTTP session state to Redis through Spring Session Data Redis. The browser receives only a session cookie; the server-side session data lives in Redis and can be read by any application instance.

## Concept explanation

Without Spring Session:

```text
HttpSession -> Tomcat memory inside one JVM
```

With Spring Session Redis:

```text
HttpSession -> Redis
```

Controller code can use normal servlet session APIs, but the backing store is shared infrastructure. This keeps the application code simple while making the deployment model horizontally scalable.

## Why Redis is appropriate

Sessions are small, temporary, frequently read, and naturally expire. Redis provides low-latency access, TTL-based expiration, and shared visibility across app instances. Losing a Redis session may force re-login, but it does not lose durable business records such as products, inventory, orders, or payments.

## Redis structures and commands

Spring Session owns the exact Redis key layout. Conceptually, a session is stored under a namespace like:

```text
rem:local:session:sessions:{sessionId}
```

The main session record is commonly a Redis Hash because an HTTP session is a mutable map of metadata and attributes:

```text
creationTime
lastAccessedTime
maxInactiveInterval
sessionAttr:username
```

Spring Session may also create helper keys for expiration tracking. Application code should not depend on those internal keys, but inspecting them is useful for learning.

## Architecture and data flow

Login flow:

1. `POST /login` validates `LoginRequest`.
2. `AuthController` creates or reuses an `HttpSession`.
3. The controller stores `username` as a session attribute.
4. Spring Session persists the session to Redis.
5. The response returns a `SESSION` cookie and a `SessionUserResponse`.

Current-user flow:

1. `GET /me` receives the `SESSION` cookie.
2. Spring Session loads the server-side session from Redis.
3. `AuthController` reads the `username` attribute.
4. If present, the API returns the authenticated session user.
5. If absent, the API returns HTTP `401`.

Logout flow:

1. `POST /logout` receives the `SESSION` cookie.
2. `AuthController` invalidates the `HttpSession`.
3. Spring Session removes the Redis-backed session state.
4. Later `GET /me` returns HTTP `401`.

## Configuration decisions

- `spring-session-data-redis` is added to the build.
- `spring.session.store-type=redis` makes Redis the session store.
- `spring.session.timeout=30m` sets the inactive-session lifetime.
- `spring.session.redis.namespace=rem:local:session` keeps session keys separated from product cache and demo keys.
- The lab stores only `username` in the session. It does not store passwords, secrets, or large objects.

## Failure cases and mitigations

- Missing or expired session: return HTTP `401 Unauthorized`.
- Logout without a session: return HTTP `204 No Content`; logout is idempotent.
- Redis unavailable: authenticated traffic cannot reliably load server-side session state. The conceptual target is HTTP `503 Service Unavailable`, because that is a dependency failure rather than a real authentication failure.
- Large session attributes: avoid storing bulky objects; session data is read and written frequently.
- Sensitive data in session: keep secrets out of session attributes and rely on secure cookie settings in real systems.

## Review questions

1. Why does Redis-backed session storage make horizontal scaling easier than in-memory sessions?
2. What Redis data type does Spring Session commonly use for session state, and why does it fit?
3. Why should Redis outage during `/me` usually be treated differently from an expired or missing session?

## Reviewed answers

- Redis-backed sessions make horizontal scaling easier because all application instances can read the same shared session state instead of relying on one JVM's memory.
- Spring Session commonly uses Redis Hashes because a session is a field map containing metadata and independent attributes.
- A missing or expired session means no valid authentication exists and should be `401`; a Redis outage means the system cannot check authentication and should be treated as a dependency failure.

## Implementation file walkthrough

- `pom.xml`: adds `spring-session-data-redis`.
- `application.yml`: configures Redis session store, timeout, namespace, and Phase 4 info.
- `LoginRequest`: validated login input.
- `SessionUserResponse`: login and current-user response shape.
- `AuthController`: implements `POST /login`, `GET /me`, and `POST /logout`.
- `UnauthenticatedSessionException`: represents missing authenticated session state.
- `AuthExceptionHandler`: maps missing sessions to RFC 9457 HTTP `401` and Redis data access failures to HTTP `503`.
- `AuthSessionIntegrationTest`: verifies cookie flow, Redis Hash session storage, unauthorized access, and logout invalidation.

## Request flow

```text
POST /login
  -> AuthController.login
  -> request.getSession(true)
  -> session.setAttribute("username", username)
  -> Spring Session saves Redis Hash session state
  -> HTTP 200 with SESSION cookie

GET /me
  -> SESSION cookie sent by client
  -> Spring Session loads session from Redis
  -> AuthController reads username
  -> HTTP 200 with current session user
```

## Verification evidence

- `mvn -Dtest=com.kedar.redisenterprise.AuthSessionIntegrationTest test`: passed, 3 tests.

## System-design interview connections

Redis-backed sessions are a common answer when the system needs server-side session state across many stateless application instances. A strong interview answer should compare sticky sessions, Redis sessions, and JWTs, then explain availability trade-offs: Redis improves horizontal scaling but becomes part of the authenticated request path.

## Trade-offs and follow-up decisions

- This phase intentionally simulates authentication; it does not add Spring Security yet.
- Session state is minimal and server-side.
- Redis key internals are inspected in tests for learning, but application code does not depend on Spring Session's internal key layout.
- A real production system would add secure cookie flags, CSRF decisions, session fixation protection, credential verification, and authorization roles.
