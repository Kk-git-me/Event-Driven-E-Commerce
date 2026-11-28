#!/usr/bin/env bash
set -euo pipefail

ES_URL="https://elasticsearch:9200"
CA_CRT="/usr/share/elasticsearch/config/certs/ca/ca.crt"
ELASTIC_PW="${ELASTIC_PASSWORD:?ELASTIC_PASSWORD required}"
KIBANA_PW="${KIBANA_SYSTEM_PASSWORD:?KIBANA_SYSTEM_PASSWORD required}"
FILEBEAT_PW="${FILEBEAT_WRITER_PASSWORD:?FILEBEAT_WRITER_PASSWORD required}"
VIEWER_PW="${LOGS_VIEWER_PASSWORD:?LOGS_VIEWER_PASSWORD required}"

echo "Waiting for secured Elasticsearch cluster..."
until curl -sS --cacert "${CA_CRT}" -u "elastic:${ELASTIC_PW}" "${ES_URL}/_cluster/health" >/dev/null 2>&1; do
  sleep 2
done

es_put() {
  local path="$1"
  local body="$2"
  curl -sfS --cacert "${CA_CRT}" -u "elastic:${ELASTIC_PW}" \
    -X PUT "${ES_URL}${path}" \
    -H "Content-Type: application/json" \
    -d "${body}" >/dev/null
}

es_post() {
  local path="$1"
  local body="$2"
  curl -sfS --cacert "${CA_CRT}" -u "elastic:${ELASTIC_PW}" \
    -X POST "${ES_URL}${path}" \
    -H "Content-Type: application/json" \
    -d "${body}" >/dev/null
}

echo "Setting kibana_system built-in user password..."
es_post "/_security/user/kibana_system/_password" "{\"password\":\"${KIBANA_PW}\"}"

echo "Configuring ILM policy ecommerce-logs-ilm..."
es_put "/_ilm/policy/ecommerce-logs-ilm" '{
  "policy": {
    "phases": {
      "hot": {
        "actions": {
          "rollover": {
            "max_age": "7d",
            "max_primary_shard_size": "2gb"
          }
        }
      },
      "delete": {
        "min_age": "30d",
        "actions": {
          "delete": {}
        }
      }
    }
  }
}'

echo "Configuring ECS data stream index template ecommerce-logs-template..."
es_put "/_index_template/ecommerce-logs-template" '{
  "index_patterns": ["logs-ecommerce-*"],
  "data_stream": {},
  "priority": 500,
  "template": {
    "settings": {
      "number_of_shards": 1,
      "number_of_replicas": 0,
      "index.lifecycle.name": "ecommerce-logs-ilm",
      "index.mapping.total_fields.limit": 1000
    },
    "mappings": {
      "dynamic_templates": [
        {
          "strings_as_keywords": {
            "match_mapping_type": "string",
            "mapping": {
              "type": "keyword",
              "ignore_above": 512
            }
          }
        }
      ],
      "properties": {
        "@timestamp": { "type": "date" },
        "message": { "type": "text", "fields": { "keyword": { "type": "keyword", "ignore_above": 512 } } },
        "duration_ms": { "type": "double", "coerce": true },
        "log": {
          "properties": {
            "level": { "type": "keyword" },
            "logger": { "type": "keyword" }
          }
        },
        "service": {
          "properties": {
            "name": { "type": "keyword" },
            "version": { "type": "keyword" },
            "environment": { "type": "keyword" }
          }
        },
        "event": {
          "properties": {
            "action": { "type": "keyword" },
            "id": { "type": "keyword" },
            "type": { "type": "keyword" }
          }
        },
        "trace": {
          "properties": {
            "id": { "type": "keyword" }
          }
        },
        "span": {
          "properties": {
            "id": { "type": "keyword" }
          }
        },
        "transaction": {
          "properties": {
            "id": { "type": "keyword" }
          }
        },
        "correlation": {
          "properties": {
            "id": { "type": "keyword" }
          }
        },
        "http": {
          "properties": {
            "request": { "properties": { "method": { "type": "keyword" } } },
            "response": { "properties": { "status_code": { "type": "integer", "coerce": true } } }
          }
        },
        "url": {
          "properties": {
            "path": { "type": "keyword" }
          }
        },
        "user": {
          "properties": {
            "id": { "type": "keyword" },
            "role": { "type": "keyword" }
          }
        },
        "order": { "properties": { "id": { "type": "keyword" } } },
        "product": { "properties": { "id": { "type": "keyword" } } },
        "payment": { "properties": { "id": { "type": "keyword" } } },
        "db": {
          "properties": {
            "system": { "type": "keyword" },
            "operation": { "type": "keyword" },
            "batch": { "properties": { "size": { "type": "integer", "coerce": true } } }
          }
        },
        "messaging": {
          "properties": {
            "kafka": {
              "properties": {
                "topic": { "type": "keyword" },
                "partition": { "type": "integer", "coerce": true },
                "offset": { "type": "long", "coerce": true }
              }
            }
          }
        },
        "error": {
          "properties": {
            "type": { "type": "keyword" },
            "message": { "type": "text" },
            "stack_trace": { "type": "text" }
          }
        }
      }
    }
  }
}'

echo "Ensuring initial data stream logs-ecommerce-default exists..."
curl -sfS --cacert "${CA_CRT}" -u "elastic:${ELASTIC_PW}" \
  -X PUT "${ES_URL}/_data_stream/logs-ecommerce-default" >/dev/null 2>&1 || true

echo "Creating least-privilege Filebeat writer role and user..."
es_put "/_security/role/filebeat_writer_role" '{
  "cluster": ["monitor", "manage_ilm", "read_ilm", "manage_index_templates"],
  "indices": [
    {
      "names": ["logs-ecommerce-*"],
      "privileges": ["auto_configure", "create_doc", "create_index", "write", "view_index_metadata", "manage_ilm"]
    }
  ]
}'
es_put "/_security/user/filebeat_writer" "{
  \"password\": \"${FILEBEAT_PW}\",
  \"roles\": [\"filebeat_writer_role\"],
  \"full_name\": \"Filebeat Log Shipper\"
}"

echo "Creating read-only Kibana viewer role and user..."
es_put "/_security/role/ecommerce_logs_viewer_role" '{
  "cluster": ["monitor", "read_ilm"],
  "indices": [
    {
      "names": ["logs-ecommerce-*"],
      "privileges": ["read", "view_index_metadata"]
    }
  ],
  "applications": [
    {
      "application": "kibana-.kibana",
      "privileges": ["read"],
      "resources": ["*"]
    }
  ]
}'
es_put "/_security/user/logs_viewer" "{
  \"password\": \"${VIEWER_PW}\",
  \"roles\": [\"ecommerce_logs_viewer_role\"],
  \"full_name\": \"Read-Only Observability Viewer\"
}"

echo "Elasticsearch observability setup completed successfully."
