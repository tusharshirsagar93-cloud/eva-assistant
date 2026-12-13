"""Safe command registry with mandatory confirmation gate for sensitive actions."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any, Callable

from backend.security.audit import AuditService


@dataclass(frozen=True)
class CommandSpec:
    name: str
    description: str
    permission_level: str  # "safe" | "sensitive"
    requires_confirmation: bool
    handler: Callable[[str, dict[str, Any]], dict[str, Any]]


class CommandRegistry:
    def __init__(self, audit: AuditService) -> None:
        self.audit = audit
        self._commands: dict[str, CommandSpec] = {}

    def register(self, spec: CommandSpec) -> None:
        self._commands[spec.name] = spec

    def list_commands(self) -> list[dict[str, Any]]:
        return [
            {
                "name": spec.name,
                "description": spec.description,
                "permission_level": spec.permission_level,
                "requires_confirmation": spec.requires_confirmation,
            }
            for spec in sorted(self._commands.values(), key=lambda c: c.name)
        ]

    def execute(
        self,
        *,
        user_id: str,
        command_name: str,
        args: dict[str, Any],
        confirmed: bool = False,
        device_id: str | None = None,
    ) -> dict[str, Any]:
        spec = self._commands.get(command_name)
        if not spec:
            self.audit.log(
                user_id=user_id,
                action_type="core.execute",
                target=command_name,
                status="not_found",
                device_id=device_id,
            )
            raise KeyError(f"Unknown command: {command_name}")

        if spec.requires_confirmation and not confirmed:
            self.audit.log(
                user_id=user_id,
                action_type="core.execute",
                target=command_name,
                status="confirmation_required",
                confirmed_by_user=False,
                device_id=device_id,
            )
            return {
                "status": "confirmation_required",
                "command": command_name,
                "requires_confirmation": True,
                "message": f"Confirmation required before running sensitive action '{command_name}'.",
            }

        result = spec.handler(user_id, args)
        self.audit.log(
            user_id=user_id,
            action_type="core.execute",
            target=command_name,
            status="executed",
            confirmed_by_user=confirmed,
            device_id=device_id,
        )
        return {
            "status": "executed",
            "command": command_name,
            "requires_confirmation": spec.requires_confirmation,
            "result": result,
        }
