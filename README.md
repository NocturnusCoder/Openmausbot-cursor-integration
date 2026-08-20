# Openmausbot Cursor Integration

A small, self-contained Telegram-style bot integration used to demonstrate a
working Cloud Agent development environment.

The bot logic lives in a pure, unit-tested core (`openmausbot/core.py`) that is
shared by two front-ends:

- **HTTP service** (`openmausbot/web.py`) — a FastAPI app with a demo UI and a
  `/api/simulate` endpoint. Runs with **no secrets** required.
- **Telegram runner** (`openmausbot/telegram_app.py`) — long-polls Telegram when
  a `TELEGRAM_BOT_TOKEN` is provided.

## Quick start

```bash
bash scripts/install.sh            # creates .venv and installs deps
source .venv/bin/activate
python -m openmausbot web          # serves http://localhost:8000
```

Then open http://localhost:8000 or call the API:

```bash
curl -s localhost:8000/health
curl -s -X POST localhost:8000/api/simulate \
  -H 'content-type: application/json' \
  -d '{"text": "/echo hello"}'
```

Run the scripted core demo without starting a server:

```bash
python -m openmausbot demo
```

## Bot commands

| Command | Description |
| --- | --- |
| `/start` | Greet the bot. |
| `/help` | List commands. |
| `/ping` | Replies `pong`. |
| `/echo <text>` | Echo text back. |
| `/reverse <text>` | Reverse text. |
| `/time` | Current UTC time. |

## Telegram mode

Set a bot token (from [@BotFather](https://t.me/BotFather)) and run:

```bash
export TELEGRAM_BOT_TOKEN="123456:your-token"
python -m openmausbot telegram
```

## Development

```bash
source .venv/bin/activate
pytest -q          # run tests
ruff check .       # lint
```

## Cloud Agent environment

`.cursor/environment.json` installs dependencies into `.venv` (via
`scripts/install.sh`) and runs the HTTP service in a `web` terminal on port
8000.
