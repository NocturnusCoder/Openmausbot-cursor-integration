"""Optional Telegram long-polling runner.

Activated only when ``TELEGRAM_BOT_TOKEN`` is set. The heavy dependency
(``python-telegram-bot``) is imported lazily so the HTTP service and tests do
not require it at import time.
"""

from __future__ import annotations

from .config import Settings, load_settings
from .core import MausBot


def run(settings: Settings | None = None) -> None:
    settings = settings or load_settings()
    if not settings.telegram_enabled:
        raise SystemExit(
            "TELEGRAM_BOT_TOKEN is not set. Set it to run the Telegram bot, "
            "or use the HTTP service ('python -m openmausbot web') for a "
            "token-free demo."
        )

    from telegram import Update
    from telegram.ext import (
        Application,
        CommandHandler,
        ContextTypes,
        MessageHandler,
        filters,
    )

    bot = MausBot(name=settings.bot_name)

    async def on_message(update: Update, _context: ContextTypes.DEFAULT_TYPE) -> None:
        message = update.message
        if message is None or message.text is None:
            return
        user = message.from_user.first_name if message.from_user else "friend"
        reply = bot.handle(message.text, user=user)
        await message.reply_text(reply.text)

    application = Application.builder().token(settings.telegram_token).build()
    application.add_handler(CommandHandler(list(bot._handlers.keys()), on_message))
    application.add_handler(MessageHandler(filters.TEXT & ~filters.COMMAND, on_message))
    application.run_polling(allowed_updates=Update.ALL_TYPES)
