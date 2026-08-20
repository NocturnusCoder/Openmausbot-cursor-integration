"""Runtime configuration loaded from environment variables."""

from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    bot_name: str = "Openmausbot"
    host: str = "0.0.0.0"
    port: int = 8000
    telegram_token: str | None = None

    @property
    def telegram_enabled(self) -> bool:
        return bool(self.telegram_token)


def load_settings() -> Settings:
    """Build :class:`Settings` from the process environment."""
    return Settings(
        bot_name=os.environ.get("BOT_NAME", "Openmausbot"),
        host=os.environ.get("HOST", "0.0.0.0"),
        port=int(os.environ.get("PORT", "8000")),
        telegram_token=os.environ.get("TELEGRAM_BOT_TOKEN") or None,
    )
