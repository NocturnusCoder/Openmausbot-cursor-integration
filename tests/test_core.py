from datetime import datetime, timezone

from openmausbot.core import MausBot


def fixed_clock():
    return datetime(2024, 1, 2, 3, 4, 5, tzinfo=timezone.utc)


def test_start_greets_user():
    bot = MausBot()
    reply = bot.handle("/start", user="Ada")
    assert "Ada" in reply.text
    assert reply.command == "start"


def test_ping_returns_pong():
    assert MausBot().handle("/ping").text == "pong"


def test_echo_returns_argument():
    assert MausBot().handle("/echo hello world").text == "hello world"


def test_echo_without_argument_shows_usage():
    assert MausBot().handle("/echo").text == "Usage: /echo <text>"


def test_reverse():
    assert MausBot().handle("/reverse abc").text == "cba"


def test_time_uses_injected_clock():
    bot = MausBot(clock=fixed_clock)
    assert bot.handle("/time").text == "The current time is 2024-01-02 03:04:05 UTC."


def test_help_lists_commands():
    reply = MausBot().handle("/help")
    assert "/ping" in reply.text
    assert "/echo" in reply.text


def test_unknown_command():
    reply = MausBot().handle("/nope")
    assert "Unknown command" in reply.text
    assert reply.command == "nope"


def test_plain_text_is_echoed():
    assert MausBot().handle("hi there").text == "You said: hi there"


def test_empty_message():
    assert "help" in MausBot().handle("   ").text.lower()
