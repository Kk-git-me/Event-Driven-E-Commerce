# Event-Driven E-Commerce Platform

A monorepo containing a microservices-based, event-driven e-commerce backend (Java 25 / Spring Boot / PostgreSQL / Kafka / Debezium CDC / Elastic Observability) and a Single-Page Application frontend (Angular 22 / Tailwind CSS 4).

## Repository Structure

```text
java-project/
├── backend/                  # Multi-module Maven backend, Docker infra, CDC & observability
│   ├── api-gateway/
│   ├── identity-service/
│   ├── product-service/
│   ├── cart-service/
│   ├── order-service/
│   ├── inventory-service/
│   ├── payment-service/
│   ├── notification-service/
│   ├── common-events/        # Shared Kafka event contracts
│   ├── observability-starter/# Shared ECS JSON logging, ScopedValue MDC, SQL+bind visibility
│   ├── infra/                # Docker Compose (PG, Kafka KRaft, Debezium, Redis, Elastic)
│   ├── docs/                 # Architecture, APIs, events, observability runbook
│   ├── scripts/              # Lifecycle, Docker control, and E2E test scripts
│   └── README.md
├── frontend/                 # Angular 22 SPA
│   ├── src/
│   ├── e2e/                  # Playwright E2E tests
│   └── README.md
└── README.md
```

Detailed documentation:
- Backend guide: [backend/README.md](backend/README.md)
- Frontend guide: [frontend/README.md](frontend/README.md)
- Logging & Observability runbook: [backend/docs/observability.md](backend/docs/observability.md)

## Technology Stack

### Backend
- **Language & Runtime**: OpenJDK 25.0.5.1 LTS (Virtual Threads enabled)
- **Frameworks**: Spring Boot 4.2.0 (Spring MVC, Spring Data JPA, Spring Security, Spring Kafka), Spring Cloud 2026.0.0
- **Data & Messaging**: PostgreSQL 17-alpine (Flyway 12.11.0, logical replication), Apache Kafka 3.9.0 (KRaft mode), Debezium 2.7.3.Final (Transactional Outbox CDC), Redis 7.4-alpine, AWS SDK v2 2.30.30 (Amazon S3)
- **Security**: BouncyCastle 1.80, JJWT 0.12.6, Google OAuth2 / OIDC
- **Observability**: Elasticsearch 8.17.4, Filebeat 8.17.4, Kibana 8.17.4, `observability-starter` (`ScopedValue`-propagated trace/correlation context, ECS NDJSON logs, single-line SQL + bind values in `local` mode)

### Frontend
- **Framework**: Angular 22.3.0, TypeScript ~6.0.2
- **Styling**: Tailwind CSS ^4.1.12
- **Testing & Tooling**: Vitest ^5.0.0, Playwright ^1.65.1, ESLint, Prettier

## Services & Ports

| Component | Port | Responsibility |
| :--- | :--- | :--- |
| Frontend (Angular Dev Server) | `4200` | Buyer & Seller web application (`http://localhost:4200/`) |
| `api-gateway` | `8080` | External routing, coarse JWT checks, rate limiting |
| `identity-service` | `8081` | Registration, login, Google OAuth2, JWT/refresh token lifecycle |
| `product-service` | `8082` | Catalog, categories, S3 pre-signed image uploads |
| `cart-service` | `8084` | Active buyer carts (Redis) |
| `order-service` | `8085` | Orders, snapshots, Saga orchestration, seller fulfillments |
| `inventory-service` | `8086` | Stock reservations, atomic updates, expiry |
| `payment-service` | `8087` | Payment attempts, sandbox webhooks, refunds |
| `notification-service` | `8088` | Async email/SMS delivery with retries & DLQ |
| Kibana | `5601` | Centralized logs & 6 observability dashboards (`http://127.0.0.1:5601`) |

## Quickstart

### 1. Start Infrastructure & Observability Stack

Use the Docker lifecycle script to boot PostgreSQL, Kafka (KRaft), Kafka Connect (Debezium), Redis, Kafka UI, Elasticsearch, Filebeat, and Kibana, and automatically register Debezium connectors and Kibana dashboards:

```bash
./backend/scripts/docker_ctl.sh -all
# Use -reset (or -all -v) for a clean volume wipe and re-bootstrap
```

Check status or view all flags:

```bash
./backend/scripts/docker_ctl.sh -status
./backend/scripts/docker_ctl.sh -h
```

Supported Docker shortcuts: `pg`, `kafka`, `kc`, `redis`, `kui`, `es`, `fb`, `kb` (`kibana`).

### 2. Start & Manage Backend Services

Start or restart all 8 backend microservices (`ag`, `is`, `ps`, `cs`, `os`, `ivs`, `pys`, `ns`):

```bash
./backend/scripts/run_restart_all.sh
```

Restart or stop selected services using shortcuts (`ag`, `is`, `ps`, `cs`, `os`, `ivs`, `pys`, `ns`):

```bash
./backend/scripts/run_restart.sh -f 'os pys'
./backend/scripts/stop -f os
./backend/scripts/stop_all
```

All lifecycle scripts support `-h`, `--help`, or `help`.

### 3. Start the Frontend

```bash
cd frontend
npm install
npm start
```

The Angular app runs at `http://localhost:4200/`.

### 4. View Centralized Logs & Dashboards in Kibana

1. Open [http://127.0.0.1:5601](http://127.0.0.1:5601).
2. Log in using the credentials configured in `backend/infra/docker/.env`.
3. Open **Analytics → Discover** on data view `logs-ecommerce-*` (filter `event.action: db.query.*` in local development to inspect single-line SQL queries with inline bind values), or open **Analytics → Dashboards** for dashboards `1. Service Overview` through `6. Payment & Order Saga`.

## Testing & Verification

### Backend

```bash
mvn -f backend/pom.xml test
./backend/scripts/e2e-smoke-test.sh
./backend/scripts/e2e-api-test.sh
```

### Frontend

```bash
cd frontend
npm test          # Vitest unit tests
npm run typecheck # TypeScript type check
npm run lint      # ESLint
npm run e2e       # Playwright E2E suite
npm run e2e:live  # Playwright live-backend suite (LIVE_E2E=1)
```
