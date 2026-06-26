# Phase 0 — Project Foundation

## Status

Complete. Last updated: 2026-06-22.

## Learning objectives

Phase 0 creates a reliable environment for learning Redis without mixing infrastructure problems with Redis business behavior. It establishes:

- A Spring Boot 3 application targeting Java 21
- A modular-monolith structure
- PostgreSQL as the durable system of record
- Redis as performance and coordination infrastructure
- Docker Compose for local dependencies
- Liquibase-managed schema and seed data
- Liveness, readiness, and dependency health checks
- Integration tests using real PostgreSQL and Redis containers

Phase 0 does not store application data in Redis. Redis connectivity is validated through health checks; Redis data structures begin in Phase 1.

## Architecture

```text
HTTP client
    |
    v
Spring Boot application
    |-- Product module
    |-- Inventory module
    |-- Order module
    |-- Auth/session module
    |-- Notification module
    `-- Redis infrastructure module
           |                 |
           v                 v
      PostgreSQL           Redis
      durable truth        derived/ephemeral state
```

The project starts as a modular monolith: one deployable application with explicit internal business boundaries. This provides simple local development and transactions without prematurely introducing service discovery, network failure, distributed tracing, and cross-service consistency.

Modules can be extracted later when independent scaling, deployment, data ownership, or team ownership justifies the operational cost.

## PostgreSQL and Redis responsibilities

### PostgreSQL

PostgreSQL owns durable business records:

- Products
- Inventory
- Orders and order items in later phases
- Other state that must survive cache loss

### Redis

Redis will later own or accelerate:

- Cached product representations
- Shared sessions
- Rate-limit state
- Distributed coordination
- Counters
- Rankings
- Ephemeral Pub/Sub delivery

Redis being fast does not automatically make it the correct authoritative database. Storage selection depends on durability, consistency, recovery, query patterns, capacity, and operational requirements.

In Phase 0, Redis is used only to validate connectivity. In Spring Boot 3.5, the Redis health indicator obtains a Redis connection and executes the Redis `INFO` command; for Redis Cluster it requests cluster information. A successful check proves connectivity, authentication, and command execution, but it does not prove that cache keys, TTLs, locks, persistence, or capacity are correct.

## Java and Spring Boot foundation

Java 21 is the target long-term-support language level. The Maven compiler produces Java class-file major version 65. The project can use records, modern pattern matching, switch expressions, and other Java 21 language features where they improve the design.

Spring Boot supplies:

- Dependency injection
- Embedded Tomcat
- Spring MVC and JSON serialization
- Bean validation
- JPA and Hibernate
- Redis connectivity through Lettuce
- Liquibase integration
- Actuator health endpoints
- Externalized configuration
- Test infrastructure

Spring Boot auto-configuration is conditional. Dependencies place capabilities on the classpath, properties configure those capabilities, and explicitly declared application beans can cause auto-configuration to back off.

## Build configuration

The build is defined in [`pom.xml`](../../pom.xml).

### Spring Boot parent

`spring-boot-starter-parent` 3.5.14 manages compatible dependency and plugin versions. Managed versions reduce the risk of combining incompatible Spring Framework, Hibernate, Jackson, Lettuce, Liquibase, and testing libraries.

### Java version

`java.version` is 21. Maven compiles with Java 21 API and bytecode compatibility even when Maven itself runs on a newer JDK.

### Runtime dependencies

| Dependency | Responsibility |
|---|---|
| `spring-boot-starter-web` | Spring MVC, Jackson, embedded Tomcat |
| `spring-boot-starter-validation` | Jakarta Bean Validation |
| `spring-boot-starter-actuator` | Health and information endpoints |
| `spring-boot-starter-data-jpa` | JPA, Hibernate, repositories, transactions, HikariCP |
| `spring-boot-starter-data-redis` | Spring Data Redis and Lettuce |
| `commons-pool2` | Lettuce connection-pool support |
| `liquibase-core` | Versioned schema and seed-data changes |
| `postgresql` | PostgreSQL JDBC driver at runtime |

### Test dependencies

| Dependency | Responsibility |
|---|---|
| `spring-boot-starter-test` | JUnit, AssertJ, Spring Test, Mockito |
| `testcontainers-junit-jupiter` | Container lifecycle integration |
| `testcontainers-postgresql` | PostgreSQL test-container support |

Test dependencies are not packaged in the production JAR.

### Spring Boot Maven plugin

The plugin repackages the artifact as an executable JAR containing application classes, resources, dependencies, and the Spring Boot launcher.

## Runtime configuration

Runtime configuration is defined in [`application.yml`](../../src/main/resources/application.yml).

### External property syntax

```yaml
url: ${DB_URL:jdbc:postgresql://localhost:5432/order_platform}
```

`DB_URL` overrides the file value. The text after the colon is the local default. Environment-specific values must be injected rather than compiled into the JAR.

### Application identity

| Property | Value | Significance |
|---|---|---|
| `spring.application.name` | `redis-enterprise-mastery-lab` | Stable identity for logs, metrics, tracing, discovery, and Actuator metadata |

### Datasource

| Property | Local default | Significance |
|---|---|---|
| `spring.datasource.url` | `jdbc:postgresql://localhost:5432/order_platform` | PostgreSQL location and database name |
| `spring.datasource.username` | `order_app` | Application database identity |
| `spring.datasource.password` | `local_dev_password` | Local-only credential; production must inject a secret |

Production applications should use a least-privileged database user and a secret manager. Stricter deployments may separate schema-migration credentials from runtime credentials.

### HikariCP

| Property | Value | Significance |
|---|---:|---|
| `connection-timeout` | 3000 ms | Maximum wait for a pooled database connection |
| `validation-timeout` | 1000 ms | Maximum time to validate a connection |
| `maximum-pool-size` | 10 | Maximum database connections per application instance |
| `minimum-idle` | 2 | Idle connections retained to reduce cold latency |

Database connection capacity must account for all instances:

```text
maximum possible connections = instance count x maximum-pool-size
```

A larger pool can reduce performance by increasing database memory use, concurrency pressure, lock contention, and context switching. Pool size must reflect database capacity and query duration, not only request concurrency.

### Redis connection

| Property | Local default | Significance |
|---|---|---|
| `spring.data.redis.host` | `localhost` | Redis host or DNS name |
| `spring.data.redis.port` | `6379` | Redis TCP port |
| `spring.data.redis.password` | empty | Local authentication; production should use ACLs and secrets |
| `spring.data.redis.connect-timeout` | 2 seconds | Maximum time to establish a connection |
| `spring.data.redis.timeout` | 1 second | Maximum command I/O duration |
| `spring.data.redis.repositories.enabled` | false | Prevents Redis repository scanning; does not disable Redis |

Redis repositories are disabled because later phases use `RedisTemplate`, Spring Cache, Spring Session, Redisson, and Lua rather than Spring Data Redis hash repositories.

### Lettuce pool

| Property | Value | Significance |
|---|---:|---|
| `max-active` | 16 | Maximum concurrently borrowed connections |
| `max-idle` | 8 | Maximum unused retained connections |
| `min-idle` | 1 | Minimum warm idle connections |
| `max-wait` | 1 second | Maximum wait when the pool is exhausted |

Lettuce supports connection multiplexing, so Redis pool sizing is not identical to JDBC sizing. Blocking commands, transactions, and dedicated connections require special attention. Metrics should distinguish Redis server errors, connect failures, command timeouts, and pool exhaustion.

### Liquibase

| Property | Value | Significance |
|---|---|---|
| `spring.liquibase.enabled` | true | Runs pending change sets during startup |
| `spring.liquibase.change-log` | `classpath:db/changelog/db.changelog-master.yaml` | Locates the root changelog in the packaged JAR |

Liquibase creates:

- `DATABASECHANGELOG`, which records change-set identity, checksum, execution order, and deployment metadata
- `DATABASECHANGELOGLOCK`, which prevents concurrent migrations from multiple instances

Applied change sets must not be edited in shared environments. Add a new corrective change set instead. Editing an applied change set changes its checksum and causes validation failure.

### JPA and Hibernate

| Property | Value | Significance |
|---|---|---|
| `spring.jpa.open-in-view` | false | Prevents hidden lazy database queries during controller serialization |
| `spring.jpa.hibernate.ddl-auto` | validate | Verifies entity/schema compatibility without modifying the schema |
| `hibernate.jdbc.time_zone` | UTC | Normalizes JDBC timestamp handling |

Schema ownership is explicit:

```text
Liquibase changes the schema
Hibernate validates the mappings
```

`ddl-auto: update` is avoided because it makes implicit, difficult-to-review schema changes and is not a reliable production migration strategy.

### HTTP server

| Property | Value | Significance |
|---|---|---|
| `server.port` | `${APP_PORT:8080}` | Configurable HTTP listening port |
| `server.shutdown` | `graceful` | Stops new requests and allows in-flight requests to finish during shutdown |

Production shutdown must also coordinate load-balancer deregistration, the platform termination grace period, and the maximum transaction duration.

### Actuator exposure

| Property | Value | Significance |
|---|---|---|
| `management.endpoints.web.exposure.include` | `health,info` | Exposes only the required operational endpoints |
| `management.endpoint.health.probes.enabled` | true | Enables liveness and readiness probe paths |
| `management.endpoint.health.show-details` | never | Prevents public dependency and exception details |

Sensitive Actuator endpoints such as environment, heap dump, beans, loggers, and configuration properties are not exposed. Production health endpoints should still be protected through network policy, a management port, or authentication.

### Liveness and readiness

| Health group | Included checks | Meaning |
|---|---|---|
| Liveness | `livenessState` | Is the JVM internally functional? |
| Readiness | `readinessState`, `db`, `redis` | Should this instance receive new traffic? |

PostgreSQL and Redis are excluded from liveness because restarting the JVM does not repair an external dependency. Including dependencies in liveness can create restart storms.

They are included in the current readiness policy so an instance does not claim full service when required infrastructure is unavailable. Later phases will distinguish globally required dependencies from feature-level degradation.

### Redis health

`management.health.redis.enabled: true` makes the Redis dependency check explicit. It validates connection, authentication, and a lightweight command response. It does not validate key design, TTLs, locks, persistence, capacity, or cluster topology.

### How Spring discovers database and Redis health

Spring does not inspect configuration strings and guess which services should be checked. It builds a registry of `HealthContributor` beans through conditional auto-configuration:

1. `spring-boot-starter-data-jpa` and the PostgreSQL driver allow datasource auto-configuration to create a Hikari `DataSource` bean.
2. Actuator detects that `DataSource` and creates a database health contributor registered with the ID `db`.
3. `spring-boot-starter-data-redis` allows Redis auto-configuration to create a Lettuce-backed `RedisConnectionFactory` bean.
4. Actuator detects the connection factory and creates a Redis health contributor registered with the ID `redis`.
5. Actuator also creates application-availability contributors such as `livenessState` and `readinessState`.

The readiness configuration selects those registered IDs explicitly:

```yaml
management:
  endpoint:
    health:
      group:
        readiness:
          include: readinessState,db,redis
```

The names in `include` are health-contributor IDs, not hostnames, Docker service names, or arbitrary labels.

Spring Boot derives these IDs from the auto-configured contributor bean names. The Spring Boot 3.5.14 classes used by this project declare factory methods named `dbHealthContributor(...)` and `redisHealthContributor(...)`. When Actuator registers health contributors, it removes the conventional `HealthContributor` or `HealthIndicator` suffix:

```text
dbHealthContributor    -> db
redisHealthContributor -> redis
```

The database ID is `db`, not `postgres`, because the health check targets Spring's generic `DataSource` abstraction. The same ID would normally be used for MySQL or Oracle. The configured JDBC driver determines that this particular datasource connects to PostgreSQL.

Contributor IDs can be discovered rather than guessed by temporarily enabling component visibility in a controlled local environment:

```yaml
management:
  endpoint:
    health:
      show-components: always
```

`GET /actuator/health` will then list component names such as `db`, `redis`, and `diskSpace`. This visibility should not be enabled publicly without considering information disclosure. Contributor names can also be inspected from the Spring Boot auto-configuration, Actuator startup condition report, or programmatically through `HealthContributorRegistry`.

### Multiple datasources

When the application contains multiple `DataSource` beans, the auto-configured `db` contributor becomes a composite. Its children are derived from datasource bean names:

```text
db
|-- ordersDataSource
`-- reportingDataSource
```

With component visibility enabled, the health response is conceptually:

```json
{
  "status": "DOWN",
  "components": {
    "db": {
      "status": "DOWN",
      "components": {
        "ordersDataSource": { "status": "UP" },
        "reportingDataSource": { "status": "DOWN" }
      }
    }
  }
}
```

Including the parent ID `db` in readiness includes the aggregate result. If any child datasource is `DOWN`, the composite `db` status normally becomes `DOWN`, which makes readiness `DOWN`.

That default is correct only when every datasource is required to serve core traffic. If an orders database is critical but a reporting database is optional, global readiness should not be coupled to both. A production design can disable the auto-configured aggregate with `management.health.db.enabled: false`, register explicitly named `DataSourceHealthIndicator` beans for each dependency, and include only the critical contributor in readiness:

```text
ordersDatabaseHealthIndicator    -> ordersDatabase
reportingDatabaseHealthIndicator -> reportingDatabase

readiness members: readinessState, ordersDatabase, redis
diagnostic group:   ordersDatabase, reportingDatabase, redis
```

This preserves visibility into the optional reporting dependency without removing healthy order-service instances from the load balancer when reporting is unavailable. The application must also make the reporting request path degrade explicitly rather than failing unexpectedly.

Multiple datasources affect more than health. Each datasource needs deliberate repository scanning, transaction-manager ownership, connection-pool sizing, credentials, and migration strategy. Spring Boot's default Liquibase auto-configuration normally targets the selected migration datasource, so separate databases require explicitly configured Liquibase instances or an external migration pipeline.

For the current Spring Boot version:

- The database contributor borrows a connection from the `DataSource`, obtains database metadata, and—because no custom validation query is configured—uses JDBC `Connection.isValid(...)`.
- The Redis contributor obtains a connection from `RedisConnectionFactory` and uses `INFO`; a cluster connection uses cluster information instead.
- Any exception is converted by the health-indicator framework into a `DOWN` result for that contributor.
- The health-group status aggregator combines the member statuses. `DOWN` dominates `UP`.
- The HTTP status mapper normally returns HTTP 200 for `UP` and HTTP 503 for `DOWN` or `OUT_OF_SERVICE`.

The root endpoint and readiness endpoint differ:

```text
GET /actuator/health
    -> default system health group
    -> aggregates all registered contributors unless configuration narrows it

GET /actuator/health/readiness
    -> named readiness group
    -> aggregates exactly readinessState, db, and redis in this project
```

`show-details: never` affects only response visibility. It does not prevent the checks from executing.

If Redis health is disabled, its auto-configured contributor is absent. If a required contributor name is missing from a validated health group, application configuration should fail rather than silently claiming that the dependency was checked. Custom application dependencies can participate by exposing their own `HealthIndicator` or `HealthContributor` bean and including its registered ID in the appropriate group.

### Info endpoint

`management.info.env.enabled: true` allows properties beneath `info.*` to contribute to `/actuator/info`. It does not expose every operating-system environment variable.

The current metadata contains application name, learning phase, and description. Production metadata commonly adds an application version and Git commit while avoiding secrets.

## Liquibase changelog design

The root changelog is [`db.changelog-master.yaml`](../../src/main/resources/db/changelog/db.changelog-master.yaml). It includes change sets in deterministic order.

### Change set 001

[`001-create-product-and-inventory-tables.sql`](../../src/main/resources/db/changelog/changes/001-create-product-and-inventory-tables.sql) creates:

- `products`
- `inventory`
- Product SKU uniqueness
- Inventory-to-product foreign key
- Non-negative price and quantity checks
- Reserved-stock bounds
- Product active-status index
- Rollback instructions that drop inventory before products

### Change set 002

[`002-seed-product-and-inventory-data.sql`](../../src/main/resources/db/changelog/changes/002-seed-product-and-inventory-data.sql) inserts three deterministic products and their inventory records. Stable UUIDs make later API and Redis exercises reproducible. Rollback deletes child inventory rows before parent products.

The seed is applied once because Liquibase tracks the change set. Database uniqueness constraints remain the final defense against duplicates.

## Domain persistence model

[`ProductEntity`](../../src/main/java/com/kedar/redisenterprise/product/ProductEntity.java) maps durable product attributes and includes an optimistic-lock version.

[`InventoryEntity`](../../src/main/java/com/kedar/redisenterprise/inventory/InventoryEntity.java) stores on-hand and reserved quantities separately. Available stock is derived as:

```text
available = on hand - reserved
```

Inventory stores `productId` rather than a cross-module JPA association. This prevents an accidental aggregate object graph and keeps future inventory transactions and locking explicit.

The repositories are JPA repositories. Redis remains outside the domain persistence model in Phase 0.

## Startup flow

```text
Start application
    |
    v
Load external configuration
    |
    v
Create Hikari datasource
    |
    v
Liquibase acquires DATABASECHANGELOGLOCK
    |
    v
Apply pending schema and seed change sets
    |
    v
Record checksums in DATABASECHANGELOG
    |
    v
Release changelog lock
    |
    v
Hibernate validates entity mappings
    |
    v
Create Redis/Lettuce infrastructure
    |
    v
Start embedded Tomcat and become ready
```

If Liquibase or Hibernate validation fails, the application must not serve traffic against an unknown schema.

## Health request flow

```text
GET /actuator/health/readiness
    |
    v
Spring Boot Actuator health group
    |-- readinessState HealthContributor
    |-- db HealthContributor -> DataSource -> JDBC Connection.isValid
    `-- redis HealthContributor -> RedisConnectionFactory -> INFO
    |
    v
Aggregate status: UP or DOWN
```

With `show-details: never`, the public response exposes aggregate state without dependency internals.

## Docker Compose

[`compose.yaml`](../../compose.yaml) provides PostgreSQL 17 and Redis 7.4 with:

- Local port mappings
- Named persistent volumes
- Dependency-specific health checks
- Restart policies
- Environment-based local credentials and port overrides

A running container is not necessarily a ready service. PostgreSQL may still be initializing or recovering after its process starts, so both container health checks and application connection behavior matter.

## Failure cases and mitigations

### PostgreSQL unavailable

- Hikari cannot obtain a valid connection.
- Liquibase cannot establish schema state.
- Readiness becomes unhealthy or startup fails.
- Redis must not be silently promoted to the durable source of truth.

### Redis unavailable

- Redis readiness becomes unhealthy.
- The JVM can remain live because restart does not repair Redis.
- Later phases must define per-feature fallback or fail-closed behavior.

### Liquibase change set fails

- Application startup fails.
- The application does not serve traffic against a partially understood schema.
- PostgreSQL transactional DDL reduces, but does not eliminate, migration design risk.

### Changelog lock remains held

- Other instances cannot migrate.
- Operators must first determine whether another migration is still active.
- A lock must not be cleared blindly while an active migration is running.

### Applied change set is edited

- Liquibase checksum validation fails.
- A new forward change set should be created instead.

### Connection pool exhaustion

- Requests wait only until their configured pool timeout.
- Metrics and logs must distinguish slow queries from insufficient pool capacity and database saturation.

### Seed operation repeats

- Liquibase normally prevents repeat execution using changelog history.
- Stable identifiers and unique database constraints provide additional protection.

### Health endpoint leaks details

- `show-details: never` limits public output.
- Detailed diagnostics belong in secured operational tooling.

## Integration verification

[`PhaseZeroIntegrationTest`](../../src/test/java/com/kedar/redisenterprise/PhaseZeroIntegrationTest.java) starts isolated PostgreSQL and Redis containers and verifies:

1. Liquibase applied both change sets.
2. `DATABASECHANGELOGLOCK` was released.
3. Three products were seeded.
4. Three inventory records were seeded.
5. A known SKU exists.
6. The readiness endpoint returns `UP`.

Latest result:

```text
Tests run: 3, Failures: 0, Errors: 0, Skipped: 0
```

## File walkthrough

| File | Responsibility |
|---|---|
| [`pom.xml`](../../pom.xml) | Build, dependency, Java, and executable-JAR configuration |
| [`.env.example`](../../.env.example) | Local environment-variable template |
| [`.gitignore`](../../.gitignore) | Excludes credentials, IDE state, logs, and build output |
| [`compose.yaml`](../../compose.yaml) | Local PostgreSQL and Redis infrastructure |
| [`application.yml`](../../src/main/resources/application.yml) | Runtime connections, pools, Liquibase, JPA, server, and health policy |
| [`RedisEnterpriseMasteryLabApplication`](../../src/main/java/com/kedar/redisenterprise/RedisEnterpriseMasteryLabApplication.java) | Spring Boot entry point |
| [`ProductEntity`](../../src/main/java/com/kedar/redisenterprise/product/ProductEntity.java) | Product database mapping |
| [`ProductRepository`](../../src/main/java/com/kedar/redisenterprise/product/ProductRepository.java) | Product persistence access |
| [`InventoryEntity`](../../src/main/java/com/kedar/redisenterprise/inventory/InventoryEntity.java) | Inventory database mapping and available-stock calculation |
| [`InventoryRepository`](../../src/main/java/com/kedar/redisenterprise/inventory/InventoryRepository.java) | Inventory persistence access |
| Module `package-info.java` files | Declare future order, auth, notification, and Redis infrastructure boundaries |
| Liquibase master changelog | Defines change-set ordering |
| Liquibase change set 001 | Creates schema, constraints, indexes, and rollback |
| Liquibase change set 002 | Seeds products and inventory and defines rollback |
| [`PhaseZeroIntegrationTest`](../../src/test/java/com/kedar/redisenterprise/PhaseZeroIntegrationTest.java) | Full infrastructure and startup integration verification |

## Review questions and answers

### Is a missing cached product data loss?

No. PostgreSQL remains authoritative. A missing Redis entry is a cache miss; the application loads the product from PostgreSQL and can repopulate Redis.

### Why should dependency failure affect readiness rather than liveness?

Liveness controls process restart. Restarting the application does not repair PostgreSQL or Redis and can produce a restart storm. Readiness controls traffic admission and can remove an instance while a required capability is unavailable.

### Why use versioned migrations and database constraints?

Versioned migrations provide deterministic, reviewable schema history. Database constraints protect invariants across every application instance and writer. Uncontrolled startup inserts can race, repeat, or create duplicates.

### Why can an oversized database pool reduce performance?

All application-instance pools multiply against the same database. Excessive connections consume memory, increase context switching and lock contention, and allow more simultaneous expensive queries than the database can execute efficiently.

### Why combine Liquibase with `ddl-auto: validate`?

Liquibase owns explicit schema changes. Hibernate independently verifies that entity mappings match the resulting schema. `ddl-auto: update` would introduce implicit, unaudited changes.

### Why begin with a modular monolith?

It preserves explicit domain boundaries and supports later extraction while avoiding distributed-system complexity before independent deployment or scaling is justified.

## System-design interview connections

Phase 0 supports these interview principles:

- Identify the authoritative system of record.
- Separate durable state from derived and ephemeral state.
- Define recovery behavior for every non-authoritative store.
- Treat timeouts, pools, health policies, and migrations as architecture.
- Avoid premature microservices.
- Distinguish liveness, readiness, and feature degradation.
- Enforce critical invariants in the database, not only application code.
- Size connection pools across the entire fleet rather than one instance.

A strong Redis design answer explains more than latency. It states what belongs in Redis, what happens when Redis loses data, how the source of truth is protected, and whether each Redis-dependent operation should fall back or fail closed.

## Commands

```bash
docker compose up -d
docker compose ps
mvn spring-boot:run
mvn verify
```

Health endpoints:

```text
GET /actuator/health
GET /actuator/health/liveness
GET /actuator/health/readiness
GET /actuator/info
```

## Phase decision record

- Use a modular monolith initially.
- Use PostgreSQL as the durable source of truth.
- Use Redis as shared performance and coordination infrastructure.
- Use Liquibase rather than Flyway for schema management.
- Use formatted SQL change sets under a master YAML changelog.
- Use Hibernate only for schema validation.
- Disable Open Session in View.
- Keep external dependencies out of liveness.
- Include PostgreSQL and Redis in the initial readiness group.
- Use real infrastructure through Testcontainers for integration verification.
