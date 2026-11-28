#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=_service-common.sh
source "${SCRIPT_DIR}/_service-common.sh"

TARGET_EXPR=""

usage() {
  cat <<'EOF'
Usage: stop -f '<service[,service...]>' [-h|--help|help]  (or stop.sh)

Gracefully stops one or more backend microservices by name or shortcut.

Options:
  -f, --service EXPR      Service name/shortcut or comma-separated list (required)
  -h, --help, help        Show this help message and exit

Examples:
  ./stop -f 'ps'
  ./stop.sh -f ag
  ./stop -f 'ps,os'

EOF
  print_shortcuts
}

while [ "$#" -gt 0 ]; do
  case "$1" in
    -f|--service) TARGET_EXPR="${2:?service name/shortcut required}"; shift 2 ;;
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
  stop_service "$svc"
done
