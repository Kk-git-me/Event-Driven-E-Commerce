#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONNECT_URL="${CONNECT_URL:-http://localhost:8083}"

echo "Checking Kafka Connect availability at ${CONNECT_URL}..."
until curl -s "${CONNECT_URL}/connectors" > /dev/null; do
    echo "Waiting for Kafka Connect..."
    sleep 2
done

CONNECTORS=(
    "order-outbox-connector"
    "inventory-outbox-connector"
    "payment-outbox-connector"
    "analytics-identity-source"
    "analytics-product-source"
    "analytics-order-source"
    "analytics-inventory-source"
    "analytics-payment-source"
    "analytics-notification-source"
    "analytics-identity-sink"
    "analytics-product-sink"
    "analytics-order-sink"
    "analytics-inventory-sink"
    "analytics-payment-sink"
    "analytics-notification-sink"
)

for name in "${CONNECTORS[@]}"; do
    echo "Registering / updating ${name}..."
    curl -sS -i -X PUT \
      -H "Accept:application/json" \
      -H "Content-Type:application/json" \
      "${CONNECT_URL}/connectors/${name}/config" \
      -d "$(jq '.config' "${SCRIPT_DIR}/${name}.json")"
    echo ""
done

echo "Verifying connector statuses..."
sleep 2
for name in "${CONNECTORS[@]}"; do
    curl -sS "${CONNECT_URL}/connectors/${name}/status" | jq .
done
