# Event-Driven E-Commerce Platform

A production-oriented, event-driven e-commerce platform built with **Java 25**, **Spring Boot 4.2.0**, **Spring Cloud 2026.0.0**, **PostgreSQL 17**, **Apache Kafka 3.9 (KRaft)**, and **PostgreSQL CDC with Debezium 2.7.3**.

---

## 1. Pinned Technology Stack

| Component | Pinned Version | Note |
| :--- | :--- | :--- |
| **Java** | OpenJDK 25.0.5.1 LTS | Native Java 25 bytecode (`release 25`) with Spring Framework 7.1.0 |
| **Spring Boot** | 4.2.0 | Spring MVC (Imperative Servlet model, Jackson 3, Hibernate 7.4, no WebFlux) |
| **Spring Cloud** | 2026.0.0 | Spring Cloud Gateway Server WebMVC (`5.1.0`) |
| **PostgreSQL** | 17-alpine | Configured with `wal_level=logical` for CDC logical replication |
| **Apache Kafka** | 3.9.0 | KRaft mode (No ZooKeeper) |
| **Debezium** | 2.7.3.Final | PostgreSQL Connector with Outbox Event Router SMT |
| **Redis** | 7.4-alpine | Ephemeral Cart Storage (7-day TTL) & caching |
| **Amazon S3** | AWS SDK for Java v2 (`2.30.30`) | Direct browser pre-signed PUT URLs (Real S3, no emulators) |
| **Concurrency / Runtime** | Java 21+ Project Loom Virtual Threads | Enabled across all 8 microservices via `spring.threads.virtual.enabled: true` |
| **Password Hashing** | BouncyCastle 1.80 | Argon2id password hashing |
| **Token Auth** | JJWT 0.12.6 | Short-lived JWT access tokens & rotating SHA-256 refresh tokens |
| **Migrations** | Flyway 12.11.0 | Database migrations per microservice (`spring-boot-starter-flyway`) |
| **Observability Pipeline** | Elasticsearch `8.17.4`, Filebeat `8.17.4`, Kibana `8.17.4` | Secured TLS + RBAC central log ingestion, `logs-ecommerce-*` data stream, ILM, 6 Kibana dashboards |
| **App Instrumentation** | `observability-starter` + Micrometer/OpenTelemetry | ECS NDJSON logs, Java 25 `ScopedValue` context, W3C tracing, SQL/JDBC & Redis timing |

---

## 2. Microservice Architecture & Port Allocations

| Service | Port | Database / Storage | Description |
| :--- | :--- | :--- | :--- |
| **api-gateway** | 8080 | Stateless | Reverse proxy, coarse JWT authentication, downstream header forwarding (`X-User-Id`, `X-User-Role`, `X-User-Name`) |
| **identity-service** | 8081 | `identity_db` | User registration (BUYER/SELLER), Argon2id credential hashing, JWT access tokens, rotating refresh tokens, Google OAuth2 onboarding |
| **product-service** | 8082 | `product_db`, Redis, S3 | Product catalog, categories, seller ownership, Amazon S3 pre-signed upload URLs and image references |
| **cart-service** | 8084 | Redis (TTL 7d) | Ephemeral shopping carts for buyers |
| **order-service** | 8085 | `order_db` | Customer orders, price snapshots, seller fulfillments, Order Saga Orchestrator, real-time SSE live order tracking (`/api/orders/{id}/events`), transactional outbox |
| **inventory-service** | 8086 | `inventory_db` | Available/reserved stock, deadlock-free deterministic reservation, atomic conditional stock reservation, outbox CDC |
| **payment-service** | 8087 | `payment_db` | Payment attempts, provider references, HMAC-SHA256 webhook signatures, deduplication, unknown/timeout reconciliation, sandbox gateway, outbox CDC |
| **notification-service** | 8088 | `notification_db` | Asynchronous email/SMS notification delivery, local email sink, delivery attempts tracking, DLQ error recovery |

---

## 3. Key Architectural Pillars

### 3.1 Database Per Service Isolation
Each microservice strictly owns its PostgreSQL database (`identity_db`, `product_db`, `order_db`, `inventory_db`, `payment_db`, `notification_db`). Cross-service database queries or foreign keys are strictly prohibited. Microservices communicate exclusively via asynchronous Kafka events and validated HTTP REST APIs.

### 3.2 Transactional Outbox Pattern with Debezium CDC
To guarantee atomicity without distributed 2PC locking, each service commits its business state and an outbox event in the same local database transaction. Debezium reads committed changes from PostgreSQL WAL (`wal_level=logical`) and routes them to Kafka topics partitioned by aggregate ID.

### 3.3 Orchestrated Order Saga with Compensation
The Order Saga is coordinated by `order-service`:
1. `OrderCreated` is published via Outbox.
2. `inventory-service` consumes the event and atomically reserves items.
3. If reserved, `order-service` emits `PaymentRequested`.
4. `payment-service` processes payment with an idempotency key.
5. If payment succeeds, `order-service` marks order `CONFIRMED` and emits `OrderConfirmed` (notifying the buyer).
6. **Compensation**: If payment fails, `order-service` marks order `CANCELLED` and emits `InventoryReleaseRequested`, freeing reserved stock idempotently.

### 3.4 Concurrency Control & Deadlock Prevention
- **Deterministic Product ID Ordering**: Multi-item reservations sort product IDs in ascending order before reservation to eliminate cyclic database deadlocks.
- **Atomic Conditional Updates**: `UPDATE inventory SET available_quantity = available_quantity - :qty, reserved_quantity = reserved_quantity + :qty WHERE product_id = :id AND available_quantity >= :qty` ensures zero overselling.

### 3.5 Real-Time Live Order Tracking (SSE)
`order-service` exposes `GET /api/orders/{orderId}/events` (Server-Sent Events) powered by Spring MVC `SseEmitter`, pushing real-time status updates directly to clients as the Saga transitions.

### 3.6 Resilient Kafka Consumer Pipeline with DLQ
All consumers implement:
- At-least-once deduplication via `processed_events` table.
- Bounded retries with exponential backoff (`DefaultErrorHandler`).
- Dead Letter Queue routing (`*.DLT`) for permanent failures.

### 3.7 High-Throughput Imperative Concurrency via Virtual Threads (Loom)
All 8 microservices run with Java Project Loom Virtual Threads enabled (`spring.threads.virtual.enabled: true`):
- **Lightweight Threads**: Embedded Tomcat dispatches every incoming HTTP connection to a lightweight virtual thread (`Executors.newVirtualThreadPerTaskExecutor()`).
- **Blocking I/O Efficiency**: PostgreSQL JDBC queries, Redis operations, and outbound HTTP calls automatically yield the underlying OS carrier thread while blocking, maximizing CPU utilization.
- **Imperative Simplicity**: Preserves straightforward, synchronous Spring MVC, Spring Data JPA, and standard debugging/stack traces without reactive WebFlux complexity.

### 3.8 Centralized Logging & Observability
All 8 microservices include [observability-starter](observability-starter/pom.xml) and ship logs through `Filebeat -> Elasticsearch -> Kibana`:
- **Structured ECS NDJSON**: Spring Boot `4.2.0` `StructuredLogEncoder` emits UTC ISO-8601 logs (`@timestamp`, `service.*`, `log.level`, `event.action`, `duration_ms`, `trace.id`, `span.id`, `transaction.id`, `correlation.id`, `order.id`) to stdout and rolling files (`${LOG_DIR:-logs}/<service>.log`).
- **Java 25 `ScopedValue` Context**: Request/method call depth, controller boundary tracking, and single-boundary exception deduplication use `java.lang.ScopedValue` (virtual-thread safe, zero `ThreadLocal` leaks).
- **SQL & Store Visibility**: Hibernate SQL (`org.hibernate.SQL: DEBUG`) + `DataSourceLoggingPostProcessor` JDBC timing (`db.query.executed`, slow-query threshold, batch sizes) across all 6 JPA services, plus Redis operation timing in `cart-service`.
- **Environment-Aware Redaction**: `APP_ENV=local` shows full diagnostics by default (function args/results, HTTP headers/bodies, Kafka payloads, S3 upload URLs, SQL bind values `TRACE`, and combined `sql="..."` inline bind logs). Non-local environments (`production`, `staging`, `test`) automatically enforce strict redaction and disable bind/payload/argument logging unless explicitly overridden.
- **Secured Elastic Stack**: TLS + least-privilege RBAC (`filebeat_writer_role`, `ecommerce_logs_viewer_role`), ILM `ecommerce-logs-ilm` (7d rollover / 30d delete), Kibana data view `logs-ecommerce-*`, 6 saved searches, and 6 dashboards.

---

## 4. Documentation Index

- [Architecture Guide](docs/architecture.md)
- [API Contracts](docs/api-contracts.md)
- [Event Catalog](docs/event-catalog.md)
- [Amazon S3 Configuration](docs/s3-configuration.md)
- [Local Development Guide](docs/local-development.md)
- [Observability & Logging Runbook](docs/observability.md)
- **Architecture Decision Records (ADRs)**:
  - [ADR 001: Java 25 & Spring Boot Compatibility](docs/adr/001-java25-and-spring-boot.md)
  - [ADR 002: Transactional Outbox & Debezium CDC](docs/adr/002-transactional-outbox-and-debezium.md)
  - [ADR 003: Apache Kafka KRaft Mode](docs/adr/003-kafka-kraft-mode.md)
  - [ADR 004: Orchestration-Based Order Saga](docs/adr/004-saga-orchestration.md)
  - [ADR 005: Inventory Concurrency Control & Deadlocks](docs/adr/005-inventory-concurrency-control.md)
  - [ADR 006: Direct-to-Amazon S3 Pre-signed URLs](docs/adr/006-real-amazon-s3-presigned-urls.md)
  - [ADR 007: Spring Cloud Gateway Server MVC](docs/adr/007-spring-cloud-gateway-mvc.md)
  - [ADR 008: Java Project Loom Virtual Threads](docs/adr/008-virtual-threads-project-loom.md)

---

## 5. Quickstart, Management Scripts & Verification

### Docker Infrastructure Control (`scripts/docker_ctl.sh`)
```bash
cd /var/My/java-project/backend/scripts

./docker_ctl.sh -h             # Full help and Docker service shortcuts
./docker_ctl.sh -all           # Bring up all containers + register Debezium & Kibana dashboards (keeps data)
./docker_ctl.sh -reset         # Stop Java services, down -v (wipe volumes & logs), up all, and re-init
./docker_ctl.sh -stop_all      # Stop all containers (preserves volumes)
./docker_ctl.sh -stop_all -v   # Stop Java services, remove containers & volumes (down -v), stays stopped
./docker_ctl.sh -down_all -v   # Same as -stop_all -v (use -down_all without -v to preserve volumes)
./docker_ctl.sh -restart_all   # Restart all containers
./docker_ctl.sh -restart_pg    # Restart postgres (also: kafka, kc, redis, kui, es, fb, kibana)
./docker_ctl.sh -stop_kibana   # Stop a single Docker container
./docker_ctl.sh -status        # Container and Debezium connector status
```

### Microservice Lifecycle Scripts (`scripts/`)
Shortcuts: `ag` (`api-gateway`), `is` (`identity-service`), `ps` (`product-service`), `cs` (`cart-service`), `os` (`order-service`), `ivs` (`inventory-service`), `pys` (`payment-service`), `ns` (`notification-service`).

```bash
cd /var/My/java-project/backend/scripts

./run_restart_all.sh           # Start or restart all 8 services (use -b to rebuild JARs)
./run_restart.sh -f 'ag'       # Start or restart a single service (or -f 'ps,os')
./stop -f ps                   # Stop a single service cleanly
./stop_all                     # Stop all running microservices
./run_restart.sh --help        # Detailed usage & shortcut help (available on all scripts)
```

### Kibana Dashboards & Saved Searches
- **URL**: `http://127.0.0.1:5601` (credentials in [infra/docker/.env](infra/docker/.env), e.g. `elastic` or read-only `logs_viewer`).
- **Dashboards** (`Analytics -> Dashboards`): `1. Service Overview`, `2. Error Investigation`, `3. Request & Trace Correlation`, `4. Database & SQL Activity`, `5. Kafka Consumer & DLQ`, `6. Payment & Order Saga`.
- **Discover** (`Analytics -> Discover`, data view `logs-ecommerce-*`): use `event.action: db.query.*` for single-line SQL with inline bind values (`local` default) or `log.logger: (org.hibernate.SQL or org.hibernate.orm.jdbc.bind)`.

### Run Infrastructure & API Verification
```bash
cd /var/My/java-project/backend
./scripts/e2e-smoke-test.sh
./scripts/e2e-api-test.sh
mvn test
```
