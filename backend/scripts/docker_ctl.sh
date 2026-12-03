#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
COMPOSE_FILE="${BACKEND_DIR}/infra/docker/docker-compose.yml"
ENV_FILE="${BACKEND_DIR}/infra/docker/.env"
LOG_DIR="${LOG_DIR:-${BACKEND_DIR}/logs}"
REGISTER_CONNECTORS="${BACKEND_DIR}/infra/docker/debezium/register-connectors.sh"
IMPORT_DASHBOARDS="${BACKEND_DIR}/infra/observability/kibana/import-dashboards.sh"

if [ -f "${ENV_FILE}" ]; then
  set -a
  # shellcheck disable=SC1090
  source "${ENV_FILE}"
  set +a
fi

dc() {
  docker compose -f "${COMPOSE_FILE}" "$@"
}

resolve_docker_service() {
  local raw="${1:-}"
  local key
  key="$(printf '%s' "$raw" | tr '[:upper:]' '[:lower:]' | xargs)"
  case "$key" in
    pg|postgres|db) echo "postgres" ;;
    kf|kafka|broker) echo "kafka" ;;
    kc|connect|debezium|kafka-connect) echo "kafka-connect" ;;
    rd|redis|cache) echo "redis" ;;
    kui|kafka-ui) echo "kafka-ui" ;;
    es|elastic|elasticsearch) echo "elasticsearch" ;;
    fb|beat|filebeat) echo "filebeat" ;;
    kb|kibana) echo "kibana" ;;
    es-certs-init|es-setup) echo "$key" ;;
    *) return 1 ;;
  esac
}

print_docker_shortcuts() {
  cat <<'EOF'
Supported Docker service shortcuts:
  postgres       : pg, postgres, db
  kafka          : kf, kafka, broker
  kafka-connect  : kc, connect, debezium, kafka-connect
  redis          : rd, redis, cache
  kafka-ui       : kui, kafka-ui
  elasticsearch  : es, elastic, elasticsearch
  filebeat       : fb, beat, filebeat
  kibana         : kb, kibana
EOF
}

usage() {
  cat <<'EOF'
Usage: docker_ctl.sh <flag> [options]

Manage Docker Compose infrastructure (PostgreSQL, Kafka, Kafka Connect/Debezium,
Redis, Kafka UI, Elasticsearch, Filebeat, Kibana).

Flags:
  -all                    Bring up all Docker services and register Debezium connectors & Kibana dashboards (keeps data)
  -all -v | -reset        Stop Java apps, down -v (DELETE ALL VOLUMES & logs), up all services, and re-init Debezium + Kibana
  -stop_all               Stop all Docker containers (preserves volumes/data)
  -stop_all -v            Stop Java apps, down -v (remove containers & DELETE ALL VOLUMES & logs, stays stopped)
  -down_all               Stop and remove all Docker containers/network (preserves volumes/data)
  -down_all -v            Stop Java apps, down -v (remove containers, network & DELETE ALL VOLUMES & logs, stays stopped)
  -restart_all            Restart all Docker containers (keeps data)
  -status                 Show Docker container status and Debezium connector status
  -restart_<svc>          Restart a specific Docker service (e.g. -restart_pg, -restart_kafka, -restart_es, -restart_kibana)
  restart_<svc>           Same as -restart_<svc> (e.g. restart_kc, restart_fb, restart_redis)
  -stop_<svc>             Stop a specific Docker service (e.g. -stop_es, -stop_fb, -stop_pg)
  stop_<svc>              Same as -stop_<svc> (e.g. stop_kibana, stop_kui)
  -up_<svc> | up_<svc>    Start/up a specific Docker service (e.g. -up_es, up_kibana)
  -h, --help, help        Show this help message and exit

Examples:
  ./docker_ctl.sh -all
  ./docker_ctl.sh -reset
  ./docker_ctl.sh -all -v
  ./docker_ctl.sh -stop_all
  ./docker_ctl.sh -stop_all -v
  ./docker_ctl.sh -down_all -v
  ./docker_ctl.sh -restart_all
  ./docker_ctl.sh -restart_pg
  ./docker_ctl.sh restart_kafka
  ./docker_ctl.sh -stop_kibana
  ./docker_ctl.sh stop_fb

EOF
  print_docker_shortcuts
}

init_connectors_and_dashboards() {
  if [ -x "${REGISTER_CONNECTORS}" ]; then
    echo "[INIT] Registering Debezium outbox connectors..."
    "${REGISTER_CONNECTORS}"
  fi
  if [ -x "${IMPORT_DASHBOARDS}" ]; then
    echo "[INIT] Importing Kibana data view, saved searches, and dashboards..."
    "${IMPORT_DASHBOARDS}"
  fi
}

wipe_stack_and_volumes() {
  echo "[RESET] Stopping backend Java services if running..."
  if [ -x "${SCRIPT_DIR}/stop_all.sh" ]; then
    "${SCRIPT_DIR}/stop_all.sh" || true
  fi
  echo "[RESET] Bringing down Docker stack and deleting ALL volumes..."
  dc down -v --remove-orphans
  echo "[RESET] Clearing local service log files in ${LOG_DIR}..."
  rm -f "${LOG_DIR}"/*.log "${LOG_DIR}"/*.log.*.gz 2>/dev/null || true
  rm -rf "${LOG_DIR}/.pids" 2>/dev/null || true
}

do_up_all() {
  local clean="${1:-false}"
  if [ "${clean}" = "true" ]; then
    wipe_stack_and_volumes
  fi

  echo "[UP] Starting all Docker Compose services..."
  dc up -d
  init_connectors_and_dashboards
  echo ""
  dc ps
}

do_stop_all() {
  local clean="${1:-false}"
  if [ "${clean}" = "true" ]; then
    wipe_stack_and_volumes
    return 0
  fi
  echo "[STOP] Stopping all Docker services..."
  dc stop
  dc ps
}

do_down_all() {
  local clean="${1:-false}"
  if [ "${clean}" = "true" ]; then
    wipe_stack_and_volumes
    return 0
  fi
  echo "[DOWN] Stopping and removing Docker containers (volumes preserved)..."
  dc down --remove-orphans
}

do_restart_all() {
  echo "[RESTART] Restarting all Docker services..."
  dc restart
  dc ps
}

do_status() {
  dc ps
  echo ""
  echo "--- Debezium Connectors ---"
  curl -sf http://127.0.0.1:8083/connectors || echo "Kafka Connect not reachable on 8083"
  echo ""
}

do_single_action() {
  local action="$1"
  local raw_target="$2"
  local svc
  if ! svc="$(resolve_docker_service "${raw_target}")"; then
    echo "ERROR: Unknown Docker service or shortcut: '${raw_target}'" >&2
    print_docker_shortcuts >&2
    exit 1
  fi

  case "${action}" in
    restart)
      echo "[RESTART] Restarting Docker service: ${svc}..."
      dc restart "${svc}"
      ;;
    stop)
      echo "[STOP] Stopping Docker service: ${svc}..."
      dc stop "${svc}"
      ;;
    up)
      echo "[UP] Starting Docker service: ${svc}..."
      dc up -d "${svc}"
      ;;
  esac
  dc ps "${svc}"
}

if [ "$#" -eq 0 ]; then
  usage >&2
  exit 1
fi

ACTION=""
CLEAN_VOLUMES="false"
TARGET=""

while [ "$#" -gt 0 ]; do
  arg="$1"
  case "${arg}" in
    -h|--help|help)
      usage
      exit 0
      ;;
    -v|--clean|--wipe)
      CLEAN_VOLUMES="true"
      shift
      ;;
    -reset|-reset_all|--reset|-fresh)
      ACTION="up_all"
      CLEAN_VOLUMES="true"
      shift
      ;;
    -all|--all|-up_all|--up_all)
      ACTION="up_all"
      shift
      ;;
    -stop_all|--stop_all)
      ACTION="stop_all"
      shift
      ;;
    -down_all|--down_all)
      ACTION="down_all"
      shift
      ;;
    -restart_all|--restart_all)
      ACTION="restart_all"
      shift
      ;;
    -status|--status|status)
      ACTION="status"
      shift
      ;;
    -restart_*|restart_*)
      ACTION="single_restart"
      TARGET="${arg#-}"
      TARGET="${TARGET#restart_}"
      shift
      ;;
    -stop_*|stop_*)
      ACTION="single_stop"
      TARGET="${arg#-}"
      TARGET="${TARGET#stop_}"
      shift
      ;;
    -up_*|up_*)
      ACTION="single_up"
      TARGET="${arg#-}"
      TARGET="${TARGET#up_}"
      shift
      ;;
    *)
      echo "ERROR: Unknown flag '${arg}'" >&2
      usage >&2
      exit 1
      ;;
  esac
done

case "${ACTION}" in
  up_all) do_up_all "${CLEAN_VOLUMES}" ;;
  stop_all) do_stop_all "${CLEAN_VOLUMES}" ;;
  down_all) do_down_all "${CLEAN_VOLUMES}" ;;
  restart_all) do_restart_all ;;
  status) do_status ;;
  single_restart) do_single_action "restart" "${TARGET}" ;;
  single_stop) do_single_action "stop" "${TARGET}" ;;
  single_up) do_single_action "up" "${TARGET}" ;;
  *)
    if [ "${CLEAN_VOLUMES}" = "true" ]; then
      do_up_all "true"
    else
      usage >&2
      exit 1
    fi
    ;;
esac
