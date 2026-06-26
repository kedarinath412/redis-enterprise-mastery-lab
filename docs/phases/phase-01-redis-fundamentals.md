# Phase 1 — Redis Fundamentals

## Status

Complete as of 2026-06-23. Concepts, implementation, integration tests, and the file/request-flow walkthrough are complete.

## Learning objectives

- Understand Redis as an in-memory data-structure server rather than a generic key-value cache
- Understand Redis keys, values, expiration, and command atomicity
- Compare String, Hash, List, Set, and Sorted Set
- Select a structure from access patterns rather than object shape alone
- Understand Spring's `RedisTemplate` abstraction and serialization boundary
- Identify operational and correctness failure cases
- Connect Redis structure choices to system-design interviews

## Problem definition

A horizontally scaled application needs fast shared state. JVM-local maps are fast but are isolated per instance, disappear on restart, and cannot coordinate multiple application instances. A relational database provides durability and flexible queries but is often unnecessarily expensive for ephemeral counters, rankings, membership checks, caches, and coordination state.

Redis provides shared, low-latency access with server-side atomic operations and specialized structures.

## Redis mental model

Redis maintains a keyspace in memory. Each key maps to a value with a concrete Redis type:

```text
key                                  type          value
lab:demo:string:message              String        "redis"
lab:demo:hash:product:1001           Hash          fields and values
lab:demo:list:recent-orders          List          ordered elements
lab:demo:set:active-users            Set           unique members
lab:demo:zset:customer-spend         Sorted Set    members plus scores
```

Redis is not merely `Map<String, String>`. Commands operate on the server where the data lives. Examples include atomic increments, set intersection, range lookup, and ranked insertion.

Most individual Redis commands are atomic because Redis serializes command execution for a keyspace shard. This does not make a sequence of separate client commands atomic. Multi-step invariants require a transaction, Lua script, or another explicit coordination mechanism.

Modern Redis can use additional threads for networking and background work, but command execution is intentionally serialized enough to provide a simple atomic-command model. A slow command can still delay unrelated requests on the same shard.

## Why Redis solves the problem

Redis provides:

- Memory-speed access for simple access patterns
- Shared state across application instances
- Atomic server-side commands such as `INCR`, `HINCRBY`, and `ZINCRBY`
- Native expiration through TTLs
- Purpose-built structures for membership, ordering, and ranking
- Optional persistence and replication

Redis is not automatically appropriate for:

- Complex relational queries and joins
- Large authoritative datasets without a deliberate durability model
- Strong multi-record transactional workflows
- Long-term event retention using basic List or Pub/Sub
- Data with no bounded memory strategy

## Key design

Keys are part of the data model and operational API. This lab uses colon-delimited namespaces:

```text
<application>:<environment>:<feature>:<entity>:<identifier>
```

The Phase 1 demo will use a bounded prefix such as:

```text
rem:local:demo:string:message
rem:local:demo:hash:product:1001
```

Good keys are predictable, collision-resistant, observable, and removable by feature. Avoid embedding secrets or personally identifiable information in keys because keys appear in diagnostics and memory analysis.

## Redis GUI: Redis Insight

Redis Insight is the official Redis GUI and CLI tool. It can browse and edit keys, display Redis structures and TTLs, run commands in a workbench, inspect memory, review slow operations, and profile commands. It is available as a desktop application and Docker container.

Official Docker defaults:

```text
image: redis/redisinsight:latest
web port: 5540
persistent application data: /data
health endpoint: /api/health/
```

Connection addressing depends on where Redis Insight runs:

```text
Redis Insight desktop on the host -> Redis host localhost, port 6379
Redis Insight in this Compose network -> Redis host redis, port 6379
```

Inside a container, `localhost` refers to that container, not the Redis container. The Compose service name `redis` provides internal DNS resolution.

Redis Insight is an administrative tool that can inspect, modify, and delete data and execute commands. It should not be exposed publicly. Production access requires authentication, TLS where applicable, network controls, and least-privileged Redis ACL credentials.

### Connect Redis Insight to this project

Start the project Redis container first:

```bash
docker compose up -d redis
docker compose exec redis redis-cli ping
```

The second command should return `PONG`.

In Redis Insight, select **Add Redis Database** (or **Add database**), choose a standalone/manual connection, and use the address appropriate to where Redis Insight runs:

| Redis Insight location | Host | Port |
|---|---|---:|
| Desktop application on the Mac | `localhost` | `6379` |
| Standalone Redis Insight Docker container on Docker Desktop | `host.docker.internal` | `6379` |
| Redis Insight service in this project's Compose network | `redis` | `6379` |

Use these remaining development values:

```text
Database alias: redis-enterprise-mastery-lab
Connection type: Standalone
Username: blank (or default if the UI requires a username)
Password: blank
TLS: off
Logical database: 0
```

After connecting, initialize Phase 1 data:

```bash
curl -X POST http://localhost:8080/redis/demo
```

In Redis Insight's Browser, search for:

```text
rem:local:demo:*
```

The browser should display two Strings, one Hash, one List, one Set, and one Sorted Set. Their TTL values count down from approximately 900 seconds.

## Expiration

Redis expiration is attached to the key, not individual fields or collection elements for the structures used in this phase.

```text
SET key value
EXPIRE key 300
TTL key
```

TTL provides lifecycle control but is not a precise scheduling system. Expired keys are removed through access-time and background expiration mechanisms. Applications should treat an expired key as absent.

### `TTL` versus `EX` versus `EXPIRE`

TTL is both the general concept “time to live” and a read-only Redis command:

```text
TTL key
```

`TTL` returns the remaining lifetime in whole seconds. Important results are:

```text
positive number -> seconds remaining
-1              -> key exists but has no expiration
-2              -> key does not exist
```

`PTTL` provides the same information in milliseconds.

`EX` is not a standalone command. It is an option accepted by commands such as `SET`:

```text
SET session:123 value EX 300
```

This stores the value and its five-minute expiration as one atomic Redis command. Related options include `PX` for milliseconds, `EXAT` for an absolute Unix timestamp in seconds, and `PXAT` for an absolute timestamp in milliseconds.

`EXPIRE` is a separate command that adds or changes the expiration of an existing key:

```text
SET session:123 value
EXPIRE session:123 300
```

`EXPIRE` returns `1` when the timeout was applied and `0` when the key does not exist or the supplied condition was not met. Modern Redis supports conditions such as `NX` (only when no expiration exists), `XX` (only when an expiration exists), `GT`, and `LT`.

The two-command form has a failure boundary:

```text
SET succeeds
client fails
EXPIRE never executes
```

Use an inline option such as `SET ... EX` whenever the write command supports the required lifetime. Use `EXPIRE` when assigning or renewing the lifetime of an already existing Hash, List, Set, Sorted Set, or other key.

Expiration belongs to the top-level key. Updating a collection in place, such as `HSET` or `SADD`, normally preserves its existing TTL. Replacing a key with a plain `SET` normally removes its previous TTL unless the `KEEPTTL` option is used.

Spring mappings used in this project are conceptually:

```text
opsForValue().set(key, value, duration) -> SET with an inline expiration
redisTemplate.expire(key, duration)     -> EXPIRE or PEXPIRE
redisTemplate.getExpire(key)            -> TTL or PTTL
```

### TTL in the Phase 1 String initialization

The demo uses:

```java
redisTemplate.opsForValue().set(keys.stringMessage(), DEMO_MESSAGE, properties.ttl());
redisTemplate.opsForValue().set(keys.stringCounter(), "0", properties.ttl());
redisTemplate.opsForValue().increment(keys.stringCounter());
```

`properties.ttl()` is a validated `Duration` bound from `app.redis.demo.ttl`. Its default is `15m`, and `REDIS_DEMO_TTL` can override it. The first two calls are conceptually equivalent to a Redis `SET` with inline expiration, such as `SET key value EX 900`; the driver may use millisecond precision when appropriate.

The counter sequence produces:

```text
SET counter 0 with 15-minute expiration
INCR counter
result: value = 1, expiration still counting down from approximately 15 minutes
```

`INCR` mutates the String value in place and preserves the existing expiration. It does not refresh the TTL. A later `POST /redis/demo` performs another initialization, replacing the value and starting a new full TTL.

The initial `SET` matters because `INCR` on a missing key creates a new counter with value `1` but no expiration. The `SET` and `INCR` calls are still two commands rather than one atomic workflow. For this deterministic learning endpoint that limitation is documented; a production rate limiter will use Lua so initialization, increment, and expiration cannot be separated by a client failure.

## String

A Redis String stores bytes. It can represent text, serialized data, integers, or floating-point values depending on the command.

Typical commands:

```text
SET key value
GET key
SET key value EX 300
INCR counter
INCRBY counter 10
DECR counter
MGET key1 key2
```

Enterprise Order Platform uses:

- Cached serialized product representation
- Atomic counters
- Flags
- Idempotency records
- Lock tokens, with stricter lock semantics covered later

Strengths:

- Simplest structure
- Atomic numeric operations
- Efficient direct lookup
- Natural TTL ownership

Risks:

- Large serialized objects require full read and rewrite
- Numeric commands fail if the stored bytes are not a valid number
- `SET` without the intended options can overwrite an existing value or remove its previous TTL

## Hash

A Redis Hash stores field-value pairs beneath one top-level key:

```text
product:1001
  name        -> "Professional Laptop 16"
  price       -> "2499.00"
  active      -> "true"
```

Typical commands:

```text
HSET key field value
HGET key field
HMGET key field1 field2
HGETALL key
HINCRBY key field amount
HDEL key field
```

Enterprise uses:

- Compact field-oriented projections
- Session-like attribute maps
- Counters grouped under one entity
- Token-bucket state

Strengths:

- Update or read selected fields
- Avoids rewriting a complete serialized object
- Natural representation for field maps

Risks:

- TTL normally applies to the entire hash key, not one field
- `HGETALL` on a very large hash is expensive
- Redis hashes do not provide relational constraints or rich nested object semantics
- Field-by-field updates can expose mixed logical versions unless updates are coordinated

Choose Hash when field-level access is valuable. Choose a serialized String when the object is always read and replaced as a unit and versioned serialization is preferable.

## List

A Redis List is an ordered sequence optimized for operations near its ends.

Typical commands:

```text
LPUSH key value
RPUSH key value
LPOP key
RPOP key
LRANGE key 0 9
LTRIM key 0 99
```

Enterprise uses:

- Bounded recent-item history
- Simple work queues when delivery guarantees are minimal
- Stack or deque behavior

Strengths:

- Preserves insertion order
- Efficient push/pop near either end
- Useful for bounded recent-history patterns

Risks:

- Unbounded lists consume memory indefinitely
- Basic pop-based queues can lose work after a consumer crash
- Arbitrary indexing and large `LRANGE` operations can become expensive
- Kafka or Redis Streams is usually preferable when acknowledgement, replay, retention, or consumer groups matter

The Phase 1 demo will trim its List so repeated requests cannot grow memory without bound.

## Set

A Redis Set stores unique, unordered members.

Typical commands:

```text
SADD key member
SREM key member
SISMEMBER key member
SMEMBERS key
SCARD key
SINTER key1 key2
SUNION key1 key2
```

Enterprise uses:

- Unique active-user identifiers
- Product tags
- Permission membership
- Deduplication
- Relationship and overlap queries

Strengths:

- Uniqueness is enforced by the structure
- Fast membership testing
- Native intersection, union, and difference

Risks:

- No ordering guarantee
- `SMEMBERS` returns the entire set and is unsafe for very large sets
- Large cross-key operations consume server CPU and can be complicated by Redis Cluster hash slots
- Membership does not carry a score or timestamp; use Sorted Set when ordering matters

## Sorted Set

A Redis Sorted Set stores unique members ordered by numeric score. Members are unique; scores may repeat. Equal scores are ordered lexicographically by member.

Typical commands:

```text
ZADD key score member
ZINCRBY key increment member
ZSCORE key member
ZRANGE key 0 9 WITHSCORES
ZREVRANGE key 0 9 WITHSCORES
ZRANGEBYSCORE key min max
ZREM key member
```

Enterprise uses:

- Customer-spend leaderboards
- Priority ordering
- Time-based sliding windows, using timestamps as scores
- Delayed-work indexes

Strengths:

- Ranking and score update in one structure
- Range queries by rank or score
- Efficient top-N retrieval

Risks:

- Scores are IEEE-754 doubles, so very large exact integers need care
- One member has only one score in a given Sorted Set
- Old time-window members must be removed explicitly
- Large ranges return large responses
- A Sorted Set is not a durable event log

## Structure selection

| Access pattern | Structure | Reason |
|---|---|---|
| Read/replace one value | String | Direct lookup and simple TTL |
| Atomic scalar counter | String | `INCR` is atomic |
| Read/update selected fields | Hash | Field-level operations |
| Ordered push/pop at ends | List | Deque semantics |
| Unique unordered membership | Set | Membership and set algebra |
| Unique members ranked by score | Sorted Set | Rank and score ranges |

Select structures from required operations, complexity, atomicity, and lifecycle—not because a Java object superficially resembles a collection.

## Spring implementation

Phase 1 uses Spring Data Redis's template abstraction. The template:

1. Obtains a connection from `RedisConnectionFactory`.
2. Serializes keys and values.
3. Executes the Redis command through Lettuce.
4. Deserializes the response.
5. Translates supported driver exceptions into Spring data-access exceptions.

The implementation avoids Java native serialization because it produces opaque, language-specific bytes and creates compatibility and security concerns. String-native values make the fundamental commands visible through `redis-cli`. Later object caches will use explicit JSON serialization with controlled types.

The implemented read endpoint is:

```text
GET /redis/demo
```

`GET` is safe and read-only. Incrementing counters or pushing list entries from a `GET` request would violate HTTP semantics and allow browser retries, caches, and monitoring calls to mutate state. A companion endpoint performs deterministic initialization:

```text
POST /redis/demo   -> delete only known demo keys, populate deterministic demo values, return the snapshot
GET /redis/demo    -> read and return the current snapshot without mutation
```

Repeated `POST` requests produce the same final state. The reset is intentionally scoped to an explicit list of demo keys; production code will never use `KEYS` or flush the Redis database.

### Exact demonstration data

| Structure | Key suffix | Demonstrated operations | Bounded behavior |
|---|---|---|---|
| String | `string:message` | `SET`, `GET` | TTL on write |
| String counter | `string:counter` | `SET`, `INCR`, `GET` | TTL renewed during initialization |
| Hash | `hash:product:1001` | `HSET`, `HGETALL` | Fixed field count and key TTL |
| List | `list:recent-orders` | `LPUSH`, `LTRIM`, `LRANGE` | Maximum ten elements and key TTL |
| Set | `set:active-users` | `SADD`, `SMEMBERS`, `SCARD` | Deterministic small member set and key TTL |
| Sorted Set | `zset:customer-spend` | `ZADD`, `ZINCRBY`, descending range with scores | Deterministic small member set and key TTL |

Every top-level demo key receives a configurable 15-minute TTL. The response includes remaining TTL values so expiration is observable.

### Components

| Component | Responsibility |
|---|---|
| `RedisDemoController` | HTTP mapping only; no Redis commands |
| `RedisDemoService` | Initialize and read the five structures |
| `RedisDemoKeys` | Central, namespaced key construction and explicit key inventory |
| `RedisDemoProperties` | Validated prefix, TTL, and List-size configuration |
| Response records | Typed, immutable API representation |
| Redis exception handler | Map connection/timeout failure to an RFC 9457 HTTP 503 response |

The implementation uses `StringRedisTemplate`, which is a specialized `RedisTemplate<String, String>`. It keeps keys and values human-readable through `redis-cli` and avoids Java native serialization. Numeric and structured response types are converted explicitly at the service boundary.

### Response shape

```json
{
  "initialized": true,
  "stringValue": "Redis is a data-structure server",
  "counter": 1,
  "productHash": {
    "sku": "LAPTOP-PRO-16",
    "name": "Professional Laptop 16",
    "price": "2499.00"
  },
  "recentOrderIds": ["order-1003", "order-1002", "order-1001"],
  "activeUserIds": ["user-101", "user-102", "user-103"],
  "customerLeaderboard": [
    {"customerId": "customer-101", "score": 5000.0}
  ],
  "ttlSecondsByStructure": {
    "string": 900,
    "hash": 900
  }
}
```

Set members will be sorted in the Java response only to make the API deterministic; Redis Set ordering remains undefined.

### Atomicity boundary

The demo initialization spans multiple structures and is not one business transaction. A Redis failure halfway through can leave partial demo state. That behavior will be documented rather than hidden. Lua or a Redis transaction could group operations, but adding that here would obscure the fundamental commands and multi-key Redis Cluster considerations. Later phases introduce Lua and stronger atomicity where correctness requires them.

### Verification

The integration test uses real Redis and PostgreSQL Testcontainers to verify:

1. `GET` is empty before initialization.
2. `POST` creates deterministic values for every structure.
3. A subsequent `GET` returns the same values without mutation.
4. Repeated `POST` remains deterministic.
5. The List is bounded.
6. All demo keys have positive TTLs.
7. Redis connection/timeout failures have a scoped RFC 9457 HTTP 503 mapping.

Latest verification:

```text
Phase 1 tests: 4 passed
Full project tests: 7 passed
Failures: 0
Errors: 0
Build: SUCCESS
```

## Request flow

```text
GET /redis/demo
    |
    v
RedisDemoController
    |
    v
RedisDemoService
    |
    v
StringRedisTemplate / RedisTemplate operations
    |
    v
Lettuce -> Redis
    |
    v
Typed response DTO -> JSON
```

Initialization follows a separate write flow:

```text
POST /redis/demo
    -> RedisDemoController.initializeDemo
    -> RedisDemoService.initialize
    -> delete the six explicit demo keys
    -> write and bound each structure
    -> apply TTLs
    -> read and return the typed snapshot
```

## Implementation file walkthrough

### Application and configuration

[`RedisEnterpriseMasteryLabApplication`](../../src/main/java/com/kedar/redisenterprise/RedisEnterpriseMasteryLabApplication.java) enables configuration-property scanning. [`application.yml`](../../src/main/resources/application.yml) reports Phase 1 and defines environment-overridable key prefix, TTL, and List limit settings.

[`RedisDemoProperties`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/demo/RedisDemoProperties.java) binds those settings and rejects blank prefixes, non-positive TTLs, and List limits outside 1–100 during startup.

### Key ownership

[`RedisDemoKeys`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/demo/RedisDemoKeys.java) constructs every demo key and exposes an explicit six-key inventory. Reset deletes only those keys; it never scans or flushes the Redis database.

### Redis operations

[`RedisDemoService`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/demo/RedisDemoService.java) owns all Redis commands. It uses `StringRedisTemplate`, readable String serialization, inline expiration for Strings, explicit expiration for collections, `LTRIM` for the List bound, deterministic API sorting for Set members, and descending score order for the Sorted Set.

### HTTP and response model

[`RedisDemoController`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/demo/RedisDemoController.java) delegates GET and POST without containing keys or Redis commands.

[`RedisDemoResponse`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/demo/RedisDemoResponse.java) and [`RedisDemoLeaderboardEntry`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/demo/RedisDemoLeaderboardEntry.java) provide immutable API contracts instead of exposing Redis driver types.

[`RedisDemoExceptionHandler`](../../src/main/java/com/kedar/redisenterprise/redisinfrastructure/demo/RedisDemoExceptionHandler.java) maps connection failures and command timeouts to a scoped HTTP 503 Problem Detail without exposing internal exception messages.

### Verification

[`RedisDemoIntegrationTest`](../../src/test/java/com/kedar/redisenterprise/RedisDemoIntegrationTest.java) calls the real HTTP endpoints against real Redis and PostgreSQL containers. It verifies empty state, safe GET behavior, deterministic POST reset, actual Redis data types, List trimming, TTLs, leaderboard order, and the failure-response contract.

## Failure cases and mitigations

### Redis unavailable

Connection failures and timeouts must become controlled application errors. A fundamentals demo cannot truthfully succeed without Redis. Later business endpoints will define fallback or fail-closed behavior per use case.

### Wrong type

Redis returns `WRONGTYPE` when a key holding one structure is accessed with commands for another structure. Namespaced, structure-specific keys and integration tests reduce this risk.

### Key collision

Two features can overwrite or reinterpret the same key. Central key naming and feature namespaces prevent accidental reuse.

### Missing expiration

Temporary demo and cache keys without TTL accumulate indefinitely. The demo applies expiration to every top-level key.

### Unbounded collections

Lists, Sets, Hashes, and Sorted Sets do not bound themselves. Applications need trimming, removal, time-window cleanup, cardinality limits, or archival policies.

### Expiration race

Executing a write and `EXPIRE` as separate commands can leave a persistent key if the client fails between them. Commands that support inline expiration should use it. Multi-command lifecycle changes may require a transaction or Lua.

### Partial multi-command execution

Each command can be atomic while the overall sequence is not. A failure halfway through the demo can leave some keys updated and others unchanged. Production multi-key invariants require an explicit atomicity design.

### Serialization mismatch

Changing serializers can make existing values unreadable. Serialization format, type metadata, and versioning are compatibility contracts.

### Expensive commands

`KEYS`, unbounded `HGETALL`, `SMEMBERS`, and large range operations can block or overload Redis. Production code should use bounded access, pagination/scan patterns, and command-latency monitoring.

### Memory pressure and eviction

When Redis reaches `maxmemory`, writes may fail or keys may be evicted according to policy. Evicting a cache entry is acceptable only if it is reconstructable. Evicting authoritative coordination state may break correctness.

### Hot keys

One extremely popular key can saturate a shard, network path, or application connection pool even when total Redis capacity is sufficient. Hot-key mitigation is covered deeply in Phase 10.

### Durability misunderstanding

In-memory speed does not imply zero data loss. RDB, AOF, replication, and failover have explicit RPO/RTO trade-offs covered in Phase 11.

### Cluster multi-key behavior

Operations involving multiple keys may require those keys to share a Redis Cluster hash slot. Future cluster-aware keys may use hash tags such as `{customer:123}` only when multi-key locality is required.

## System-design interview connections

A strong interview answer identifies:

1. Exact access pattern
2. Redis structure and command complexity
3. Atomicity boundary
4. TTL or cleanup strategy
5. Source of truth and reconstruction path
6. Memory/cardinality bound
7. Failure behavior
8. Hot-key and cluster implications

Avoid saying only “Redis is fast.” Explain why a particular server-side structure eliminates database queries or application-side coordination while preserving the required correctness model.

## Review questions

1. Why is a Redis Hash not automatically better than a serialized String for representing a product?
2. Why does atomic execution of individual Redis commands not make `INCR` followed by `EXPIRE` an atomic workflow?
3. Which structure would you choose for (a) unique active users, (b) the ten most recent order IDs, and (c) customers ranked by spend, and why?

## Reviewed answers

### 1. Why is a Hash not automatically better than a serialized String for a product?

The correct type follows the access pattern. A Hash is useful when callers frequently read or update individual fields because `HGET` and `HSET` avoid transferring and rewriting the full product. A serialized String is useful when the product is always consumed and replaced as one versioned snapshot: one `GET` returns the complete representation, and one `SET` atomically replaces it.

A Hash also creates field-level consistency questions. Several separate field updates can expose a mixed logical version unless they are coordinated. A String replacement naturally publishes one complete version. Conversely, changing one field in a large serialized String requires reading, serializing, and writing the whole value. TTL applies to the top-level key in both designs. Serialization compatibility, payload size, network cost, update frequency, and atomicity determine the choice—not the fact that a Java product has fields.

### 2. Why are `INCR` and `EXPIRE` not one atomic workflow?

Redis executes each command atomically, but the client sends two separate commands with a failure and interleaving boundary between them:

```text
INCR rate-limit-key   -> succeeds
client/network fails  -> EXPIRE never executes
```

The counter then persists without its intended lifecycle. Another client can also observe the state between the commands. Use a single command with an expiration option when the operation supports it, or combine multi-command logic with a Lua script or an appropriate Redis transaction. The later rate-limiting phase will use Lua where conditional initialization and expiration must behave as one server-side operation.

### 3. Which structures fit the three access patterns?

- Unique active users: Set. `SADD` enforces uniqueness and `SISMEMBER` provides direct membership checks. If last-seen time or expiry order is required, a Sorted Set with timestamp scores may be more appropriate.
- Ten most recent order IDs: a bounded List. Use `LPUSH` for new orders, `LRANGE 0 9` to read the latest ten, and `LTRIM 0 9` to bound memory. A List does not enforce uniqueness; use a different design if duplicate order IDs must be prevented.
- Customers ranked by spend: Sorted Set. Store the customer ID as the unique member and cumulative spend as the score, update with `ZINCRBY`, and read the leaders with descending rank operations such as `ZREVRANGE`.
