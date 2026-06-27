# Phase 5 — Rate Limiting

## Status

Complete on 2026-06-27 after the concept review gate.

Concept teaching and review gate are complete for shared rate-limiting identity, fixed window, sliding window, token bucket, and operational failure cases. Implementation is complete for the authenticated `POST /orders` surface, fixed-window limiting, sliding-window limiting, and token-bucket limiting.

Docker-backed integration verification passes for authenticated order creation, fixed-window limiting, sliding-window limiting, token-bucket limiting, Redis data types, limiter state, and TTLs.

## Learning objectives

- Explain why rate limiting must use shared state in a horizontally scaled application
- Choose a trusted rate-limit identity for authenticated business actions
- Implement fixed-window limiting with a Redis String, `INCR`, and key expiration
- Implement sliding-window limiting with a Redis Sorted Set
- Understand TTL, memory, boundary-burst, key-cardinality, and atomicity trade-offs
- Compare fixed window, sliding window, and token bucket behavior
- Explain rate-limiting decisions in a system-design interview

## Problem definition

`POST /orders` can receive bursts from legitimate users, broken clients, or abusive callers. Without rate limiting, those bursts can consume application request threads, PostgreSQL connections, inventory capacity, and downstream dependencies.

A JVM-local limiter is not enough behind a load balancer. If three application instances each allow five requests, the caller may receive fifteen accepted requests globally. The limiter protected each JVM, not the system.

Phase 5 protects `POST /orders` after Phase 4 authentication. The username is read from the trusted server-side session rather than from a caller-controlled header.

## Concept explanation

Rate limiting answers: should this request be allowed now for this caller and endpoint?

For authenticated order creation, the stronger flow is:

```text
request arrives
  -> session is loaded
  -> username is read from server-side session
  -> order rate limiter checks that trusted username
  -> allowed requests create a simulated order
  -> excess requests return 429 Too Many Requests
```

Pre-authentication limits can still exist at an edge, WAF, gateway, or ingress layer. Those coarse limits usually use rough signals such as source IP because the user has not yet proven identity. Business-action limits should use authenticated identities such as session user, account id, tenant id, or API-key id.

## Why Redis is appropriate

Redis is a good fit because rate limits need low-latency shared state across all application instances. Redis commands such as `INCR` are atomic, and Redis structures such as Sorted Sets can maintain recent request timelines with TTL-based cleanup.

Redis is not the durable source of truth for orders. Losing rate-limit keys may temporarily relax protection, but it does not lose product, inventory, or order records.

## Redis structures and commands

### Fixed window

Fixed window uses one Redis String counter per username and time bucket.

Example key:

```text
rem:local:ratelimit:orders:fixed:kedar:1782497400
```

Example value:

```text
"3"
```

Request flow:

```text
INCR key
EXPIRE key 60   only when count is 1
```

`INCR` creates the missing key as `0`, increments it, stores the new integer as a String value, and returns the count. If the returned count is greater than the configured limit, the request is rejected with HTTP `429`.

The key expiration is attached to the key, not to the value. When the TTL reaches zero, Redis removes the whole counter key. This keeps old window counters from accumulating forever.

Fixed window is simple and memory-efficient, but it has a boundary-burst weakness. A caller can send requests at the end of one window and the start of the next window, exceeding the intended smooth rate over a short real-time interval.

### Sliding window

Sliding window uses one Redis Sorted Set per username.

Example key:

```text
rem:local:ratelimit:orders:sliding:kedar
```

Each accepted request is stored as one Sorted Set member:

```text
member                 score
1782497400123:uuid-1   1782497400123
1782497402400:uuid-2   1782497402400
```

The score is the request timestamp in milliseconds. The member includes a UUID so two requests in the same millisecond do not overwrite each other.

Request flow:

```text
ZREMRANGEBYSCORE key 0 cutoffMillis
ZCARD key
ZADD key nowMillis uniqueMember
EXPIRE key window
```

Old request records are removed before counting. The remaining Sorted Set cardinality is the number of accepted requests still inside the rolling window. If that count is already at the configured limit, the request is rejected.

Sliding window is more accurate than fixed window because there is no hard minute reset. It uses more memory because Redis stores one member per accepted request.

### Token bucket

Token bucket uses one Redis Hash per username.

Example key:

```text
rem:local:ratelimit:orders:token:kedar
```

Example Hash fields:

```text
tokens             3
lastRefillMillis   1782497400000
```

`tokens` is the remaining bucket capacity after the last decision. `lastRefillMillis` is the time that decision was made. Both fields are needed because the next request must calculate how many tokens were earned while the user waited.

The current implementation runs the refill-and-consume decision in Lua:

```text
read tokens and lastRefillMillis
if missing, initialize a full bucket
calculate elapsed time
add earned tokens
cap tokens at bucket capacity
if enough tokens exist, consume request cost and allow
otherwise reject and calculate retryAfterSeconds
HSET tokens and lastRefillMillis
EXPIRE key
return decision
```

Lua matters because the token-bucket decision is a multi-step read/calculate/write operation. Without atomic execution, two concurrent requests can both read `tokens = 1`, both allow, and both save `tokens = 0`, even though only one token existed.

## Architecture and data flow

Current order flow:

1. `POST /login` creates a Redis-backed session with a `username` attribute.
2. `POST /orders?limiter=fixed`, `POST /orders?limiter=sliding`, or `POST /orders?limiter=token-bucket` receives the session cookie.
3. `OrderController` reads the username from the existing server-side session.
4. `OrderService` calls `OrderRateLimiter`.
5. The selected Redis limiter checks the request.
6. If allowed, `OrderService` returns a simulated accepted order.
7. If limited, `OrderExceptionHandler` returns HTTP `429`.

The order is intentionally simulated in this phase. Durable order persistence and inventory reservation belong to later phases.

## Configuration decisions

`application.yml` now defines:

```yaml
app:
  redis:
    order-rate-limit:
      key-prefix: rem:local:ratelimit:orders
      fixed-window-limit: 5
      fixed-window: 1m
      sliding-window-limit: 5
      sliding-window: 1m
      token-bucket-capacity: 5
      token-bucket-refill-tokens: 1
      token-bucket-refill-period: 1s
      token-bucket-cost: 1
      token-bucket-ttl: 10m
```

The default limiter mode is `fixed`. Token bucket is available explicitly through `POST /orders?limiter=token-bucket`.

## Failure cases and mitigations

- Redis unavailable: `POST /orders` cannot safely evaluate the rate limit. The current API maps Redis data access failures to HTTP `503 Service Unavailable`.
- Redis slow: rate limiting is on the request path, so Redis command timeouts must remain short.
- Missing TTL: rate-limit keys can accumulate forever. Tests verify TTL is attached for fixed-window, sliding-window, and token-bucket keys.
- Too many identities: arbitrary client-controlled identifiers can create unbounded Redis keys. This phase uses the trusted session username instead of a raw `X-Customer-Id` header.
- Hot keys: one high-traffic user or shared anonymous bucket can overload one Redis key or shard.
- Fixed-window boundary burst: requests can cluster around bucket boundaries.
- Sliding-window memory cost: each accepted request stores one Sorted Set member until it ages out.
- Multi-command atomicity: sliding-window trim/count/add/expire can race under high concurrency. A stricter production implementation should wrap the decision in Lua.
- Token-bucket atomicity: refill and consume must run as one decision. This phase uses Lua for that boundary.

## Review questions

1. For `POST /orders`, why is it better to rate limit by a trusted session user than by a raw `X-Customer-Id` header?
2. In fixed-window rate limiting, what does Redis `INCR` give us, and what weakness still remains?
3. Why does sliding-window or token-bucket logic need atomic multi-step execution under high concurrency?

## Reviewed answers

- A trusted session user was created by the server after authentication. A raw `X-Customer-Id` header is client-controlled and can be changed to bypass limits or create many Redis keys.
- `INCR` gives a shared atomic counter across application instances. It does not solve fixed-window boundary bursts.
- Sliding-window and token-bucket decisions read, calculate, compare, and write state. If separate commands interleave under concurrency, multiple requests can be allowed based on stale state. Lua makes the whole decision atomic.

## Implementation file walkthrough

- `OrderCreateRequest`: request contract with `productId` and `quantity`.
- `OrderResponse`: simulated accepted-order response.
- `OrderController`: implements `POST /orders`, requires an existing authenticated session, and accepts the `limiter` query parameter.
- `OrderService`: checks the selected rate limiter before creating the simulated order response.
- `OrderExceptionHandler`: maps missing sessions to `401`, exceeded limits to `429`, unsupported limiter modes to `400`, and Redis limiter failures to `503`.
- `RateLimitAlgorithm`: maps request values such as `fixed`, `sliding`, and `token-bucket` to limiter implementations.
- `OrderRateLimitProperties`: validated Redis limiter configuration.
- `OrderRateLimitKeys`: builds fixed-window, sliding-window, and token-bucket keys.
- `FixedWindowOrderRateLimiter`: uses Redis String `INCR` plus TTL.
- `SlidingWindowOrderRateLimiter`: uses Redis Sorted Set timestamps plus TTL.
- `TokenBucketOrderRateLimiter`: uses a Redis Hash and Lua script to atomically refill, consume, save, expire, and return the decision.
- `OrderRateLimiter`: dispatches to the selected limiter implementation.
- `OrderCreationIntegrationTest`: verifies authenticated order creation, fixed-window limiting, sliding-window limiting, token-bucket limiting, Redis data types, counts, Hash fields, and TTLs.

## Request flow

Fixed-window example:

```text
POST /orders?limiter=fixed
  -> OrderController reads username from HttpSession
  -> OrderService calls OrderRateLimiter
  -> FixedWindowOrderRateLimiter INCRs rem:local:ratelimit:orders:fixed:{username}:{windowStart}
  -> first request attaches EXPIRE
  -> count <= limit creates simulated order
  -> count > limit returns 429
```

Sliding-window example:

```text
POST /orders?limiter=sliding
  -> OrderController reads username from HttpSession
  -> OrderService calls OrderRateLimiter
  -> SlidingWindowOrderRateLimiter removes old ZSET scores
  -> ZCARD counts current rolling-window requests
  -> allowed request is added with ZADD
  -> key TTL is refreshed
  -> count >= limit returns 429
```

Token-bucket example:

```text
POST /orders?limiter=token-bucket
  -> OrderController reads username from HttpSession
  -> OrderService calls OrderRateLimiter
  -> TokenBucketOrderRateLimiter executes Lua against rem:local:ratelimit:orders:token:{username}
  -> script reads tokens and lastRefillMillis from a Redis Hash
  -> script calculates refill, caps at capacity, and consumes request cost if available
  -> script saves new Hash state and TTL
  -> available token creates simulated order
  -> missing token returns 429 with retryAfterSeconds
```

## Verification evidence

- `mvn -Dtest=com.kedar.redisenterprise.OrderCreationIntegrationTest test`: passed, 5 tests.
- `mvn -DskipTests package`: passed after token-bucket implementation.
- `mvn test`: passed, 32 tests.

Verification uses Testcontainers-backed PostgreSQL and Redis.

## System-design interview connections

A strong rate-limiting answer should specify the identity, algorithm, Redis structure, atomicity model, failure behavior, and memory cleanup strategy.

For authenticated business actions such as order creation, use a trusted identity derived from authentication. For unauthenticated endpoints such as login, use coarse pre-auth controls at the edge or gateway, often by IP or IP plus username.

Fixed window is simple and cheap but bursty at boundaries. Sliding window is more accurate but stores per-request records. Token bucket supports controlled bursts while enforcing a long-term refill rate.

## Trade-offs and follow-up decisions

- The first implementation keeps fixed-window and sliding-window behavior visible with straightforward Redis commands.
- Sliding-window atomicity should be tightened with Lua for stricter production behavior.
- Token bucket uses Lua because refill and consume must be one atomic decision.
- Docker-backed verification passes for all three limiter modes.
- Durable order persistence is intentionally deferred; this phase focuses on protecting the order entry point.
