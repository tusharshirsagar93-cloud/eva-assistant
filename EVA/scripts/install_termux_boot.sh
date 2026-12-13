#!/data/data/com.termux/files/usr/bin/bash
# One-shot installer: wires EVA's keepalive into Termux:Boot.
#   bash EVA/scripts/install_termux_boot.sh
# Optional: LLAMA_BIN=/path/to/llama-server MODEL=/path/to/model.gguf to bake paths into an env file.

set -eu

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
EVA_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
BOOT_DIR="$HOME/.termux/boot"
BOOT_FILE="$BOOT_DIR/00-eva.sh"
ENV_FILE="$HOME/.eva/env.sh"

mkdir -p "$BOOT_DIR" "$HOME/.eva/logs" "$HOME/.eva/run"

cat >"$ENV_FILE" <<EOF
# Sourced by the boot hook. Edit to match your install.
export EVA_ROOT="$EVA_ROOT"
export LLAMA_BIN="${LLAMA_BIN:-$EVA_ROOT/llama.cpp/build/bin/llama-server}"
export MODEL="${MODEL:-$EVA_ROOT/models/qwen2.5-1.5b-instruct-q4_k_m.gguf}"
EOF

chmod +x "$SCRIPT_DIR/eva_watchdog.sh" "$SCRIPT_DIR/termux_boot.sh"

{
  echo '#!/data/data/com.termux/files/usr/bin/bash'
  echo 'set -u'
  echo '[ -f "$HOME/.eva/env.sh" ] && . "$HOME/.eva/env.sh"'
  echo "export EVA_ROOT=\"$EVA_ROOT\""
  echo "exec \"$EVA_ROOT/scripts/eva_watchdog.sh\" >>\"\$HOME/.eva/logs/watchdog.log\" 2>&1"
} >"$BOOT_FILE"
chmod +x "$BOOT_FILE"

echo "Installed: $BOOT_FILE"
echo "Env file : $ENV_FILE"
echo "Start now: $EVA_ROOT/scripts/eva_watchdog.sh &"
echo
echo "Requirements:"
echo "  1. Install the Termux:Boot app (F-Droid) and open it once."
echo "  2. Allow Termux to run in the background / disable battery optimisation for Termux."
echo "  3. Reboot, then check: curl -s http://127.0.0.1:8765/health"
