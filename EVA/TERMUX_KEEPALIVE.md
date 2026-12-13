# EVA — Termux auto-keepalive (llama-server :8080 + backend :8765)

EVA needs two local processes. This folder keeps both alive without the phone being rooted and without any cloud key.

| Script | Purpose |
| --- | --- |
| `eva_watchdog.sh` | Every 10 s: probe ports, restart whatever died. Single instance. Holds `termux-wake-lock`. |
| `termux_boot.sh` | Reference boot hook (installer writes the real one to `~/.termux/boot/00-eva.sh`). |
| `install_termux_boot.sh` | Sets up `~/.termux/boot` + `~/.eva/env.sh` with absolute paths. |

## One-time setup

1. Install **Termux** and **Termux:Boot** from F-Droid, open both once (Termux:Boot only enables itself after its first launch).
2. `pkg install python curl` and make sure llama.cpp is built (`$EVA_ROOT/llama.cpp/build/bin/llama-server`).
3. Run the installer from the repo:
   ```bash
   bash EVA/scripts/install_termux_boot.sh
   ```
4. Start immediately without rebooting:
   ```bash
   EVA/scripts/eva_watchdog.sh >/dev/null 2>&1 &
   ```
5. Verify:
   ```bash
   curl -s http://127.0.0.1:8765/health
   curl -s http://127.0.0.1:8080/health
   ```

## Battery / doze

Android will kill long-running Termux work unless you:

- `termux-wake-lock` (the watchdog calls it on start), and
- disable battery optimisation for **Termux** in Android settings, and
- keep "Allow background activity" enabled for Termux.

The watchdog survives the process being frozen (it resumes on the next wake) but cannot survive a force-stop. A reboot re-runs `~/.termux/boot/00-eva.sh`.

## Paths / overrides

`~/.eva/env.sh` holds `EVA_ROOT`, `LLAMA_BIN`, `MODEL`. Override per run:

```bash
LLM_PORT=8081 BACKEND_PORT=8765 INTERVAL=5 EVA/scripts/eva_watchdog.sh
```

Logs: `~/.eva/logs/{watchdog,llama,backend}.log`. PIDs: `~/.eva/run/`.

## Why not a foreground service in the app?

Android 14 blocks microphone background starts from boot without an overlay exemption, and the Python stack cannot run inside the app process. Termux + `termux-wake-lock` is the only root-free way to keep the backend genuinely resident; the app talks to it over `127.0.0.1`, so nothing changes when Android restarts either side.
