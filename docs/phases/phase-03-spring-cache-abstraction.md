# Phase 3 — Spring Cache Abstraction

## Status

Complete on 2026-06-25 after the concept review gate.

Docker-backed integration verification passes.

## Interactive teaching progression

| Step | Topic | Status |
|---:|---|---|
| 1 | Why use Spring Cache after learning manual cache-aside | Complete |
| 2 | `@Cacheable`, `@CachePut`, and `@CacheEvict` semantics | Complete |
| 3 | Product create, update, and delete consistency flows | Complete |
| 4 | Redis keys, values, TTL, serialization, and cache manager | Complete |
| 5 | Failure cases, transaction boundaries, and invalidation races | Complete |
| 6 | Three-question conceptual review gate | Complete |
| 7 | Production-oriented implementation and testing | Complete |

Checkpoint questions during Steps 1–5 are teaching interactions, not the formal three-question review gate.

## Learning objectives

- Explain what Spring Cache abstracts and what it does not solve
- Distinguish `@Cacheable`, `@CachePut`, and `@CacheEvict`
- Design create, update, and delete behavior around PostgreSQL as the source of truth
- Preserve explicit Redis serialization, TTL, key naming, metrics, and failure policy
- Understand proxy interception, self-invocation, transaction timing, and invalidation races
- Test annotation behavior through the Spring proxy and real Redis

## Problem definition

Phase 2 made cache-aside mechanics explicit inside `ProductService`. That was useful for learning and precise failure handling, but repeating manual `GET -> database -> SET` orchestration across services creates boilerplate and inconsistent policy.

Phase 3 evaluates Spring Cache as a declarative abstraction while adding product create, update, and delete operations. PostgreSQL remains authoritative; Redis remains a reconstructable product-read cache.

## Concept explanation

Teaching is being completed conversationally in small increments. Each discussed conclusion and checkpoint answer is recorded here after review rather than assigned as prerequisite reading.

### Step 1 — Why use Spring Cache after manual cache-aside

Phase 2 intentionally placed cache-aside orchestration in `ProductService` so cache hits, misses, PostgreSQL fallback, malformed values, Redis failures, and metrics remained visible. Copying that workflow into inventory, customer, and order services would duplicate both code and policy.

Duplication creates several risks:

- A failure-policy change must be implemented consistently in every service.
- Individual services can accidentally use different TTL, key, serialization, or fallback behavior.
- Fixes to subtle branches, such as Redis read failure or cache-write failure, can be missed in one copy.
- Business methods become dominated by caching mechanics instead of their durable-data responsibility.
- Tests must repeatedly prove the same orchestration branches.

Spring Cache can centralize the repeated interception mechanism and allow application methods to focus on durable reads and writes. This reduces mechanical duplication; it does not transfer ownership of consistency or failure-policy decisions to the framework.

## Why Redis is appropriate

Redis remains appropriate because product lookups are read-heavy, reconstructable from PostgreSQL, and sensitive to repeated database round trips. Spring Cache changes the interception mechanism, not the data ownership model: PostgreSQL is authoritative and Redis stores bounded-lifetime read snapshots.

## Redis structures and commands

The cache still uses Redis String values containing JSON `ProductResponse` snapshots. Spring Cache drives the same command shape through `RedisCacheManager`:

- `GET rem:local:cache:product:{id}` on `@Cacheable`
- `SET rem:local:cache:product:{id} <json> EX <ttl>` after a cache miss or `@CachePut`
- `DEL rem:local:cache:product:{id}` after `@CacheEvict`

The configured key prefix intentionally preserves the Phase 2 namespace so Redis remains inspectable and environment-safe.

## Architecture and data flow

Read flow:

1. `ProductController` calls `ProductService.getById`.
2. The Spring proxy intercepts `@Cacheable`.
3. Redis is checked first.
4. On hit, the cached `ProductResponse` is returned and the method body is skipped.
5. On miss, `ProductRepository` loads PostgreSQL.
6. The returned `ProductResponse` is serialized to JSON and written to Redis with TTL.

Create flow:

1. `POST /products` validates `ProductCreateRequest`.
2. `ProductService.create` rejects duplicate SKUs.
3. PostgreSQL receives the new product.
4. `@CachePut` warms Redis with the created `ProductResponse`.

Update flow:

1. `PUT /products/{id}` validates `ProductUpdateRequest`.
2. PostgreSQL is updated first.
3. `@CacheEvict` removes the old Redis snapshot.
4. The next `GET` rebuilds the cache from PostgreSQL.

Delete flow:

1. `DELETE /products/{id}` verifies the product exists.
2. PostgreSQL deletion is flushed.
3. `@CacheEvict` removes the Redis snapshot.

## Configuration decisions

- `@EnableCaching` activates Spring cache proxies.
- `ProductCacheConfiguration` provides a `RedisCacheManager`.
- Cache values use `Jackson2JsonRedisSerializer<ProductResponse>` instead of Java native serialization.
- Null caching is disabled, preserving the Phase 2 policy of not caching `404` misses.
- Product cache TTL remains `app.redis.product-cache.ttl`.
- Cache keys keep the existing `app.redis.product-cache.key-prefix`.
- The cache manager is transaction-aware so cache writes/evictions align with transactional method completion.
- `Clock` is injected so product write timestamps remain testable.

## Failure cases and mitigations

Spring Cache reduces code but keeps the same distributed-systems risks:

- Redis read/deserialization failure: `CacheErrorHandler` records a read error and lets the method continue to PostgreSQL.
- Redis population failure: the database read still succeeds; the error is recorded as a write error.
- PostgreSQL write success with Redis eviction failure: PostgreSQL is correct, but Redis may be stale until TTL expiry or a later eviction.
- Transaction timing: transaction-aware cache management reduces the chance of cache mutation before commit.
- Invalidation race: a concurrent stale read may repopulate Redis after a write evicts it; TTL bounds the stale window.
- Delete constraints: if PostgreSQL rejects deletion, Redis eviction should not make the API pretend the durable delete succeeded.

## Review questions

1. Why does Spring Cache reduce boilerplate but not remove responsibility for cache consistency?
2. When updating a product, why might a team choose `@CacheEvict` instead of `@CachePut`?
3. If PostgreSQL update succeeds but Redis cache update fails, what state is the system in and how would you mitigate it?

## Reviewed answers

Reviewed conclusions:

- Spring Cache owns interception mechanics, but the application still owns TTL, key naming, serialization, stale-data tolerance, failure behavior, and transaction boundaries.
- `@CacheEvict` is often safer for updates because the old value is known to be untrustworthy, while `@CachePut` assumes the write method returns the exact read-cache representation.
- If PostgreSQL succeeds and Redis fails, the durable truth is correct but Redis may be stale. Mitigations include short TTLs, error metrics, retrying invalidation, transaction-aware cache behavior, and event-driven invalidation for stronger systems.

## Implementation file walkthrough

- `RedisEnterpriseMasteryLabApplication`: enables Spring caching.
- `ProductCacheConfiguration`: configures Redis-backed Spring Cache, JSON serialization, TTL, key prefixing, transaction-aware cache operations, and best-effort cache error handling.
- `ProductService`: uses `@Cacheable` for reads, `@CachePut` for create, and `@CacheEvict` for update/delete.
- `ProductController`: adds `POST /products`, `PUT /products/{id}`, and `DELETE /products/{id}`.
- `ProductCreateRequest` and `ProductUpdateRequest`: validated request contracts for product writes.
- `ProductEntity`: adds controlled factory and update methods.
- `ProductSkuAlreadyExistsException` and `ProductExceptionHandler`: return HTTP `409` for duplicate SKUs.
- `ProductLookupIntegrationTest`: adds coverage for create cache warming, update eviction, and delete eviction.
- `ProductServiceTest`: covers durable write orchestration without pretending direct calls verify cache annotations.

## Request flow

Example update flow:

```text
PUT /products/{id}
  -> ProductController.update
  -> Spring proxy enters @CacheEvict method
  -> ProductService.update loads PostgreSQL row
  -> ProductEntity.update changes mutable fields
  -> ProductRepository.saveAndFlush persists the new durable state
  -> transaction completes
  -> Redis DEL rem:local:cache:product:{id}
  -> HTTP 200 returns the updated product response
```

The following `GET /products/{id}` misses Redis, reloads PostgreSQL, and repopulates Redis through `@Cacheable`.

## Verification evidence

- `mvn -Dtest=com.kedar.redisenterprise.product.ProductServiceTest test`: passed, 5 tests.
- `mvn -DskipTests package`: passed.
- `mvn test`: passed, 24 tests, including Docker-backed PostgreSQL and Redis integration tests.

## System-design interview connections

The interview lesson is that annotations simplify the local code path, but they do not solve cache consistency. A strong design answer separates the source of truth from performance copies, explains why eviction may be safer than refresh, calls out partial failures, and gives a bounded-staleness strategy appropriate to the data.

## Trade-offs and follow-up decisions

- Product update uses eviction, not `@CachePut`, to favor correctness simplicity over immediate cache warmth.
- Product create uses `@CachePut` because the created read model is known immediately and has no older stale value.
- The old manual `ProductCache` adapter remains available for low-level Redis JSON round-trip tests and for comparing manual cache-aside with Spring Cache.
- Full integration verification passes with Testcontainers-backed PostgreSQL and Redis.
