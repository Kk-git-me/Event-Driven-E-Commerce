#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
LOG_DIR="${LOG_DIR:-${BACKEND_DIR}/logs}"
PID_DIR="${LOG_DIR}/.pids"

ALL_SERVICES=(
  "api-gateway"
  "identity-service"
  "product-service"
  "cart-service"
  "order-service"
  "inventory-service"
  "payment-service"
  "notification-service"
)

service_port() {
  case "$1" in
    api-gateway) echo "8080" ;;
    identity-service) echo "8081" ;;
    product-service) echo "8082" ;;
    cart-service) echo "8084" ;;
    order-service) echo "8085" ;;
    inventory-service) echo "8086" ;;
    payment-service) echo "8087" ;;
    notification-service) echo "8088" ;;
    *) return 1 ;;
  esac
}

resolve_service() {
  local raw="${1:-}"
  local key
  key="$(printf '%s' "$raw" | tr '[:upper:]' '[:lower:]' | xargs)"
  case "$key" in
    ag|gw|gateway|api|api-gateway) echo "api-gateway" ;;
    is|id|identity|auth|identity-service) echo "identity-service" ;;
    ps|prod|product|products|product-service) echo "product-service" ;;
    cs|cart|cart-service) echo "cart-service" ;;
    os|ord|order|orders|order-service) echo "order-service" ;;
    ivs|inv|inventory|inventory-service) echo "inventory-service" ;;
    pys|pay|payment|payments|payment-service) echo "payment-service" ;;
    ns|notif|notification|notifications|notification-service) echo "notification-service" ;;
    *) return 1 ;;
  esac
}

print_shortcuts() {
  cat <<'EOF'
Supported service names and shortcuts:
  api-gateway          : ag, gw, gateway, api
  identity-service     : is, id, identity, auth
  product-service      : ps, prod, product
  cart-service         : cs, cart
  order-service        : os, ord, order
  inventory-service    : ivs, inv, inventory
  payment-service      : pys, pay, payment
  notification-service : ns, notif, notification
EOF
}

parse_services_arg() {
  local input="$1"
  local normalized="${input//,/ }"
  local resolved=()
  local token svc
  for token in $normalized; do
    if ! svc="$(resolve_service "$token")"; then
      echo "ERROR: Unknown service or shortcut: '$token'" >&2
      print_shortcuts >&2
      return 1
    fi
    resolved+=("$svc")
  done
  if [ "${#resolved[@]}" -eq 0 ]; then
    echo "ERROR: No service specified." >&2
    return 1
  fi
  printf '%s\n' "${resolved[@]}"
}

service_jar_path() {
  local svc="$1"
  echo "${BACKEND_DIR}/${svc}/target/${svc}-0.0.1-SNAPSHOT.jar"
}

find_service_pids() {
  local svc="$1"
  local jar
  jar="$(service_jar_path "$svc")"
  local pids=()

  if [ -f "${PID_DIR}/${svc}.pid" ]; then
    local saved_pid
    saved_pid="$(cat "${PID_DIR}/${svc}.pid" 2>/dev/null || true)"
    if [ -n "$saved_pid" ] && kill -0 "$saved_pid" 2>/dev/null; then
      pids+=("$saved_pid")
    fi
  fi

  local matched
  matched="$(pgrep -f "java .*${jar}" 2>/dev/null || true)"
  if [ -n "$matched" ]; then
    local p
    for p in $matched; do
      if [[ ! " ${pids[*]:-} " =~ " ${p} " ]]; then
        pids+=("$p")
      fi
    done
  fi

  if [ "${#pids[@]}" -gt 0 ]; then
    printf '%s\n' "${pids[@]}"
  fi
}

ensure_pid_dir() {
  if [ -e "${PID_DIR}" ] && [ ! -d "${PID_DIR}" ]; then
    rm -f "${PID_DIR}"
  fi
  mkdir -p "${PID_DIR}"
}

stop_service() {
  local svc="$1"
  ensure_pid_dir
  local pids
  pids="$(find_service_pids "$svc" || true)"

  if [ -z "$pids" ]; then
    rm -f "${PID_DIR}/${svc}.pid"
    echo "[STOP] ${svc}: not running"
    return 0
  fi

  echo "[STOP] ${svc}: stopping PID(s) $(echo "$pids" | tr '\n' ' ')..."
  local p
  for p in $pids; do
    kill "$p" 2>/dev/null || true
  done

  local waited=0
  while [ "$waited" -lt 20 ]; do
    local alive=0
    for p in $pids; do
      if kill -0 "$p" 2>/dev/null; then
        alive=1
        break
      fi
    done
    if [ "$alive" -eq 0 ]; then
      break
    fi
    sleep 0.5
    waited=$((waited + 1))
  done

  for p in $pids; do
    if kill -0 "$p" 2>/dev/null; then
      echo "[STOP] ${svc}: force killing PID ${p}"
      kill -9 "$p" 2>/dev/null || true
    fi
  done

  rm -f "${PID_DIR}/${svc}.pid"
  echo "[STOP] ${svc}: stopped"
}

ensure_jar_built() {
  local svc="$1"
  local force_build="${2:-false}"
  local jar
  jar="$(service_jar_path "$svc")"
  if [ "$force_build" = "true" ] || [ ! -f "$jar" ]; then
    echo "[BUILD] Packaging ${svc} (and internal dependencies)..."
    mvn -f "${BACKEND_DIR}/pom.xml" -pl "${svc}" -am package -DskipTests -q
  fi
}

launch_service_process() {
  local svc="$1"
  local force_build="${2:-false}"
  mkdir -p "${LOG_DIR}"
  ensure_pid_dir

  stop_service "$svc"
  ensure_jar_built "$svc" "$force_build"

  local jar port
  jar="$(service_jar_path "$svc")"
  port="$(service_port "$svc")"

  export LOG_DIR
  nohup java -Xms192m -Xmx384m -jar "${jar}" </dev/null >/dev/null 2>&1 &
  local pid=$!
  echo "$pid" > "${PID_DIR}/${svc}.pid"
  echo "[START] ${svc}: launched PID=${pid}, port=${port}, log=${LOG_DIR}/${svc}.log"
}

wait_for_service_health() {
  local svc="$1"
  local timeout_sec="${2:-60}"
  local port pid
  port="$(service_port "$svc")"
  pid="$(cat "${PID_DIR}/${svc}.pid" 2>/dev/null || true)"

  for _ in $(seq 1 "$timeout_sec"); do
    if [ -n "$pid" ] && ! kill -0 "$pid" 2>/dev/null; then
      echo "[FAIL] ${svc}: process exited prematurely. Recent log lines:" >&2
      tail -n 20 "${LOG_DIR}/${svc}.log" 2>/dev/null >&2 || true
      return 1
    fi
    local code
    code="$(curl -s -o /dev/null -w "%{http_code}" "http://127.0.0.1:${port}/actuator/health" || echo "000")"
    if [ "$code" = "200" ] || { [ "$svc" = "identity-service" ] && [ "$code" = "403" ]; }; then
      echo "[READY] ${svc} (port ${port}, PID ${pid}, HTTP ${code})"
      return 0
    fi
    sleep 1
  done

  echo "[FAIL] ${svc}: timed out waiting for port ${port} after ${timeout_sec}s" >&2
  tail -n 20 "${LOG_DIR}/${svc}.log" 2>/dev/null >&2 || true
  return 1
}
