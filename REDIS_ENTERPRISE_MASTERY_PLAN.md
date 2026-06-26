# Redis Enterprise Mastery Lab Plan

## Purpose

Build an enterprise-grade order platform using Spring Boot 3, Java 21, PostgreSQL, and Redis. The project is designed for a senior Java developer preparing for system-design interviews and must teach both implementation details and architectural trade-offs.

## Project

- **Name:** `redis-enterprise-mastery-lab`
- **Theme:** Enterprise Order Platform
- **Primary stack:** Java 21, Spring Boot 3, PostgreSQL, Redis, Docker Compose
- **Build quality:** Production-style code rather than isolated toy examples

## Teaching Contract

For every phase:

1. Explain the concept before implementation.
2. Explain the problem Redis solves.
3. Explain the Redis data structure or command model used.
4. Explain expected failure cases and operational risks.
5. Ask three review questions.
6. Wait for the learner's answers before moving to the next phase.
7. Implement only after the conceptual review gate is complete.
8. After implementation, explain every added or changed file and the complete request flow.
9. Connect the concept to system-design interviews.
10. Keep all code production-oriented.
11. Maintain a living Markdown document for the phase under `docs/phases/`.

No phase should be started until the preceding phase and its review gate are complete.

## Architecture Direction

Begin as a modular monolith with explicit module boundaries:

1. Product Catalog
2. Order Service
3. Inventory Service
4. User Session/Auth Simulation
5. Notification Simulation
6. Redis Infrastructure Layer

PostgreSQL is the durable system of record. Redis supplies low-latency access, shared ephemeral state, atomic operations, distributed coordination, and real-time data structures. Redis must not silently become the authoritative store for durable order data.

## Redis Use Cases

The completed project will demonstrate:

1. Product caching
2. Spring Cache annotations
3. Session storage
4. Rate limiting
5. Distributed locking
6. Real-time counters
7. Sorted-set leaderboards
8. Pub/Sub
9. Cache-stampede prevention
10. Hot-key handling

## Execution Roadmap

### Phase 0 — Project Setup

**Status:** Complete (2026-06-22)

- Create a Spring Boot 3 and Java 21 project.
- Add Docker Compose services for Redis and PostgreSQL.
- Add application and dependency health checks.
- Create database migrations.
- Seed product and inventory data idempotently.

Architecture must be explained and understood before any Phase 0 code is written.

### Phase 1 — Redis Fundamentals

**Status:** Complete (2026-06-23)

- Explain Redis as an in-memory data-structure server.
- Explain String, Hash, List, Set, and Sorted Set.
- Implement basic `RedisTemplate` examples.
- Add `GET /redis/demo`.

### Phase 2 — Product Cache with Cache-Aside

**Status:** Complete (2026-06-24)

**Problem:** Repeated product lookups continually hit PostgreSQL.

- Implement `GET /products/{id}`.
- Check Redis first.
- On a cache miss, load from PostgreSQL.
- Store the result in Redis with a TTL.
- Explain cache hits, misses, TTLs, and stale data.

### Phase 3 — Spring Cache Abstraction

**Status:** Complete (2026-06-25)

- Replace manual caching with `@Cacheable`, `@CachePut`, and `@CacheEvict`.
- Implement `POST /products`.
- Implement `PUT /products/{id}`.
- Implement `DELETE /products/{id}`.
- Explain cache invalidation and consistency trade-offs.

### Phase 4 — Redis-Backed Session Storage

**Status:** Complete (2026-06-25)

- Add Spring Session Data Redis.
- Implement simulated login with `POST /login`.
- Implement `GET /me`.
- Explain sticky sessions versus shared Redis sessions.
- Explain behavior behind a load balancer with multiple application instances.

### Phase 5 — Rate Limiting

Protect `POST /orders` with three implementations:

1. Fixed window using `INCR` and `EXPIRE`
2. Sliding window using a Sorted Set
3. Token bucket using Redis and Lua

Explain the accuracy, memory, concurrency, and operational trade-offs of each algorithm.

### Phase 6 — Distributed Locking for Inventory Reservation

**Problem:** Concurrent orders can oversell inventory.

- Protect order creation and inventory reservation.
- Use a Redisson lock named `lock:inventory:{productId}`.
- Explain `SET NX`, lock TTLs, deadlocks, ownership-safe unlock, and the Redisson watchdog.
- Address the limits of distributed locks and the need for database-level correctness.

### Phase 7 — Real-Time Counters

Track:

- `orders:today`
- `product:{id}:views`
- `failed-orders`

Use Redis atomic increment operations and explain concurrency, expiration, durability, and reconciliation concerns.

### Phase 8 — Customer Leaderboard

- Build a top-customer leaderboard with a Redis Sorted Set.
- Implement `GET /leaderboard/customers`.
- Demonstrate `ZADD`, `ZREVRANGE`, and `ZSCORE` semantics.
- Explain why a Sorted Set fits ranked, continuously updated data.

### Phase 9 — Pub/Sub

- Publish an order-created event.
- Subscribe with a notification listener.
- Explain Redis Pub/Sub delivery limitations and failure modes.
- Briefly compare Redis Pub/Sub with Kafka.
- Reserve the deep Kafka treatment for Week 6.

### Phase 10 — Cache Failure Patterns

Implement and explain:

- Cache penetration
- Cache avalanche
- Cache stampede
- Hot-key problems
- Redis-down fallback
- Stale-cache strategies

Include mitigation trade-offs, observability, and behavior under partial failure.

### Phase 11 — Persistence and Availability

Explain:

- RDB snapshots
- AOF persistence
- Replication
- Sentinel
- Redis Cluster
- Sharding
- Failover

Connect persistence and topology choices to RPO, RTO, consistency, and operational complexity.

### Phase 12 — Flash-Sale System Design

Design a flash-sale platform using this exact sequence:

1. Requirements
2. Scale estimates
3. APIs
4. High-level design
5. Database schema
6. Cache strategy
7. Queue and asynchronous flow
8. Bottlenecks
9. Trade-offs
10. 10x scaling plan

## Final Deliverables

1. Working Spring Boot Redis project
2. `README.md` explaining every Redis use case
3. API collection
4. Docker Compose setup
5. Interview Q&A document
6. System-design notes
7. Failure-case document

## Phase Gate Checklist

Use this checklist before advancing any phase:

- [ ] Concept explained
- [ ] Redis value proposition explained
- [ ] Relevant Redis structures and commands explained
- [ ] Failure cases explained
- [ ] Three review questions asked
- [ ] Learner answers reviewed
- [ ] Implementation completed and verified
- [ ] Every changed file explained
- [ ] Request and data flow explained
- [ ] System-design interview connection documented
- [ ] Phase learning document created or updated
