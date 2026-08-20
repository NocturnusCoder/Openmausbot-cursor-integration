"""FastAPI service exposing the bot over HTTP.

This is the application that runs as a long-lived service in the Cloud Agent
environment. It works fully without any secrets: the ``/api/simulate``
endpoint runs a message through the same core the Telegram runner uses.
"""

from __future__ import annotations

from fastapi import FastAPI
from fastapi.responses import HTMLResponse
from pydantic import BaseModel

from . import __version__
from .config import Settings, load_settings
from .core import MausBot


class SimulateRequest(BaseModel):
    text: str
    user: str = "friend"


class SimulateResponse(BaseModel):
    reply: str
    command: str | None = None


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or load_settings()
    bot = MausBot(name=settings.bot_name)
    app = FastAPI(title=f"{settings.bot_name} Integration", version=__version__)

    @app.get("/health")
    def health() -> dict:
        return {"status": "ok"}

    @app.get("/api/status")
    def status() -> dict:
        return {
            "name": settings.bot_name,
            "version": __version__,
            "telegram_enabled": settings.telegram_enabled,
            "commands": bot.commands,
        }

    @app.post("/api/simulate", response_model=SimulateResponse)
    def simulate(request: SimulateRequest) -> SimulateResponse:
        reply = bot.handle(request.text, user=request.user)
        return SimulateResponse(reply=reply.text, command=reply.command)

    @app.get("/", response_class=HTMLResponse)
    def index() -> str:
        rows = "".join(
            f"<tr><td><code>{cmd}</code></td><td>{desc}</td></tr>"
            for cmd, desc in bot.commands.items()
        )
        telegram_badge = (
            "<span class='on'>enabled</span>"
            if settings.telegram_enabled
            else "<span class='off'>demo mode (no token)</span>"
        )
        return f"""<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>{settings.bot_name} Integration</title>
  <style>
    :root {{ color-scheme: dark; }}
    body {{ font-family: system-ui, sans-serif; margin: 0; background:#0f1117; color:#e6e6e6; }}
    .wrap {{ max-width: 760px; margin: 0 auto; padding: 48px 24px; }}
    h1 {{ font-size: 2rem; margin-bottom: 4px; }}
    .sub {{ color:#9aa4b2; margin-top:0; }}
    .card {{ background:#171a23; border:1px solid #262b38; border-radius:12px; padding:20px 24px; margin-top:24px; }}
    table {{ width:100%; border-collapse: collapse; }}
    td {{ padding:8px 6px; border-bottom:1px solid #262b38; vertical-align:top; }}
    code {{ background:#0f1117; padding:2px 6px; border-radius:6px; color:#7ee787; }}
    .on {{ color:#7ee787; font-weight:600; }}
    .off {{ color:#f0b429; font-weight:600; }}
    .demo textarea {{ width:100%; box-sizing:border-box; background:#0f1117; color:#e6e6e6;
      border:1px solid #262b38; border-radius:8px; padding:10px; font-size:1rem; }}
    .demo button {{ margin-top:10px; background:#238636; color:white; border:0; padding:10px 18px;
      border-radius:8px; font-size:1rem; cursor:pointer; }}
    pre {{ background:#0f1117; padding:12px; border-radius:8px; white-space:pre-wrap; min-height:24px; }}
  </style>
</head>
<body>
  <div class="wrap">
    <h1>{settings.bot_name} 🐭</h1>
    <p class="sub">A small Telegram-style bot integration &middot; v{__version__} &middot; Telegram: {telegram_badge}</p>

    <div class="card demo">
      <h2>Try it</h2>
      <textarea id="msg" rows="2">/help</textarea>
      <button onclick="send()">Send to bot</button>
      <h3>Reply</h3>
      <pre id="out">…</pre>
    </div>

    <div class="card">
      <h2>Commands</h2>
      <table>{rows}</table>
    </div>
  </div>
  <script>
    async function send() {{
      const text = document.getElementById('msg').value;
      const res = await fetch('/api/simulate', {{
        method: 'POST',
        headers: {{ 'Content-Type': 'application/json' }},
        body: JSON.stringify({{ text }})
      }});
      const data = await res.json();
      document.getElementById('out').textContent = data.reply;
    }}
    send();
  </script>
</body>
</html>"""

    return app


app = create_app()
