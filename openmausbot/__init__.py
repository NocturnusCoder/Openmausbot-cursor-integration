"""Openmausbot: a small, testable Telegram-style bot integration."""

__version__ = "0.1.0"

from .core import BotReply, MausBot

__all__ = ["MausBot", "BotReply", "__version__"]
