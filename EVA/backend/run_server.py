"""Entry point to launch EVA Ultimate Backend Phase 1."""

from __future__ import annotations

import sys
from pathlib import Path

import uvicorn

EVA_ROOT = Path(__file__).resolve().parent.parent
if str(EVA_ROOT) not in sys.path:
    sys.path.insert(0, str(EVA_ROOT))

from backend.api.app import create_app  # noqa: E402
from backend.config import Settings  # noqa: E402


def main() -> None:
    cfg = Settings.load()
    app = create_app(cfg)
    uvicorn.run(app, host=cfg.host, port=cfg.port)


if __name__ == "__main__":
    main()
