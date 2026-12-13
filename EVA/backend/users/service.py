"""User profiles, preferences, encrypted optional credentials, and multi-device pairing."""

from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Any

from backend.database.db import Database
from backend.security.crypto import decrypt_secret, encrypt_secret


ALLOWED_LANGUAGES = {"auto", "en", "hi", "hinglish", "ru"}
ALLOWED_AI_PROVIDERS = {"local", "openai_compat", "gemini"}
ALLOWED_TTS_PROVIDERS = {"android_female", "fish_audio", "elevenlabs"}
ALLOWED_DEVICE_TYPES = {"phone", "tablet", "android_auto", "aaos", "desktop", "smart_device"}


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


class UserService:
    def __init__(self, db: Database, cred_secret: str) -> None:
        self.db = db
        self.cred_secret = cred_secret

    def get_profile(self, user_id: str) -> dict[str, Any] | None:
        with self.db.session() as conn:
            row = conn.execute(
                """
                SELECT id, username, email, display_name, role, tier, is_guest, created_at
                FROM users
                WHERE id = ?
                """,
                (user_id,),
            ).fetchone()
        if not row:
            return None
        data = dict(row)
        data["is_guest"] = bool(data["is_guest"])
        return data

    def get_preferences(self, user_id: str) -> dict[str, Any] | None:
        with self.db.session() as conn:
            row = conn.execute(
                """
                SELECT user_id, preferred_language, preferred_voice, ai_provider,
                       local_model_name, tts_provider, allow_cloud_fallback, updated_at
                FROM user_preferences
                WHERE user_id = ?
                """,
                (user_id,),
            ).fetchone()
        if not row:
            return None
        data = dict(row)
        data["allow_cloud_fallback"] = bool(data["allow_cloud_fallback"])
        return data

    def update_preferences(
        self,
        user_id: str,
        *,
        preferred_language: str | None = None,
        preferred_voice: str | None = None,
        ai_provider: str | None = None,
        local_model_name: str | None = None,
        tts_provider: str | None = None,
        allow_cloud_fallback: bool | None = None,
    ) -> dict[str, Any]:
        current = self.get_preferences(user_id)
        if not current:
            raise ValueError("Preferences record not found for user")

        lang = preferred_language.lower().strip() if preferred_language else current["preferred_language"]
        if lang not in ALLOWED_LANGUAGES:
            raise ValueError(f"Unsupported language: {lang}")

        provider = ai_provider.lower().strip() if ai_provider else current["ai_provider"]
        if provider not in ALLOWED_AI_PROVIDERS:
            raise ValueError(f"Unsupported AI provider: {provider}")

        tts = tts_provider.lower().strip() if tts_provider else current["tts_provider"]
        if tts not in ALLOWED_TTS_PROVIDERS:
            raise ValueError(f"Unsupported TTS provider: {tts}")

        voice = preferred_voice.strip() if preferred_voice else current["preferred_voice"]
        model = local_model_name.strip() if local_model_name else current["local_model_name"]
        cloud_fb = current["allow_cloud_fallback"] if allow_cloud_fallback is None else allow_cloud_fallback

        now = _utc_now()
        with self.db.session() as conn:
            conn.execute(
                """
                UPDATE user_preferences
                SET preferred_language = ?, preferred_voice = ?, ai_provider = ?,
                    local_model_name = ?, tts_provider = ?, allow_cloud_fallback = ?, updated_at = ?
                WHERE user_id = ?
                """,
                (lang, voice, provider, model, tts, 1 if cloud_fb else 0, now, user_id),
            )
        return self.get_preferences(user_id)  # type: ignore[return-value]

    def register_device(
        self,
        user_id: str,
        device_name: str,
        device_type: str,
        device_fingerprint: str | None = None,
    ) -> dict[str, Any]:
        dtype = device_type.lower().strip()
        if dtype not in ALLOWED_DEVICE_TYPES:
            raise ValueError(f"Unsupported device_type: {dtype}")
        now = _utc_now()
        device_id = str(uuid.uuid4())
        with self.db.session() as conn:
            conn.execute(
                """
                INSERT INTO devices
                    (id, user_id, device_name, device_type, device_fingerprint, is_active, last_seen_at, created_at)
                VALUES (?, ?, ?, ?, ?, 1, ?, ?)
                """,
                (device_id, user_id, device_name.strip(), dtype, device_fingerprint, now, now),
            )
            row = conn.execute("SELECT * FROM devices WHERE id = ? AND user_id = ?", (device_id, user_id)).fetchone()
        data = dict(row)
        data["is_active"] = bool(data["is_active"])
        return data

    def list_devices(self, user_id: str) -> list[dict[str, Any]]:
        with self.db.session() as conn:
            rows = conn.execute(
                "SELECT * FROM devices WHERE user_id = ? ORDER BY created_at DESC",
                (user_id,),
            ).fetchall()
        return [{**dict(r), "is_active": bool(r["is_active"])} for r in rows]

    def remove_device(self, user_id: str, device_id: str) -> bool:
        with self.db.session() as conn:
            cur = conn.execute(
                "DELETE FROM devices WHERE id = ? AND user_id = ?",
                (device_id, user_id),
            )
        return cur.rowcount > 0

    def save_provider_key(self, user_id: str, provider: str, raw_api_key: str) -> None:
        prov = provider.lower().strip()
        if not raw_api_key.strip():
            raise ValueError("API key cannot be blank")
        enc = encrypt_secret(raw_api_key.strip(), self.cred_secret)
        now = _utc_now()
        with self.db.session() as conn:
            conn.execute(
                """
                INSERT INTO user_credentials (id, user_id, provider, encrypted_key, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(user_id, provider) DO UPDATE SET
                    encrypted_key = excluded.encrypted_key,
                    updated_at = excluded.updated_at
                """,
                (str(uuid.uuid4()), user_id, prov, enc, now),
            )

    def get_provider_key(self, user_id: str, provider: str) -> str | None:
        with self.db.session() as conn:
            row = conn.execute(
                "SELECT encrypted_key FROM user_credentials WHERE user_id = ? AND provider = ?",
                (user_id, provider.lower().strip()),
            ).fetchone()
        if not row:
            return None
        return decrypt_secret(row["encrypted_key"], self.cred_secret)
