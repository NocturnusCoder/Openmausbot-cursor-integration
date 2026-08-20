"""Pure bot logic.

The command router here is deliberately free of any I/O so it can be unit
tested and reused by both the HTTP service and the Telegram runner.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Callable, Dict, Optional


@dataclass
class BotReply:
    """A reply produced by the bot for an incoming message."""

    text: str
    command: Optional[str] = None


Clock = Callable[[], datetime]


def _utcnow() -> datetime:
    return datetime.now(timezone.utc)


class MausBot:
    """A minimal command router shared by every front-end.

    A ``clock`` can be injected so time-dependent commands stay deterministic
    in tests.
    """

    def __init__(self, name: str = "Openmausbot", clock: Clock = _utcnow) -> None:
        self.name = name
        self._clock = clock
        self._handlers: Dict[str, Callable[[str, str], str]] = {
            "start": self._cmd_start,
            "help": self._cmd_help,
            "ping": self._cmd_ping,
            "echo": self._cmd_echo,
            "reverse": self._cmd_reverse,
            "time": self._cmd_time,
        }

    @property
    def commands(self) -> Dict[str, str]:
        """Public command -> description mapping used by ``/help``."""
        return {
            "/start": "Greet the bot and see what it can do.",
            "/help": "List every supported command.",
            "/ping": "Check the bot is alive (replies with 'pong').",
            "/echo <text>": "Echo the provided text back to you.",
            "/reverse <text>": "Reverse the provided text.",
            "/time": "Report the current UTC time.",
        }

    def handle(self, message: str, user: str = "friend") -> BotReply:
        """Route an incoming message to a handler and produce a reply."""
        text = (message or "").strip()
        if not text:
            return BotReply(text="I didn't catch that. Try /help to see what I can do.")

        if text.startswith("/"):
            command, _, argument = text[1:].partition(" ")
            command = command.lower()
            handler = self._handlers.get(command)
            if handler is None:
                return BotReply(
                    text=f"Unknown command '/{command}'. Try /help.",
                    command=command,
                )
            return BotReply(text=handler(argument.strip(), user), command=command)

        return BotReply(text=f"You said: {text}")

    def _cmd_start(self, _argument: str, user: str) -> str:
        return (
            f"Hi {user}, I'm {self.name}! "
            "I'm a small demo bot integration. Send /help to see my commands."
        )

    def _cmd_help(self, _argument: str, _user: str) -> str:
        lines = ["Here's what I can do:"]
        lines.extend(f"  {cmd} - {desc}" for cmd, desc in self.commands.items())
        return "\n".join(lines)

    def _cmd_ping(self, _argument: str, _user: str) -> str:
        return "pong"

    def _cmd_echo(self, argument: str, _user: str) -> str:
        return argument if argument else "Usage: /echo <text>"

    def _cmd_reverse(self, argument: str, _user: str) -> str:
        return argument[::-1] if argument else "Usage: /reverse <text>"

    def _cmd_time(self, _argument: str, _user: str) -> str:
        now = self._clock().astimezone(timezone.utc)
        return f"The current time is {now.strftime('%Y-%m-%d %H:%M:%S')} UTC."
