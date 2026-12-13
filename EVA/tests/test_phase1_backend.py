"""Automated test suite for EVA Ultimate Backend Phase 1."""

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
from backend.database.db import Database  # noqa: E402
from backend.security.crypto import decrypt_secret, encrypt_secret  # noqa: E402
from backend.users.service import UserService  # noqa: E402


class TestPhase1Backend(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp_dir = tempfile.TemporaryDirectory()
        tmp_path = Path(self.tmp_dir.name)
        self.settings = Settings(
            data_dir=tmp_path,
            db_path=tmp_path / "test_eva.db",
            jwt_secret="test-jwt-secret-key-32-chars-minimum",
            cred_secret="test-cred-secret-key-32-chars-minimum",
        )
        self.app = create_app(self.settings)
        self.client = TestClient(self.app)

    def tearDown(self) -> None:
        self.tmp_dir.cleanup()

    def _register(self, username: str, password: str = "StrongPass123!") -> tuple[str, str]:
        resp = self.client.post(
            "/auth/register",
            json={"username": username, "password": password, "display_name": username.title()},
        )
        self.assertEqual(resp.status_code, 201, resp.text)
        data = resp.json()
        return data["access_token"], data["user_id"]

    def test_health_does_not_require_google_key(self) -> None:
        resp = self.client.get("/health")
        self.assertEqual(resp.status_code, 200)
        body = resp.json()
        self.assertEqual(body["status"], "ok")
        self.assertEqual(body["default_ai_provider"], "local")
        self.assertFalse(body["google_api_key_required"])

    def test_register_login_and_default_local_preferences(self) -> None:
        token, user_id = self._register("albert")
        login_resp = self.client.post(
            "/auth/login",
            json={"username_or_email": "albert", "password": "StrongPass123!"},
        )
        self.assertEqual(login_resp.status_code, 200)
        self.assertEqual(login_resp.json()["user_id"], user_id)

        prefs_resp = self.client.get(
            "/users/me/preferences",
            headers={"Authorization": f"Bearer {token}"},
        )
        self.assertEqual(prefs_resp.status_code, 200)
        prefs = prefs_resp.json()
        self.assertEqual(prefs["ai_provider"], "local")
        self.assertEqual(prefs["preferred_language"], "auto")
        self.assertEqual(prefs["preferred_voice"], "auto_female")
        self.assertFalse(prefs["allow_cloud_fallback"])

        patch_resp = self.client.patch(
            "/users/me/preferences",
            headers={"Authorization": f"Bearer {token}"},
            json={"preferred_language": "ru", "tts_provider": "fish_audio"},
        )
        self.assertEqual(patch_resp.status_code, 200)
        self.assertEqual(patch_resp.json()["preferred_language"], "ru")
        self.assertEqual(patch_resp.json()["tts_provider"], "fish_audio")

    def test_strict_per_user_memory_and_device_isolation(self) -> None:
        token_a, _ = self._register("user_alpha")
        token_b, _ = self._register("user_beta")
        guest_resp = self.client.post("/auth/guest", json={"display_name": "Guest Driver"})
        self.assertEqual(guest_resp.status_code, 201)
        token_guest = guest_resp.json()["access_token"]
        self.assertTrue(guest_resp.json()["is_guest"])

        # User A creates memory across categories
        categories = [
            "personal_pref",
            "conversation",
            "approved_fact",
            "task_history",
            "device_pref",
            "language_pref",
        ]
        created_ids = []
        for idx, cat in enumerate(categories):
            r = self.client.post(
                "/memory",
                headers={"Authorization": f"Bearer {token_a}"},
                json={"category": cat, "key": f"k_{idx}", "value": f"secret_a_{idx}"},
            )
            self.assertEqual(r.status_code, 201, r.text)
            created_ids.append(r.json()["id"])

        # User A sees all 6 items
        list_a = self.client.get("/memory", headers={"Authorization": f"Bearer {token_a}"}).json()
        self.assertEqual(len(list_a), 6)

        # User B and Guest see 0 items from User A and cannot read/update/delete User A's items
        self.assertEqual(self.client.get("/memory", headers={"Authorization": f"Bearer {token_b}"}).json(), [])
        self.assertEqual(self.client.get("/memory", headers={"Authorization": f"Bearer {token_guest}"}).json(), [])

        target_id = created_ids[0]
        self.assertEqual(
            self.client.get(f"/memory/{target_id}", headers={"Authorization": f"Bearer {token_b}"}).status_code,
            404,
        )
        self.assertEqual(
            self.client.patch(
                f"/memory/{target_id}",
                headers={"Authorization": f"Bearer {token_b}"},
                json={"value": "tampered"},
            ).status_code,
            404,
        )
        self.assertEqual(
            self.client.delete(f"/memory/{target_id}", headers={"Authorization": f"Bearer {token_b}"}).status_code,
            404,
        )

        # Device pairing isolation
        dev = self.client.post(
            "/devices",
            headers={"Authorization": f"Bearer {token_a}"},
            json={"device_name": "Vivo Y58 5G", "device_type": "phone"},
        )
        self.assertEqual(dev.status_code, 201)
        dev_id = dev.json()["id"]
        self.assertEqual(self.client.get("/devices", headers={"Authorization": f"Bearer {token_b}"}).json(), [])
        self.assertEqual(
            self.client.delete(f"/devices/{dev_id}", headers={"Authorization": f"Bearer {token_b}"}).status_code,
            404,
        )

    def test_encrypted_optional_credentials_and_audit_logs(self) -> None:
        token, user_id = self._register("tushar")
        resp = self.client.post(
            "/users/me/credentials",
            headers={"Authorization": f"Bearer {token}"},
            json={"provider": "openai_compat", "api_key": "gsk_dummy_test_value_12345"},
        )
        self.assertEqual(resp.status_code, 201)

        svc = UserService(Database(self.settings.db_path), self.settings.cred_secret)
        decrypted = svc.get_provider_key(user_id, "openai_compat")
        self.assertEqual(decrypted, "gsk_dummy_test_value_12345")

        ct = encrypt_secret("my-secret", self.settings.cred_secret)
        self.assertNotIn("my-secret", ct)
        self.assertEqual(decrypt_secret(ct, self.settings.cred_secret), "my-secret")

        audit_resp = self.client.get("/audit", headers={"Authorization": f"Bearer {token}"})
        self.assertEqual(audit_resp.status_code, 200)
        actions = [row["action_type"] for row in audit_resp.json()]
        self.assertIn("auth.register", actions)
        self.assertIn("credentials.save", actions)


if __name__ == "__main__":
    unittest.main()
