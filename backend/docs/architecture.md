# Architecture Specification: Event-Driven E-Commerce Platform

## 1. High-Level System Overview

The platform is built as an event-driven microservices architecture using Java 25, Spring Boot 4.2.0, Spring Cloud Gateway Server WebMVC, Apache Kafka (KRaft mode), PostgreSQL with Debezium CDC (Transactional Outbox pattern), Redis, and Amazon S3.

```
                      +-------------------+
                      |   Client / SPA    |
                      +---------+---------+
                                | HTTP
                                v
                      +-------------------+
                      |    API Gateway    | (Port 8080 - Spring Cloud Gateway MVC)
                      +---------+---------+
                                | JWT Auth Verification & Header Forwarding
         +----------------------+----------------------+----------------------+
         |                      |                      |                      |
         v                      v                      v                      v
+------------------+   +------------------+   +------------------+   +------------------+
| Identity Service |   | Product Service  |   |   Cart Service   |   |  Order Service   |
|   (Port 8081)    |   |   (Port 8082)    |   |   (Port 8084)    |   |   (Port 8085)    |
|   [identity_db]  |   |   [product_db]   |   |     [Redis]      |   |    [order_db]    |
+------------------+   +--------+---------+   +------------------+   +--------+---------+
                                | AWS S3                                      | Outbox (WAL)
                                v (Pre-signed)                                v
                        Amazon S3 Bucket                             +------------------+
                                                                     | Debezium Connect |
                                                                     +--------+---------+
                                                                              | Kafka Topics
         +--------------------------------------------------------------------+
         |                      |                      |
         v                      v                      v
+------------------+   +------------------+   +------------------+
|Inventory Service |   | Payment Service  |   |Notification Svc  |
|   (Port 8086)    |   |   (Port 8087)    |   |   (Port 8088)    |
|  [inventory_db]  |   |   [payment_db]   |   | [notification_db]|
+------------------+   +------------------+   +------------------+
```

## 2. Microservice Boundaries and Domain Ownership

| Service | Port | Database / Storage | Responsibilities & Boundaries |
| :--- | :--- | :--- | :--- |
| **api-gateway** | 8080 | Stateless | Reverse proxy, coarse JWT authentication, downstream header forwarding (`X-User-Id`, `X-User-Role`), rate limiting. |
| **identity-service** | 8081 | `identity_db` | User registration (BUYER/SELLER), Argon2id credential hashing, JWT access token generation, rotating refresh tokens, Google OAuth2 onboarding. |
| **product-service** | 8082 | `product_db`, Redis, Amazon S3 | Product catalog, category hierarchies, seller ownership enforcement, Amazon S3 pre-signed upload URLs and image references. |
| **cart-service** | 8084 | Redis (TTL 7d) | Ephemeral shopping carts for buyers. Stores product IDs and quantities (not authoritative prices). |
| **order-service** | 8085 | `order_db` | Customer orders, item pricing snapshots, seller fulfillments, Order Saga Orchestrator, real-time SSE live order tracking (`/api/orders/{id}/events`), transactional outbox. |
| **inventory-service** | 8086 | `inventory_db` | Available/reserved stock, deadlock-free deterministic reservation, atomic conditional stock reservation, optimistic vs pessimistic locking, outbox CDC. |
| **payment-service** | 8087 | `payment_db` | Payment attempts, provider references, HMAC-SHA256 webhook signatures, deduplication, unknown/timeout reconciliation, sandbox gateway, outbox CDC. |
| **notification-service** | 8088 | `notification_db` | Asynchronous email/SMS notification delivery, local email sink, delivery attempts tracking, DLQ error recovery. |

## 3. Database Per Service Isolation

Each microservice strictly owns its PostgreSQL database:
- `identity_db`: users, user_credentials, oauth_accounts, refresh_tokens
- `product_db`: categories, products, product_images
- `order_db`: orders, order_items, seller_fulfillments, fulfillment_items, order_sagas, order_status_history, outbox_events, processed_events
- `inventory_db`: inventory, inventory_reservations, inventory_reservation_items, outbox_events, processed_events
- `payment_db`: payment_attempts, payment_webhooks, payment_refunds, outbox_events, processed_events
- `notification_db`: notifications, notification_delivery_attempts, processed_events

Cross-service database queries or foreign keys are strictly prohibited. Microservices communicate exclusively via asynchronous Kafka events and validated HTTP REST APIs.

## 4. Transactional Outbox Pattern with Debezium CDC

To ensure 100% atomic consistency between database state changes and message publishing without 2PC or dual-write anomalies:
1. In the same database transaction:
   - Business table is inserted or updated.
   - An event record is inserted into `outbox_events`.
2. PostgreSQL writes the transaction to its Write-Ahead Log (WAL) with `wal_level=logical`.
3. The Debezium PostgreSQL Connector reads the WAL via logical replication slot and captures the outbox record.
4. Debezium's Outbox Event Router Single Message Transform (SMT) routes the payload to the aggregate Kafka topic (e.g. `commerce.outbox.order`) partitioned by `aggregateid` (Order ID).
5. Downstream consumers consume the event with at-least-once delivery, checking `processed_events` for idempotency deduplication.

## 5. Order Saga Distributed Orchestration

The Order Saga is orchestrated by `order-service` to ensure distributed transaction consistency:

```
Buyer             Order Service             Inventory Service        Payment Service       Notification Svc
  |                     |                          |                        |                     |
  |-- POST /orders ---->|                          |                        |                     |
  |   (Idempotency-Key) |                          |                        |                     |
  |                     |-- (Outbox: OrderCreated) |                        |                     |
  |                     |------------------------->|                        |                     |
  |                     |                          |-- Reserve Stock        |                     |
  |                     |                          |   (Conditional UPDATE) |                     |
  |                     |<-- InventoryReserved ----|                        |                     |
  |                     |    (or InventoryRejected)|                        |                     |
  |                     |                          |                        |                     |
  |                     |-- (Outbox: PaymentReq) -------------------------->|                     |
  |                     |                                                   |-- Charge Provider   |
  |                     |                                                   |   (Idempotency)     |
  |                     |<-- PaymentCompleted (or PaymentFailed) -----------|                     |
  |                     |                                                                         |
  |                     |-- (Outbox: OrderConfirmed) -------------------------------------------->|
  |                     |   (Order Confirmed & Live SSE updated)                                  |-- Send Email
```

### Compensation Flow
- **Inventory Rejected**: Order transitions to `REJECTED`, saga transitions to `FAILED`. No payment requested.
- **Payment Failed**: Order transitions to `CANCELLED`, saga transitions to `COMPENSATING`. Order Service emits `InventoryReleaseRequestedEvent`. Inventory Service consumes the event and atomically releases reserved stock back to available stock.

## 6. High-Throughput Imperative Concurrency via Virtual Threads (Loom)

In alignment with the mandate to use Spring MVC, Spring Data JPA, and imperative Spring Kafka (no WebFlux), all 8 microservices enable Java Project Loom Virtual Threads:
```yaml
spring:
  threads:
    virtual:
      enabled: true
```
This configures Tomcat and Spring Task Execution to run on lightweight virtual threads (`Executors.newVirtualThreadPerTaskExecutor()`). Blocking operations on database I/O, Redis, and HTTP calls automatically yield the underlying carrier OS thread, achieving reactive-level concurrency and resource efficiency while retaining simple synchronous imperative code.
