"""Pure-Python Starlette ASGI application for EVA Ultimate Backend."""

from __future__ import annotations

from dataclasses import asdict
from pathlib import Path
from typing import Any

from starlette.applications import Starlette
from starlette.requests import Request
from starlette.responses import JSONResponse
from starlette.routing import Route

from backend.ai_engine.hardware import find_llama_binary, inspect_hardware, list_installed_gguf_models, recommended_download_info
from backend.ai_engine.router import AiRouter
from backend.api.schemas import (
    ChatRequest,
    DeviceRegisterRequest,
    ExecuteCommandRequest,
    LoginRequest,
    MemoryCreateRequest,
    MemoryUpdateRequest,
    PlanRequest,
    PluginRegisterRequest,
    PreferencesUpdateRequest,
    ProviderKeyRequest,
    RegisterRequest,
    ScreenPlanRequest,
    ValidationError,
)
from backend.authentication.service import AuthError, AuthService
from backend.config import Settings
from backend.database.db import Database
from backend.memory.service import MemoryService
from backend.security.audit import AuditService
from backend.users.service import UserService
from core.commands.registry import CommandRegistry
from core.planner.planner import TaskPlanner
from core.plugins.loader import PluginManager, PluginSecurityError
from core.skills.builtin import register_builtin_skills


def _err(status_code: int, detail: str) -> JSONResponse:
    return JSONResponse({"detail": detail}, status_code=status_code)


async def _read_json(request: Request) -> dict[str, Any]:
    try:
        data = await request.json()
    except Exception as exc:
        raise ValidationError("Invalid JSON body") from exc
    if not isinstance(data, dict):
        raise ValidationError("JSON body must be an object")
    return data


def create_app(settings: Settings | None = None) -> Starlette:
    cfg = settings or Settings.load()
    db = Database(cfg.db_path)
    audit = AuditService(db)
    auth_service = AuthService(db, audit, cfg.jwt_secret, cfg.access_token_ttl_seconds)
    user_service = UserService(db, cfg.cred_secret)
    memory_service = MemoryService(db, audit)
    ai_router = AiRouter(db, user_service, memory_service, audit)

    command_registry = CommandRegistry(audit)
    register_builtin_skills(command_registry, memory_service)
    task_planner = TaskPlanner()
    manifests_dir = Path(__file__).resolve().parent.parent.parent / "core" / "plugins" / "manifests"
    plugin_manager = PluginManager(manifests_dir)

    def _current_user(request: Request) -> dict[str, Any]:
        auth_header = request.headers.get("authorization")
        if not auth_header or not auth_header.lower().startswith("bearer "):
            raise AuthError("Missing bearer token", status_code=401)
        token = auth_header.split(" ", 1)[1].strip()
        return auth_service.authenticate_token(token)

    async def health(request: Request) -> JSONResponse:
        return JSONResponse(
            {
                "status": "ok",
                "service": cfg.app_name,
                "version": cfg.version,
                "default_ai_provider": cfg.default_ai_provider,
                "google_api_key_required": False,
            }
        )

    async def register(request: Request) -> JSONResponse:
        try:
            body = RegisterRequest.from_dict(await _read_json(request))
            res = auth_service.register(
                username=body.username,
                password=body.password,
                display_name=body.display_name,
                email=body.email,
            )
            return JSONResponse(res, status_code=201)
        except ValidationError as exc:
            return _err(422, exc.detail)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)

    async def login(request: Request) -> JSONResponse:
        try:
            body = LoginRequest.from_dict(await _read_json(request))
            res = auth_service.login(body.username_or_email, body.password)
            return JSONResponse(res)
        except ValidationError as exc:
            return _err(422, exc.detail)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)

    async def guest(request: Request) -> JSONResponse:
        display_name = "Guest"
        try:
            raw = await request.body()
            if raw.strip():
                data = await request.json()
                if isinstance(data, dict) and isinstance(data.get("display_name"), str):
                    display_name = data["display_name"][:80]
        except Exception:
            pass
        return JSONResponse(auth_service.create_guest_session(display_name=display_name), status_code=201)

    async def get_me(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        profile = user_service.get_profile(user["id"])
        return JSONResponse(profile) if profile else _err(404, "Profile not found")

    async def preferences_endpoint(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        if request.method == "GET":
            prefs = user_service.get_preferences(user["id"])
            return JSONResponse(prefs) if prefs else _err(404, "Preferences not found")
        try:
            body = PreferencesUpdateRequest.from_dict(await _read_json(request))
            updated = user_service.update_preferences(
                user["id"],
                preferred_language=body.preferred_language,
                preferred_voice=body.preferred_voice,
                ai_provider=body.ai_provider,
                local_model_name=body.local_model_name,
                tts_provider=body.tts_provider,
                allow_cloud_fallback=body.allow_cloud_fallback,
            )
            audit.log(user_id=user["id"], action_type="preferences.update", target="user_preferences", status="success")
            return JSONResponse(updated)
        except ValidationError as exc:
            return _err(422, exc.detail)
        except ValueError as exc:
            return _err(400, str(exc))

    async def save_credential(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
            body = ProviderKeyRequest.from_dict(await _read_json(request))
            user_service.save_provider_key(user["id"], body.provider, body.api_key)
            audit.log(user_id=user["id"], action_type="credentials.save", target=body.provider.lower(), status="success")
            return JSONResponse({"status": "saved", "provider": body.provider.lower()}, status_code=201)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        except ValidationError as exc:
            return _err(422, exc.detail)
        except ValueError as exc:
            return _err(400, str(exc))

    async def devices_collection(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        if request.method == "GET":
            return JSONResponse(user_service.list_devices(user["id"]))
        try:
            body = DeviceRegisterRequest.from_dict(await _read_json(request))
            device = user_service.register_device(
                user_id=user["id"],
                device_name=body.device_name,
                device_type=body.device_type,
                device_fingerprint=body.device_fingerprint,
            )
            audit.log(
                user_id=user["id"],
                action_type="device.register",
                target=device["device_name"],
                status="success",
                device_id=device["id"],
            )
            return JSONResponse(device, status_code=201)
        except ValidationError as exc:
            return _err(422, exc.detail)
        except ValueError as exc:
            return _err(400, str(exc))

    async def delete_device(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        device_id = request.path_params["device_id"]
        removed = user_service.remove_device(user["id"], device_id)
        if not removed:
            return _err(404, "Device not found")
        audit.log(user_id=user["id"], action_type="device.remove", target=device_id, status="success")
        return JSONResponse({"deleted": True})

    async def memory_collection(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        if request.method == "GET":
            category = request.query_params.get("category")
            try:
                return JSONResponse(memory_service.list_items(user["id"], category=category))
            except ValueError as exc:
                return _err(400, str(exc))
        try:
            body = MemoryCreateRequest.from_dict(await _read_json(request))
            item = memory_service.create_item(
                user_id=user["id"],
                category=body.category,
                key=body.key,
                value=body.value,
                source_device_id=body.source_device_id,
            )
            return JSONResponse(item, status_code=201)
        except ValidationError as exc:
            return _err(422, exc.detail)
        except ValueError as exc:
            return _err(400, str(exc))

    async def memory_item(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        item_id = request.path_params["item_id"]
        if request.method == "GET":
            item = memory_service.get_item(user["id"], item_id)
            return JSONResponse(item) if item else _err(404, "Memory item not found")
        if request.method == "PATCH":
            try:
                body = MemoryUpdateRequest.from_dict(await _read_json(request))
                updated = memory_service.update_item(user["id"], item_id, value=body.value, key=body.key)
                return JSONResponse(updated) if updated else _err(404, "Memory item not found")
            except ValidationError as exc:
                return _err(422, exc.detail)
            except ValueError as exc:
                return _err(400, str(exc))
        deleted = memory_service.delete_item(user["id"], item_id)
        return JSONResponse({"deleted": True}) if deleted else _err(404, "Memory item not found")

    async def list_audit_logs(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        try:
            limit = int(request.query_params.get("limit", "50"))
        except ValueError:
            limit = 50
        return JSONResponse(audit.list_for_user(user["id"], limit=limit))

    async def ai_hardware(request: Request) -> JSONResponse:
        try:
            _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        hw = inspect_hardware(cfg.data_dir)
        models_dir = Path(__file__).resolve().parent.parent.parent / "models"
        return JSONResponse(
            {
                **asdict(hw),
                "installed_gguf_models": list_installed_gguf_models(models_dir),
                "llama_binary": find_llama_binary("llama-server") or find_llama_binary("llama-cli"),
                "gguf_setup": recommended_download_info(hw.recommended_tier),
            }
        )

    async def ai_chat(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
            body = ChatRequest.from_dict(await _read_json(request))
            res = ai_router.chat(
                user_id=user["id"],
                message=body.message,
                conversation_id=body.conversation_id,
                device_id=body.device_id,
                provider_override=body.provider_override,
                concise=body.concise,
                language=body.language,
            )
            return JSONResponse(res)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        except ValidationError as exc:
            return _err(422, exc.detail)
        except PermissionError as exc:
            return _err(404, str(exc))
        except ValueError as exc:
            return _err(400, str(exc))

    async def list_conversations(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        return JSONResponse(ai_router.list_conversations(user["id"]))

    async def list_conversation_messages(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        conv_id = request.path_params["conversation_id"]
        msgs = ai_router.list_messages(user["id"], conv_id)
        return JSONResponse(msgs) if msgs is not None else _err(404, "Conversation not found")

    async def core_plan(request: Request) -> JSONResponse:
        try:
            _current_user(request)
            body = PlanRequest.from_dict(await _read_json(request))
            steps = task_planner.plan(body.query)
            return JSONResponse({"query": body.query, "steps": steps})
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        except ValidationError as exc:
            return _err(422, exc.detail)

    async def core_screen_plan(request: Request) -> JSONResponse:
        """Deterministic multi-step screen plan for the Android accessibility agent."""
        try:
            _current_user(request)
            body = ScreenPlanRequest.from_dict(await _read_json(request))
            steps = task_planner.screen_plan(body.goal)
            return JSONResponse({"goal": body.goal, "steps": steps})
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        except ValidationError as exc:
            return _err(422, exc.detail)

    async def core_skills(request: Request) -> JSONResponse:
        try:
            _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        return JSONResponse(command_registry.list_commands())

    async def core_execute(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
            body = ExecuteCommandRequest.from_dict(await _read_json(request))
            res = command_registry.execute(
                user_id=user["id"],
                command_name=body.command,
                args=body.args,
                confirmed=body.confirmed,
                device_id=body.device_id,
            )
            return JSONResponse(res)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        except ValidationError as exc:
            return _err(422, exc.detail)
        except KeyError as exc:
            return _err(404, str(exc))
        except ValueError as exc:
            return _err(400, str(exc))

    async def core_plugins(request: Request) -> JSONResponse:
        try:
            user = _current_user(request)
        except AuthError as exc:
            return _err(exc.status_code, exc.message)
        if request.method == "GET":
            return JSONResponse(plugin_manager.list_plugins())
        try:
            body = PluginRegisterRequest.from_dict(await _read_json(request))
            manifest = plugin_manager.register_manifest(
                {
                    "name": body.name,
                    "version": body.version,
                    "description": body.description,
                    "permissions": body.permissions,
                    "enabled": body.enabled,
                }
            )
            audit.log(user_id=user["id"], action_type="plugin.register", target=body.name, status="success")
            return JSONResponse(manifest, status_code=201)
        except ValidationError as exc:
            return _err(422, exc.detail)
        except PluginSecurityError as exc:
            return _err(403, str(exc))
        except ValueError as exc:
            return _err(400, str(exc))

    routes = [
        Route("/health", health, methods=["GET"]),
        Route("/ai/hardware", ai_hardware, methods=["GET"]),
        Route("/ai/chat", ai_chat, methods=["POST"]),
        Route("/conversations", list_conversations, methods=["GET"]),
        Route("/conversations/{conversation_id}/messages", list_conversation_messages, methods=["GET"]),
        Route("/core/plan", core_plan, methods=["POST"]),
        Route("/core/screen-plan", core_screen_plan, methods=["POST"]),
        Route("/core/skills", core_skills, methods=["GET"]),
        Route("/core/execute", core_execute, methods=["POST"]),
        Route("/core/plugins", core_plugins, methods=["GET", "POST"]),
        Route("/auth/register", register, methods=["POST"]),
        Route("/auth/login", login, methods=["POST"]),
        Route("/auth/guest", guest, methods=["POST"]),
        Route("/users/me", get_me, methods=["GET"]),
        Route("/users/me/preferences", preferences_endpoint, methods=["GET", "PATCH"]),
        Route("/users/me/credentials", save_credential, methods=["POST"]),
        Route("/devices", devices_collection, methods=["GET", "POST"]),
        Route("/devices/{device_id}", delete_device, methods=["DELETE"]),
        Route("/memory", memory_collection, methods=["GET", "POST"]),
        Route("/memory/{item_id}", memory_item, methods=["GET", "PATCH", "DELETE"]),
        Route("/audit", list_audit_logs, methods=["GET"]),
    ]
    app = Starlette(routes=routes)
    app.state.ai_router = ai_router
    app.state.command_registry = command_registry
    app.state.task_planner = task_planner
    app.state.plugin_manager = plugin_manager
    return app
