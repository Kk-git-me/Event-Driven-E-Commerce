#!/usr/bin/env bash
set -euo pipefail

CERT_DIR="/usr/share/elasticsearch/config/certs"
CA_CRT="${CERT_DIR}/ca/ca.crt"
ES_CRT="${CERT_DIR}/es/es.crt"

if [ -f "${CA_CRT}" ] && [ -f "${ES_CRT}" ]; then
  echo "Observability TLS certificates already present in ${CERT_DIR}"
  exit 0
fi

echo "Generating local Elastic Stack CA and node certificates..."
mkdir -p "${CERT_DIR}/ca" "${CERT_DIR}/es" "${CERT_DIR}/kibana"

/usr/share/elasticsearch/bin/elasticsearch-certutil ca --silent --pem -out /tmp/ca.zip
unzip -qo /tmp/ca.zip -d "${CERT_DIR}"

cat <<'EOF' > /tmp/instances.yml
instances:
  - name: es
    dns:
      - elasticsearch
      - localhost
    ip:
      - 127.0.0.1
  - name: kibana
    dns:
      - kibana
      - localhost
    ip:
      - 127.0.0.1
EOF

/usr/share/elasticsearch/bin/elasticsearch-certutil cert --silent --pem \
  --ca-cert "${CERT_DIR}/ca/ca.crt" \
  --ca-key "${CERT_DIR}/ca/ca.key" \
  --in /tmp/instances.yml \
  --out /tmp/certs.zip
unzip -qo /tmp/certs.zip -d "${CERT_DIR}"

chown -R 1000:0 "${CERT_DIR}"
chmod -R g+rX "${CERT_DIR}"
chmod 644 "${CERT_DIR}/ca/ca.crt" "${CERT_DIR}/es/es.crt" "${CERT_DIR}/kibana/kibana.crt"
echo "TLS certificates generated cleanly."
