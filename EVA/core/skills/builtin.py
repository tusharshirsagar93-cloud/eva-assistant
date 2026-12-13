"""Built-in EVA skills (zero-key weather, time, isolated notes/reminders, safe Android directives)."""

from __future__ import annotations

from datetime import datetime
from typing import Any

import httpx

from backend.memory.service import MemoryService
from core.commands.registry import CommandRegistry, CommandSpec


def register_builtin_skills(registry: CommandRegistry, memory_service: MemoryService) -> None:
    def handle_time_now(user_id: str, args: dict[str, Any]) -> dict[str, Any]:
        now = datetime.now()
        return {"time": now.strftime("%I:%M %p"), "date": now.strftime("%d %b %Y")}

    def handle_weather_lookup(user_id: str, args: dict[str, Any]) -> dict[str, Any]:
        city = str(args.get("city", "")).strip() or "Vadodara"
        try:
            with httpx.Client(timeout=8.0) as client:
                geo = client.get(
                    "https://geocoding-api.open-meteo.com/v1/search",
                    params={"name": city, "count": 1},
                ).json()
                results = geo.get("results") or []
                if not results:
                    return {"city": city, "available": False, "summary": f"Weather location '{city}' not found."}
                lat = results[0]["latitude"]
                lon = results[0]["longitude"]
                resolved_name = results[0].get("name", city)
                wx = client.get(
                    "https://api.open-meteo.com/v1/forecast",
                    params={"latitude": lat, "longitude": lon, "current_weather": "true"},
                ).json()
                cur = wx.get("current_weather", {})
                temp = cur.get("temperature")
                wind = cur.get("windspeed")
                return {
                    "city": resolved_name,
                    "available": True,
                    "temperature_c": temp,
                    "wind_kmh": wind,
                    "summary": f"{resolved_name}: {temp}°C, wind {wind} km/h",
                }
        except Exception as exc:
            return {"city": city, "available": False, "summary": f"Weather unavailable offline ({exc})"}

    def handle_save_note(user_id: str, args: dict[str, Any]) -> dict[str, Any]:
        title = str(args.get("title", "Quick Note")).strip() or "Quick Note"
        content = str(args.get("content", "")).strip()
        if not content:
            raise ValueError("Note content cannot be empty")
        item = memory_service.create_item(user_id=user_id, category="approved_fact", key=title, value=content)
        return {"saved": True, "item_id": item["id"], "title": title}

    def handle_create_reminder(user_id: str, args: dict[str, Any]) -> dict[str, Any]:
        title = str(args.get("title", "")).strip()
        when = str(args.get("when", "today")).strip()
        if not title:
            raise ValueError("Reminder title cannot be empty")
        item = memory_service.create_item(user_id=user_id, category="task_history", key=f"reminder:{title}", value=when)
        return {"saved": True, "item_id": item["id"], "title": title, "when": when}

    def handle_open_app(user_id: str, args: dict[str, Any]) -> dict[str, Any]:
        app_name = str(args.get("app_name", "")).strip()
        if not app_name:
            raise ValueError("app_name is required")
        return {"android_action": "OPEN_APP", "target": app_name}

    def handle_set_alarm(user_id: str, args: dict[str, Any]) -> dict[str, Any]:
        hour = int(args.get("hour", 7))
        minute = int(args.get("minute", 0))
        label = str(args.get("label", "EVA Alarm")).strip() or "EVA Alarm"
        return {"android_action": "SET_ALARM", "hour": hour, "minute": minute, "label": label}

    def handle_send_message(user_id: str, args: dict[str, Any]) -> dict[str, Any]:
        recipient = str(args.get("recipient", "")).strip()
        text = str(args.get("text", "")).strip()
        channel = str(args.get("channel", "whatsapp")).strip()
        if not recipient or not text:
            raise ValueError("recipient and text are required")
        return {
            "android_action": "SEND_MESSAGE",
            "channel": channel,
            "recipient": recipient,
            "text": text,
        }

    def handle_delete_memory(user_id: str, args: dict[str, Any]) -> dict[str, Any]:
        item_id = str(args.get("item_id", "")).strip()
        if not item_id:
            raise ValueError("item_id is required")
        deleted = memory_service.delete_item(user_id=user_id, item_id=item_id)
        return {"deleted": deleted, "item_id": item_id}

    registry.register(CommandSpec("time_now", "Get current local time and date", "safe", False, handle_time_now))
    registry.register(CommandSpec("weather_lookup", "Lookup weather via Open-Meteo (no API key)", "safe", False, handle_weather_lookup))
    registry.register(CommandSpec("save_note", "Save a note into per-user isolated memory", "safe", False, handle_save_note))
    registry.register(CommandSpec("create_reminder", "Save a reminder into per-user task history", "safe", False, handle_create_reminder))
    registry.register(CommandSpec("open_app", "Emit safe Android app launch directive", "safe", False, handle_open_app))
    registry.register(CommandSpec("set_alarm", "Emit safe Android AlarmClock directive", "safe", False, handle_set_alarm))
    registry.register(CommandSpec("send_message", "Send external message (requires explicit confirmation)", "sensitive", True, handle_send_message))
    registry.register(CommandSpec("delete_memory", "Delete user memory item (requires explicit confirmation)", "sensitive", True, handle_delete_memory))
