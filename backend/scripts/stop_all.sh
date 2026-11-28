#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=_service-common.sh
source "${SCRIPT_DIR}/_service-common.sh"

usage() {
  cat <<'EOF'
Usage: stop_all [-h|--help|help]  (or stop_all.sh)

Gracefully stops all running backend microservices (SIGTERM, with SIGKILL fallback).

Options:
  -h, --help, help        Show this help message and exit

Examples:
  ./stop_all
  ./stop_all.sh
EOF
}

while [ "$#" -gt 0 ]; do
  case "$1" in
    -h|--help|help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 1 ;;
  esac
done

for svc in "${ALL_SERVICES[@]}"; do
  stop_service "$svc"
done

echo "All backend services stopped."
