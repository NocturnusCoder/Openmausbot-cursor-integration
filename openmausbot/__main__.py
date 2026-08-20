"""Command-line entrypoint: ``python -m openmausbot <web|telegram|demo>``."""

from __future__ import annotations

import argparse
import sys

from .config import load_settings
from .core import MausBot


def _run_web() -> None:
    import uvicorn

    settings = load_settings()
    uvicorn.run(
        "openmausbot.web:app",
        host=settings.host,
        port=settings.port,
        log_level="info",
    )


def _run_telegram() -> None:
    from . import telegram_app

    telegram_app.run()


def _run_demo() -> None:
    """Run a scripted, no-input demo so the core is easy to eyeball."""
    bot = MausBot()
    script = ["/start", "/ping", "/echo hello world", "/reverse Openmausbot", "just chatting"]
    for message in script:
        reply = bot.handle(message, user="demo-user")
        print(f">>> {message}")
        print(reply.text)
        print("-" * 40)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="openmausbot")
    parser.add_argument(
        "mode",
        nargs="?",
        default="web",
        choices=["web", "telegram", "demo"],
        help="web: HTTP service (default); telegram: long-poll bot; demo: scripted core demo",
    )
    args = parser.parse_args(argv)

    if args.mode == "web":
        _run_web()
    elif args.mode == "telegram":
        _run_telegram()
    else:
        _run_demo()
    return 0


if __name__ == "__main__":
    sys.exit(main())
