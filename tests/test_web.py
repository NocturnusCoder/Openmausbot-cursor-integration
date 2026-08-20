from fastapi.testclient import TestClient

from openmausbot.config import Settings
from openmausbot.web import create_app


def client(**kwargs):
    return TestClient(create_app(Settings(**kwargs)))


def test_health():
    res = client().get("/health")
    assert res.status_code == 200
    assert res.json() == {"status": "ok"}


def test_status_reports_telegram_disabled_by_default():
    res = client().get("/api/status")
    assert res.status_code == 200
    body = res.json()
    assert body["telegram_enabled"] is False
    assert "/ping" in body["commands"]


def test_status_reports_telegram_enabled_with_token():
    res = client(telegram_token="123:abc").get("/api/status")
    assert res.json()["telegram_enabled"] is True


def test_simulate_runs_core():
    res = client().post("/api/simulate", json={"text": "/ping"})
    assert res.status_code == 200
    assert res.json()["reply"] == "pong"


def test_simulate_echo():
    res = client().post("/api/simulate", json={"text": "/echo hi", "user": "Ada"})
    assert res.json() == {"reply": "hi", "command": "echo"}


def test_index_serves_html():
    res = client().get("/")
    assert res.status_code == 200
    assert "text/html" in res.headers["content-type"]
    assert "Openmausbot" in res.text
