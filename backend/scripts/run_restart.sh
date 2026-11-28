#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=_service-common.sh
source "${SCRIPT_DIR}/_service-common.sh"

FORCE_BUILD="false"
WAIT_TIMEOUT=60
TARGET_EXPR=""

usage() {
  cat <<'EOF'
Usage: run_restart.sh -f '<service[,service...]>' [-b|--build] [-t|--timeout SECONDS] [-h|--help|help]

Starts or restarts one or more backend microservices by name or shortcut.

Options:
  -f, --service EXPR      Service name/shortcut or comma-separated list (required)
  -b, --build             Rebuild targeted service JAR(s) before starting
  -t, --timeout SECONDS   Health wait timeout per service in seconds (default: 60)
  -h, --help, help        Show this help message and exit

Environment:
  LOG_DIR                 Log output directory (default: /var/My/java-project/backend/logs)

Examples:
  ./run_restart.sh -f 'ag'
  ./run_restart.sh -f 'ps'
  ./run_restart.sh -f 'ps,os' -b

EOF
  print_shortcuts
}

while [ "$#" -gt 0 ]; do
  case "$1" in
    -f|--service) TARGET_EXPR="${2:?service name/shortcut required}"; shift 2 ;;
    -b|--build) FORCE_BUILD="true"; shift ;;
    -t|--timeout) WAIT_TIMEOUT="${2:?timeout required}"; shift 2 ;;
    -h|--help|help) usage; exit 0 ;;
    -*)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
    *)
      TARGET_EXPR="${TARGET_EXPR:+${TARGET_EXPR} }$1"
      shift
      ;;
  esac
done

if [ -z "$TARGET_EXPR" ]; then
  echo "ERROR: -f '<service>' is required." >&2
  usage
  exit 1
fi

SERVICES_RAW="$(parse_services_arg "$TARGET_EXPR")"
mapfile -t SERVICES <<< "$SERVICES_RAW"

for svc in "${SERVICES[@]}"; do
  launch_service_process "$svc" "$FORCE_BUILD"
done

for svc in "${SERVICES[@]}"; do
  wait_for_service_health "$svc" "$WAIT_TIMEOUT"
done
