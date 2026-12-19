"""Shared protocol constants and packet helpers for VoltPad."""

from __future__ import annotations

import json
from typing import Any

PROTOCOL_VERSION = 1
DEFAULT_PORT = 55555
DEFAULT_TCP_PORT = 55556

# Canonical XInput / XUSB button bitmasks (matches vgamepad.XUSB_BUTTON & Android app)
BTN_DPAD_UP = 0x0001
BTN_DPAD_DOWN = 0x0002
BTN_DPAD_LEFT = 0x0004
BTN_DPAD_RIGHT = 0x0008
BTN_START = 0x0010
BTN_BACK = 0x0020
BTN_LEFT_THUMB = 0x0040
BTN_RIGHT_THUMB = 0x0080
BTN_LEFT_SHOULDER = 0x0100
BTN_RIGHT_SHOULDER = 0x0200
BTN_GUIDE = 0x0400
BTN_A = 0x1000
BTN_B = 0x2000
BTN_X = 0x4000
BTN_Y = 0x8000

ALL_BUTTON_MASKS = (
    BTN_DPAD_UP,
    BTN_DPAD_DOWN,
    BTN_DPAD_LEFT,
    BTN_DPAD_RIGHT,
    BTN_START,
    BTN_BACK,
    BTN_LEFT_THUMB,
    BTN_RIGHT_THUMB,
    BTN_LEFT_SHOULDER,
    BTN_RIGHT_SHOULDER,
    BTN_GUIDE,
    BTN_A,
    BTN_B,
    BTN_X,
    BTN_Y,
)


def clamp(value: float, low: float, high: float) -> float:
    """Clamp a numeric value into [low, high]."""
    if value < low:
        return low
    if value > high:
        return high
    return value


def parse_packet(raw: bytes) -> dict[str, Any] | None:
    """Decode and validate a UTF-8 JSON packet."""
    try:
        data = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        return None
    if not isinstance(data, dict) or not isinstance(data.get("t"), str):
        return None
    return data
