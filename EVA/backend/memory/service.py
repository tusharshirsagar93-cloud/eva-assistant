"""Per-user isolated memory service across 6 explicit categories."""

from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Any

from backend.database.db import Database
from backend.security.audit import AuditService


MEMORY_CATEGORIES = {
    "personal_pref",
    "conversation",
    "approved_fact",
    "task_history",
    "device_pref",
    "language_pref",
}


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


class MemoryService:
    def __init__(self, db: Database, audit: AuditService) -> None:
        self.db = db
        self.audit = audit

    def create_item(
        self,
        user_id: str,
        category: str,
        key: str,
        value: str,
        source_device_id: str | None = None,
    ) -> dict[str, Any]:
        cat = category.strip().lower()
        if cat not in MEMORY_CATEGORIES:
            raise ValueError(f"Invalid memory category: {cat}. Allowed: {sorted(MEMORY_CATEGORIES)}")
        if not key.strip() or not value.strip():
            raise ValueError("Memory key and value must not be empty")

        item_id = str(uuid.uuid4())
        now = _utc_now()
        with self.db.session() as conn:
            conn.execute(
                """
                INSERT INTO memory_items
                    (id, user_id, category, mem_key, mem_value, source_device_id, is_editable, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?)
                """,
                (item_id, user_id, cat, key.strip(), value.strip(), source_device_id, now, now),
            )
            row = conn.execute(
                "SELECT * FROM memory_items WHERE id = ? AND user_id = ?",
                (item_id, user_id),
            ).fetchone()

        self.audit.log(user_id=user_id, action_type="memory.create", target=f"{cat}:{key.strip()}", status="success", device_id=source_device_id)
        return self._format_row(row)

    def list_items(self, user_id: str, category: str | None = None) -> list[dict[str, Any]]:
        with self.db.session() as conn:
            if category:
                cat = category.strip().lower()
                if cat not in MEMORY_CATEGORIES:
                    raise ValueError(f"Invalid memory category: {cat}")
                rows = conn.execute(
                    "SELECT * FROM memory_items WHERE user_id = ? AND category = ? ORDER BY updated_at DESC",
                    (user_id, cat),
                ).fetchall()
            else:
                rows = conn.execute(
                    "SELECT * FROM memory_items WHERE user_id = ? ORDER BY updated_at DESC",
                    (user_id,),
                ).fetchall()
        return [self._format_row(r) for r in rows]

    def get_item(self, user_id: str, item_id: str) -> dict[str, Any] | None:
        with self.db.session() as conn:
            row = conn.execute(
                "SELECT * FROM memory_items WHERE id = ? AND user_id = ?",
                (item_id, user_id),
            ).fetchone()
        return self._format_row(row) if row else None

    def update_item(self, user_id: str, item_id: str, value: str, key: str | None = None) -> dict[str, Any] | None:
        if not value.strip():
            raise ValueError("Memory value must not be empty")
        existing = self.get_item(user_id, item_id)
        if not existing:
            return None
        new_key = key.strip() if key and key.strip() else existing["key"]
        now = _utc_now()
        with self.db.session() as conn:
            conn.execute(
                """
                UPDATE memory_items
                SET mem_key = ?, mem_value = ?, updated_at = ?
                WHERE id = ? AND user_id = ?
                """,
                (new_key, value.strip(), now, item_id, user_id),
            )
            row = conn.execute(
                "SELECT * FROM memory_items WHERE id = ? AND user_id = ?",
                (item_id, user_id),
            ).fetchone()
        self.audit.log(user_id=user_id, action_type="memory.update", target=item_id, status="success")
        return self._format_row(row)

    def delete_item(self, user_id: str, item_id: str) -> bool:
        with self.db.session() as conn:
            cur = conn.execute(
                "DELETE FROM memory_items WHERE id = ? AND user_id = ?",
                (item_id, user_id),
            )
        deleted = cur.rowcount > 0
        if deleted:
            self.audit.log(user_id=user_id, action_type="memory.delete", target=item_id, status="success")
        return deleted

    @staticmethod
    def _format_row(row: Any) -> dict[str, Any]:
        return {
            "id": row["id"],
            "user_id": row["user_id"],
            "category": row["category"],
            "key": row["mem_key"],
            "value": row["mem_value"],
            "source_device_id": row["source_device_id"],
            "is_editable": bool(row["is_editable"]),
            "created_at": row["created_at"],
            "updated_at": row["updated_at"],
        }
