"""Multi-user registration, login, isolated Guest mode, and JWT verification."""

from __future__ import annotations

import secrets
import sqlite3
import uuid
from datetime import datetime, timezone
from typing import Any

from backend.database.db import Database
from backend.security.audit import AuditService
from backend.security.crypto import create_jwt, hash_password, verify_jwt, verify_password


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


class AuthError(Exception):
    def __init__(self, message: str, status_code: int = 401) -> None:
        super().__init__(message)
        self.message = message
        self.status_code = status_code


class AuthService:
    def __init__(
        self,
        db: Database,
        audit: AuditService,
        jwt_secret: str,
        token_ttl_seconds: int = 86400 * 7,
    ) -> None:
        self.db = db
        self.audit = audit
        self.jwt_secret = jwt_secret
        self.token_ttl_seconds = token_ttl_seconds

    def register(
        self,
        username: str,
        password: str,
        display_name: str,
        email: str | None = None,
    ) -> dict[str, Any]:
        clean_user = username.strip().lower()
        if len(clean_user) < 3:
            raise AuthError("Username must be at least 3 characters", status_code=400)
        if len(password) < 8:
            raise AuthError("Password must be at least 8 characters", status_code=400)

        user_id = str(uuid.uuid4())
        now = _utc_now()
        pw_hash = hash_password(password)
        clean_email = email.strip().lower() if email and email.strip() else None

        try:
            with self.db.session() as conn:
                conn.execute(
                    """
                    INSERT INTO users (id, username, email, password_hash, display_name, role, tier, is_guest, created_at)
                    VALUES (?, ?, ?, ?, ?, 'user', 'free', 0, ?)
                    """,
                    (user_id, clean_user, clean_email, pw_hash, display_name.strip() or clean_user, now),
                )
                conn.execute(
                    """
                    INSERT INTO user_preferences
                        (user_id, preferred_language, preferred_voice, ai_provider, local_model_name, tts_provider, allow_cloud_fallback, updated_at)
                    VALUES (?, 'auto', 'auto_female', 'local', 'qwen2.5-1.5b-instruct-q4_k_m', 'android_female', 0, ?)
                    """,
                    (user_id, now),
                )
        except sqlite3.IntegrityError as exc:
            raise AuthError("Username or email already exists", status_code=409) from exc

        self.audit.log(user_id=user_id, action_type="auth.register", target=clean_user, status="success")
        token = create_jwt({"sub": user_id, "username": clean_user, "is_guest": False}, self.jwt_secret, self.token_ttl_seconds)
        return {"access_token": token, "token_type": "bearer", "user_id": user_id, "username": clean_user, "is_guest": False}

    def login(self, username_or_email: str, password: str) -> dict[str, Any]:
        ident = username_or_email.strip().lower()
        with self.db.session() as conn:
            row = conn.execute(
                """
                SELECT id, username, password_hash, is_guest
                FROM users
                WHERE username = ? OR email = ?
                """,
                (ident, ident),
            ).fetchone()

        if not row or not verify_password(password, row["password_hash"]):
            raise AuthError("Invalid credentials", status_code=401)

        user_id = row["id"]
        self.audit.log(user_id=user_id, action_type="auth.login", target=row["username"], status="success")
        token = create_jwt(
            {"sub": user_id, "username": row["username"], "is_guest": bool(row["is_guest"])},
            self.jwt_secret,
            self.token_ttl_seconds,
        )
        return {
            "access_token": token,
            "token_type": "bearer",
            "user_id": user_id,
            "username": row["username"],
            "is_guest": bool(row["is_guest"]),
        }

    def create_guest_session(self, display_name: str = "Guest") -> dict[str, Any]:
        guest_id = str(uuid.uuid4())
        guest_username = f"guest_{guest_id[:8]}"
        now = _utc_now()
        pw_hash = hash_password(secrets.token_urlsafe(24))

        with self.db.session() as conn:
            conn.execute(
                """
                INSERT INTO users (id, username, email, password_hash, display_name, role, tier, is_guest, created_at)
                VALUES (?, ?, NULL, ?, ?, 'guest', 'free', 1, ?)
                """,
                (guest_id, guest_username, pw_hash, display_name.strip() or "Guest", now),
            )
            conn.execute(
                """
                INSERT INTO user_preferences
                    (user_id, preferred_language, preferred_voice, ai_provider, local_model_name, tts_provider, allow_cloud_fallback, updated_at)
                VALUES (?, 'auto', 'auto_female', 'local', 'qwen2.5-1.5b-instruct-q4_k_m', 'android_female', 0, ?)
                """,
                (guest_id, now),
            )

        self.audit.log(user_id=guest_id, action_type="auth.guest", target=guest_username, status="success")
        token = create_jwt(
            {"sub": guest_id, "username": guest_username, "is_guest": True},
            self.jwt_secret,
            ttl_seconds=86400,
        )
        return {
            "access_token": token,
            "token_type": "bearer",
            "user_id": guest_id,
            "username": guest_username,
            "is_guest": True,
        }

    def authenticate_token(self, token: str) -> dict[str, Any]:
        payload = verify_jwt(token, self.jwt_secret)
        if not payload or "sub" not in payload:
            raise AuthError("Invalid or expired token", status_code=401)
        user_id = str(payload["sub"])
        with self.db.session() as conn:
            row = conn.execute(
                "SELECT id, username, display_name, role, tier, is_guest FROM users WHERE id = ?",
                (user_id,),
            ).fetchone()
        if not row:
            raise AuthError("User account no longer exists", status_code=401)
        data = dict(row)
        data["is_guest"] = bool(data["is_guest"])
        return data
