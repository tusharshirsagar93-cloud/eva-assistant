"""Sandboxed plugin manifest loader with strict permission allowlist."""

from __future__ import annotations

import json
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any


ALLOWED_PLUGIN_PERMISSIONS = {
    "read_weather",
    "create_note",
    "create_reminder",
    "ui_directive",
    "read_memory_own",
}

FORBIDDEN_PLUGIN_PERMISSIONS = {
    "raw_shell",
    "vehicle_control",
    "bypass_auth",
    "cross_user_read",
}


@dataclass(frozen=True)
class PluginManifest:
    name: str
    version: str
    description: str
    permissions: list[str]
    enabled: bool = True


class PluginSecurityError(Exception):
    pass


class PluginManager:
    def __init__(self, manifests_dir: Path) -> None:
        self.manifests_dir = manifests_dir
        self._plugins: dict[str, PluginManifest] = {}
        self.reload()

    def reload(self) -> None:
        self._plugins.clear()
        if not self.manifests_dir.exists():
            return
        for path in sorted(self.manifests_dir.glob("*.json")):
            data = json.loads(path.read_text(encoding="utf-8"))
            self.register_manifest(data)

    def register_manifest(self, data: dict[str, Any]) -> dict[str, Any]:
        name = str(data.get("name", "")).strip()
        version = str(data.get("version", "1.0.0")).strip()
        description = str(data.get("description", "")).strip()
        perms = [str(p).strip() for p in data.get("permissions", [])]
        if not name:
            raise ValueError("Plugin name is required")
        for p in perms:
            if p in FORBIDDEN_PLUGIN_PERMISSIONS or p not in ALLOWED_PLUGIN_PERMISSIONS:
                raise PluginSecurityError(f"Plugin '{name}' requested disallowed permission: '{p}'")
        manifest = PluginManifest(
            name=name,
            version=version,
            description=description,
            permissions=perms,
            enabled=bool(data.get("enabled", True)),
        )
        self._plugins[name] = manifest
        return asdict(manifest)

    def list_plugins(self) -> list[dict[str, Any]]:
        return [asdict(p) for p in sorted(self._plugins.values(), key=lambda x: x.name)]
