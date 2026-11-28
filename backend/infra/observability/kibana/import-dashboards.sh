#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KIBANA_URL="${KIBANA_URL:-http://127.0.0.1:5601}"
ELASTIC_USER="${ELASTIC_USER:-elastic}"
ELASTIC_PASSWORD="${ELASTIC_PASSWORD:-local-dev-elastic-pass-change-in-prod-32}"

echo "Waiting for Kibana API at ${KIBANA_URL}..."
until curl -sf "${KIBANA_URL}/api/status" | grep -q '"level":"available"'; do
  sleep 2
done

echo "Importing Kibana Data View, Saved Searches, and 6 Dashboards..."
RESPONSE=$(curl -sfS -u "${ELASTIC_USER}:${ELASTIC_PASSWORD}" \
  -X POST "${KIBANA_URL}/api/saved_objects/_import?overwrite=true" \
  -H "kbn-xsrf: true" \
  -F "file=@${SCRIPT_DIR}/saved-objects.ndjson")

echo "${RESPONSE}"
echo "${RESPONSE}" | grep -q '"success":true'
echo "Kibana saved objects imported successfully."
