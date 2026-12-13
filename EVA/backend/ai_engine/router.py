"""Per-user isolated AI routing, conversation persistence, and memory context injection."""

from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Any

from backend.ai_engine.providers import (
    AiGenerationResult,
    GeminiOptionalProvider,
    LocalLlamaProvider,
    OpenAICompatProvider,
    ProviderUnavailableError,
)
from backend.database.db import Database
from backend.memory.service import MemoryService
from backend.security.audit import AuditService
from backend.users.service import UserService


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


class AiRouter:
    def __init__(
        self,
        db: Database,
        user_service: UserService,
        memory_service: MemoryService,
        audit: AuditService,
        local_provider: LocalLlamaProvider | None = None,
        openai_provider: OpenAICompatProvider | None = None,
        gemini_provider: GeminiOptionalProvider | None = None,
    ) -> None:
        self.db = db
        self.user_service = user_service
        self.memory_service = memory_service
        self.audit = audit
        self.local_provider = local_provider or LocalLlamaProvider()
        self.openai_provider = openai_provider or OpenAICompatProvider()
        self.gemini_provider = gemini_provider or GeminiOptionalProvider()

    def list_conversations(self, user_id: str) -> list[dict[str, Any]]:
        with self.db.session() as conn:
            rows = conn.execute(
                """
                SELECT id, user_id, device_id, title, created_at, updated_at
                FROM conversations
                WHERE user_id = ?
                ORDER BY updated_at DESC
                """,
                (user_id,),
            ).fetchall()
        return [dict(r) for r in rows]

    def list_messages(self, user_id: str, conversation_id: str) -> list[dict[str, Any]] | None:
        with self.db.session() as conn:
            conv = conn.execute(
                "SELECT id FROM conversations WHERE id = ? AND user_id = ?",
                (conversation_id, user_id),
            ).fetchone()
            if not conv:
                return None
            rows = conn.execute(
                """
                SELECT id, conversation_id, user_id, role, content, provider_used, created_at
                FROM messages
                WHERE conversation_id = ? AND user_id = ?
                ORDER BY created_at ASC
                """,
                (conversation_id, user_id),
            ).fetchall()
        return [dict(r) for r in rows]

    def chat(
        self,
        user_id: str,
        message: str,
        conversation_id: str | None = None,
        device_id: str | None = None,
        provider_override: str | None = None,
        concise: bool = False,
    ) -> dict[str, Any]:
        clean_msg = message.strip()
        if not clean_msg:
            raise ValueError("Message cannot be empty")

        prefs = self.user_service.get_preferences(user_id)
        if not prefs:
            raise ValueError("User preferences not found")

        conv_id = self._ensure_conversation(user_id, conversation_id, device_id, clean_msg)
        history = self.list_messages(user_id, conv_id) or []
        memories = self.memory_service.list_items(user_id)[:12]

        system_prompt = self._build_system_prompt(
            preferred_language=prefs["preferred_language"],
            memories=memories,
            concise=concise,
        )
        llm_messages: list[dict[str, str]] = [{"role": "system", "content": system_prompt}]
        for item in history[-12:]:
            llm_messages.append({"role": item["role"], "content": item["content"]})
        llm_messages.append({"role": "user", "content": clean_msg})

        chosen_provider = (provider_override or prefs["ai_provider"] or "local").strip().lower()
        # An explicit per-request "local" must never be upgraded to cloud.
        explicit_local = bool(provider_override) and provider_override.strip().lower() == "local"
        result = self._dispatch(
            user_id=user_id,
            provider=chosen_provider,
            model_name=prefs["local_model_name"],
            preferred_language=prefs["preferred_language"],
            allow_cloud_fallback=bool(prefs["allow_cloud_fallback"]) and not explicit_local,
            llm_messages=llm_messages,
            concise=concise,
        )

        now = _utc_now()
        user_msg_id = str(uuid.uuid4())
        asst_msg_id = str(uuid.uuid4())
        with self.db.session() as conn:
            conn.execute(
                """
                INSERT INTO messages (id, conversation_id, user_id, role, content, provider_used, created_at)
                VALUES (?, ?, ?, 'user', ?, ?, ?)
                """,
                (user_msg_id, conv_id, user_id, clean_msg, result.provider_used, now),
            )
            conn.execute(
                """
                INSERT INTO messages (id, conversation_id, user_id, role, content, provider_used, created_at)
                VALUES (?, ?, ?, 'assistant', ?, ?, ?)
                """,
                (asst_msg_id, conv_id, user_id, result.text, result.provider_used, now),
            )
            conn.execute(
                "UPDATE conversations SET updated_at = ? WHERE id = ? AND user_id = ?",
                (now, conv_id, user_id),
            )

        self.audit.log(
            user_id=user_id,
            action_type="ai.chat",
            target=result.provider_used,
            status="success",
            device_id=device_id,
            detail=result.model_used,
        )
        return {
            "conversation_id": conv_id,
            "reply": result.text,
            "provider_used": result.provider_used,
            "model_used": result.model_used,
            "is_offline": result.is_offline,
        }

    def _ensure_conversation(
        self,
        user_id: str,
        conversation_id: str | None,
        device_id: str | None,
        seed_text: str,
    ) -> str:
        if conversation_id:
            with self.db.session() as conn:
                row = conn.execute(
                    "SELECT id FROM conversations WHERE id = ? AND user_id = ?",
                    (conversation_id, user_id),
                ).fetchone()
            if not row:
                raise PermissionError("Conversation not found for this user")
            return conversation_id

        new_id = str(uuid.uuid4())
        now = _utc_now()
        title = seed_text[:48]
        with self.db.session() as conn:
            conn.execute(
                """
                INSERT INTO conversations (id, user_id, device_id, title, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                (new_id, user_id, device_id, title, now, now),
            )
        return new_id

    def _dispatch(
        self,
        *,
        user_id: str,
        provider: str,
        model_name: str,
        preferred_language: str,
        allow_cloud_fallback: bool,
        llm_messages: list[dict[str, str]],
        concise: bool = False,
    ) -> AiGenerationResult:
        if provider == "openai_compat":
            key = self.user_service.get_provider_key(user_id, "openai_compat")
            try:
                return self.openai_provider.generate(llm_messages, model_name, key)
            except ProviderUnavailableError:
                return self.local_provider.generate(llm_messages, model_name, preferred_language, concise=concise)

        if provider == "gemini":
            key = self.user_service.get_provider_key(user_id, "gemini")
            try:
                return self.gemini_provider.generate(llm_messages, "gemini-3.5-flash-lite", key)
            except ProviderUnavailableError:
                return self.local_provider.generate(llm_messages, model_name, preferred_language, concise=concise)

        # Default branch: the device-local model is the base provider.
        # A cloud opt-in must be honoured even when llama-server answers, otherwise
        # a reachable local server shadows cloud forever (the normal on-device case).
        if allow_cloud_fallback:
            openai_key = self.user_service.get_provider_key(user_id, "openai_compat")
            if openai_key:
                try:
                    return self.openai_provider.generate(llm_messages, "llama-3.3-70b-versatile", openai_key)
                except ProviderUnavailableError:
                    pass
            gemini_key = self.user_service.get_provider_key(user_id, "gemini")
            if gemini_key:
                try:
                    return self.gemini_provider.generate(llm_messages, "gemini-3.5-flash-lite", gemini_key)
                except ProviderUnavailableError:
                    pass

        return self.local_provider.generate(llm_messages, model_name, preferred_language, concise=concise)

    @staticmethod
    def _build_system_prompt(preferred_language: str, memories: list[dict[str, Any]], concise: bool = False) -> str:
        lang_hint = {
            "en": "Respond in clear, natural English.",
            "hi": "Respond primarily in natural Hindi.",
            "hinglish": "Respond naturally in Hinglish.",
            "ru": "Respond naturally in fluent conversational Russian.",
        }.get(preferred_language, "Match the user's language automatically (English, Hindi, Hinglish, or Russian).")

        mem_lines = ""
        if memories:
            mem_lines = "\n\nUser-approved isolated memories:\n" + "\n".join(
                f"- [{m['category']}] {m['key']}: {m['value']}" for m in memories
            )

        return (
            "You are EVA (Enhanced Virtual Assistant), a helpful, calm female personal AI assistant. "
            + lang_hint
            + (" Keep your reply to 1-2 short, clear spoken sentences suitable for driving/voice TTS." if concise else "")
            + mem_lines
        )
