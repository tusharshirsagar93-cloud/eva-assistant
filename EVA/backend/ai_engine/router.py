"""Per-user isolated AI routing, conversation persistence, and memory context injection."""

from __future__ import annotations

import re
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
        language: str | None = None,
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

        detected_lang = self._detect_user_language(clean_msg, language, prefs["preferred_language"])
        system_prompt = self._build_system_prompt(
            detected_language=detected_lang,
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
            preferred_language=detected_lang,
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
                return self.gemini_provider.generate(llm_messages, "gemini-2.5-flash", key)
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
                    return self.gemini_provider.generate(llm_messages, "gemini-2.5-flash", gemini_key)
                except ProviderUnavailableError:
                    pass

        return self.local_provider.generate(llm_messages, model_name, preferred_language, concise=concise)

    @staticmethod
    def _detect_user_language(clean_msg: str, language_hint: str | None, preferred_language: str) -> str:
        cyrillic = sum(1 for ch in clean_msg if 0x0400 <= ord(ch) <= 0x04FF)
        devanagari = sum(1 for ch in clean_msg if 0x0900 <= ord(ch) <= 0x097F)
        gujarati = sum(1 for ch in clean_msg if 0x0A80 <= ord(ch) <= 0x0AFF)
        tamil = sum(1 for ch in clean_msg if 0x0B80 <= ord(ch) <= 0x0BFF)
        telugu = sum(1 for ch in clean_msg if 0x0C00 <= ord(ch) <= 0x0C7F)
        kannada = sum(1 for ch in clean_msg if 0x0C80 <= ord(ch) <= 0x0CFF)
        malayalam = sum(1 for ch in clean_msg if 0x0D00 <= ord(ch) <= 0x0D7F)
        bengali = sum(1 for ch in clean_msg if 0x0980 <= ord(ch) <= 0x09FF)
        gurmukhi = sum(1 for ch in clean_msg if 0x0A00 <= ord(ch) <= 0x0A7F)
        latin = sum(1 for ch in clean_msg if ("a" <= ch <= "z") or ("A" <= ch <= "Z"))

        max_indic = max(devanagari, gujarati, tamil, telugu, kannada, malayalam, bengali, gurmukhi)
        if cyrillic > 0 and cyrillic >= max_indic and (cyrillic >= 3 or cyrillic >= latin / 2):
            return "ru"
        if gujarati > 0 and gujarati >= max_indic:
            return "gu"
        if tamil > 0 and tamil >= max_indic:
            return "ta"
        if telugu > 0 and telugu >= max_indic:
            return "te"
        if kannada > 0 and kannada >= max_indic:
            return "kn"
        if malayalam > 0 and malayalam >= max_indic:
            return "ml"
        if bengali > 0 and bengali >= max_indic:
            return "bn"
        if gurmukhi > 0 and gurmukhi >= max_indic:
            return "pa"
        if devanagari > 0:
            marathi_markers = ("आहे", "नाही", "तुम्ही", "माझ", "मला", "कसं", "काय", "ळ")
            return "mr" if any(m in clean_msg for m in marathi_markers) else "hi"

        if latin > 0:
            hinglish_words = {
                "kya", "hai", "hain", "karo", "karna", "kardo", "batao", "bata", "kaise", "kaisi",
                "mujhe", "mera", "mere", "meri", "tum", "aap", "nahi", "nahin", "haan", "han",
                "ji", "baje", "lagao", "kholo", "bajao", "chalao", "yaar", "bhai", "abhi", "kaun",
                "kyu", "kyun", "kab", "kahan", "accha", "acha", "theek", "thik", "namaste",
                "subah", "shaam", "raat", "liye", "samay", "gaana", "gana", "rasta", "mein", "me",
                "par", "pe", "se", "ko", "ki", "ka", "ke", "aur", "phir", "aaj", "kal", "kitne",
            }
            tokens = [t for t in re.split(r"[^a-z]+", clean_msg.lower()) if t]
            hits = sum(1 for t in tokens if t in hinglish_words)
            if hits >= 2 or (hits == 1 and len(tokens) <= 5):
                return "hinglish"
            return "en"

        if language_hint and language_hint.strip():
            return language_hint.strip().lower()
        return preferred_language or "auto"

    @staticmethod
    def _build_system_prompt(detected_language: str, memories: list[dict[str, Any]], concise: bool = False) -> str:
        lang_hint = {
            "en": "CRITICAL LANGUAGE RULE: The user wrote in English. Reply strictly in clear, natural English using Latin script.",
            "hi": "CRITICAL LANGUAGE RULE: The user wrote in Hindi (Devanagari). Reply strictly in natural Hindi using Devanagari script.",
            "mr": "CRITICAL LANGUAGE RULE: The user wrote in Marathi (Devanagari). Reply strictly in natural Marathi using Devanagari script.",
            "gu": "CRITICAL LANGUAGE RULE: The user wrote in Gujarati. Reply strictly in natural Gujarati using Gujarati script.",
            "ta": "CRITICAL LANGUAGE RULE: The user wrote in Tamil. Reply strictly in natural Tamil using Tamil script.",
            "te": "CRITICAL LANGUAGE RULE: The user wrote in Telugu. Reply strictly in natural Telugu using Telugu script.",
            "kn": "CRITICAL LANGUAGE RULE: The user wrote in Kannada. Reply strictly in natural Kannada using Kannada script.",
            "ml": "CRITICAL LANGUAGE RULE: The user wrote in Malayalam. Reply strictly in natural Malayalam using Malayalam script.",
            "bn": "CRITICAL LANGUAGE RULE: The user wrote in Bengali. Reply strictly in natural Bengali using Bengali script.",
            "pa": "CRITICAL LANGUAGE RULE: The user wrote in Punjabi. Reply strictly in natural Punjabi using Gurmukhi script.",
            "hinglish": "CRITICAL LANGUAGE RULE: The user wrote in Hinglish (Hindi/English in Latin script). Reply naturally in Hinglish using ONLY Latin/Roman script (never Devanagari).",
            "ru": "CRITICAL LANGUAGE RULE: The user wrote in Russian (Cyrillic). Reply strictly in fluent Russian using Cyrillic script.",
        }.get(
            detected_language,
            "CRITICAL LANGUAGE RULE: Always reply in the EXACT same language and script as the user's message (Cyrillic for Russian, Devanagari for Hindi/Marathi, Latin for English/Hinglish).",
        )

        mem_lines = ""
        if memories:
            mem_lines = "\n\nUser-approved isolated memories:\n" + "\n".join(
                f"- [{m['category']}] {m['key']}: {m['value']}" for m in memories
            )

        return (
            "You are EVA (Enhanced Virtual Assistant), a helpful, calm female personal AI assistant who calls the user 'Boss'. "
            + lang_hint
            + (" Keep your reply to 1-2 short, clear spoken sentences suitable for driving/voice TTS." if concise else "")
            + mem_lines
        )
