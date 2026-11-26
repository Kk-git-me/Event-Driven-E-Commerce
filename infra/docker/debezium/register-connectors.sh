#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONNECT_URL="${CONNECT_URL:-http://localhost:8083}"

echo "Checking Kafka Connect availability at ${CONNECT_URL}..."
until curl -s "${CONNECT_URL}/connectors" > /dev/null; do
    echo "Waiting for Kafka Connect..."
    sleep 2
done

echo "Registering / updating order-outbox-connector..."
curl -i -X PUT \
  -H "Accept:application/json" \
  -H "Content-Type:application/json" \
  "${CONNECT_URL}/connectors/order-outbox-connector/config" \
  -d "$(jq '.config' "${SCRIPT_DIR}/order-outbox-connector.json")"

echo ""
echo "Verifying connector status..."
sleep 2
curl -s "${CONNECT_URL}/connectors/order-outbox-connector/status" | jq .
