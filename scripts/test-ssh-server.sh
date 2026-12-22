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
  sleep 1
  if ! kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
    cat "$LOG_FILE"
    exit 1
  fi
  echo "started pid=$(cat "$PID_FILE") on 0.0.0.0:2222"
  fingerprint
}

stop() {
  if [[ -f "$PID_FILE" ]]; then
    kill "$(cat "$PID_FILE")" 2>/dev/null || true
    rm -f "$PID_FILE"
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
