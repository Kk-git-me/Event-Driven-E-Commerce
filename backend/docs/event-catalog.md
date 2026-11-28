# Event Catalog: Event-Driven E-Commerce Platform

Every domain event implements the `DomainEvent` contract and is serialized in versioned JSON format. Events published from services are captured by PostgreSQL logical decoding via Debezium CDC and routed to Apache Kafka topics.

## 1. Domain Event Envelope Contract

All domain events adhere to the standard envelope structure:
```json
{
  "eventId": "UUID",
  "eventType": "String",
  "eventVersion": 1,
  "occurredAt": "2026-11-26T18:00:00Z",
  "aggregateType": "String",
  "aggregateId": "String (Order ID / Product ID / etc.)",
  "correlationId": "UUID",
  "causationId": "UUID (optional)",
  "payload": { ... }
}
```

Kafka Partitioning Rule: Order-related events use `orderId` as the Kafka message key to preserve deterministic, per-order event ordering within a partition.

---

## 2. Kafka Topics & Catalog

| Topic Name | Producer / Source | Key | Event Types | Consumers |
| :--- | :--- | :--- | :--- | :--- |
| `commerce.outbox.order` | `order-service` (via CDC) | `orderId` | `OrderCreated`<br>`OrderConfirmed`<br>`OrderCancelled` | `inventory-service`<br>`notification-service` |
| `commerce.outbox.inventory` | `inventory-service` (via CDC) | `orderId` | `InventoryReserved`<br>`InventoryRejected`<br>`InventoryReleased` | `order-service` |
| `commerce.outbox.payment` | `payment-service` (via CDC) | `orderId` | `PaymentCompleted`<br>`PaymentFailed` | `order-service`<br>`notification-service` |
| `commerce.payment.requests` | `order-service` | `orderId` | `PaymentRequested` | `payment-service` |
| `commerce.inventory.release` | `order-service` | `orderId` | `InventoryReleaseRequested` | `inventory-service` |
| `*.DLT` | Any Consumer | Original Key | Failed event + failure headers | Operations & Replay Tooling |

---

## 3. Detailed Event Schemas

### OrderCreatedEvent
- **Topic**: `commerce.outbox.order`
- **Trigger**: Emitted when buyer successfully submits checkout.
- **Payload**:
  - `orderId`: UUID
  - `buyerId`: UUID
  - `totalAmount`: BigDecimal
  - `status`: String (`PENDING`)
  - `items`: List of `OrderItemPayload` (`productId`, `sellerId`, `productName`, `unitPrice`, `quantity`)

### InventoryReservedEvent
- **Topic**: `commerce.outbox.inventory`
- **Trigger**: Emitted when Inventory Service atomically reserves all order items.
- **Payload**:
  - `orderId`: UUID
  - `reservationId`: UUID
  - `items`: List of `ReservedItem` (`productId`, `quantity`)

### InventoryRejectedEvent
- **Topic**: `commerce.outbox.inventory`
- **Trigger**: Emitted when any item has insufficient stock.
- **Payload**:
  - `orderId`: UUID
  - `reason`: String
  - `unavailableProductIds`: List of UUIDs

### PaymentRequestedEvent
- **Topic**: `commerce.payment.requests`
- **Trigger**: Emitted by Order Saga Orchestrator when inventory reservation succeeds.
- **Payload**:
  - `orderId`: UUID
  - `paymentId`: UUID
  - `amount`: BigDecimal
  - `currency`: String (`USD`)
  - `idempotencyKey`: String (`order-payment-<orderId>`)

### PaymentCompletedEvent
- **Topic**: `commerce.outbox.payment`
- **Trigger**: Emitted when payment successfully charges or webhook confirms success.
- **Payload**:
  - `orderId`: UUID
  - `paymentId`: UUID
  - `providerReference`: String
  - `amount`: BigDecimal

### PaymentFailedEvent
- **Topic**: `commerce.outbox.payment`
- **Trigger**: Emitted when payment attempt fails or card is declined.
- **Payload**:
  - `orderId`: UUID
  - `paymentId`: UUID
  - `failureReason`: String

### InventoryReleaseRequestedEvent
- **Topic**: `commerce.inventory.release`
- **Trigger**: Emitted by Order Saga when payment fails (compensation).
- **Payload**:
  - `orderId`: UUID
  - `reason`: String

### InventoryReleasedEvent
- **Topic**: `commerce.outbox.inventory`
- **Trigger**: Emitted when inventory release compensation completes.
- **Payload**:
  - `orderId`: UUID
  - `reservationId`: UUID

### OrderConfirmedEvent
- **Topic**: `commerce.outbox.order`
- **Trigger**: Emitted when payment succeeds and order is officially confirmed.
- **Payload**:
  - `orderId`: UUID
  - `buyerId`: UUID
  - `confirmedAt`: Instant

---

## 4. Consumer Idempotency & Deduplication

All consumers implement the `processed_events` deduplication pattern:
```sql
CREATE TABLE processed_events (
    event_id UUID PRIMARY KEY,
    handler_name VARCHAR(100) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
```
1. Consumer receives event with `eventId`.
2. Checks `processedEventRepository.existsById(eventId)`.
3. If already present: acknowledges Kafka offset and exits cleanly without re-executing business side effects.
4. If not present: executes business logic and inserts into `processed_events` in the same database transaction.
5. Commits Kafka offset after database commit succeeds.
