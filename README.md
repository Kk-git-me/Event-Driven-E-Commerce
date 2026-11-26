# Event-Driven E-Commerce Platform

A production-oriented, event-driven e-commerce platform built with **Java 25**, **Spring Boot 3.4.3**, **Spring Cloud 2024.0.0**, **PostgreSQL 17**, **Apache Kafka 3.9 (KRaft)**, and **PostgreSQL CDC with Debezium 2.7.3**.

---

## Architecture Overview

- **Microservice Isolation**: Each service independently owns its database schema and transactional boundary. No cross-service database access.
- **Transactional Outbox Pattern**: Local state changes and outbox events are committed atomically in the same local database transaction.
- **Change Data Capture (CDC)**: Debezium PostgreSQL connector decodes the PostgreSQL Write-Ahead Log (WAL) and publishes events to Apache Kafka without polling.
- **Event-Driven Saga Orchestration**: Orchestrated transactions coordinate multi-step workflows across Order, Inventory, Payment, and Notification services with compensating transactions.
- **Amazon S3 Direct Upload**: Browser uploads images directly to S3 via pre-signed URLs; no large image binaries are proxied through microservices.

---

## Repository Structure

```text
ecommerce-platform/
├── pom.xml                                  # Root Maven POM (Java 25 toolchain)
├── AGENTS.md                                # Authoritative project specification
├── README.md                                # Project documentation
├── docs/
│   ├── s3-configuration.md                  # Amazon S3 architecture & IAM setup
│   └── local-development.md                 # Local infrastructure runbook
├── infra/
│   └── docker/
│       ├── docker-compose.yml               # Local infrastructure stack
│       ├── .env.example                     # Environment template
│       ├── .env                             # Local environment configuration
│       ├── smoke-test-cdc.sh                # End-to-end CDC verification script
│       ├── postgres/
│       │   └── init/
│       │       └── 01-init-replication.sql  # CDC user, permissions & outbox table
│       └── debezium/
│           ├── order-outbox-connector.json  # Outbox Event Router connector config
│           └── register-connectors.sh       # Connector registration script
```

---

## Phase 1 Verification

Run the CDC smoke test script:
```bash
cd infra/docker
./smoke-test-cdc.sh
```
