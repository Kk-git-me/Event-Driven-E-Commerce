# ADR 004: Orchestration-Based Order Saga

## Context
An order checkout requires coordination across Order Service, Inventory Service, and Payment Service. We evaluated Choreography (services listening to each other's events directly) vs. Orchestration.

## Decision
Implement orchestration-based Saga centralized in Order Service:
- `OrderSagaOrchestrator` persists state transitions in `order_sagas` table.
- Emits commands/events via Transactional Outbox (`PaymentRequested`, `InventoryReleaseRequested`).
- Receives outcomes (`InventoryReserved`, `InventoryRejected`, `PaymentCompleted`, `PaymentFailed`) and directs next steps or compensations.

## Consequences
- Centralized visibility into order lifecycle and distributed transaction progress.
- Clean compensation logic (e.g., automatic inventory release if payment fails).
- Resilient to service restarts because Saga state is persisted in PostgreSQL.
