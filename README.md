# Redis Enterprise Mastery Lab

Enterprise Order Platform built with Spring Boot 3, Java 21, PostgreSQL, and Redis. The repository follows the curriculum in [REDIS_ENTERPRISE_MASTERY_PLAN.md](REDIS_ENTERPRISE_MASTERY_PLAN.md).

Detailed teaching notes and implementation walkthroughs are maintained in the [phase notes index](docs/phases/README.md).

## Phase 0

Phase 0 establishes the production-oriented foundation:

- Spring Boot 3.5 application targeting Java 21
- PostgreSQL as the durable source of truth
- Redis as shared performance and coordination infrastructure
- Liquibase-managed product and inventory schema
- Deterministic seed products and inventory
- Actuator liveness, readiness, and dependency health
- Testcontainers integration coverage

## Phase 1 — Redis fundamentals

Phase 1 demonstrates String, Hash, List, Set, and Sorted Set operations through `StringRedisTemplate`.

Initialize or reset deterministic demo data:

```bash
curl -X POST http://localhost:8080/redis/demo
```

Read the current demo state without mutation:

```bash
curl http://localhost:8080/redis/demo
```

Demo keys use the `rem:local:demo` namespace, expire after 15 minutes by default, and have explicit bounds. See [Phase 1 — Redis Fundamentals](docs/phases/phase-01-redis-fundamentals.md) for command semantics, failure cases, implementation details, and request flows.

## Phase 2 — Product cache-aside

Phase 2 exposes a product lookup backed by manual cache-aside. PostgreSQL remains authoritative; Redis stores a reconstructable JSON String with a configurable 10-minute TTL.

Request a seeded product:

```bash
curl http://localhost:8080/products/10000000-0000-0000-0000-000000000001
```

The first request is a cache miss: it reads PostgreSQL and populates Redis. Later requests are cache hits until the entry expires or is evicted.

Inspect the cached JSON and TTL:

```bash
docker compose exec redis redis-cli GET rem:local:cache:product:10000000-0000-0000-0000-000000000001
docker compose exec redis redis-cli TTL rem:local:cache:product:10000000-0000-0000-0000-000000000001
```

Inspect cache metrics:

```bash
curl http://localhost:8080/actuator/metrics/product.cache.lookups
curl http://localhost:8080/actuator/metrics/product.cache.operation.errors
```

Implemented failure behavior:

- Redis read failure falls back to PostgreSQL and avoids an immediate Redis write.
- Redis population failure does not override a successful database response.
- Malformed cached JSON is evicted and reconstructed from PostgreSQL.
- A missing product returns RFC 9457 HTTP `404` and is not negative-cached.
- A database failure on a cache miss returns RFC 9457 HTTP `503`.

See [Phase 2 — Product Cache with Cache-Aside](docs/phases/phase-02-product-cache-aside.md) for the interactive teaching record, structure choice, failure analysis, implementation walkthrough, tests, and request flows.

## Phase 3 — Spring Cache abstraction

Phase 3 moves product read caching to Spring Cache while preserving PostgreSQL as the source of truth and Redis as a reconstructable JSON cache.

- `GET /products/{id}` uses `@Cacheable`.
- `POST /products` creates a product and uses `@CachePut` to warm Redis.
- `PUT /products/{id}` updates PostgreSQL and uses `@CacheEvict` to remove stale Redis data.
- `DELETE /products/{id}` deletes PostgreSQL state and evicts the Redis snapshot.

Create a product:

```bash
curl -X POST http://localhost:8080/products \
  -H 'Content-Type: application/json' \
  -d '{"sku":"MOUSE-WIRELESS-01","name":"Wireless Mouse","description":"Ergonomic wireless mouse","price":59.99,"active":true}'
```

Update a product:

```bash
curl -X PUT http://localhost:8080/products/10000000-0000-0000-0000-000000000001 \
  -H 'Content-Type: application/json' \
  -d '{"name":"Professional Laptop 16","description":"High-performance laptop for engineering workloads","price":2499.00,"active":true}'
```

Delete a product:

```bash
curl -X DELETE http://localhost:8080/products/{id}
```

See [Phase 3 — Spring Cache Abstraction](docs/phases/phase-03-spring-cache-abstraction.md) for annotation semantics, invalidation trade-offs, failure cases, implementation details, and verification status.

## Phase 4 — Redis-backed sessions

Phase 4 uses Spring Session Data Redis so HTTP session state is shared across application instances instead of staying in one JVM.

Simulated login:

```bash
curl -i -X POST http://localhost:8080/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"kedar"}'
```

Use the returned `SESSION` cookie to read the current user:

```bash
curl http://localhost:8080/me \
  -H 'Cookie: SESSION=<session-id>'
```

Logout invalidates the Redis-backed session:

```bash
curl -X POST http://localhost:8080/logout \
  -H 'Cookie: SESSION=<session-id>'
```

Spring Session owns the exact Redis key layout, but the main session record is commonly a Redis Hash under the configured namespace:

```bash
docker compose exec redis redis-cli KEYS 'rem:local:session:*'
docker compose exec redis redis-cli TYPE '<session-key>'
docker compose exec redis redis-cli HGETALL '<session-key>'
```

See [Phase 4 — Redis-Backed Session Storage](docs/phases/phase-04-redis-backed-sessions.md) for sticky-session trade-offs, Redis Hash rationale, implementation details, and verification evidence.

## Prerequisites

- Java 21 or newer runtime; compilation targets Java 21
- Maven 3.9+
- Docker with Docker Compose

## Start infrastructure

```bash
docker compose up -d
docker compose ps
```

## Run the application

```bash
mvn spring-boot:run
```

## Verify health

```bash
curl http://localhost:8080/actuator/health
curl http://localhost:8080/actuator/health/liveness
curl http://localhost:8080/actuator/health/readiness
```

Readiness includes PostgreSQL and Redis. Liveness checks only the application process state, so an infrastructure outage does not incorrectly instruct an orchestrator to restart a healthy JVM.

## Run tests

```bash
mvn verify
```

The test suite starts isolated PostgreSQL and Redis containers, applies Liquibase change sets, verifies cache hit/miss/TTL/corruption behavior, stops Redis to verify fallback, and uses focused unit tests for orchestration branches.

## Configuration

| Variable | Default | Purpose |
|---|---:|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/order_platform` | JDBC connection URL |
| `DB_USERNAME` | `order_app` | PostgreSQL user |
| `DB_PASSWORD` | `local_dev_password` | PostgreSQL password for local development |
| `REDIS_HOST` | `localhost` | Redis hostname |
| `REDIS_PORT` | `6379` | Redis port |
| `REDIS_PASSWORD` | empty | Redis password |
| `APP_PORT` | `8080` | HTTP port |
| `REDIS_DEMO_KEY_PREFIX` | `rem:local:demo` | Phase 1 key namespace |
| `REDIS_DEMO_TTL` | `15m` | Phase 1 key lifetime |
| `REDIS_DEMO_RECENT_ORDER_LIMIT` | `10` | Maximum recent-order List entries |
| `REDIS_PRODUCT_CACHE_KEY_PREFIX` | `rem:local:cache:product` | Phase 2 product-cache namespace |
| `REDIS_PRODUCT_CACHE_TTL` | `10m` | Phase 2 product snapshot lifetime |
| `REDIS_SESSION_NAMESPACE` | `rem:local:session` | Phase 4 Spring Session Redis namespace |
| `SESSION_TIMEOUT` | `30m` | Phase 4 inactive-session timeout |

Use `.env.example` as a local template. Do not commit real credentials.

## Module boundaries

| Package | Responsibility |
|---|---|
| `product` | Product catalog API, cache-aside policy, persistence port, and cache metrics |
| `inventory` | Stock state and future reservation logic |
| `order` | Order workflow orchestration |
| `auth` | Login and distributed-session simulation |
| `notification` | Event-driven notification simulation |
| `redisinfrastructure` | Redis configuration, keys, adapters, scripts, and failure policy |

PostgreSQL remains authoritative for durable business records. Redis-backed state must have an explicit reconstruction or failure strategy.
