"""Automated tests for EVA Ultimate Core Phase 3 (Planner, Skills, Confirmation Gate, Plugins)."""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

from starlette.testclient import TestClient

EVA_ROOT = Path(__file__).resolve().parent.parent
if str(EVA_ROOT) not in sys.path:
    sys.path.insert(0, str(EVA_ROOT))

from backend.api.app import create_app  # noqa: E402
from backend.config import Settings  # noqa: E402


class TestPhase3Core(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp_dir = tempfile.TemporaryDirectory()
        tmp_path = Path(self.tmp_dir.name)
        self.settings = Settings(
            data_dir=tmp_path,
            db_path=tmp_path / "test_phase3.db",
            jwt_secret="test-jwt-secret-key-32-chars-minimum",
            cred_secret="test-cred-secret-key-32-chars-minimum",
        )
        self.app = create_app(self.settings)
        self.client = TestClient(self.app)

    def tearDown(self) -> None:
        self.tmp_dir.cleanup()

    def _register(self, username: str) -> str:
        resp = self.client.post(
            "/auth/register",
            json={"username": username, "password": "StrongPass123!", "display_name": username},
        )
        self.assertEqual(resp.status_code, 201)
        return resp.json()["access_token"]

    def test_multilingual_planner_en_hi_hinglish_ru(self) -> None:
        token = self._register("planner_user")
        headers = {"Authorization": f"Bearer {token}"}

        r_en = self.client.post("/core/plan", headers=headers, json={"query": "What is the weather in Ahmedabad and time?"})
        self.assertEqual(r_en.status_code, 200)
        cmds_en = [s["command"] for s in r_en.json()["steps"]]
        self.assertIn("time_now", cmds_en)
        self.assertIn("weather_lookup", cmds_en)
        wx_step = [s for s in r_en.json()["steps"] if s["command"] == "weather_lookup"][0]
        self.assertEqual(wx_step["args"]["city"], "Ahmedabad")

        r_hi = self.client.post("/core/plan", headers=headers, json={"query": "Subah 6:30 am ka alarm lagao"})
        self.assertEqual(r_hi.status_code, 200)
        alarm_step = r_hi.json()["steps"][0]
        self.assertEqual(alarm_step["command"], "set_alarm")
        self.assertEqual(alarm_step["args"]["hour"], 6)
        self.assertEqual(alarm_step["args"]["minute"], 30)

        r_ru = self.client.post("/core/plan", headers=headers, json={"query": "Открой Telegram"})
        self.assertEqual(r_ru.status_code, 200)
        self.assertEqual(r_ru.json()["steps"][0]["command"], "open_app")
        self.assertEqual(r_ru.json()["steps"][0]["args"]["app_name"], "Telegram")

    def test_confirmation_gate_blocks_sensitive_commands_until_confirmed(self) -> None:
        token = self._register("gate_user")
        headers = {"Authorization": f"Bearer {token}"}

        skills_resp = self.client.get("/core/skills", headers=headers)
        self.assertEqual(skills_resp.status_code, 200)
        names = {s["name"] for s in skills_resp.json()}
        self.assertTrue({"time_now", "weather_lookup", "save_note", "send_message", "delete_memory"}.issubset(names))

        # Unconfirmed sensitive command must be blocked
        blocked = self.client.post(
            "/core/execute",
            headers=headers,
            json={
                "command": "send_message",
                "args": {"recipient": "Albert", "text": "Hello", "channel": "whatsapp"},
                "confirmed": False,
            },
        )
        self.assertEqual(blocked.status_code, 200)
        self.assertEqual(blocked.json()["status"], "confirmation_required")
        self.assertTrue(blocked.json()["requires_confirmation"])

        # Confirmed sensitive command executes and logs confirmed_by_user=True
        executed = self.client.post(
            "/core/execute",
            headers=headers,
            json={
                "command": "send_message",
                "args": {"recipient": "Albert", "text": "Hello", "channel": "whatsapp"},
                "confirmed": True,
            },
        )
        self.assertEqual(executed.status_code, 200)
        self.assertEqual(executed.json()["status"], "executed")
        self.assertEqual(executed.json()["result"]["android_action"], "SEND_MESSAGE")

        audit_resp = self.client.get("/audit", headers=headers)
        self.assertEqual(audit_resp.status_code, 200)
        exec_logs = [row for row in audit_resp.json() if row["action_type"] == "core.execute"]
        self.assertEqual(exec_logs[0]["status"], "executed")
        self.assertEqual(exec_logs[0]["confirmed_by_user"], 1)
        self.assertEqual(exec_logs[1]["status"], "confirmation_required")
        self.assertEqual(exec_logs[1]["confirmed_by_user"], 0)

    def test_save_note_and_delete_memory_user_isolation(self) -> None:
        token_a = self._register("core_alice")
        token_b = self._register("core_bob")
        headers_a = {"Authorization": f"Bearer {token_a}"}
        headers_b = {"Authorization": f"Bearer {token_b}"}

        saved = self.client.post(
            "/core/execute",
            headers=headers_a,
            json={"command": "save_note", "args": {"title": "flight", "content": "DEL to SVO"}},
        )
        self.assertEqual(saved.status_code, 200)
        item_id = saved.json()["result"]["item_id"]

        # Bob cannot delete Alice's memory item even with confirmed=True
        bob_del = self.client.post(
            "/core/execute",
            headers=headers_b,
            json={"command": "delete_memory", "args": {"item_id": item_id}, "confirmed": True},
        )
        self.assertEqual(bob_del.status_code, 200)
        self.assertFalse(bob_del.json()["result"]["deleted"])

        # Alice's item is still intact
        alice_mem = self.client.get("/memory", headers=headers_a)
        self.assertEqual(len(alice_mem.json()), 1)

        # Alice can delete her own item with confirmation
        alice_del = self.client.post(
            "/core/execute",
            headers=headers_a,
            json={"command": "delete_memory", "args": {"item_id": item_id}, "confirmed": True},
        )
        self.assertEqual(alice_del.status_code, 200)
        self.assertTrue(alice_del.json()["result"]["deleted"])

    def test_plugin_permission_allowlist_enforcement(self) -> None:
        token = self._register("plugin_user")
        headers = {"Authorization": f"Bearer {token}"}

        # Allowed permissions succeed
        ok_resp = self.client.post(
            "/core/plugins",
            headers=headers,
            json={
                "name": "daily_briefing",
                "version": "1.0.0",
                "description": "Morning weather and note helper",
                "permissions": ["read_weather", "create_note"],
            },
        )
        self.assertEqual(ok_resp.status_code, 201)
        self.assertEqual(ok_resp.json()["name"], "daily_briefing")

        # Forbidden permissions rejected with 403
        for bad_perm in ("raw_shell", "vehicle_control", "bypass_auth", "cross_user_read"):
            bad_resp = self.client.post(
                "/core/plugins",
                headers=headers,
                json={
                    "name": f"evil_{bad_perm}",
                    "version": "1.0.0",
                    "description": "Unsafe plugin",
                    "permissions": [bad_perm],
                },
            )
            self.assertEqual(bad_resp.status_code, 403)

        listed = self.client.get("/core/plugins", headers=headers)
        self.assertEqual(listed.status_code, 200)
        self.assertEqual([p["name"] for p in listed.json()], ["daily_briefing"])
