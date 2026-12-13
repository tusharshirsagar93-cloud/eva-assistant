"""Hardware inspection and GGUF model tier selection for local inference."""

from __future__ import annotations

import os
import platform
import shutil
from dataclasses import dataclass
from pathlib import Path
from typing import Any


@dataclass(frozen=True)
class HardwareProfile:
    arch: str
    cpu_cores: int
    total_ram_gb: float
    available_ram_gb: float
    free_storage_gb: float
    recommended_tier: str
    recommended_models: list[str]
    max_gguf_size_gb: float


def _read_meminfo_gb() -> tuple[float, float]:
    meminfo = Path("/proc/meminfo")
    if meminfo.exists():
        total_kb = 0
        avail_kb = 0
        for line in meminfo.read_text(encoding="utf-8", errors="ignore").splitlines():
            if line.startswith("MemTotal:"):
                total_kb = int(line.split()[1])
            elif line.startswith("MemAvailable:"):
                avail_kb = int(line.split()[1])
        if total_kb > 0:
            return round(total_kb / (1024 * 1024), 2), round(avail_kb / (1024 * 1024), 2)
    try:
        pages = os.sysconf("SC_PHYS_PAGES")
        page_size = os.sysconf("SC_PAGE_SIZE")
        total = round((pages * page_size) / (1024**3), 2)
        return total, round(total * 0.45, 2)
    except Exception:
        return 4.0, 1.8


def inspect_hardware(data_dir: Path, override_total_ram_gb: float | None = None) -> HardwareProfile:
    total_ram, avail_ram = _read_meminfo_gb()
    if override_total_ram_gb is not None:
        total_ram = override_total_ram_gb
        avail_ram = round(override_total_ram_gb * 0.45, 2)

    disk = shutil.disk_usage(str(data_dir))
    free_storage = round(disk.free / (1024**3), 2)
    cores = os.cpu_count() or 4
    arch = platform.machine() or "unknown"

    if total_ram < 4.5:
        tier = "mobile_lite"
        max_gguf = 0.6
        models = ["qwen2.5-0.5b-instruct-q4_k_m"]
    elif total_ram <= 9.5:
        tier = "mobile_balanced"
        max_gguf = 2.2
        models = [
            "qwen2.5-1.5b-instruct-q4_k_m",
            "llama-3.2-1b-instruct-q4_k_m",
            "qwen2.5-3b-instruct-q4_k_m",
        ]
    else:
        tier = "desktop_pro"
        max_gguf = 5.5
        models = [
            "qwen2.5-7b-instruct-q4_k_m",
            "llama-3.1-8b-instruct-q4_k_m",
            "qwen2.5-3b-instruct-q4_k_m",
        ]

    return HardwareProfile(
        arch=arch,
        cpu_cores=cores,
        total_ram_gb=total_ram,
        available_ram_gb=avail_ram,
        free_storage_gb=free_storage,
        recommended_tier=tier,
        recommended_models=models,
        max_gguf_size_gb=max_gguf,
    )


def list_installed_gguf_models(models_dir: Path) -> list[dict[str, Any]]:
    if not models_dir.exists():
        return []
    found: list[dict[str, Any]] = []
    for path in sorted(models_dir.glob("*.gguf")):
        found.append(
            {
                "name": path.stem,
                "filename": path.name,
                "size_mb": round(path.stat().st_size / (1024 * 1024), 1),
            }
        )
    return found


def find_llama_binary(binary_name: str = "llama-cli") -> str | None:
    which_hit = shutil.which(binary_name)
    if which_hit:
        return which_hit
    home = Path.home()
    candidates = [
        home / "llama.cpp" / "build" / "bin" / binary_name,
        home / "llama.cpp" / binary_name,
    ]
    for c in candidates:
        if c.exists() and os.access(c, os.X_OK):
            return str(c)
    return None


def resolve_gguf_model_path(models_dir: Path, preferred_name: str | None = None) -> Path | None:
    if not models_dir.exists():
        return None
    ggufs = sorted(models_dir.glob("*.gguf"))
    if not ggufs:
        return None
    if preferred_name:
        low = preferred_name.lower()
        for path in ggufs:
            if low in path.stem.lower() or low == path.name.lower():
                return path
    return ggufs[0]


def recommended_download_info(tier: str) -> dict[str, str]:
    if tier == "mobile_lite":
        filename = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
        url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
    elif tier == "desktop_pro":
        filename = "qwen2.5-3b-instruct-q4_k_m.gguf"
        url = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf"
    else:
        filename = "qwen2.5-1.5b-instruct-q4_k_m.gguf"
        url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"
    return {
        "filename": filename,
        "url": url,
        "termux_command": f'mkdir -p models && curl -L "{url}" -o "models/{filename}"',
    }
