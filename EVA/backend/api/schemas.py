"""Lightweight pure-Python request validation helpers (zero pydantic-core/Rust dependency)."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any


class ValidationError(Exception):
    def __init__(self, detail: str) -> None:
        super().__init__(detail)
        self.detail = detail


def _require_str(data: dict[str, Any], key: str, min_len: int = 1, max_len: int = 2000) -> str:
    val = data.get(key)
    if not isinstance(val, str):
        raise ValidationError(f"Field '{key}' must be a string")
    if len(val) < min_len or len(val) > max_len:
        raise ValidationError(f"Field '{key}' length must be between {min_len} and {max_len}")
    return val


def _optional_str(data: dict[str, Any], key: str, default: str | None = None, max_len: int = 2000) -> str | None:
    val = data.get(key, default)
    if val is None:
        return None
    if not isinstance(val, str):
        raise ValidationError(f"Field '{key}' must be a string")
    if len(val) > max_len:
        raise ValidationError(f"Field '{key}' exceeds max length {max_len}")
    return val


@dataclass(frozen=True)
class RegisterRequest:
    username: str
    password: str
    display_name: str = ""
    email: str | None = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "RegisterRequest":
        return cls(
            username=_require_str(data, "username", 3, 64),
            password=_require_str(data, "password", 8, 128),
            display_name=_optional_str(data, "display_name", "", 80) or "",
            email=_optional_str(data, "email", None, 120),
        )


@dataclass(frozen=True)
class LoginRequest:
    username_or_email: str
    password: str

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "LoginRequest":
        return cls(
            username_or_email=_require_str(data, "username_or_email", 3, 120),
            password=_require_str(data, "password", 1, 128),
        )


@dataclass(frozen=True)
class PreferencesUpdateRequest:
    preferred_language: str | None = None
    preferred_voice: str | None = None
    ai_provider: str | None = None
    local_model_name: str | None = None
    tts_provider: str | None = None
    allow_cloud_fallback: bool | None = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "PreferencesUpdateRequest":
        acf = data.get("allow_cloud_fallback")
        if acf is not None and not isinstance(acf, bool):
            raise ValidationError("Field 'allow_cloud_fallback' must be a boolean")
        return cls(
            preferred_language=_optional_str(data, "preferred_language", None, 32),
            preferred_voice=_optional_str(data, "preferred_voice", None, 64),
            ai_provider=_optional_str(data, "ai_provider", None, 32),
            local_model_name=_optional_str(data, "local_model_name", None, 120),
            tts_provider=_optional_str(data, "tts_provider", None, 32),
            allow_cloud_fallback=acf,
        )


@dataclass(frozen=True)
class ProviderKeyRequest:
    provider: str
    api_key: str

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "ProviderKeyRequest":
        return cls(
            provider=_require_str(data, "provider", 2, 40),
            api_key=_require_str(data, "api_key", 4, 512),
        )


@dataclass(frozen=True)
class DeviceRegisterRequest:
    device_name: str
    device_type: str
    device_fingerprint: str | None = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "DeviceRegisterRequest":
        return cls(
            device_name=_require_str(data, "device_name", 1, 80),
            device_type=_require_str(data, "device_type", 2, 32),
            device_fingerprint=_optional_str(data, "device_fingerprint", None, 128),
        )


@dataclass(frozen=True)
class MemoryCreateRequest:
    category: str
    key: str
    value: str
    source_device_id: str | None = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "MemoryCreateRequest":
        return cls(
            category=_require_str(data, "category", 2, 40),
            key=_require_str(data, "key", 1, 120),
            value=_require_str(data, "value", 1, 2000),
            source_device_id=_optional_str(data, "source_device_id", None, 64),
        )


@dataclass(frozen=True)
class MemoryUpdateRequest:
    value: str
    key: str | None = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "MemoryUpdateRequest":
        return cls(
            key=_optional_str(data, "key", None, 120),
            value=_require_str(data, "value", 1, 2000),
        )


@dataclass(frozen=True)
class ChatRequest:
    message: str
    conversation_id: str | None = None
    device_id: str | None = None
    provider_override: str | None = None
    concise: bool = False
    language: str | None = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "ChatRequest":
        concise = data.get("concise", False)
        if not isinstance(concise, bool):
            raise ValidationError("Field 'concise' must be a boolean")
        return cls(
            message=_require_str(data, "message", 1, 8000),
            conversation_id=_optional_str(data, "conversation_id", None, 64),
            device_id=_optional_str(data, "device_id", None, 64),
            provider_override=_optional_str(data, "provider_override", None, 32),
            concise=concise,
            language=_optional_str(data, "language", None, 32),
        )


@dataclass(frozen=True)
class PlanRequest:
    query: str

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "PlanRequest":
        return cls(query=_require_str(data, "query", 1, 2000))


@dataclass(frozen=True)
class ScreenPlanRequest:
    goal: str

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "ScreenPlanRequest":
        return cls(goal=_require_str(data, "goal", 1, 500))


@dataclass(frozen=True)
class ExecuteCommandRequest:
    command: str
    args: dict[str, Any]
    confirmed: bool = False
    device_id: str | None = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "ExecuteCommandRequest":
        args = data.get("args", {})
        if not isinstance(args, dict):
            raise ValidationError("Field 'args' must be an object")
        confirmed = data.get("confirmed", False)
        if not isinstance(confirmed, bool):
            raise ValidationError("Field 'confirmed' must be a boolean")
        return cls(
            command=_require_str(data, "command", 1, 80),
            args=args,
            confirmed=confirmed,
            device_id=_optional_str(data, "device_id", None, 64),
        )


@dataclass(frozen=True)
class PluginRegisterRequest:
    name: str
    version: str
    description: str
    permissions: list[str]
    enabled: bool = True

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "PluginRegisterRequest":
        perms = data.get("permissions", [])
        if not isinstance(perms, list) or not all(isinstance(p, str) for p in perms):
            raise ValidationError("Field 'permissions' must be a list of strings")
        enabled = data.get("enabled", True)
        if not isinstance(enabled, bool):
            raise ValidationError("Field 'enabled' must be a boolean")
        return cls(
            name=_require_str(data, "name", 1, 80),
            version=_optional_str(data, "version", "1.0.0", 32) or "1.0.0",
            description=_optional_str(data, "description", "", 500) or "",
            permissions=perms,
            enabled=enabled,
        )
