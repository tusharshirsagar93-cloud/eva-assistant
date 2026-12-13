#!/data/data/com.termux/files/usr/bin/bash
# Installed copy target: ~/.termux/boot/00-eva.sh (run by the Termux:Boot app at boot).
# __EVA_ROOT__ is replaced with the absolute repo path by install_termux_boot.sh.

set -u
EVA_ROOT="${EVA_ROOT:-__EVA_ROOT__}"
LOG_DIR="${LOG_DIR:-$HOME/.eva/logs}"
mkdir -p "$LOG_DIR" "$HOME/.eva/run"

# Keep the CPU awake so Android does not freeze the watchdog.
command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock 2>/dev/null || true

# Wait for the network stack / storage to settle after boot.
sleep 5

echo "$(date '+%F %T') boot hook starting ($EVA_ROOT)" >>"$LOG_DIR/watchdog.log"
exec "$EVA_ROOT/scripts/eva_watchdog.sh" >>"$LOG_DIR/watchdog.log" 2>&1
