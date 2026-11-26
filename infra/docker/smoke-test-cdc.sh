#!/usr/bin/env bash
# ==============================================================================
# End-to-End PostgreSQL CDC + Kafka Smoke Test
# Adheres to AGENTS.md Section 5.7 & Section 17 Acceptance Criteria
# ==============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONNECT_URL="${CONNECT_URL:-http://localhost:8083}"

echo "======================================================================"
echo " Starting CDC Smoke Test: PostgreSQL -> Debezium -> Kafka"
echo "======================================================================"

# 1. Verify PostgreSQL logical replication configuration
echo "==> Step 1: Verifying PostgreSQL logical replication..."
WAL_LEVEL=$(docker exec ecommerce-postgres psql -U postgres -d ecommerce -t -c "SHOW wal_level;" | tr -d '[:space:]')
if [[ "${WAL_LEVEL}" != "logical" ]]; then
    echo "ERROR: PostgreSQL wal_level is '${WAL_LEVEL}', expected 'logical'!"
    exit 1
fi
echo "✓ PostgreSQL wal_level is 'logical'."

# 2. Verify Kafka broker reachable
echo "==> Step 2: Verifying Kafka broker..."
docker exec ecommerce-kafka /opt/kafka/bin/kafka-broker-api-versions.sh --bootstrap-server localhost:9092 > /dev/null
echo "✓ Kafka broker is reachable on port 9092."

# 3. Verify Kafka Connect REST API
echo "==> Step 3: Verifying Kafka Connect..."
until curl -sf "${CONNECT_URL}/connectors" > /dev/null; do
    echo "Waiting for Kafka Connect REST API..."
    sleep 2
done
echo "✓ Kafka Connect REST API is healthy."

# 4. Register or update Debezium connector
echo "==> Step 4: Registering Debezium order-outbox-connector..."
curl -s -X PUT \
  -H "Accept:application/json" \
  -H "Content-Type:application/json" \
  "${CONNECT_URL}/connectors/order-outbox-connector/config" \
  -d "$(jq '.config' "${SCRIPT_DIR}/debezium/order-outbox-connector.json")" > /dev/null

# Wait for connector to reach RUNNING status
echo "Waiting for connector to reach RUNNING status..."
for i in {1..30}; do
    STATUS=$(curl -s "${CONNECT_URL}/connectors/order-outbox-connector/status" 2>/dev/null || true)
    CONNECTOR_STATE=$(echo "${STATUS}" | jq -r '.connector.state // empty')
    TASK_STATE=$(echo "${STATUS}" | jq -r '.tasks[0].state // empty')
    if [[ "${CONNECTOR_STATE}" == "RUNNING" && "${TASK_STATE}" == "RUNNING" ]]; then
        echo "✓ Connector and task are RUNNING."
        break
    fi
    if [[ $i -eq 30 ]]; then
        echo "ERROR: Connector did not reach RUNNING status within 60s:"
        echo "${STATUS}" | jq .
        exit 1
    fi
    sleep 2
done

# 5. Insert test outbox event into PostgreSQL
TEST_EVENT_ID=$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen 2>/dev/null || python3 -c 'import uuid; print(uuid.uuid4())')
TEST_ORDER_ID=$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen 2>/dev/null || python3 -c 'import uuid; print(uuid.uuid4())')

echo "==> Step 5: Inserting test outbox row into PostgreSQL..."
echo "  Event ID: ${TEST_EVENT_ID}"
echo "  Order ID: ${TEST_ORDER_ID}"

docker exec ecommerce-postgres psql -U postgres -d ecommerce -c "
INSERT INTO outbox_events (id, aggregatetype, aggregateid, type, payload)
VALUES (
    '${TEST_EVENT_ID}'::uuid,
    'order',
    '${TEST_ORDER_ID}',
    'OrderCreated',
    '{\"orderId\": \"${TEST_ORDER_ID}\", \"buyerId\": \"00000000-0000-0000-0000-000000000001\", \"total\": 129.99, \"status\": \"PENDING\"}'::jsonb
);
" > /dev/null
echo "✓ Outbox row inserted successfully."

# 6. Consume from Kafka topic 'commerce.outbox.order'
echo "==> Step 6: Verifying event arrived in Kafka topic 'commerce.outbox.order'..."
CONSUMED_OUTPUT=$(docker exec ecommerce-kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 \
  --topic commerce.outbox.order \
  --from-beginning \
  --property print.key=true \
  --property print.headers=true \
  --max-messages 1 \
  --timeout-ms 15000 2>&1 || true)

echo "Kafka consumer output:"
echo "${CONSUMED_OUTPUT}"

if echo "${CONSUMED_OUTPUT}" | grep -q "${TEST_ORDER_ID}"; then
    echo "✓ Key matching Order ID '${TEST_ORDER_ID}' verified in Kafka!"
else
    echo "ERROR: Expected Order ID '${TEST_ORDER_ID}' was not found in consumed Kafka messages."
    exit 1
fi

if echo "${CONSUMED_OUTPUT}" | grep -q "OrderCreated"; then
    echo "✓ Event type 'OrderCreated' verified in header/payload!"
else
    echo "ERROR: Event type 'OrderCreated' not found."
    exit 1
fi

# 7. Test connector restart and resume from replication slot
echo "==> Step 7: Testing Kafka Connect restart and replication slot resume..."
docker restart ecommerce-kafka-connect > /dev/null
echo "Kafka Connect restarted. Waiting for recovery..."
until curl -sf "${CONNECT_URL}/connectors/order-outbox-connector/status" | jq -e '.tasks[0].state == "RUNNING"' > /dev/null 2>&1; do
    sleep 2
done
echo "✓ Connector recovered to RUNNING after restart."

# Insert second event post-restart
TEST_EVENT_ID_2=$(cat /proc/sys/kernel/random/uuid 2>/dev/null || python3 -c 'import uuid; print(uuid.uuid4())')
TEST_ORDER_ID_2=$(cat /proc/sys/kernel/random/uuid 2>/dev/null || python3 -c 'import uuid; print(uuid.uuid4())')

docker exec ecommerce-postgres psql -U postgres -d ecommerce -c "
INSERT INTO outbox_events (id, aggregatetype, aggregateid, type, payload)
VALUES (
    '${TEST_EVENT_ID_2}'::uuid,
    'order',
    '${TEST_ORDER_ID_2}',
    'OrderCreated',
    '{\"orderId\": \"${TEST_ORDER_ID_2}\", \"status\": \"PENDING\"}'::jsonb
);
" > /dev/null

CONSUMED_OUTPUT_2=$(docker exec ecommerce-kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 \
  --topic commerce.outbox.order \
  --from-beginning \
  --property print.key=true \
  --max-messages 2 \
  --timeout-ms 15000 2>&1 || true)

if echo "${CONSUMED_OUTPUT_2}" | grep -q "${TEST_ORDER_ID_2}"; then
    echo "✓ Post-restart event '${TEST_ORDER_ID_2}' received successfully from replication slot!"
else
    echo "ERROR: Post-restart event not received."
    exit 1
fi

echo "======================================================================"
echo " ALL CDC SMOKE TESTS PASSED SUCCESSFULLY! "
echo "======================================================================"
