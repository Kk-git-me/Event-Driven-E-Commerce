# ADR 002: Transactional Outbox Pattern with Debezium CDC

## Context
Microservices need to mutate local database state and emit domain events to Kafka. Naive implementations suffer from dual-write anomalies (e.g., database commits but Kafka write fails, or Kafka write succeeds but database transaction rolls back).

## Decision
Use the Transactional Outbox pattern implemented via PostgreSQL Logical Replication and Debezium CDC:
1. Business table update and `outbox_events` insert occur in the same local PostgreSQL transaction.
2. PostgreSQL logical replication (`wal_level=logical`) records committed transactions into the WAL.
3. Debezium PostgreSQL connector with Outbox Event Router SMT routes outbox records to Kafka topics keyed by aggregate ID.

## Consequences
- Guaranteed at-least-once delivery without distributed 2PC locking.
- Eliminates database polling overhead.
- Replication slot requires monitoring to prevent unbounded WAL accumulation if Kafka Connect halts.
