"""Automated tests for EVA Ultimate Backend Phase 2 (AI Engine & Conversation Isolation)."""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

from starlette.testclient import TestClient

EVA_ROOT = Path(__file__).resolve().parent.parent
if str(EVA_ROOT) not in sys.path:
    sys.path.insert(0, str(EVA_ROOT))

from backend.ai_engine.hardware import inspect_hardware  # noqa: E402
from backend.ai_engine.providers import AiGenerationResult  # noqa: E402
from backend.api.app import create_app  # noqa: E402
from backend.config import Settings  # noqa: E402


class _FakeCloudProvider:
    def __init__(self) -> None:
        self.calls = 0

    def generate(self, messages, model_name, api_key):  # noqa: ANN001, ANN201
        self.calls += 1
        return AiGenerationResult(
            text=f"Cloud reply using {model_name}",
            provider_used="openai_compat",
            model_used=model_name or "llama-3.3-70b-versatile",
            is_offline=False,
        )


class TestPhase2AiEngine(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp_dir = tempfile.TemporaryDirectory()
        tmp_path = Path(self.tmp_dir.name)
        self.settings = Settings(
            data_dir=tmp_path,
            db_path=tmp_path / "test_phase2.db",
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

    def test_hardware_tier_for_vivo_y58_8gb_ram(self) -> None:
        hw = inspect_hardware(self.settings.data_dir, override_total_ram_gb=7.3)
        self.assertEqual(hw.recommended_tier, "mobile_balanced")
        self.assertLessEqual(hw.max_gguf_size_gb, 2.5)
        self.assertIn("qwen2.5-1.5b-instruct-q4_k_m", hw.recommended_models)

        token = self._register("hw_user")
        resp = self.client.get("/ai/hardware", headers={"Authorization": f"Bearer {token}"})
        self.assertEqual(resp.status_code, 200)
        self.assertIn("recommended_models", resp.json())

    def test_local_default_chat_without_google_key_and_no_unrequested_cloud(self) -> None:
        fake_cloud = _FakeCloudProvider()
        self.app.state.ai_router.openai_provider = fake_cloud

        token = self._register("local_user")
        # Save an optional openai_compat key, but keep allow_cloud_fallback=False (default)
        self.client.post(
            "/users/me/credentials",
            headers={"Authorization": f"Bearer {token}"},
            json={"provider": "openai_compat", "api_key": "gsk_test_optional_key"},
        )

        chat_resp = self.client.post(
            "/ai/chat",
            headers={"Authorization": f"Bearer {token}"},
            json={"message": "Hello EVA, time kya hai?"},
        )
        self.assertEqual(chat_resp.status_code, 200, chat_resp.text)
        body = chat_resp.json()
        self.assertEqual(body["provider_used"], "local")
        self.assertTrue(body["is_offline"])
        self.assertEqual(fake_cloud.calls, 0)

        # Now explicitly enable cloud fallback and verify opt-in works
        self.client.patch(
            "/users/me/preferences",
            headers={"Authorization": f"Bearer {token}"},
            json={"allow_cloud_fallback": True},
        )
        chat_resp2 = self.client.post(
            "/ai/chat",
            headers={"Authorization": f"Bearer {token}"},
            json={"message": "Explain quantum computing", "conversation_id": body["conversation_id"]},
        )
        self.assertEqual(chat_resp2.status_code, 200)
        self.assertEqual(chat_resp2.json()["provider_used"], "openai_compat")
        self.assertEqual(fake_cloud.calls, 1)

    def test_strict_conversation_isolation_between_users(self) -> None:
        token_a = self._register("conv_alpha")
        token_b = self._register("conv_beta")

        r = self.client.post(
            "/ai/chat",
            headers={"Authorization": f"Bearer {token_a}"},
            json={"message": "Namaste EVA"},
        )
        self.assertEqual(r.status_code, 200)
        conv_id = r.json()["conversation_id"]

        # User A sees conversation & 2 messages
        convs_a = self.client.get("/conversations", headers={"Authorization": f"Bearer {token_a}"}).json()
        self.assertEqual(len(convs_a), 1)
        msgs_a = self.client.get(
            f"/conversations/{conv_id}/messages",
            headers={"Authorization": f"Bearer {token_a}"},
        ).json()
        self.assertEqual(len(msgs_a), 2)

        # User B sees 0 conversations and cannot read or append to User A's conversation
        self.assertEqual(
            self.client.get("/conversations", headers={"Authorization": f"Bearer {token_b}"}).json(),
            [],
        )
        self.assertEqual(
            self.client.get(
                f"/conversations/{conv_id}/messages",
                headers={"Authorization": f"Bearer {token_b}"},
            ).status_code,
            404,
        )
        self.assertEqual(
            self.client.post(
                "/ai/chat",
                headers={"Authorization": f"Bearer {token_b}"},
                json={"message": "Hijack", "conversation_id": conv_id},
            ).status_code,
            404,
        )


if __name__ == "__main__":
    unittest.main()
