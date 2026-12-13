"""Per-user security audit logging."""

from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Any

from backend.database.db import Database


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


class AuditService:
    def __init__(self, db: Database) -> None:
        self.db = db

    def log(
        self,
        user_id: str,
        action_type: str,
        target: str,
        status: str,
        confirmed_by_user: bool = False,
        device_id: str | None = None,
        detail: str | None = None,
    ) -> str:
        log_id = str(uuid.uuid4())
        with self.db.session() as conn:
            conn.execute(
                """
                INSERT INTO audit_logs
                    (id, user_id, device_id, action_type, target, confirmed_by_user, status, detail, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    log_id,
                    user_id,
                    device_id,
                    action_type,
                    target,
                    1 if confirmed_by_user else 0,
                    status,
                    detail,
                    _utc_now(),
                ),
            )
        return log_id

    def list_for_user(self, user_id: str, limit: int = 50) -> list[dict[str, Any]]:
        with self.db.session() as conn:
            rows = conn.execute(
                """
                SELECT id, user_id, device_id, action_type, target, confirmed_by_user, status, detail, created_at
                FROM audit_logs
                WHERE user_id = ?
                ORDER BY created_at DESC
                LIMIT ?
                """,
                (user_id, max(1, min(limit, 200))),
            ).fetchall()
        return [
            {
                **dict(r),
                "confirmed_by_user": bool(r["confirmed_by_user"]),
            }
            for r in rows
        ]
