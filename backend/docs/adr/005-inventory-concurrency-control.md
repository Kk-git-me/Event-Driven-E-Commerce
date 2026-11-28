# ADR 005: Inventory Concurrency Control & Deadlock Prevention

## Context
High-concurrency checkout can lead to overselling (race conditions) and database deadlocks when concurrent transactions lock items in different orders.

## Decision
1. **Deadlock Prevention**: Deterministically sort items by `productId` in ascending order before performing reservations or releasing stock.
2. **Atomic Conditional Updates**: Use atomic conditional SQL:
   `UPDATE inventory SET available_quantity = available_quantity - :qty, reserved_quantity = reserved_quantity + :qty WHERE product_id = :id AND available_quantity >= :qty`
3. **Contingency Compensation**: If any item in a multi-item order fails, compensate previously reserved items within the transaction and emit `InventoryRejectedEvent`.
4. Provide `InventoryLockingExperimentService` comparing atomic conditional updates, optimistic locking (`@Version`), and pessimistic locking (`SELECT FOR UPDATE`).

## Consequences
- Zero overselling under high concurrency.
- Eliminates cyclic database deadlocks.
- Fast non-blocking updates without holding row locks across network boundaries.
