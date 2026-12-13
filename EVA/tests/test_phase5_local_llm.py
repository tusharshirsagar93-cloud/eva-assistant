"""Automated tests for EVA Ultimate Phase 5 (Local llama-server, llama-cli fallback, Car Mode concise TTS)."""

from __future__ import annotations

import json
import os
import stat
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

from starlette.testclient import TestClient

EVA_ROOT = Path(__file__).resolve().parent.parent
if str(EVA_ROOT) not in sys.path:
    sys.path.insert(0, str(EVA_ROOT))

from backend.ai_engine.providers import LocalLlamaProvider  # noqa: E402
from backend.api.app import create_app  # noqa: E402
from backend.config import Settings  # noqa: E402


class _FakeLlamaServerHandler(BaseHTTPRequestHandler):
    def do_POST(self) -> None:  # noqa: N802
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length).decode("utf-8")
        req = json.loads(raw)
        max_tokens = req.get("max_tokens")
        payload = {
            "choices": [
                {
                    "message": {
                        "content": f"GGUF local reply (max_tokens={max_tokens})"
                    }
                }
            ]
        }
        body = json.dumps(payload).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, format: str, *args: object) -> None:
        return


class TestPhase5LocalLlm(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp_dir = tempfile.TemporaryDirectory()
        tmp_path = Path(self.tmp_dir.name)
        self.settings = Settings(
            data_dir=tmp_path,
            db_path=tmp_path / "test_phase5.db",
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

    def test_hardware_endpoint_includes_gguf_setup_metadata(self) -> None:
        token = self._register("hw_user")
        resp = self.client.get("/ai/hardware", headers={"Authorization": f"Bearer {token}"})
        self.assertEqual(resp.status_code, 200)
        data = resp.json()
        self.assertIn("gguf_setup", data)
        self.assertTrue(data["gguf_setup"]["filename"].endswith(".gguf"))
        self.assertIn("curl -L", data["gguf_setup"]["termux_command"])

    def test_local_llama_server_http_and_concise_car_mode(self) -> None:
        server = HTTPServer(("127.0.0.1", 0), _FakeLlamaServerHandler)
        port = server.server_address[1]
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            self.app.state.ai_router.local_provider = LocalLlamaProvider(
                base_url=f"http://127.0.0.1:{port}/v1/chat/completions"
            )
            token = self._register("llama_srv_user")
            resp = self.client.post(
                "/ai/chat",
                headers={"Authorization": f"Bearer {token}"},
                json={"message": "Car mode status?", "concise": True},
            )
            self.assertEqual(resp.status_code, 200)
            body = resp.json()
            self.assertTrue(body["is_offline"])
            self.assertEqual(body["provider_used"], "local")
            self.assertIn("max_tokens=140", body["reply"])
        finally:
            server.shutdown()
            server.server_close()

    def test_local_llama_cli_subprocess_fallback_when_server_unreachable(self) -> None:
        tmp_path = Path(self.tmp_dir.name)
        models_dir = tmp_path / "models"
        models_dir.mkdir(parents=True, exist_ok=True)
        (models_dir / "qwen2.5-1.5b-instruct-q4_k_m.gguf").write_bytes(b"GGUF")

        fake_cli = tmp_path / "fake_llama_cli.py"
        fake_cli.write_text(
            "#!/usr/bin/env python3\nprint('Offline llama-cli GGUF answer!')\n",
            encoding="utf-8",
        )
        os.chmod(fake_cli, os.stat(fake_cli).st_mode | stat.S_IEXEC)

        provider = LocalLlamaProvider(
            base_url="http://127.0.0.1:1/v1/chat/completions",
            models_dir=models_dir,
            llama_cli_path=str(fake_cli),
        )
        res = provider.generate(
            messages=[{"role": "user", "content": "Hello"}],
            model_name="qwen2.5-1.5b-instruct-q4_k_m",
            preferred_language="hinglish",
        )
        self.assertTrue(res.is_offline)
        self.assertEqual(res.provider_used, "local")
        self.assertEqual(res.model_used, "qwen2.5-1.5b-instruct-q4_k_m")
        self.assertEqual(res.text, "Offline llama-cli GGUF answer!")
