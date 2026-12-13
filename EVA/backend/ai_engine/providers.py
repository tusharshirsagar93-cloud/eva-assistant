"""Modular AI providers: Local llama.cpp default (HTTP server + CLI) + optional OpenAI-compatible & Gemini."""

from __future__ import annotations

import os
import subprocess
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Any

import httpx

from backend.ai_engine.hardware import find_llama_binary, resolve_gguf_model_path


@dataclass(frozen=True)
class AiGenerationResult:
    text: str
    provider_used: str
    model_used: str
    is_offline: bool


class ProviderUnavailableError(Exception):
    pass


class LocalLlamaProvider:
    """
    Default zero-key provider.
    1) Talks to a running local llama.cpp server (`llama-server` / Ollama OpenAI endpoint) if reachable.
    2) Falls back to `llama-cli` subprocess if both binary and a `.gguf` model exist locally.
    3) Otherwise provides a deterministic offline fallback response without requiring any API key.
    """

    def __init__(
        self,
        base_url: str | None = None,
        timeout_seconds: float = 25.0,
        models_dir: Path | None = None,
        llama_cli_path: str | None = None,
    ) -> None:
        self.base_url = (base_url or os.environ.get("EVA_LLAMA_URL", "http://127.0.0.1:8080/v1/chat/completions")).strip()
        self.timeout_seconds = timeout_seconds
        self.models_dir = models_dir or (Path(__file__).resolve().parent.parent.parent / "models")
        self.llama_cli_path = llama_cli_path

    def generate(
        self,
        messages: list[dict[str, str]],
        model_name: str,
        preferred_language: str,
        concise: bool = False,
    ) -> AiGenerationResult:
        max_tokens = 140 if concise else 512

        # 1. Try local llama-server HTTP endpoint
        try:
            with httpx.Client(timeout=self.timeout_seconds) as client:
                resp = client.post(
                    self.base_url,
                    json={
                        "model": model_name,
                        "messages": messages,
                        "temperature": 0.6,
                        "max_tokens": max_tokens,
                    },
                )
            if 200 <= resp.status_code < 300:
                data = resp.json()
                text = (
                    data.get("choices", [{}])[0]
                    .get("message", {})
                    .get("content", "")
                    .strip()
                )
                if text:
                    return AiGenerationResult(
                        text=text,
                        provider_used="local",
                        model_used=model_name,
                        is_offline=True,
                    )
        except Exception:
            pass

        # 2. Try local llama-cli subprocess if binary + GGUF model exist
        cli_bin = self.llama_cli_path or find_llama_binary("llama-cli")
        gguf_path = resolve_gguf_model_path(self.models_dir, model_name)
        if cli_bin and gguf_path:
            cli_text = self._run_llama_cli(cli_bin, gguf_path, messages, max_tokens=max_tokens)
            if cli_text:
                return AiGenerationResult(
                    text=cli_text,
                    provider_used="local",
                    model_used=gguf_path.stem,
                    is_offline=True,
                )

        # 3. Deterministic zero-key offline fallback
        last_user = next((m["content"] for m in reversed(messages) if m["role"] == "user"), "")
        return AiGenerationResult(
            text=self._offline_fallback_reply(last_user, preferred_language, concise=concise),
            provider_used="local",
            model_used="local-offline-fallback",
            is_offline=True,
        )

    def _run_llama_cli(
        self,
        cli_bin: str,
        gguf_path: Path,
        messages: list[dict[str, str]],
        max_tokens: int,
    ) -> str | None:
        prompt_lines = []
        for m in messages[-6:]:
            role = m.get("role", "user").upper()
            prompt_lines.append(f"{role}: {m.get('content', '')}")
        prompt_lines.append("ASSISTANT:")
        prompt_text = "\n".join(prompt_lines)

        try:
            proc = subprocess.run(
                [
                    cli_bin,
                    "-m",
                    str(gguf_path),
                    "-p",
                    prompt_text,
                    "-n",
                    str(max_tokens),
                    "--temp",
                    "0.6",
                    "--no-display-prompt",
                ],
                capture_output=True,
                text=True,
                timeout=self.timeout_seconds,
                check=False,
            )
            if proc.returncode == 0 and proc.stdout.strip():
                return proc.stdout.strip()
        except Exception:
            pass
        return None

    @staticmethod
    def _offline_fallback_reply(prompt: str, lang: str, concise: bool = False) -> str:
        low = prompt.lower().strip()
        now_str = datetime.now().strftime("%I:%M %p, %d %b %Y")
        if any(k in low for k in ("time", "samay", "baje", "время", "समय")):
            if lang == "ru":
                return f"Сейчас {now_str}, Босс."
            if lang == "hi":
                return f"अभी समय {now_str} है, बॉस।"
            if lang == "en":
                return f"It's {now_str}, Boss."
            return f"Abhi time {now_str} hai, Boss."
        if any(k in low for k in ("привет", "здравствуй")):
            return "Привет! Я EVA, работаю локально без облачного ключа." if concise else "Привет! Я EVA, работаю локально без облачного ключа. Чем помочь, Босс?"
        if any(k in low for k in ("namaste", "hello", "hi eva", "hey eva", "kaise ho", "kaisi ho", "नमस्ते")):
            if lang == "hi":
                return "नमस्ते बॉस! मैं EVA हूँ, लोकल मोड चालू है।" if concise else "नमस्ते बॉस! मैं EVA हूँ, अभी लोकल ऑफलाइन मोड बिना किसी API की के चालू है। बताइए क्या मदद करूँ?"
            if lang == "en":
                return "Hello Boss! I'm EVA, running locally without any API key." if concise else "Hello Boss! I'm EVA, active in local offline mode without needing any API key. How can I help?"
            return "Hello Boss! Main EVA hoon, local offline mode active hai." if concise else "Hello Boss! Main EVA hoon, abhi local offline mode mein bina kisi API key ke active hoon. Batayein kya madad karoon?"
        if lang == "ru":
            return "Локальная модель GGUF не запущена, EVA в локальном режиме." if concise else "Локальная модель GGUF сейчас не запущена, но локальный режим EVA активен без API-ключа."
        if lang == "hi":
            return "लोकल GGUF मॉडल अभी चालू नहीं है, EVA लोकल फ़ॉलबैक मोड में है।" if concise else "बॉस, लोकल GGUF सर्वर अभी चालू नहीं है, इसलिए EVA सुरक्षित लोकल मोड में काम कर रही है (बिना किसी API key के)।"
        if lang == "mr":
            return "लोकल GGUF सर्व्हर सध्या सुरू नाही, EVA लोकल मोडमध्ये आहे." if concise else "बॉस, लोकल GGUF सर्व्हर सध्या सुरू नाही, पण EVA सुरक्षित लोकल मोडमध्ये सुरू आहे."
        if lang == "gu":
            return "લોકલ GGUF સર્વર અત્યારે ચાલુ નથી, EVA લોકલ મોડમાં છે." if concise else "બોસ, લોકલ GGUF સર્વર અત્યારે ચાલુ નથી, પણ EVA સુરક્ષિત લોકલ મોડમાં ચાલે છે."
        if lang == "ta":
            return "லோக்கல் GGUF சர்வர் தற்போது இயங்கவில்லை, EVA லோக்கல் முறையில் உள்ளது."
        if lang == "te":
            return "లోకల్ GGUF సర్వర్ ప్రస్తుతం రన్ కావడం లేదు, EVA లోకల్ మోడ్‌లో ఉంది."
        if lang == "en":
            return "Local GGUF server isn't running yet; EVA is in safe local mode without needing an API key." if concise else "Boss, the local GGUF server isn't running right now, so EVA is in safe local fallback mode (no Google API key required). Start llama-server for full local AI chat."
        if concise:
            return "EVA local offline mode mein active hai, bina kisi API key ke."
        return (
            "Local GGUF server abhi start nahi hai, isliye EVA safe local fallback mode mein chal rahi hai "
            "(bina kisi Google API key ke). Full local AI chat ke liye llama-server start karein ya optional cloud provider choose karein."
        )


class OpenAICompatProvider:
    """Optional OpenAI-compatible provider (Groq, OpenRouter, Ollama, LM Studio, DeepSeek)."""

    def __init__(self, endpoint_url: str | None = None, timeout_seconds: float = 30.0) -> None:
        self.endpoint_url = (
            endpoint_url or os.environ.get("EVA_OPENAI_COMPAT_URL", "https://api.groq.com/openai/v1/chat/completions")
        ).strip()
        self.timeout_seconds = timeout_seconds

    def generate(
        self,
        messages: list[dict[str, str]],
        model_name: str,
        api_key: str | None,
    ) -> AiGenerationResult:
        headers = {"Content-Type": "application/json"}
        if api_key and api_key.strip():
            headers["Authorization"] = f"Bearer {api_key.strip()}"

        try:
            with httpx.Client(timeout=self.timeout_seconds) as client:
                resp = client.post(
                    self.endpoint_url,
                    headers=headers,
                    json={
                        "model": model_name or "llama-3.3-70b-versatile",
                        "messages": messages,
                        "temperature": 0.6,
                    },
                )
        except Exception as exc:
            raise ProviderUnavailableError(f"OpenAI-compatible request failed: {exc}") from exc

        if resp.status_code >= 400:
            raise ProviderUnavailableError(f"OpenAI-compatible HTTP {resp.status_code}: {resp.text[:240]}")

        data = resp.json()
        text = data.get("choices", [{}])[0].get("message", {}).get("content", "").strip()
        if not text:
            raise ProviderUnavailableError("OpenAI-compatible provider returned empty response")

        return AiGenerationResult(
            text=text,
            provider_used="openai_compat",
            model_used=model_name or "openai-compat",
            is_offline=False,
        )


class GeminiOptionalProvider:
    """Optional Gemini REST provider — only used when explicitly enabled by user with their own key."""

    def __init__(self, timeout_seconds: float = 30.0) -> None:
        self.timeout_seconds = timeout_seconds

    def generate(
        self,
        messages: list[dict[str, str]],
        model_name: str,
        api_key: str | None,
    ) -> AiGenerationResult:
        if not api_key or not api_key.strip():
            raise ProviderUnavailableError("Gemini key not configured for this user")

        target_model = model_name or "gemini-2.5-flash"
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{target_model}:generateContent?key={api_key.strip()}"

        system_text = "\n".join(m["content"] for m in messages if m["role"] == "system").strip()
        contents: list[dict[str, Any]] = []
        for m in messages:
            if m["role"] == "system":
                continue
            role = "model" if m["role"] == "assistant" else "user"
            contents.append({"role": role, "parts": [{"text": m["content"]}]})

        payload: dict[str, Any] = {"contents": contents}
        if system_text:
            payload["systemInstruction"] = {"parts": [{"text": system_text}]}

        try:
            with httpx.Client(timeout=self.timeout_seconds) as client:
                resp = client.post(url, json=payload)
        except Exception as exc:
            raise ProviderUnavailableError(f"Gemini request failed: {exc}") from exc

        if resp.status_code >= 400:
            raise ProviderUnavailableError(f"Gemini HTTP {resp.status_code}: {resp.text[:240]}")

        data = resp.json()
        candidates = data.get("candidates", [])
        parts = candidates[0].get("content", {}).get("parts", []) if candidates else []
        text = "".join(p.get("text", "") for p in parts).strip()
        if not text:
            raise ProviderUnavailableError("Gemini returned empty response")

        return AiGenerationResult(
            text=text,
            provider_used="gemini",
            model_used=target_model,
            is_offline=False,
        )
