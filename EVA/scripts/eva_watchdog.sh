#!/data/data/com.termux/files/usr/bin/bash
# EVA keepalive watchdog — keeps llama-server (:8080) and the EVA backend (:8765) alive.
# Safe to run repeatedly: pidfiles + a port probe prevent duplicate processes.
#
# Override anything via environment, e.g.
#   EVA_ROOT=$HOME/eva-assistant/EVA LLAMA_BIN=$HOME/llama.cpp/build/bin/llama-server \
#   MODEL=$HOME/eva-assistant/EVA/models/qwen2.5-1.5b-instruct-q4_k_m.gguf ./eva_watchdog.sh

set -u

EVA_ROOT="${EVA_ROOT:-$HOME/eva-assistant/EVA}"
BACKEND_DIR="$EVA_ROOT/backend"
LLM_PORT="${LLM_PORT:-8080}"
BACKEND_PORT="${BACKEND_PORT:-8765}"
LOG_DIR="${LOG_DIR:-$HOME/.eva/logs}"
RUN_DIR="${RUN_DIR:-$HOME/.eva/run}"
PID_LLM="$RUN_DIR/llama.pid"
PID_BACKEND="$RUN_DIR/backend.pid"
INTERVAL="${INTERVAL:-10}"

mkdir -p "$LOG_DIR" "$RUN_DIR"

if command -v python >/dev/null 2>&1; then
  PY=python
elif command -v python3 >/dev/null 2>&1; then
  PY=python3
else
  echo "EVA watchdog: python not found in PATH" >&2
  exit 1
fi

LLAMA_BIN="${LLAMA_BIN:-$EVA_ROOT/llama.cpp/build/bin/llama-server}"
MODEL="${MODEL:-$EVA_ROOT/models/qwen2.5-1.5b-instruct-q4_k_m.gguf}"
LLAMA_ARGS="${LLAMA_ARGS:--c 2048 -t 4 --host 127.0.0.1 --port $LLM_PORT}"

port_up() {
  "$PY" - "$1" <<'PYEOF' >/dev/null 2>&1
import socket, sys
s = socket.socket()
s.settimeout(1.0)
try:
    s.connect(("127.0.0.1", int(sys.argv[1])))
except OSError:
    sys.exit(1)
finally:
    s.close()
PYEOF
}

pid_alive() {
  [ -f "$1" ] || return 1
  pid="$(cat "$1" 2>/dev/null || true)"
  [ -n "${pid:-}" ] && kill -0 "$pid" 2>/dev/null
}

start_llama() {
  if port_up "$LLM_PORT"; then return 0; fi
  if pid_alive "$PID_LLM"; then return 0; fi
  if [ ! -x "$LLAMA_BIN" ]; then
    echo "$(date '+%F %T') llama-server not executable: $LLAMA_BIN" >>"$LOG_DIR/watchdog.log"
    return 1
  fi
  if [ ! -f "$MODEL" ]; then
    echo "$(date '+%F %T') model missing: $MODEL" >>"$LOG_DIR/watchdog.log"
    return 1
  fi
  echo "$(date '+%F %T') starting llama-server on :$LLM_PORT" >>"$LOG_DIR/watchdog.log"
  # shellcheck disable=SC2086
  nohup "$LLAMA_BIN" -m "$MODEL" $LLAMA_ARGS >>"$LOG_DIR/llama.log" 2>&1 &
  echo $! >"$PID_LLM"
}

start_backend() {
  if port_up "$BACKEND_PORT"; then return 0; fi
  if pid_alive "$PID_BACKEND"; then return 0; fi
  if [ ! -f "$BACKEND_DIR/run_server.py" ]; then
    echo "$(date '+%F %T') backend missing: $BACKEND_DIR/run_server.py" >>"$LOG_DIR/watchdog.log"
    return 1
  fi
  echo "$(date '+%F %T') starting EVA backend on :$BACKEND_PORT" >>"$LOG_DIR/watchdog.log"
  ( cd "$BACKEND_DIR" && nohup "$PY" run_server.py >>"$LOG_DIR/backend.log" 2>&1 & echo $! >"$PID_BACKEND" )
}

# Single watchdog instance.
if [ -f "$RUN_DIR/watchdog.pid" ]; then
  old="$(cat "$RUN_DIR/watchdog.pid" 2>/dev/null || true)"
  if [ -n "${old:-}" ] && [ "$old" != "$$" ] && kill -0 "$old" 2>/dev/null; then
    echo "EVA watchdog already running (pid $old)"
    exit 0
  fi
fi
echo $$ >"$RUN_DIR/watchdog.pid"
trap 'rm -f "$RUN_DIR/watchdog.pid"' EXIT

command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock 2>/dev/null || true

echo "EVA watchdog up — llama :$LLM_PORT, backend :$BACKEND_PORT, interval ${INTERVAL}s"
while true; do
  start_llama
  start_backend
  sleep "$INTERVAL"
done
