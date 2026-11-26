# Local Development & Infrastructure Guide

This guide details how to manage the local Docker infrastructure and verify the CDC pipeline.

---

## 1. Prerequisites

- **Java**: Java 25 LTS
- **Maven**: 3.9+ or 3.10+
- **Docker**: Docker Engine 24+ & Docker Compose v2

---

## 2. Infrastructure Services

The local environment is managed via [`infra/docker/docker-compose.yml`](file:///var/My/java-project/infra/docker/docker-compose.yml):

| Service | Container Name | Port | Description |
|---|---|---|---|
| PostgreSQL 17 | `ecommerce-postgres` | `5432` | Logical replication enabled (`wal_level=logical`) |
| Apache Kafka 3.9 | `ecommerce-kafka` | `9092` (internal), `9094` (host) | KRaft mode (no ZooKeeper) |
| Kafka Connect + Debezium | `ecommerce-kafka-connect` | `8083` | Pinned Debezium PostgreSQL connector |
| Redis 7.4 | `ecommerce-redis` | `6379` | Cart storage and caching |
| Kafka UI | `ecommerce-kafka-ui` | `8080` | Web UI for topics, consumers, and connectors |

---

## 3. Quick Start

### 3.1 Start Infrastructure
```bash
cd /var/My/java-project/infra/docker
docker compose up -d
docker compose ps
```

### 3.2 Verify Service Health
```bash
# PostgreSQL logical replication check
docker exec ecommerce-postgres psql -U postgres -d ecommerce -c "SHOW wal_level;"

# Kafka Connect status
curl -s http://localhost:8083/connectors
```

### 3.3 Register Debezium Connector
```bash
./debezium/register-connectors.sh
```

### 3.4 Run CDC Smoke Test
```bash
./smoke-test-cdc.sh
```

---

## 4. Troubleshooting & CDC Recovery

### Connector State
Inspect the connector and task state:
```bash
curl -s http://localhost:8083/connectors/order-outbox-connector/status | jq .
```

### Replication Slots
Inspect active PostgreSQL replication slots:
```bash
docker exec ecommerce-postgres psql -U postgres -d ecommerce -c \
  "SELECT slot_name, plugin, active, wal_status FROM pg_replication_slots;"
```

### Resetting Local Environment
To completely wipe database and Kafka data:
```bash
docker compose down -v
docker compose up -d
```
