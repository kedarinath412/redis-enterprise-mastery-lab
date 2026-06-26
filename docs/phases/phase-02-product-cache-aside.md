# Phase 2 — Product Cache with Cache-Aside

## Status

Complete as of 2026-06-24. Concept teaching, the review gate, production-oriented implementation, integration testing, and the file/request-flow walkthrough are complete.

The learner confirmed the reviewed model answers before implementation began.

## Interactive teaching progression

This file is the living record of the lesson, not a prerequisite reading assignment. Concepts are taught conversationally in small steps. The learner gets a short checkpoint after each step so misunderstandings can be corrected before continuing.

| Step | Topic | Status |
|---:|---|---|
| 1 | The repeated-read problem and what a cache changes | Complete |
| 2 | Cache-aside hits, misses, and source-of-truth ownership | Complete |
| 3 | Redis key, JSON value, String structure, and commands | Complete |
| 4 | TTL, stale data, and consistency trade-offs | Complete |
| 5a | Redis unavailable or slow | Complete |
| 5b | PostgreSQL, cache-write, and cached-value failures | Complete |
| 5c | Stampede, penetration, avalanche, and hot keys | Complete |
| 6 | Three-question conceptual review gate | Complete |
| 7 | Production-oriented implementation | Complete |

### Implementation progression

| Step | Increment | Status |
|---:|---|---|
| 1 | Product API contract and PostgreSQL lookup baseline | Complete |
| 2 | Product-cache configuration, keys, and JSON adapter | Complete |
| 3 | Manual cache-aside orchestration and degraded Redis behavior | Complete |
| 4 | Cache hit, miss, TTL, corruption, and failure integration tests | Complete |
| 5 | Full verification, file/request-flow walkthrough, and documentation | Complete |

### Testing approach used during implementation

Testing is taught alongside each increment. Tests use Arrange–Act–Assert reasoning and include focused comments that explain intent, dependency boundaries, and why an assertion matters. Comments avoid merely translating Java syntax into English.

Phase 2 favors integration evidence for Redis and PostgreSQL behavior because mocks cannot prove the Redis data type, TTL attachment, JSON compatibility, Liquibase seed state, or actual HTTP serialization. Narrow unit tests may still be used when a failure policy can be verified more clearly without infrastructure.

Checkpoint questions during Steps 1–5 are teaching interactions, not the three-question review gate. The three formal review questions are asked together only after all required concepts have been taught.

### Checkpoint record

**Step 1 — Why not four JVM-local caches?** Each instance would maintain a separate copy, so the first request to every instance would still reach PostgreSQL. Entries could have different ages and values, invalidation would need to reach every instance, restarts would discard that instance's cache, and cached data would consume memory in every JVM. Redis provides one shared cache and one shared invalidation target, although Redis itself then becomes networked infrastructure that must be operated and monitored.

**Step 2 — What if PostgreSQL succeeds but the Redis write fails?** Return the product. PostgreSQL is authoritative and has already satisfied the read. Redis population is a best-effort performance side effect, so failing the client would misrepresent a successful business read. Record the cache error; later requests may miss and query PostgreSQL again.

**Step 3 — What benefit would a Hash provide for full-object reads?** No meaningful benefit for this access pattern. The application would still need every field, while a serialized String retrieves and atomically replaces one complete snapshot. A Hash becomes useful only when field-level reads, writes, or server-side numeric operations are required.

**Step 4 — Does a shorter TTL guarantee current data?** No. A shorter TTL reduces the maximum normal stale window but does not eliminate it. Any request before expiration can still receive the old snapshot, and concurrent database updates and cache fills can race. Stronger freshness requires an explicit consistency strategy, not merely a smaller number.

**Step 5a learner question — How is PostgreSQL protected when Redis failure redirects cache-hit traffic to it?** Phase 2 establishes bounded Redis timeouts, controlled fallback, observability, and the requirement to protect PostgreSQL rather than treating fallback as unlimited. Phase 10 implements and compares deeper cache-failure controls, including circuit breaking, load shedding, request coalescing, stale-cache strategies, stampede prevention, and hot-key handling.

**Step 5a checkpoint — What happens when Redis is unavailable but PostgreSQL is healthy?** Return the product from PostgreSQL because the authoritative read succeeded. The new risk is load amplification: traffic normally absorbed by Redis can move to PostgreSQL, exhausting its connections, CPU, or I/O. Fallback therefore needs bounded timeouts, concurrency controls, capacity protection, and potentially load shedding.

**Step 5b checkpoint — What if a cached product contains malformed JSON while PostgreSQL is healthy?** Recover rather than immediately failing the request: classify the cached value as unusable, attempt deletion of only that product key, load the authoritative product from PostgreSQL, repopulate Redis with valid JSON and an inline TTL, and return the product. Emit a metric and safe structured log without logging the complete payload. If PostgreSQL also fails, return a controlled service error because malformed cache data is not trustworthy.

**Step 5c checkpoint — What if one thousand requests reach the same product immediately after expiration?** This is a cache stampede: many requests miss the same popular key concurrently and repeat the same authoritative load. It differs from penetration (repeated nonexistent keys), avalanche (many keys become unavailable together), and a hot key (one key receives extreme traffic even while cached).

## Key knowledge to retain

- **Cache-aside is application-controlled:** Redis is checked first; PostgreSQL is queried and Redis is populated only on a miss.
- **PostgreSQL stays authoritative:** Redis contains a disposable projection that can be reconstructed.
- **Cache population is best-effort:** a Redis write failure must not invalidate a successful authoritative read.
- **Choose the Redis type from operations:** full-object read and replacement favors a String; field-level access can favor a Hash.
- **JSON is a compatibility contract:** cached snapshots need deliberate schema evolution or a versioned key namespace.
- **Use one atomic lifecycle command:** `SET key value EX seconds` avoids the orphaned-key risk of separate `SET` and `EXPIRE` calls.
- **Command atomicity is not workflow atomicity:** `GET Redis -> read PostgreSQL -> SET Redis` crosses systems and has race and failure boundaries.
- **TTL bounds age; it does not guarantee freshness:** expiration removes a key and the next request reloads it. It does not refresh the key or observe database changes.
- **TTL is a business and capacity trade-off:** shorter TTLs reduce ordinary staleness but increase misses and PostgreSQL load; longer TTLs do the reverse.
- **Fallback preserves correctness but can transfer failure:** bypassing Redis can redirect the full request rate to PostgreSQL. Circuit breaking Redis alone does not protect the database.
- **Degraded mode needs layers:** high availability, short timeouts, bulkheads, coalescing, stale-read policy, capacity headroom, and load shedding address different parts of the failure.
- **Do not confuse absence with dependency failure:** a confirmed missing database row maps to `404`; an unavailable database on a cache miss maps to a controlled `503`.
- **Treat malformed cache data as a miss:** evict the scoped key, reload PostgreSQL, repopulate Redis, and observe the compatibility failure.
- **Stampede means concurrent misses for one popular key:** coalescing, locking, early refresh, or stale-while-revalidate can reduce duplicate database work.
- **Penetration means repeated misses for nonexistent data:** negative caching, validation, rate limiting, or Bloom filters may help.
- **Avalanche means many keys disappear together:** TTL jitter, controlled warm-up, capacity limits, and load shedding reduce synchronized fallback.
- **A hot key can overload Redis without misses:** one key can saturate a shard or network path even when the cache is working.

## Learning objectives

- Explain cache-aside and distinguish cache hits from cache misses
- Keep PostgreSQL as the authoritative product store while using Redis as a reconstructable read optimization
- Select a Redis representation from the product access pattern
- Explain TTL as a bounded-staleness and memory-lifecycle control, not a consistency guarantee
- Define behavior when Redis, PostgreSQL, or cached data fails
- Recognize invalidation races, cache stampedes, penetration, avalanche, and hot-key risk
- Describe the design clearly in a system-design interview

## Problem definition

The product endpoint will read a product by ID. Without a cache, every request performs the same PostgreSQL lookup even when the product changes infrequently. A popular product can therefore consume database connections, CPU, I/O, and network capacity for work whose result is repeatedly identical.

The target endpoint is:

```text
GET /products/{id}
```

PostgreSQL remains the source of truth. Redis stores a temporary copy of a product read model. If Redis loses or evicts that copy, the application can reconstruct it from PostgreSQL.

The goal is not merely a lower average response time. The cache should also reduce repeated database load while preserving an explicit correctness and failure model.

## Concept explanation

### Cache-aside

Cache-aside, also called lazy loading, makes the application responsible for coordinating the cache and database:

1. Derive the cache key from the product ID.
2. Read Redis.
3. If a valid value exists, return it. This is a **cache hit**.
4. If no value exists, query PostgreSQL. This is a **cache miss**.
5. If PostgreSQL returns a product, serialize a product read model and store it in Redis with a TTL.
6. Return the product to the caller.
7. If PostgreSQL has no such product, return the API's not-found response. Negative caching is deferred until its semantics are designed deliberately.

Redis is not populated in advance. Only products that are requested become cached, so cache contents reflect actual demand.

### Hit and miss behavior

A hit avoids PostgreSQL and normally has the lowest latency. A miss is expected behavior, not an error. Misses occur when:

- The product has never been requested
- Its cached copy expired
- Redis evicted it under memory pressure
- Redis restarted or lost data
- An update or administrative action invalidated it
- The cache key or serialization version changed

The miss path costs more than a direct database lookup because it attempts Redis, reads PostgreSQL, and writes Redis. Cache-aside is valuable when enough later hits amortize that extra work.

### Source of truth and ownership

PostgreSQL owns durable product state and business constraints. Redis owns no durable product fact. A cached product is a derived snapshot with a bounded lifetime.

This distinction determines recovery behavior:

```text
Redis data lost      -> rebuild from PostgreSQL on demand
PostgreSQL data lost -> Redis is not an accepted recovery source
```

The cache should store the API-oriented product read model rather than a live JPA entity. This avoids persistence-proxy leakage, accidental lazy loading, and coupling the Redis format directly to ORM internals.

### TTL and stale data

A TTL gives each cached product a maximum automatic lifetime. After expiration, Redis treats the key as absent and the next request reloads PostgreSQL.

TTL serves two purposes:

- It limits how long an old snapshot can normally survive when explicit invalidation is absent or fails.
- It lets unused cache entries disappear so memory is not retained indefinitely.

TTL does **not** guarantee freshness. A product can change in PostgreSQL immediately after its cached copy is written, leaving stale data available for almost the full TTL. It is therefore a business decision: shorter TTLs reduce the stale window but increase misses and database load; longer TTLs improve hit rate and reduce database load but permit older data.

Expiration also does not mean refresh. It removes eligibility for the old value; the next request pays the miss cost and repopulates the key.

### Consistency model

Phase 2 is an eventually consistent read optimization. It does not promise read-your-write behavior after a product update because write endpoints and invalidation arrive in Phase 3.

Even after explicit eviction is introduced, cache-aside has concurrency races. For example:

```text
Reader loads old product from PostgreSQL
Writer commits a new product version and deletes the cache key
Reader writes the old product into Redis after the deletion
```

The stale copy can then remain until its TTL expires. TTL bounds this risk but does not eliminate it. Version checks, transaction-aware invalidation, delayed double deletion, or a different cache-update protocol can tighten consistency when the business requires it.

## Why Redis is appropriate

Redis is appropriate for this product lookup because:

- Direct key lookup matches the `productId -> product snapshot` access pattern.
- In-memory reads avoid repeated relational query work.
- Redis is shared by every application instance, unlike an in-process map.
- Native key expiration provides lifecycle control.
- A missing or evicted value is safe because PostgreSQL can reconstruct it.
- Atomic replacement of a String publishes one complete product snapshot.

Redis does not make an uncached database query faster, and it adds network, serialization, memory, and operational costs. The design is justified only when reuse, latency, or database-load goals outweigh those costs.

## Redis value, structure, and commands

### Key

The proposed logical key is:

```text
rem:local:cache:product:<productId>
```

The environment and feature namespaces prevent collisions and make ownership visible. Production prefixes must distinguish environments. Keys must not contain secrets or personally identifiable information.

### Value

The value is a versioned JSON snapshot of the product read model. It contains the fields the product API promises, such as ID, SKU, name, description, price, active status, and an application-defined version or update timestamp where useful.

JSON is chosen for inspectability and cross-version clarity. Its schema is still a compatibility contract: renaming a field or changing a numeric representation can make old cached values unreadable. A key namespace version or tolerant reader is required for incompatible changes.

### Why a Redis String

A Redis String is the Phase 2 choice because the endpoint reads and replaces the product as one unit:

- One `GET` retrieves one complete snapshot.
- One `SET` publishes one complete snapshot atomically.
- A TTL naturally belongs to the complete cached object.
- The cache does not need field-level reads or writes.

A Redis Hash would be appropriate if the application needed independent field reads or server-side field updates. It would add no benefit to this full-object access pattern and could expose mixed logical versions if multiple fields were updated separately.

### Command model

The essential Redis commands are:

```text
GET rem:local:cache:product:<productId>
SET rem:local:cache:product:<productId> <json> EX <ttl-seconds>
TTL rem:local:cache:product:<productId>
DEL rem:local:cache:product:<productId>
```

- `GET` returns the serialized product or nil when the key is absent.
- `SET ... EX` stores the value and expiration in one atomic Redis command. This avoids the failure window created by separate `SET` and `EXPIRE` commands.
- `TTL` is useful for diagnostics and tests; it is not required on every request.
- `DEL` is the invalidation primitive needed when product writes are introduced in Phase 3.

The whole cache-aside workflow is not atomic. Redis `GET`, the PostgreSQL query, and Redis `SET` cross two systems and have failure boundaries between them.

## Architecture and data flow

The planned dependency direction is:

```text
HTTP request
    -> product application service
        -> product cache adapter -> Redis
        -> product repository -> PostgreSQL
    -> product response
```

The product application service owns the cache-aside policy. The controller owns HTTP mapping, the repository owns durable persistence, and the cache adapter owns Redis keys and serialization. This keeps Redis concerns out of the JPA entity and controller.

### Cache hit

```text
Client -> GET /products/{id}
       -> application derives product cache key
       -> Redis GET returns valid JSON
       -> application deserializes snapshot
       -> HTTP 200

PostgreSQL is not called.
```

### Cache miss with an existing product

```text
Client -> GET /products/{id}
       -> Redis GET returns nil
       -> PostgreSQL lookup returns product
       -> map entity to product read model
       -> Redis SET value with inline TTL
       -> HTTP 200
```

### Cache miss with no product

```text
Client -> GET /products/{id}
       -> Redis GET returns nil
       -> PostgreSQL lookup returns no row
       -> HTTP 404
```

Phase 2 will not initially cache the not-found result. This keeps missing-data semantics simple and prevents a newly created product from being hidden behind a cached negative entry. Repeated requests for nonexistent IDs can still create database load; that cache-penetration trade-off is documented below and treated deeply in Phase 10.

## Configuration decisions

The initial implementation design will use environment-overridable settings for:

- Product-cache key prefix
- Positive, bounded product TTL
- Redis command and connection timeouts through the shared Redis client configuration

The initial default TTL is 10 minutes and is environment-overridable. Product catalog records in this lab change infrequently, and Phase 3 will add explicit write-side invalidation. Ten minutes provides a concrete bounded-staleness fallback without producing constant database reloads. Production selection must still be based on measured update frequency, acceptable staleness, traffic, and database capacity.

TTL should include jitter at high scale so many entries loaded together do not expire simultaneously. Phase 2 intentionally keeps one fixed TTL so the basic cache-aside lifecycle remains visible; TTL jitter is deferred to the Phase 10 avalanche treatment.

Observability must distinguish at least:

- Cache hits
- Cache misses
- Cache read errors
- Cache write errors
- PostgreSQL load duration
- Redis operation duration
- Deserialization errors

A useful hit ratio requires both hit and miss counters. A high hit ratio alone is not proof of safety; tail latency, stale-data tolerance, eviction rate, Redis memory, and database behavior during cache failure also matter.

## Failure cases and mitigations

### Redis unavailable or slow

For a reconstructable product cache, the preferred read behavior is to bypass Redis and query PostgreSQL. A cache write failure after a successful database read should not turn a valid product read into an HTTP failure.

This fallback must be bounded by short Redis timeouts. Otherwise every request can wait on Redis before falling back, increasing latency and consuming request threads. When many requests bypass Redis simultaneously, PostgreSQL may become overloaded, so fallback is degraded operation rather than unlimited safety. Circuit breaking, bulkheads, and load shedding may be needed at scale.

### PostgreSQL unavailable

A cache hit may still be returned if the product snapshot is within its accepted TTL. A cache miss cannot be reconstructed and must fail with a controlled service error. Serving an expired value would require an explicit stale-if-error design; normal Redis expiration removes that option.

### Cache write failure

If PostgreSQL returned the product but `SET ... EX` failed, return the product and record the cache failure. Subsequent requests may miss again. Cache population is a performance side effect, not a correctness prerequisite for this read.

### Timeout with an unknown write outcome

A Redis write can succeed server-side while the client times out before receiving the reply. The application may record a write failure even though the cache was populated. This is acceptable because setting the same product snapshot again is idempotent, but metrics must not claim certainty about server state after an ambiguous timeout.

### Stale data

Database updates do not automatically change Redis. TTL bounds ordinary staleness; Phase 3 adds explicit write-side invalidation. Neither approach alone removes every concurrency race. Fields with strict real-time correctness requirements should not be trusted solely from this cache.

### Malformed or incompatible cached value

Corrupt JSON or an incompatible schema must not produce a generic server error or poison every request until TTL expiry. Treat the entry as unusable, attempt scoped eviction, reload PostgreSQL, and emit a metric and structured log without leaking the full cached payload.

### Cache stampede

When a popular key expires, many concurrent requests can miss and query PostgreSQL together. Phase 2 accepts this limitation to teach basic cache-aside. Single-flight request coalescing, distributed locking, probabilistic early refresh, stale-while-revalidate, and TTL jitter are later mitigation options.

### Cache penetration

Repeated requests for nonexistent product IDs always miss and reach PostgreSQL when negative results are not cached. Negative caching or a Bloom filter can reduce this load, but negative entries need short TTLs and correct invalidation when a product is created.

### Cache avalanche

If many keys expire together or Redis becomes unavailable, a large fraction of traffic can move to PostgreSQL at once. TTL jitter, capacity headroom, warm-up, circuit breakers, and load shedding reduce this risk.

### Hot key

One very popular product can overload a single Redis shard or network path even when aggregate capacity looks healthy. Local near-cache replicas, request coalescing, replication-aware reads, or key replication can help, each with additional consistency costs.

### Memory pressure and eviction

Redis may evict product keys according to its configured policy or reject writes when memory is exhausted. An eviction is functionally a miss, but a high eviction rate can destroy the expected hit ratio and overload PostgreSQL. Payload size, TTL, cardinality, `maxmemory`, and eviction policy are capacity decisions.

### Key collision or wrong type

Another feature writing the same key as a Hash or unrelated String can cause `WRONGTYPE`, invalid JSON, or silent data corruption. Central key construction, owned namespaces, and integration tests mitigate this.

### Serialization evolution

Rolling deployments can run old and new application versions concurrently. Readers must tolerate values written by either version, or the key namespace must change for incompatible schemas. Cache deletion during deployment is an operational option, not a substitute for a deliberate compatibility policy.

### Oversized values

Large product descriptions or accidentally expanded object graphs increase Redis memory, network transfer, serialization CPU, and latency. Cache a bounded read model, not arbitrary entity graphs, and monitor value size.

### Invalid identifier traffic

Malformed product IDs should be rejected before Redis or PostgreSQL access. This avoids unnecessary load and keeps the cache keyspace clean.

## Review questions

Issued and reviewed on 2026-06-24 before implementation began.

1. Walk through a successful cache miss for `GET /products/{id}`. Identify the source of truth, the Redis operations, and what the client should receive if cache population fails after PostgreSQL succeeds.
2. Why does Phase 2 store a product as a JSON Redis String with `SET ... EX` rather than as a Hash or as separate `SET` followed by `EXPIRE` commands?
3. Compare stale data, cache stampede, cache penetration, cache avalanche, and a hot key. For each, state the triggering condition or correctness risk and one suitable mitigation.

## Reviewed answers

Model answers provided and confirmed by the learner on 2026-06-24. The conceptual review gate is complete.

### 1. Successful cache miss and cache-population failure

The application derives the product key and executes Redis `GET`. A nil result is a normal cache miss. It then queries PostgreSQL, which remains the durable source of truth. When PostgreSQL returns the product, the application maps it to a bounded read model, serializes it as JSON, and executes one Redis `SET ... EX` command before returning the product.

If PostgreSQL succeeds but Redis population fails, the client still receives the product. Cache population is a best-effort performance side effect, not a business correctness requirement. The application records the Redis failure; later requests may miss and query PostgreSQL again.

### 2. String versus Hash, and inline expiration

The endpoint always consumes and replaces one complete product snapshot. A Redis String therefore provides one complete `GET`, one atomic replacement, one object-level TTL, and a clear versioned JSON compatibility boundary. A Hash would become valuable only if the application needed independent field access or Redis-side field operations; otherwise it adds field mapping and mixed-version risks without reducing work.

`SET key value EX seconds` stores the value and expiration as one atomic Redis command. Separate `SET` and `EXPIRE` calls introduce a failure window: `SET` can succeed and the client can fail before `EXPIRE`, leaving an unintended persistent cache entry.

### 3. Failure-pattern comparison

| Pattern | Trigger or risk | Suitable mitigation |
|---|---|---|
| Stale data | PostgreSQL changes while an older snapshot remains cached | TTL plus write-side invalidation; stronger versioning when required |
| Stampede | Many requests miss the same popular key concurrently | Request coalescing, locking, early refresh, or stale-while-revalidate |
| Penetration | Repeated requests target data that does not exist | Short negative caching, validation, rate limiting, or Bloom filter |
| Avalanche | Many keys expire together or the cache becomes broadly unavailable | TTL jitter, controlled warm-up, capacity protection, and load shedding |
| Hot key | Extreme traffic targets one key even while it is cached | Local near-cache, read replicas, coalescing, or controlled key replication |

## Implementation file walkthrough

### Step 1 — Product API and durable lookup baseline

[`ProductResponse`](../../src/main/java/com/kedar/redisenterprise/product/ProductResponse.java) is the immutable API read model. It deliberately separates the HTTP/cache representation from the JPA entity and exposes bounded product fields, including the optimistic-lock version and update timestamp.

In the Step 1 baseline, [`ProductService`](../../src/main/java/com/kedar/redisenterprise/product/ProductService.java) owned the repository lookup. Step 3 moved the durable read into `ProductDatabaseReader` so the final cache orchestrator does not hold a database transaction open across Redis calls.

[`ProductController`](../../src/main/java/com/kedar/redisenterprise/product/ProductController.java) exposes `GET /products/{id}` and contains no persistence or Redis logic.

[`ProductNotFoundException`](../../src/main/java/com/kedar/redisenterprise/product/ProductNotFoundException.java) carries the missing UUID without exposing persistence exceptions.

[`ProductExceptionHandler`](../../src/main/java/com/kedar/redisenterprise/product/ProductExceptionHandler.java) maps a confirmed missing row to a scoped RFC 9457 `404` response. Database dependency failures are not misclassified as absence.

[`ProductLookupIntegrationTest`](../../src/test/java/com/kedar/redisenterprise/ProductLookupIntegrationTest.java) runs the real endpoint against PostgreSQL and Redis Testcontainers. Step 1 verifies the seeded product response and the missing-product Problem Detail before caching changes the read path.

### Step 2 — Product-cache boundary and Redis adapter

[`ProductCache`](../../src/main/java/com/kedar/redisenterprise/product/ProductCache.java) is the product module's cache port. Its `findById`, `put`, and `evict` operations express application needs without exposing `StringRedisTemplate` or JSON APIs.

[`ProductCacheException`](../../src/main/java/com/kedar/redisenterprise/product/ProductCacheException.java) normalizes read, write, and eviction failures at the cache boundary. [`InvalidCachedProductException`](../../src/main/java/com/kedar/redisenterprise/product/InvalidCachedProductException.java) specifically identifies a cached value that cannot be deserialized, enabling scoped recovery in Step 3.

[`ProductCacheProperties`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/productcache/ProductCacheProperties.java) validates a non-empty colon-delimited prefix and a positive TTL at application startup. [`application.yml`](../../src/main/resources/application.yml) defines `rem:local:cache:product` and a 10-minute default, overridable through `REDIS_PRODUCT_CACHE_KEY_PREFIX` and `REDIS_PRODUCT_CACHE_TTL`.

[`ProductCacheKeys`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/productcache/ProductCacheKeys.java) is the single owner of the `prefix:<uuid>` key format.

[`RedisProductCache`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/productcache/RedisProductCache.java) implements the port with `StringRedisTemplate` and Spring's configured `ObjectMapper`. It reads one JSON String with `GET`, writes the snapshot and TTL together, deletes one exact key for eviction, rejects malformed JSON, and translates Redis/serialization failures into the cache-port exception model. It does not contain fallback policy.

### Step 3 — Cache-aside orchestration and degraded behavior

[`ProductService`](../../src/main/java/com/kedar/redisenterprise/product/ProductService.java) now owns the manual cache-aside workflow. A hit returns immediately. A miss loads PostgreSQL and populates Redis. A Redis read failure falls back to PostgreSQL and skips an immediate Redis write. A Redis write failure does not fail the successful product read. Malformed JSON is evicted, reloaded, and replaced; if eviction fails, PostgreSQL is still used and the follow-up cache write is skipped.

[`ProductDatabaseReader`](../../src/main/java/com/kedar/redisenterprise/product/ProductDatabaseReader.java) isolates the read-only database transaction. The transaction begins only for the durable lookup rather than spanning the preceding Redis network call. This prevents Redis latency from unnecessarily extending a database transaction.

[`ProductCacheMetrics`](../../src/main/java/com/kedar/redisenterprise/product/ProductCacheMetrics.java) registers bounded-cardinality counters:

```text
product.cache.lookups{outcome=hit|miss|error|invalid}
product.cache.operation.errors{operation=write|evict}
```

Product IDs are intentionally excluded from metric tags because unbounded identifiers would create a time-series cardinality problem. The Actuator metrics endpoint is enabled for local inspection.

[`ProductServiceTest`](../../src/test/java/com/kedar/redisenterprise/product/ProductServiceTest.java) uses mocks for the cache and database reader plus a real in-memory Micrometer registry. These focused tests prove which dependency is or is not invoked for each branch and verify the metric tags. Inline comments explain the policy evidence provided by each assertion.

### Step 4 — End-to-end cache behavior and outage testing

[`ProductLookupIntegrationTest`](../../src/test/java/com/kedar/redisenterprise/ProductLookupIntegrationTest.java) now proves cache behavior through the real HTTP endpoint. It populates a key on a miss, mutates PostgreSQL behind the cache to prove a second request reuses the cached snapshot, evicts the exact key to prove the next request refreshes, shortens one key's TTL to exercise real expiration, injects malformed JSON to verify recovery, confirms `404` results are not negative-cached, and reads the lookup metric through Actuator.

The expiration test polls Redis with a strict deadline. Redis expiration is asynchronous, so a timing test must observe the state transition rather than assume a sleep duration is exact. `@BeforeEach` and `@AfterEach` restore cache and database state so methods remain order-independent.

[`ProductCacheFailureIntegrationTest`](../../src/test/java/com/kedar/redisenterprise/ProductCacheFailureIntegrationTest.java) owns one destructive scenario in a separate Spring context. It starts real Redis and PostgreSQL, stops Redis after startup, calls the product endpoint, and verifies PostgreSQL fallback plus the read-error metric. Isolation matters because a stopped shared container would make unrelated tests order-dependent.

[`ProductExceptionHandler`](../../src/main/java/com/kedar/redisenterprise/product/ProductExceptionHandler.java) also distinguishes a database dependency failure (`503`) from a confirmed absent row (`404`).

## Request flow

Current cache-aside hit flow:

```text
GET /products/{id}
    -> ProductController
    -> ProductService.getById
    -> ProductCache.findById
    -> RedisProductCache -> Redis GET -> JSON ProductResponse
    -> ProductResponse -> HTTP 200
```

Current miss flow:

```text
GET /products/{id}
    -> ProductController
    -> ProductService.getById
    -> RedisProductCache -> Redis GET -> nil
    -> ProductDatabaseReader -> ProductRepository -> PostgreSQL
    -> RedisProductCache.put -> Redis SET with TTL
    -> ProductResponse -> HTTP 200
```

If PostgreSQL returns no row, `ProductNotFoundException` is mapped to RFC 9457 HTTP `404` and no cache entry is written.

On a Redis read error, the service calls `ProductDatabaseReader` and returns its result without attempting another operation against the unhealthy cache. On a cache-write error after a successful database read, the database result is still returned.

## Verification evidence

Step 3 focused verification:

```text
mvn -Dtest=ProductServiceTest test
Tests run: 6, Failures: 0, Errors: 0, Skipped: 0

mvn -Dtest=ProductLookupIntegrationTest test
Tests run: 4, Failures: 0, Errors: 0, Skipped: 0

Both builds: SUCCESS
```

Verified so far:

- Durable endpoint response and `404` contract
- JSON round trip through the product-cache port
- Redis value type is String
- Configured positive TTL is applied
- JSON contains no polymorphic `@class` metadata
- Malformed JSON is classified as an invalid cached product
- Cache hit bypasses PostgreSQL
- Cache miss loads PostgreSQL and populates Redis
- Redis read failure falls back without an immediate Redis write
- Redis write failure preserves a successful database response
- Invalid cached data is evicted, reloaded, and replaced
- Failed invalid-value eviction still preserves the database response and skips Redis population
- Lookup and operation-error counters use bounded outcome/operation tags

Step 4 focused verification:

```text
mvn -Dtest=ProductLookupIntegrationTest test
Tests run: 8, Failures: 0, Errors: 0, Skipped: 0

mvn -Dtest=ProductCacheFailureIntegrationTest test
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0

Both builds: SUCCESS
```

End-to-end evidence now includes:

- Miss population as a Redis String with TTL
- Cached snapshot reuse while PostgreSQL changes behind it
- Refresh after exact-key eviction
- Refresh after real key expiration
- Malformed JSON eviction and reconstruction
- No negative cache entry for `404`
- Actuator exposure of lookup metrics
- Real Redis-process outage fallback to PostgreSQL
- Read-error metric increment during Redis outage

Final project verification:

```text
mvn verify
Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
Executable Spring Boot JAR: built successfully
Build: SUCCESS
```

## System-design interview connections

A strong cache-aside explanation should state:

1. PostgreSQL is authoritative; Redis contains reconstructable snapshots.
2. The exact key, value representation, and Redis commands follow the access pattern.
3. Cache hits reduce database load; misses are slower and cross both systems.
4. TTL is a staleness and lifecycle trade-off, not an invalidation guarantee.
5. Redis failure falls back only within database capacity and bounded timeouts.
6. Cache writes are best-effort for this read path.
7. Stampede, penetration, avalanche, hot keys, eviction, and schema evolution need explicit treatment.
8. Metrics must validate hit ratio, latency, errors, evictions, and downstream protection.

The important interview distinction is between a performance cache and authoritative state. Saying only “Redis makes reads faster” omits consistency, recovery, and overload behavior.

## Trade-offs and follow-up decisions

Decisions already made:

- Use manual cache-aside in Phase 2 so the control flow and failure boundaries remain visible.
- Use a versioned JSON String because products are read and replaced as complete snapshots.
- Keep PostgreSQL authoritative.
- Attach expiration atomically with the cache write.
- Do not initially cache not-found results.
- Do not fail a successful database read solely because cache population fails.

Decisions finalized during implementation:

- Initial product TTL: 10 minutes, environment-overridable
- TTL jitter: deferred to the Phase 10 avalanche treatment so basic cache-aside remains visible
- Serialization: bounded JSON read model without Java native or polymorphic type metadata
- Malformed values: explicitly classified so Step 3 can evict and reload them

Decisions finalized during Step 3:

- Cache-read failure falls back to PostgreSQL and skips the immediate cache write
- Cache-write failure never overrides a successful authoritative read
- Cache metrics use bounded outcome and operation tags without product IDs
- Database transactions are isolated from Redis calls

Decisions still to finalize:

- Cache namespace evolution policy for an incompatible future JSON schema

Phase 3 will add product writes and explicit invalidation through Spring Cache abstractions. Phase 10 will deepen stampede prevention, penetration, avalanche, hot-key handling, Redis-down fallback, and stale-cache strategies.
