# Centralized Logging & Observability Runbook

## 1. Architecture Overview

All 8 backend microservices share `com.ecommerce:observability-starter` and emit UTC ISO-8601 Elastic Common Schema (ECS) NDJSON logs to stdout and bounded rolling log files (`${LOG_DIR:-logs}/<service-name>.log`).

```text
Backend Services (8 JVMs, Spring Boot 4.2 ECS StructuredLogEncoder)
  ├── Console (ECS JSON stdout)
  └── Rolling File (${LOG_DIR}/<service>.log, 50MB/file, 7 days, 500MB cap)
         │
         ▼ (Filebeat 8.17.4 filestream + NDJSON parser + persistent registry)
  Elasticsearch 8.17.4 (TLS + Auth + ILM ecommerce-logs-ilm -> logs-ecommerce-default)
         │
         ▼
  Kibana 8.17.4 (logs-ecommerce-* Data View, 6 Dashboards, Saved Searches)
```

## 2. Service Coverage & Persistence Instrumentation Matrix

| Service | Port | Persistence / Store | Function & Boundary Logging | SQL / Datastore Visibility |
|---|---:|---|---|---|
| `api-gateway` | 8080 | Stateless (Spring Cloud Gateway WebMVC) | `MdcCorrelationFilter`, `JwtAuthFilter` (401/403 `WARN` without JWT) | N/A |
| `identity-service` | 8081 | PostgreSQL + JPA/Hibernate + Flyway | `ExecutionLoggingAspect`, `GlobalExceptionHandler` (`ERROR` + stack trace), `AuthService` | `org.hibernate.SQL: DEBUG`, `org.hibernate.orm.jdbc.bind: OFF`, `DataSourceLoggingPostProcessor`, Flyway DDL |
| `product-service` | 8082 | PostgreSQL + JPA/Hibernate + Flyway + Redis cache + Amazon S3 | `ExecutionLoggingAspect`, `ProductService`, `S3ImageService` (never logs pre-signed URLs) | `org.hibernate.SQL: DEBUG`, `org.hibernate.orm.jdbc.bind: OFF`, `DataSourceLoggingPostProcessor` |
| `cart-service` | 8084 | Redis (`RedisTemplate` via `RedisCartRepository`) | `ExecutionLoggingAspect`, `CartService` (`cart.item.added`/`removed`) | `RedisCartRepository` `GET`/`SETEX`/`DEL` `duration_ms` & error logging |
| `order-service` | 8085 | PostgreSQL + JPA/Hibernate + Flyway + Kafka + SSE | `ExecutionLoggingAspect`, `OrderService`, `OrderSagaOrchestrator`, `OrderTrackingStreamService` | `org.hibernate.SQL: DEBUG`, `org.hibernate.orm.jdbc.bind: OFF`, `DataSourceLoggingPostProcessor` |
| `inventory-service` | 8086 | PostgreSQL + JPA/Hibernate + Flyway + Kafka | `ExecutionLoggingAspect`, `InventoryServiceImpl`, `OrderCreatedEventListener` | `org.hibernate.SQL: DEBUG`, `org.hibernate.orm.jdbc.bind: OFF`, `DataSourceLoggingPostProcessor` (incl. `@Modifying` atomic updates) |
| `payment-service` | 8087 | PostgreSQL + JPA/Hibernate + Flyway + Kafka | `ExecutionLoggingAspect`, `PaymentServiceImpl`, `PaymentRequestedEventListener` | `org.hibernate.SQL: DEBUG`, `org.hibernate.orm.jdbc.bind: OFF`, `DataSourceLoggingPostProcessor` |
| `notification-service` | 8088 | PostgreSQL + JPA/Hibernate + Flyway + Kafka | `ExecutionLoggingAspect`, `NotificationServiceImpl` (masked email + stack trace), `OrderNotificationEventListener` | `org.hibernate.SQL: DEBUG`, `org.hibernate.orm.jdbc.bind: OFF`, `DataSourceLoggingPostProcessor` |

- **R2DBC / raw JdbcTemplate**: None (`0` services use R2DBC or raw `JdbcTemplate`).

## 3. Log Schema, SQL Duration, & JDBC Batch Representation

- **ECS fields**: `@timestamp` (UTC `...Z`), `log.level`, `log.logger`, `message`, `service.name`, `service.version`, `service.environment`, `event.action`, `duration_ms` (monotonic `System.nanoTime()`), `trace.id`, `span.id`, `transaction.id`, `correlation.id`, `order.id`, `product.id`, `payment.id`, `user.id`, `user.role`, `event.id`, `event.type`, `error.type`, `error.message`, `error.stack_trace`.
- **SQL visibility**:
  - `org.hibernate.SQL: DEBUG` emits every Hibernate SELECT, INSERT, UPDATE, DELETE, JPQL, Criteria, and native SQL statement with `@timestamp`, `service.name`, and correlation/trace MDC fields.
  - `org.hibernate.orm.jdbc.bind: OFF` keeps bind parameters redacted by default.
  - `DataSourceLoggingPostProcessor` wraps JDBC `DataSource` / `Connection` / `Statement` to record `db.system`, `db.operation`, monotonic `duration_ms` (`event.action=db.query.executed`), `db.query.slow` warnings (`>= ${SLOW_SQL_THRESHOLD_MS:200}` ms), and `db.query.failed` errors without leaking bind values or JDBC credentials.
  - **JDBC batching representation**: Batch executions (`executeBatch` / `executeLargeBatch`) emit `db.operation=BATCH_<OP>` (or `BATCH`) and `db.batch.size=<statement_count>` alongside total batch `duration_ms`.

## 4. Security, Redaction & Environment Controls

Redaction and diagnostic detail are environment-aware and configurable per environment:

| Switch / Env Var | `local` / `dev` default | `production` / `staging` / `test` default | Purpose |
|---|---:|---:|---|
| `observability.redaction-enabled` (`REDACTION_ENABLED`) | `false` | `true` | Masks `Bearer`, S3 signatures, AWS keys, sensitive MDC paths, and email addresses |
| `observability.log-function-arguments` (`LOG_FUNCTION_ARGUMENTS`) | `true` | `false` | Includes function arguments and return values in `DEBUG` enter/exit logs |
| `observability.log-payloads` (`LOG_PAYLOADS`) | `true` | `false` | Includes HTTP bodies, Kafka payloads, and S3 pre-signed URLs |
| `observability.log-headers` (`LOG_HEADERS`) | `true` | `false` | Includes HTTP request headers on `http.request.started` |
| `observability.log-sql-with-bindings` (`LOG_SQL_WITH_BINDINGS`) | `true` | `false` | Logs single combined `sql="..."` with inline bind values in `db.query.*` |
| `logging.level.org.hibernate.orm.jdbc.bind` (`SQL_BIND_LOG_LEVEL`) | `TRACE` | `OFF` | Controls Hibernate SQL bind parameter visibility |

- In production (`redaction-enabled=true`), `EcsJsonMembersCustomizer` filters sensitive field paths (`password`, `secret`, `token`, `authorization`, `uploadUrl`, `signature`, `credential`, `cvv`, `card`) and masks `Bearer ...`, `X-Amz-Signature=...`, and AWS key prefixes (`AKIA...`/`ASIA...`) before logs leave the JVM.
- In local development (`APP_ENV=local`), everything is visible by default while remaining overridable via environment variables or `application*.yml`.
- Additional switches per service:
  - `APP_LOG_LEVEL` (`DEBUG` in local dev, `INFO` in staging/prod unless diagnosing)
  - `FUNCTION_LOGGING_ENABLED` (`true` locally, `false` or scoped window in high-load prod)
  - `SQL_LOG_LEVEL` (`DEBUG` when SQL visibility required; weigh storage/CPU cost)
  - `SLOW_SQL_THRESHOLD_MS` (`200` ms default)

## 5. Log Volume & Capacity Planning

Assuming ECS JSON event size ~550–850 bytes raw (with HTTP request + controller/service entry/exit + SQL + Kafka Saga):

| Mode | Avg Events / Checkout Flow (across 8 services) | Estimated Raw Size / Order | At 10,000 Orders/Day |
|---|---:|---:|---:|
| Production baseline (`APP_LOG_LEVEL=INFO`, `SQL=OFF`) | ~18–25 events | ~15 KB | ~150 MB/day (~4.5 GB / 30d) |
| Full diagnostic (`APP_LOG_LEVEL=DEBUG`, `org.hibernate.SQL=DEBUG`) | ~95–140 events | ~85 KB | ~850 MB/day (~25.5 GB / 30d) |

With Elasticsearch ILM policy `ecommerce-logs-ilm` (rollover at `7d` or `2gb`, auto-delete at `30d`), disk usage stays bounded while disk watermarks (`85%` low, `90%` high, `95%` flood) protect the node.

## 6. Operations & Startup Commands

Start infrastructure (PostgreSQL, Kafka, Connect, Redis, Elasticsearch, Filebeat, Kibana):

```bash
docker compose -f infra/docker/docker-compose.yml up -d
./infra/observability/kibana/import-dashboards.sh
```

Verify pipeline health:

```bash
# Elasticsearch TLS + health
docker exec ecommerce-elasticsearch curl -sf --cacert /usr/share/elasticsearch/config/certs/ca/ca.crt \
  -u "elastic:${ELASTIC_PASSWORD}" https://localhost:9200/_cluster/health?pretty

# Filebeat harvester & publish stats
curl -s http://127.0.0.1:5066/stats | head -c 500

# Kibana URL (local dev)
# http://127.0.0.1:5601
```

## 7. Failure & Recovery Runbook

1. **Temporary Elasticsearch outage**: Filebeat retains unread byte offsets in persistent Docker volume `filebeat_data` (`/usr/share/filebeat/data/registry`), buffers up to `4096` events in `queue.mem`, and backs off exponentially (`1s` to `30s`, `max_retries: -1`) until ES recovers without losing committed lines (assuming files have not been truncated/rotated past `maxHistory`).
2. **Filebeat container restart**: Resumes from its persisted registry inode/offset state cleanly without dropping new lines.
3. **High ingestion volume**: Lower `APP_LOG_LEVEL=INFO` or `FUNCTION_LOGGING_ENABLED=false` via environment variables without code edits.
