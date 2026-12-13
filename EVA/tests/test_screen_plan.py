"""Tests for the deterministic multi-step screen planner used by the Android accessibility agent."""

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
from core.planner.planner import TaskPlanner  # noqa: E402


class TestScreenPlanner(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp_dir = tempfile.TemporaryDirectory()
        tmp_path = Path(self.tmp_dir.name)
        self.settings = Settings(
            data_dir=tmp_path,
            db_path=tmp_path / "test_screen_plan.db",
            jwt_secret="test-jwt-secret-key-32-chars-minimum",
            cred_secret="test-cred-secret-key-32-chars-minimum",
        )
        self.client = TestClient(create_app(self.settings))
        self.planner = TaskPlanner()

    def tearDown(self) -> None:
        self.tmp_dir.cleanup()

    def test_search_chain_opens_types_and_submits(self) -> None:
        steps = self.planner.screen_plan("open youtube and search lofi songs")
        types = [s["type"] for s in steps]
        self.assertEqual(types, ["OPEN_URL", "WAIT"])
        self.assertEqual(steps[0]["url"], "https://www.youtube.com/results?search_query=lofi+songs")

    def test_browser_site_detection(self) -> None:
        steps = self.planner.screen_plan("chrome me amazon search shoes")
        self.assertEqual(steps[0]["type"], "OPEN_URL")
        self.assertEqual(steps[0]["url"], "https://www.amazon.in/s?k=shoes")
        self.assertEqual(steps[0]["browser_package"], "com.android.chrome")

    def test_tap_chain_only_when_explicit(self) -> None:
        steps = self.planner.screen_plan("open settings and tap Bluetooth")
        self.assertEqual([s["type"] for s in steps], ["OPEN_APP", "WAIT", "WAIT_FOR_TEXT", "TAP_TEXT"])

    def test_ambiguous_goal_returns_no_steps(self) -> None:
        for goal in ("what is the capital of france", "alarm 8:30 baje ka lagao", "open instagram"):
            self.assertEqual(self.planner.screen_plan(goal), [], goal)

    def test_endpoint_requires_auth_and_returns_steps(self) -> None:
        resp = self.client.post("/core/screen-plan", json={"goal": "open youtube and search lofi"})
        self.assertEqual(resp.status_code, 401)

        token = self._register("screen_user")
        resp = self.client.post(
            "/core/screen-plan",
            json={"goal": "open youtube and search lofi"},
            headers={"Authorization": f"Bearer {token}"},
        )
        self.assertEqual(resp.status_code, 200)
        body = resp.json()
        self.assertEqual(body["goal"], "open youtube and search lofi")
        self.assertEqual(body["steps"][0]["type"], "OPEN_URL")
        self.assertIn("search_query=lofi", body["steps"][0]["url"])

    def _register(self, username: str) -> str:
        resp = self.client.post(
            "/auth/register",
            json={"username": username, "password": "StrongPass123!", "display_name": username},
        )
        self.assertEqual(resp.status_code, 201)
        return resp.json()["access_token"]


if __name__ == "__main__":
    unittest.main()
