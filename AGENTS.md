# Agent Instructions: Event-Driven E-Commerce Platform

## 1. Mission

Build a production-oriented, event-driven e-commerce platform using
**Java 25**, **Spring Boot**, **Spring Cloud Gateway**, **PostgreSQL**,
**Apache Kafka**, and **PostgreSQL CDC with Debezium**.

The platform supports two account types:

-   `BUYER`: browse products, manage cart, place orders, view order
    history and live order status.
-   `SELLER`: create and manage products, upload product images, and
    manage seller-specific fulfillment.

Authentication methods:

-   Username/password.
-   Google OAuth2 login.

The system must demonstrate microservice ownership, asynchronous
event-driven communication, Saga orchestration, Transactional Outbox,
CDC, idempotency, inventory concurrency control, retries/DLQ, and
observability.

**Primary implementation choice:** Spring MVC (Spring Web), Spring Data
JPA, and imperative Spring Kafka. Do not introduce WebFlux unless
explicitly requested.

## 2. Agent operating rules

1.  Inspect the existing repository before changing anything. Preserve
    existing conventions and working code.
2.  If the repository is empty, create the structure described below.
3.  Work in small, buildable increments. After each increment, compile
    and run relevant tests.
4.  Do not create placeholder implementations that silently pretend to
    work. Clearly mark any external integration that requires
    credentials.
5.  Do not hard-code secrets, passwords, OAuth client secrets, signing
    keys, or payment credentials. Use environment variables and provide
    `.env.example` with safe local defaults only.
6.  Use UUID identifiers across services. Do not create cross-service
    foreign keys.
7.  Each service owns its data. A service must never read or write
    another service's tables directly.
8.  Share event contracts, not JPA entities or business logic. Keep
    shared libraries small.
9.  Use database migrations (Flyway preferred). Do not rely on Hibernate
    schema auto-generation outside local experiments.
10. Add unit tests and integration tests for business-critical behavior,
    especially inventory, payment idempotency, outbox publishing, event
    deduplication, and Saga transitions.
11. Document assumptions, API contracts, event schemas, local startup,
    and troubleshooting.
12. Do not claim exactly-once end-to-end processing. Design for
    at-least-once delivery and idempotent business effects.
13. Before adding a new dependency, check compatibility with Java 25 and
    the selected Spring Boot/Spring Cloud release train.
14. Keep the implementation secure: validate inputs, enforce ownership,
    hash passwords with Argon2id or BCrypt, verify OAuth identities, and
    protect internal endpoints.

## 3. Target architecture

Start with these independently deployable services:

  -----------------------------------------------------------------------
  Service                             Owns
  ----------------------------------- -----------------------------------
  `api-gateway`                       External routing, coarse
                                      authentication enforcement, rate
                                      limiting

  `identity-service`                  Registration, login, Google OAuth2,
                                      credentials, refresh-token
                                      lifecycle

  `product-service`                   Product catalog, categories,
                                      product metadata, image references

  `cart-service`                      Active buyer carts

  `order-service`                     Customer orders, order items, Saga
                                      state, order timeline, seller
                                      fulfillments

  `inventory-service`                 Available/reserved stock and
                                      reservations

  `payment-service`                   Payment attempts, provider
                                      references, payment/refund state

  `notification-service`              Email/SMS notification requests and
                                      delivery status
  -----------------------------------------------------------------------

Use separate PostgreSQL databases (or separate database users and
schemas during local development) per service. No cross-service table
access.

Suggested repository:

``` text
ecommerce-platform/
├── api-gateway/
├── identity-service/
├── product-service/
├── cart-service/
├── order-service/
├── inventory-service/
├── payment-service/
├── notification-service/
├── common-events/
├── infra/
│   ├── docker/
│   │   ├── docker-compose.yml
│   │   ├── .env.example
│   │   ├── postgres/
│   │   ├── kafka/
│   │   └── debezium/
│   └── monitoring/
├── docs/
│   ├── architecture.md
│   ├── api-contracts.md
│   ├── event-catalog.md
│   ├── local-development.md
│   └── adr/
├── pom.xml
└── README.md
```

If a monorepo is used, each service must still be independently
buildable and containerizable.

## 4. Technology and version policy

-   Java: 25.
-   Spring Boot: choose a stable release that officially supports Java
    25.
-   Spring Cloud: use the compatible release train for the chosen Spring
    Boot version.
-   Spring MVC, Spring Security, Spring Data JPA, Spring Kafka.
-   PostgreSQL.
-   Apache Kafka in **KRaft mode** (do not add ZooKeeper).
-   Debezium PostgreSQL connector via Kafka Connect.
-   Redis for cart storage and selected cache use cases.
-   S3-compatible object storage (Amazon S3 for local development).
-   Flyway for schema migrations.
-   Docker Compose for local infrastructure.
-   Testcontainers for integration tests where practical.

Pin image and dependency versions. Avoid `latest` tags in committed
Compose files. Verify current compatibility before selecting exact
versions and record the chosen versions in the README.

## 5. PostgreSQL CDC + Kafka in Docker (required)

The local development environment must run:

1.  PostgreSQL configured for logical replication.
2.  Kafka broker in KRaft mode.
3.  Kafka Connect with the Debezium PostgreSQL connector installed.
4.  A Kafka UI or equivalent optional monitoring interface.
5.  Redis; Amazon S3 is an external AWS service and is not started by Docker Compose.

### 5.1 CDC architecture

Use the **Transactional Outbox pattern with Debezium CDC**:

``` text
Order Service
   |
   | one PostgreSQL transaction
   v
+----------------------+       +----------------------+
| orders / saga tables |       | outbox_events table  |
+----------------------+       +----------------------+
                                         |
                              PostgreSQL WAL (logical decoding)
                                         |
                                         v
                              Debezium PostgreSQL connector
                                         |
                                         v
                                  Kafka topic(s)
                                         |
                        +----------------+----------------+
                        |                |                |
                        v                v                v
                  Inventory         Payment          Notification
                   Service          Service            Service
```

The business row and corresponding outbox row must be committed in the
same local PostgreSQL transaction. Debezium reads committed changes from
the PostgreSQL WAL and publishes outbox events to Kafka.

Do not implement a polling publisher as the primary production path when
CDC is required. A polling publisher may be documented as an
alternative, not silently mixed with the CDC pipeline.

### 5.2 PostgreSQL configuration

Configure the PostgreSQL container with logical replication enabled. At
minimum, verify the effective settings:

-   `wal_level=logical`
-   `max_replication_slots` sufficient for configured connectors
-   `max_wal_senders` sufficient for configured connectors
-   A persistent volume for database data

Create a dedicated CDC user with only the permissions required by the
Debezium connector. Configure replication privileges and table/schema
read permissions explicitly. Do not use the PostgreSQL superuser as the
connector account.

Use a persistent Docker volume. Document how to reset the local database
and replication slot when intentionally rebuilding the environment.

### 5.3 Kafka configuration

-   Run Kafka in KRaft mode.
-   Configure internal and host listeners correctly so containers
    communicate using the Docker network and developers can connect from
    the host.
-   Persist Kafka data in a Docker volume.
-   Configure replication factor and min in-sync replicas appropriately
    for the local single-broker development profile; document that a
    single broker is not highly available.
-   Create topics explicitly or use a documented topic bootstrap
    mechanism.
-   Use meaningful topic names and keys. For order-related streams, key
    by `orderId` to preserve per-order ordering within a partition.
-   Do not assume ordering across different topics.

Suggested topics (adjust if the event design requires a clearer naming
convention):

-   `commerce.outbox.order`
-   `commerce.outbox.product`
-   `commerce.outbox.inventory`
-   `commerce.outbox.payment`
-   `commerce.order.events`
-   `commerce.inventory.events`
-   `commerce.payment.events`
-   `commerce.notification.events`
-   Retry and dead-letter topics for consumers that need them.

### 5.4 Kafka Connect and Debezium

Use a Kafka Connect image that includes a compatible Debezium PostgreSQL
connector, or build a small pinned custom image that installs the
connector. Do not assume the connector is present in a generic Kafka
Connect image.

Provide a connector registration JSON file and a repeatable script or
health-checked startup job that registers the connector after Kafka
Connect is ready.

The connector configuration must include:

-   PostgreSQL hostname reachable from the Docker network.
-   Database name and dedicated CDC username/password from environment
    variables.
-   A unique replication slot name.
-   A unique publication name.
-   `plugin.name=pgoutput`.
-   Explicit schema/table include lists.
-   A stable topic prefix.
-   Debezium Outbox Event Router SMT configuration for the outbox table.
-   Correct mapping of event ID, aggregate type, aggregate ID, event
    type, and payload.
-   JSON payload handling and headers/metadata as appropriate.
-   A documented strategy for schema evolution.

Use a dedicated outbox table per service database, or document a clear
centralized CDC topology. Prefer service-owned databases and one
connector per service database for strong ownership boundaries. The
local Compose setup may start one connector per service as those
databases are introduced.

Do not capture every table by default. Capture only the required outbox
table(s), unless a documented use case requires additional CDC streams.

### 5.5 Outbox table contract

Use a consistent outbox structure, for example:

``` sql
CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY,
    aggregatetype   VARCHAR(255) NOT NULL,
    aggregateid     VARCHAR(255) NOT NULL,
    type            VARCHAR(255) NOT NULL,
    payload         JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
```

The exact column names must match the Debezium Event Router
configuration. Add indexes only where useful; CDC does not require a
polling index.

Each service writes its own outbox event in the same transaction as its
business update:

``` java
@Transactional
public Order createOrder(CreateOrderCommand command) {
    Order order = orderRepository.save(createPendingOrder(command));

    outboxRepository.save(OutboxEvent.orderCreated(
        UUID.randomUUID(),
        order.getId(),
        serialize(order)
    ));

    return order;
}
```

The example is illustrative: implement proper validation, pricing
snapshots, and persistence mapping.

Debezium should route the outbox row to Kafka. Verify the exact topic
naming and key behavior with an integration test. Configure the event
key using the aggregate ID so all events for one aggregate are
consistently partitioned.

### 5.6 CDC operational requirements

Document and test:

-   Connector status and task status endpoints.
-   Replication slot and publication inspection.
-   WAL retention risks if a connector is stopped for a long time.
-   How to restart a failed connector.
-   How to safely rebuild a local connector/slot.
-   Duplicate delivery behavior.
-   Outbox retention/cleanup policy.
-   Schema changes and connector compatibility.
-   What happens if Kafka is unavailable while PostgreSQL continues
    accepting writes.

Do not delete outbox records before CDC has safely captured them. If
cleanup is added, design it around confirmed CDC progress/retention and
document the operational safety mechanism. For the first milestone,
retaining outbox rows is acceptable.

### 5.7 Compose acceptance checks

The Docker Compose environment is not complete until all of the
following work:

1.  `docker compose up -d` starts PostgreSQL, Kafka, Kafka Connect,
    Redis, and Amazon S3 (if included).
2.  PostgreSQL reports `wal_level=logical`.
3.  Kafka broker is reachable from Kafka Connect and from the host.
4.  Kafka Connect REST API becomes healthy.
5.  Debezium PostgreSQL connector registers and reaches `RUNNING`.
6.  Insert a test outbox row into a captured table.
7.  The expected Kafka topic receives the event with the expected key,
    headers, and payload.
8.  Restart Kafka Connect and verify it resumes from its replication
    slot without silently losing committed events.
9.  Re-run the test with the same business event ID and verify consumers
    are idempotent.

Provide scripts such as:

``` bash
docker compose -f infra/docker/docker-compose.yml up -d
docker compose -f infra/docker/docker-compose.yml ps

curl http://localhost:8083/connectors
curl http://localhost:8083/connectors/<connector-name>/status

# Register or update a connector using the committed config:
./infra/docker/debezium/register-connectors.sh

# Inspect topics using the documented Kafka CLI/container command.
```

Use actual service names and connector names in committed scripts; do
not leave angle-bracket placeholders in executable scripts.

## 6. Identity and authentication

### 6.1 Registration

Support:

``` http
POST /api/auth/register
```

Example:

``` json
{
  "name": "Alex",
  "username": "alex123",
  "password": "replace-this",
  "userType": "BUYER"
}
```

Requirements:

-   `userType` is `BUYER` or `SELLER`.
-   Enforce unique normalized username.
-   Email may be nullable if username registration does not collect it;
    define the verification and uniqueness policy.
-   Hash passwords with Argon2id or BCrypt.
-   Never return password hashes.
-   Validate and normalize inputs.
-   Persist user and credentials transactionally.
-   Do not allow a client to assign privileged roles such as ADMIN.

### 6.2 Username/password login

``` http
POST /api/auth/login
```

Return an application JWT access token and refresh-token mechanism.
Prefer short-lived access tokens and rotating, revocable refresh tokens.
Store refresh-token hashes rather than raw tokens.

### 6.3 Google OAuth2

Use Spring Security OAuth2 Client. The backend must:

-   Validate the Google OAuth2/OIDC identity and token claims.
-   Identify the Google account using the stable provider subject
    (`sub`), not email alone.
-   Create a first-time account only after the user selects BUYER or
    SELLER.
-   Avoid silently linking an existing local account based only on
    matching email.
-   Provide an explicit secure account-linking flow.
-   Issue the platform's own application tokens after successful
    authentication.
-   Keep OAuth client secrets in environment variables.

Document frontend redirect/callback behavior and local Google OAuth
setup.

### 6.4 Authorization

-   Enforce role checks at service endpoints, not only at the gateway.
-   Verify resource ownership on every buyer/seller resource access.
-   A seller may update only products and fulfillments belonging to that
    seller.
-   A buyer may view only their own cart and orders.
-   Internal service endpoints must require service authentication and
    must not be publicly exposed.

## 7. Service responsibilities and APIs

### Product Service

Owns product metadata, category, seller ownership, price, product
status, and image references. It does not own stock quantity.

Suggested endpoints:

``` http
POST   /api/products
PUT    /api/products/{productId}
DELETE /api/products/{productId}
GET    /api/products
GET    /api/products/{productId}
GET    /api/products/category/{categoryId}
GET    /api/seller/products
```

Store image objects in Amazon S3 locally and S3-compatible storage in
production. Prefer pre-signed uploads for large files. Validate content
type and size; do not trust filename extensions.

### Amazon S3 configuration

Amazon S3 is a real AWS dependency, not a Docker service. Do not add MinIO, LocalStack, or another emulator.

Document and configure:

- Bucket name and AWS region through environment variables.
- IAM permissions scoped to the required bucket and object-key prefix.
- Default AWS credential provider chain / IAM roles in deployed environments.
- Local development credentials through the standard AWS profile or environment variables; never commit credentials.
- Short-lived pre-signed PUT URLs for browser uploads and, where needed, pre-signed GET URLs or controlled public/CDN delivery.
- Server-side validation of seller ownership, object key, content type, file size, and successful upload before associating an object with a product.
- Lifecycle policies for temporary/unattached uploads and obsolete product images.
- Encryption at rest and TLS in transit.

The application should not proxy large image bytes unless there is a clear requirement. The backend authorizes the upload and issues a narrowly scoped, short-lived pre-signed URL; the browser uploads directly to S3.

### Cart Service

Use Redis for active carts. Store product IDs and quantities, not
authoritative prices. Revalidate product status, price, and availability
during checkout.

Suggested endpoints:

``` http
GET    /api/cart
POST   /api/cart/items
PUT    /api/cart/items/{productId}
DELETE /api/cart/items/{productId}
DELETE /api/cart
```

Define cart expiry and behavior when Redis is unavailable.

### Order Service

Owns customer orders, immutable item price/name snapshots, order state,
Saga state, timeline, and seller fulfillment records.

Suggested endpoints:

``` http
POST /api/orders
GET  /api/orders
GET  /api/orders/{orderId}
GET  /api/orders/{orderId}/tracking
GET  /api/seller/orders
GET  /api/seller/fulfillments/{fulfillmentId}
```

The checkout request must include an idempotency key. The server
calculates the total from trusted product data and persists the price
snapshot.

### Inventory Service

Owns available stock, reserved stock, reservation records, reservation
expiry, and stock adjustments.

Prevent overselling with an atomic conditional update, for example:

``` sql
UPDATE inventory
SET available_quantity = available_quantity - :quantity,
    reserved_quantity = reserved_quantity + :quantity
WHERE product_id = :productId
  AND available_quantity >= :quantity;
```

Check affected-row count. Use a database transaction for all items in a
reservation. Process product IDs in deterministic order to reduce
deadlocks. Implement reservation release and expiry idempotently.

Also provide tests/experiments comparing optimistic and pessimistic
locking.

### Payment Service

Owns payment attempts, provider references, webhook receipts, refunds,
and payment state. Use a sandbox provider initially.

Requirements:

-   Unique idempotency key per payment attempt.
-   Persist attempt before calling the provider.
-   Reuse the same provider idempotency key for retries of the same
    attempt.
-   Verify webhook signatures.
-   Deduplicate webhook event IDs.
-   Treat timeouts as `UNKNOWN` until reconciled; never assume timeout
    means failure.
-   Do not blindly charge again after an ambiguous result.
-   Publish payment events through the outbox.

### Notification Service

Consumes relevant order/payment/fulfillment events and sends
notifications asynchronously. Notification failure must not roll back an
order. Persist delivery attempts and use retry/DLQ. Use a local email
sink or mock provider for development.

## 8. Order Saga

Use orchestration-based Saga in Order Service initially. Persist Saga
state and each state transition.

Happy path:

1.  Buyer submits checkout request.
2.  Order Service validates product information and calculates totals.
3.  Order Service persists `PENDING` order, item snapshots, Saga state,
    and `OrderCreated` outbox event in one transaction.
4.  Inventory Service consumes the event and reserves all requested
    items.
5.  Inventory Service emits `InventoryReserved` or `InventoryRejected`
    through its outbox.
6.  Order Service consumes the result and persists the transition.
7.  If inventory is reserved, Order Service requests payment through a
    durable event/command flow.
8.  Payment Service processes payment and emits `PaymentCompleted`,
    `PaymentFailed`, or an appropriate unknown/reconciliation state.
9.  On payment success, Order Service confirms the order and emits
    `OrderConfirmed`.
10. Notification Service sends notifications.

Compensation:

-   Inventory rejected: mark order rejected; do not request payment.
-   Payment failed: issue idempotent inventory release.
-   Payment succeeded but order cannot be fulfilled: initiate refund and
    release inventory where safe.
-   Timeout/unknown payment: reconcile with provider before retrying or
    compensating.

Never rely on an in-memory Saga. Persist enough information to resume
after service restarts. Validate legal state transitions and tolerate
late/duplicate events.

## 9. Event contracts and Kafka conventions

Use versioned event contracts (JSON initially; Avro/Protobuf with Schema
Registry can be added later). Every event should include:

-   `eventId`
-   `eventType`
-   `eventVersion`
-   `occurredAt`
-   `aggregateType`
-   `aggregateId`
-   `correlationId`
-   `causationId` (when available)
-   `payload`

Use `orderId` as the Kafka key for order aggregate events. Do not assume
ordering across different topics.

Initial event types:

-   `ProductCreated`
-   `ProductUpdated`
-   `OrderCreated`
-   `InventoryReserved`
-   `InventoryRejected`
-   `InventoryReleaseRequested`
-   `InventoryReleased`
-   `PaymentRequested`
-   `PaymentCompleted`
-   `PaymentFailed`
-   `RefundRequested`
-   `RefundCompleted`
-   `OrderConfirmed`
-   `OrderCancelled`
-   `FulfillmentAccepted`
-   `FulfillmentShipped`

Consumer requirements:

-   At-least-once processing.
-   `processed_events` table with unique `event_id`.
-   Insert deduplication marker and apply business DB changes in the
    same local transaction.
-   Commit Kafka offset only after successful processing.
-   Configure bounded retries with exponential backoff and jitter.
-   Route exhausted failures to a DLQ with original event and failure
    metadata.
-   Distinguish transient infrastructure errors from permanent business
    rejections.
-   Provide replay tooling/documentation with safeguards.

Do not use Kafka transactions as a substitute for the PostgreSQL outbox.
Do not claim global exactly-once semantics.

## 10. Order states and seller fulfillment

Suggested customer order states:

``` text
PENDING
INVENTORY_RESERVED
PAYMENT_PENDING
CONFIRMED
PROCESSING
PARTIALLY_SHIPPED
SHIPPED
DELIVERED
CANCELLATION_PENDING
CANCELLED
REFUND_PENDING
REFUNDED
FAILED
```

Define explicit legal transitions. Avoid allowing arbitrary status
updates from REST requests.

Support multiple sellers in one customer order:

``` text
Customer Order
├── Seller Fulfillment A
│   ├── sellerId
│   ├── fulfillmentStatus
│   └── seller A's order items
└── Seller Fulfillment B
    ├── sellerId
    ├── fulfillmentStatus
    └── seller B's order items
```

The buyer sees the overall order and per-fulfillment progress. Each
seller sees and updates only their own fulfillment.

## 11. Buyer tracking and live updates

Provide order history and tracking APIs. Persist an order timeline or
state-transition history.

Use Server-Sent Events (SSE) for browser-facing live updates if
practical:

``` http
GET /api/orders/{orderId}/events
```

Authenticate the connection and verify buyer ownership. Kafka remains
the durable inter-service event transport; SSE is only the client
delivery mechanism. Support reconnect/replay using event IDs or fall
back to polling.

## 12. Resilience and observability

-   Resilience4j circuit breaker and bounded timeouts for external
    payment/provider calls.
-   Exponential backoff with jitter for transient failures.
-   No infinite retry loops.
-   DLQ and documented replay.
-   OpenTelemetry trace/context propagation across HTTP and Kafka.
-   Correlation IDs in logs and events.
-   Micrometer metrics and Prometheus/Grafana dashboards.
-   Health/readiness/liveness probes.
-   Do not log passwords, tokens, payment credentials, or sensitive
    personal data.

Track at least:

-   Order creation and confirmation rates.
-   Saga duration and stuck Saga count.
-   Inventory reservation failures.
-   Payment success/failure/unknown counts.
-   Kafka consumer lag.
-   DLQ message count.
-   Outbox-to-Kafka publication lag.
-   CDC connector/task status.
-   API latency and error rates.

## 13. Database design principles

Each service owns its schema and migrations.

Important tables include:

-   Identity: `users`, `user_credentials`, `oauth_accounts`,
    `refresh_tokens`.
-   Product: `products`, `categories`, `product_images`.
-   Order: `orders`, `order_items`, `order_sagas`,
    `order_status_history`, `seller_fulfillments`, `fulfillment_items`,
    `outbox_events`, `processed_events`.
-   Inventory: `inventory`, `inventory_reservations`, `outbox_events`,
    `processed_events`.
-   Payment: `payments`, `payment_webhook_events`, `refunds`,
    `outbox_events`, `processed_events`.

Use appropriate unique constraints, foreign keys within a service
database, check constraints for quantities/amounts, and indexes for
actual access patterns. Use `NUMERIC`/`DECIMAL` for money, never
floating-point types.

## 14. Testing requirements

### Unit tests

-   Registration validation and role assignment.
-   Product ownership authorization.
-   Cart quantity and validation rules.
-   Order total calculation and price snapshots.
-   Saga state transition rules.
-   Inventory reservation and release.
-   Payment idempotency and ambiguous timeout handling.
-   Consumer deduplication.

### Integration tests

Use Testcontainers where practical:

-   PostgreSQL migrations and repository behavior.
-   Atomic inventory reservation with concurrent requests.
-   Outbox row written in same transaction as business row.
-   Kafka consumer idempotency.
-   Kafka retry/DLQ behavior.
-   Payment webhook signature and deduplication.
-   Saga happy path and compensation.

### CDC integration test (mandatory)

Run PostgreSQL, Kafka, and Kafka Connect/Debezium. Insert an outbox row
through the service repository and assert that the expected Kafka topic
receives the correct event key and payload. Test connector
restart/resume and duplicate-safe consumer behavior.

### Failure tests

Simulate:

-   Kafka unavailable while order transaction commits.
-   Consumer crash after DB commit but before offset commit.
-   Duplicate event delivery.
-   Inventory contention for the final unit.
-   Payment provider timeout after accepting payment.
-   Payment webhook delivered twice.
-   Order Service restart during Saga.
-   Debezium connector restart.

## 15. Delivery phases

Build in this order; keep each phase compiling and tested.

### Phase 1: Repository and infrastructure foundation

-   Maven parent and Java 25 toolchain.
-   Docker Compose: PostgreSQL, Kafka KRaft, Kafka Connect + Debezium,
    Redis, Amazon S3.
-   PostgreSQL logical replication and CDC user.
-   Connector registration and CDC smoke test.
-   Health checks, volumes, `.env.example`, README.

### Phase 2: Identity and gateway

-   Gateway routing.
-   Identity schema and Flyway.
-   Buyer/seller registration.
-   Password login and JWT.
-   Google OAuth2.
-   Refresh-token rotation and logout.
-   Authorization tests.

### Phase 3: Product and cart

-   Product/category CRUD.
-   Seller ownership.
-   Amazon S3 image upload.
-   Product listing and Redis cache.
-   Redis cart APIs.

### Phase 4: Order and outbox

-   Order and item schema.
-   Price snapshots.
-   Checkout idempotency.
-   Saga persistence.
-   Outbox writes and Debezium-to-Kafka publication.
-   Order history APIs.

### Phase 5: Inventory

-   Inventory schema.
-   Atomic stock reservation.
-   Reservation expiry and release.
-   Inventory events via outbox.
-   Concurrency tests.

### Phase 6: Payment and Saga

-   Payment sandbox integration.
-   Payment idempotency and webhook verification.
-   Payment outbox events.
-   Saga orchestration and compensation.
-   Reconciliation of unknown payments.

### Phase 7: Notification and tracking

-   Notification consumers and retries.
-   Seller fulfillment.
-   Buyer order timeline.
-   SSE tracking.

### Phase 8: Hardening

-   DLQ and replay tooling.
-   Resilience4j.
-   Tracing, metrics, dashboards.
-   Load tests and failure tests.
-   Deployment documentation.

## 16. Definition of done

A feature is complete only when:

-   Code compiles with Java 25.
-   Relevant tests pass.
-   Database changes are versioned with Flyway.
-   API and event contracts are documented.
-   Authorization and ownership checks are tested.
-   Failure behavior is defined.
-   Logs and metrics are useful without leaking secrets.
-   Docker/local setup is documented.
-   No secrets are committed.
-   The README explains how to run and verify the feature.

## 17. First task for the coding agent

Start with **Phase 1 only**. Do not generate all business services
before infrastructure is verified.

Deliver:

1.  Maven parent project configured for Java 25.
2.  `infra/docker/docker-compose.yml`.
3.  PostgreSQL with logical replication enabled and persistent storage.
4.  Kafka in KRaft mode with internal and host listeners.
5.  Kafka Connect image with a pinned Debezium PostgreSQL connector.
6.  Connector configuration and registration script.
7.  A sample PostgreSQL outbox table and test event.
8.  A smoke-test script that verifies the event arrives in Kafka with
    the expected key and payload.
9.  Redis container and documented Amazon S3 configuration (bucket, region, IAM permissions, and local AWS credentials).
10. `.env.example`, `.gitignore`, and detailed local
    setup/troubleshooting documentation.

Run the smoke test and report the exact commands, results, and any
remaining limitations. Only after Phase 1 is verified should
implementation proceed to Phase 2.
