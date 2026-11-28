#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=_service-common.sh
source "${SCRIPT_DIR}/_service-common.sh"

FORCE_BUILD="false"
WAIT_TIMEOUT=75

usage() {
  cat <<'EOF'
Usage: run_restart_all.sh [-b|--build] [-t|--timeout SECONDS] [-h|--help|help]

Starts or restarts all 8 backend microservices with LOG_DIR configured for Filebeat.

Options:
  -b, --build             Rebuild all backend JARs before starting
  -t, --timeout SECONDS   Health wait timeout per service in seconds (default: 75)
  -h, --help, help        Show this help message and exit

Environment:
  LOG_DIR                 Log output directory (default: /var/My/java-project/backend/logs)

Examples:
  ./run_restart_all.sh
  ./run_restart_all.sh -b
  ./run_restart_all.sh --timeout 90
EOF
}

while [ "$#" -gt 0 ]; do
  case "$1" in
    -b|--build) FORCE_BUILD="true"; shift ;;
    -t|--timeout) WAIT_TIMEOUT="${2:?timeout required}"; shift 2 ;;
    -h|--help|help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 1 ;;
  esac
done

if [ "$FORCE_BUILD" = "true" ]; then
  echo "[BUILD] Packaging all backend modules..."
  mvn -f "${BACKEND_DIR}/pom.xml" package -DskipTests -q
fi

for svc in "${ALL_SERVICES[@]}"; do
  launch_service_process "$svc" "false"
done

failed=0
for svc in "${ALL_SERVICES[@]}"; do
  if ! wait_for_service_health "$svc" "$WAIT_TIMEOUT"; then
    failed=1
  fi
done

if [ "$failed" -ne 0 ]; then
  exit 1
fi

echo ""
echo "All 8 backend services are running. Logs directory: ${LOG_DIR}"
