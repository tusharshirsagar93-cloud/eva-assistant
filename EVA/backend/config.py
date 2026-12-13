"""Configuration for EVA Ultimate Python Backend."""

from __future__ import annotations

import os
import secrets
from dataclasses import dataclass
from pathlib import Path


def _default_data_dir() -> Path:
    base = Path(os.environ.get("EVA_DATA_DIR", Path(__file__).resolve().parent / "data"))
    base.mkdir(parents=True, exist_ok=True)
    return base


def _load_or_create_secret(data_dir: Path, filename: str, env_var: str) -> str:
    env_val = os.environ.get(env_var, "").strip()
    if env_val:
        return env_val
    secret_file = data_dir / filename
    if secret_file.exists():
        return secret_file.read_text(encoding="utf-8").strip()
    generated = secrets.token_urlsafe(48)
    secret_file.write_text(generated, encoding="utf-8")
    try:
        os.chmod(secret_file, 0o600)
    except OSError:
        pass
    return generated


@dataclass(frozen=True)
class Settings:
    app_name: str = "EVA Ultimate Backend"
    version: str = "1.0.0-phase1"
    data_dir: Path = None  # type: ignore[assignment]
    db_path: Path = None  # type: ignore[assignment]
    jwt_secret: str = ""
    cred_secret: str = ""
    access_token_ttl_seconds: int = 86400 * 7
    default_ai_provider: str = "local"
    host: str = "127.0.0.1"
    port: int = 8765

    @classmethod
    def load(cls) -> "Settings":
        data_dir = _default_data_dir()
        db_override = os.environ.get("EVA_DB_PATH", "").strip()
        db_path = Path(db_override) if db_override else (data_dir / "eva_ultimate.db")
        db_path.parent.mkdir(parents=True, exist_ok=True)
        return cls(
            data_dir=data_dir,
            db_path=db_path,
            jwt_secret=_load_or_create_secret(data_dir, ".jwt_secret", "EVA_JWT_SECRET"),
            cred_secret=_load_or_create_secret(data_dir, ".cred_secret", "EVA_CRED_SECRET"),
            host=os.environ.get("EVA_HOST", "127.0.0.1"),
            port=int(os.environ.get("EVA_PORT", "8765")),
        )
