#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SERVER_DIR="$ROOT/testing/ssh-server"
RUNTIME="$SERVER_DIR/.runtime"
BIN="$RUNTIME/baassh-test-server"
HOST_KEY="$RUNTIME/host_ed25519"
AUTH_KEYS="$RUNTIME/authorized_keys"
PID_FILE="$RUNTIME/server.pid"
LOG_FILE="$RUNTIME/server.log"
EXTRA_PORTS=(2225 2226 2227 2228)
EXTRA_FLAGS=(-legacy-kex -legacy-cipher -legacy-mac -legacy-hostkey)
EXTRA_PID_FILES=(
  "$RUNTIME/legacy-kex.pid"
  "$RUNTIME/legacy-cipher.pid"
  "$RUNTIME/legacy-mac.pid"
  "$RUNTIME/legacy-hostkey.pid"
)
PASSWORD="${BAASSH_TEST_PASSWORD:-baassh-test-password}"
SHELL_PATH="${BAASSH_TEST_SHELL:-/bin/bash}"

mkdir -p "$RUNTIME"

build() {
  (cd "$SERVER_DIR" && go build -o "$BIN" .)
}

start() {
  build
  if [[ -f "$PID_FILE" ]] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
    echo "already running pid=$(cat "$PID_FILE")"
    return
  fi
  if [[ ! -f "$HOST_KEY" ]]; then
    ssh-keygen -q -t ed25519 -N '' -f "$HOST_KEY" </dev/null
  fi
  # The committed test keys are disposable and only authorize this local fixture.
  for pub in "$SERVER_DIR"/test_client_*.pub; do
    [[ -f "$pub" ]] || continue
    cat "$pub" >> "$AUTH_KEYS"
  done
  touch "$AUTH_KEYS"
  sort -u "$AUTH_KEYS" -o "$AUTH_KEYS"
  if [[ -f "$AUTH_KEYS" ]]; then
    AUTH_ARGS=(-authorized-keys "$AUTH_KEYS")
  else
    AUTH_ARGS=()
  fi
  nohup "$BIN" -addr 0.0.0.0:2222 -control-addr 127.0.0.1:2223 \
    -host-key "$HOST_KEY" "${AUTH_ARGS[@]}" -password "$PASSWORD" -shell "$SHELL_PATH" \
    >"$LOG_FILE" 2>&1 &
  echo $! > "$PID_FILE"
  for i in "${!EXTRA_PORTS[@]}"; do
    port="${EXTRA_PORTS[$i]}"
    flag="${EXTRA_FLAGS[$i]}"
    pid_file="${EXTRA_PID_FILES[$i]}"
    log_file="$RUNTIME/legacy-$port.log"
    nohup "$BIN" -addr "0.0.0.0:$port" "$flag" \
      -host-key "$HOST_KEY" "${AUTH_ARGS[@]}" -password "$PASSWORD" -shell "$SHELL_PATH" \
      >"$log_file" 2>&1 &
    echo $! > "$pid_file"
  done
  sleep 1
  if ! kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
    cat "$LOG_FILE"
    exit 1
  fi
  for i in "${!EXTRA_PORTS[@]}"; do
    pid_file="${EXTRA_PID_FILES[$i]}"
    if ! kill -0 "$(cat "$pid_file")" 2>/dev/null; then
      cat "$RUNTIME/legacy-${EXTRA_PORTS[$i]}.log"
      exit 1
    fi
  done
  echo "started pid=$(cat "$PID_FILE") on 0.0.0.0:2222; fixtures on ${EXTRA_PORTS[*]}"
  fingerprint
}

stop() {
  local stopped=0
  for pid_file in "$PID_FILE" "${EXTRA_PID_FILES[@]}"; do
    if [[ -f "$pid_file" ]]; then
      kill "$(cat "$pid_file")" 2>/dev/null || true
      rm -f "$pid_file"
      stopped=1
    fi
  done
  if [[ "$stopped" -eq 1 ]]; then
    echo "stopped"
  else
    echo "not running"
  fi
}

fingerprint() {
  if [[ -f "$HOST_KEY" ]]; then
    ssh-keygen -lf "$HOST_KEY.pub" | awk '{print $2}'
  fi
}

status() {
  if [[ -f "$PID_FILE" ]] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
    echo "running pid=$(cat "$PID_FILE")"
  else
    echo "stopped"
  fi
}

rotate_host_key() {
  stop
  rm -f "$HOST_KEY" "$HOST_KEY.pub"
  start
}

case "${1:-start}" in
  start) start ;;
  stop) stop ;;
  restart) stop; start ;;
  status) status ;;
  fingerprint) fingerprint ;;
  rotate-host-key) rotate_host_key ;;
  keys)
    echo "host key: $HOST_KEY"
    echo "authorized keys: $AUTH_KEYS"
    echo "password: $PASSWORD"
    ;;
  *) echo "usage: $0 {start|stop|restart|status|fingerprint|rotate-host-key|keys}"; exit 2 ;;
esac
