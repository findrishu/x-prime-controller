"""PC input backends: multi-player virtual Xbox 360 gamepads (ViGEmBus, up to P1-P4) + Win32 SendInput KBM."""

from __future__ import annotations

import ctypes
import ctypes.wintypes as wintypes
import logging
import sys
from typing import Callable

from protocol import (
    ALL_BUTTON_MASKS,
    BTN_A,
    BTN_B,
    BTN_BACK,
    BTN_DPAD_DOWN,
    BTN_DPAD_LEFT,
    BTN_DPAD_RIGHT,
    BTN_DPAD_UP,
    BTN_LEFT_SHOULDER,
    BTN_LEFT_THUMB,
    BTN_RIGHT_SHOULDER,
    BTN_START,
    BTN_X,
    BTN_Y,
    clamp,
)

logger = logging.getLogger(__name__)

MAX_SLOTS = 4

# Win32 SendInput constants
INPUT_MOUSE = 0
INPUT_KEYBOARD = 1

MOUSEEVENTF_MOVE = 0x0001
MOUSEEVENTF_LEFTDOWN = 0x0002
MOUSEEVENTF_LEFTUP = 0x0004
MOUSEEVENTF_RIGHTDOWN = 0x0008
MOUSEEVENTF_RIGHTUP = 0x0010
MOUSEEVENTF_MIDDLEDOWN = 0x0020
MOUSEEVENTF_MIDDLEUP = 0x0040
MOUSEEVENTF_WHEEL = 0x0800

KEYEVENTF_EXTENDEDKEY = 0x0001
KEYEVENTF_KEYUP = 0x0002
KEYEVENTF_UNICODE = 0x0004
KEYEVENTF_SCANCODE = 0x0008

# Virtual-key codes mapped to friendly names sent by Android app
VK_MAP: dict[str, tuple[int, bool]] = {
    "esc": (0x1B, False),
    "tab": (0x09, False),
    "enter": (0x0D, False),
    "space": (0x20, False),
    "backspace": (0x08, False),
    "shift": (0x10, False),
    "lshift": (0xA0, False),
    "ctrl": (0x11, False),
    "lctrl": (0xA2, False),
    "alt": (0x12, False),
    "lalt": (0xA4, False),
    "up": (0x26, True),
    "down": (0x28, True),
    "left": (0x25, True),
    "right": (0x27, True),
    "capslock": (0x14, False),
    "win": (0x5B, True),
    "del": (0x2E, True),
    "home": (0x24, True),
    "end": (0x23, True),
    "pgup": (0x21, True),
    "pgdn": (0x22, True),
}
for _i in range(1, 13):
    VK_MAP[f"f{_i}"] = (0x6F + _i, False)
for _i in range(10):
    VK_MAP[f"num{_i}"] = (0x60 + _i, False)
for _c in "abcdefghijklmnopqrstuvwxyz0123456789":
    VK_MAP[_c] = (ord(_c.upper()), False)


if sys.platform == "win32":
    ULONG_PTR = ctypes.POINTER(ctypes.c_ulong)

    class MOUSEINPUT(ctypes.Structure):
        _fields_ = [
            ("dx", wintypes.LONG),
            ("dy", wintypes.LONG),
            ("mouseData", wintypes.DWORD),
            ("dwFlags", wintypes.DWORD),
            ("time", wintypes.DWORD),
            ("dwExtraInfo", ctypes.c_size_t),
        ]

    class KEYBDINPUT(ctypes.Structure):
        _fields_ = [
            ("wVk", wintypes.WORD),
            ("wScan", wintypes.WORD),
            ("dwFlags", wintypes.DWORD),
            ("time", wintypes.DWORD),
            ("dwExtraInfo", ctypes.c_size_t),
        ]

    class HARDWAREINPUT(ctypes.Structure):
        _fields_ = [
            ("uMsg", wintypes.DWORD),
            ("wParamL", wintypes.WORD),
            ("wParamH", wintypes.WORD),
        ]

    class _INPUT_UNION(ctypes.Union):
        _fields_ = [
            ("mi", MOUSEINPUT),
            ("ki", KEYBDINPUT),
            ("hi", HARDWAREINPUT),
        ]

    class INPUT(ctypes.Structure):
        _fields_ = [("type", wintypes.DWORD), ("union", _INPUT_UNION)]

    _user32 = ctypes.WinDLL("user32", use_last_error=True)
    _user32.SendInput.argtypes = (wintypes.UINT, ctypes.POINTER(INPUT), ctypes.c_int)
    _user32.SendInput.restype = wintypes.UINT
    _user32.MapVirtualKeyW.argtypes = (wintypes.UINT, wintypes.UINT)
    _user32.MapVirtualKeyW.restype = wintypes.UINT


class InputBackend:
    """Translates multi-player controller, keyboard, and mouse packets into OS-level Windows inputs."""

    def __init__(
        self,
        dry_run: bool = False,
        on_rumble: Callable[[int, float, float], None] | None = None,
    ) -> None:
        self.dry_run = dry_run
        self.on_rumble = on_rumble
        self.gamepads: dict[int, object] = {}
        self.xbox_available = False
        self.xbox_error: str | None = None
        self.mirror_gamepad_to_kbm: bool = False

        self._held_keys: set[str] = set()
        self._held_mouse: set[str] = set()
        self._slot_held_keys: dict[int, set[str]] = {}
        self._slot_held_mouse: dict[int, set[str]] = {}
        self._slot_fallback_keys: dict[int, set[str]] = {}
        self._slot_fallback_mouse: dict[int, set[str]] = {}
        self._slot_last_btns: dict[int, int] = {}
        self._mouse_rem_x: float = 0.0
        self._mouse_rem_y: float = 0.0
        self._scroll_rem: float = 0.0

        if not dry_run:
            # Pre-initialize Player 1 (slot 0) so ViGEmBus readiness is reported immediately;
            # slots 1..3 are created lazily when additional phones connect.
            self._init_gamepad_slot(0)

    def _init_gamepad_slot(self, slot: int) -> bool:
        if self.dry_run:
            return False
        if slot in self.gamepads:
            return True
        if not (0 <= slot < MAX_SLOTS):
            return False
        try:
            import vgamepad as vg  # type: ignore

            gp = vg.VX360Gamepad()
            if self.on_rumble is not None:
                def _cb(client, target, large_motor: int, small_motor: int, led_number: int, user_data, _s: int = slot) -> None:
                    self._rumble_callback(_s, large_motor, small_motor)

                gp.register_notification(callback_function=_cb)
            self.gamepads[slot] = gp
            self._slot_last_btns[slot] = 0
            self.xbox_available = True
            self.xbox_error = None
            logger.info("Virtual Xbox 360 gamepad P%d (slot %d) initialized.", slot + 1, slot)
            return True
        except Exception as exc:
            if slot == 0:
                self.xbox_available = False
                self.xbox_error = str(exc)
            logger.warning("Virtual Xbox 360 P%d unavailable (%s).", slot + 1, exc)
            return False

    def ensure_gamepad_slot(self, slot: int) -> bool:
        """Lazily spawn a virtual Xbox 360 gamepad for P1..P4 when needed."""
        if self.dry_run or not self.xbox_available:
            return False
        return self._init_gamepad_slot(slot)

    @property
    def gamepad(self):
        return self.gamepads.get(0)

    def _rumble_callback(self, slot: int, large_motor: int, small_motor: int) -> None:
        if self.on_rumble is not None:
            self.on_rumble(slot, clamp(large_motor / 255.0, 0.0, 1.0), clamp(small_motor / 255.0, 0.0, 1.0))

    def set_gamepad_state(
        self,
        lx: float,
        ly: float,
        rx: float,
        ry: float,
        lt: float,
        rt: float,
        btns: int,
        slot: int = 0,
    ) -> None:
        """Apply a full Xbox 360 state snapshot to player slot 0..3."""
        lx = clamp(lx, -1.0, 1.0)
        ly = clamp(ly, -1.0, 1.0)
        rx = clamp(rx, -1.0, 1.0)
        ry = clamp(ry, -1.0, 1.0)
        lt = clamp(lt, 0.0, 1.0)
        rt = clamp(rt, 0.0, 1.0)
        btns = int(btns) & 0xFFFF
        slot = max(0, min(MAX_SLOTS - 1, int(slot)))

        if self.dry_run or not self.xbox_available:
            self._slot_last_btns[slot] = btns
            if not self.xbox_available or (slot == 0 and self.mirror_gamepad_to_kbm):
                self._apply_gamepad_kbm_fallback(lx, ly, rx, ry, lt, rt, btns, slot=slot)
            return

        if slot not in self.gamepads:
            self._init_gamepad_slot(slot)
        gp = self.gamepads.get(slot)
        if gp is None:
            self._slot_last_btns[slot] = btns
            return

        if slot == 0 and self.mirror_gamepad_to_kbm:
            self._apply_gamepad_kbm_fallback(lx, ly, rx, ry, lt, rt, btns, slot=slot)

        last_btns = self._slot_last_btns.get(slot, 0)
        changed = btns ^ last_btns
        for mask in ALL_BUTTON_MASKS:
            if changed & mask:
                if btns & mask:
                    gp.press_button(button=mask)
                else:
                    gp.release_button(button=mask)
        self._slot_last_btns[slot] = btns

        gp.left_trigger_float(value_float=lt)
        gp.right_trigger_float(value_float=rt)
        gp.left_joystick_float(x_value_float=lx, y_value_float=ly)
        gp.right_joystick_float(x_value_float=rx, y_value_float=ry)
        gp.update()

    def _apply_gamepad_kbm_fallback(
        self,
        lx: float,
        ly: float,
        rx: float,
        ry: float,
        lt: float,
        rt: float,
        btns: int,
        slot: int = 0,
    ) -> None:
        """Map gamepad controls to WASD + Mouse + gaming keys when ViGEmBus is unavailable."""
        prev_keys = self._slot_fallback_keys.get(slot, set())
        prev_mouse = self._slot_fallback_mouse.get(slot, set())

        desired_keys: set[str] = set()
        if lx < -0.25:
            desired_keys.add("a")
        elif lx > 0.25:
            desired_keys.add("d")
        if ly > 0.25:
            desired_keys.add("w")
        elif ly < -0.25:
            desired_keys.add("s")

        btn_key_map = (
            (BTN_DPAD_UP, "up"),
            (BTN_DPAD_DOWN, "down"),
            (BTN_DPAD_LEFT, "left"),
            (BTN_DPAD_RIGHT, "right"),
            (BTN_A, "space"),
            (BTN_B, "c"),
            (BTN_X, "r"),
            (BTN_Y, "e"),
            (BTN_LEFT_SHOULDER, "q"),
            (BTN_RIGHT_SHOULDER, "f"),
            (BTN_LEFT_THUMB, "shift"),
            (BTN_START, "esc"),
            (BTN_BACK, "tab"),
        )
        for mask, key in btn_key_map:
            if btns & mask:
                desired_keys.add(key)

        for k in desired_keys - prev_keys:
            self.set_key(k, True)
        for k in prev_keys - desired_keys:
            self.set_key(k, False)
        self._slot_fallback_keys[slot] = desired_keys

        desired_mouse: set[str] = set()
        if rt > 0.4:
            desired_mouse.add("left")
        if lt > 0.4:
            desired_mouse.add("right")

        for m in desired_mouse - prev_mouse:
            self.set_mouse_button(m, True)
        for m in prev_mouse - desired_mouse:
            self.set_mouse_button(m, False)
        self._slot_fallback_mouse[slot] = desired_mouse

        if abs(rx) > 0.04 or abs(ry) > 0.04:
            ex = (0.35 * abs(rx) + 0.65 * (abs(rx) ** 3)) * (1.0 if rx >= 0 else -1.0)
            ey = (0.35 * abs(ry) + 0.65 * (abs(ry) ** 3)) * (1.0 if ry >= 0 else -1.0)
            self.move_mouse(ex * 4.5, -ey * 4.5)

    def move_mouse(self, dx: float, dy: float) -> None:
        self._mouse_rem_x += dx
        self._mouse_rem_y += dy
        ix = int(self._mouse_rem_x)
        iy = int(self._mouse_rem_y)
        self._mouse_rem_x -= ix
        self._mouse_rem_y -= iy
        if ix == 0 and iy == 0:
            return
        if self.dry_run or sys.platform != "win32":
            return
        self._send_mouse(dx=ix, dy=iy, flags=MOUSEEVENTF_MOVE)

    def set_mouse_button(self, button: str, down: bool, slot: int | None = None) -> None:
        btn = button.lower()
        if btn not in ("left", "right", "middle"):
            return
        if slot is not None:
            s_set = self._slot_held_mouse.setdefault(slot, set())
            if down:
                s_set.add(btn)
            else:
                s_set.discard(btn)
        if down:
            self._held_mouse.add(btn)
        else:
            # Only release globally if no other player slot holds the same mouse button
            if slot is not None and any(btn in st for s, st in self._slot_held_mouse.items() if s != slot):
                return
            self._held_mouse.discard(btn)
        if self.dry_run or sys.platform != "win32":
            return
        flag_map = {
            ("left", True): MOUSEEVENTF_LEFTDOWN,
            ("left", False): MOUSEEVENTF_LEFTUP,
            ("right", True): MOUSEEVENTF_RIGHTDOWN,
            ("right", False): MOUSEEVENTF_RIGHTUP,
            ("middle", True): MOUSEEVENTF_MIDDLEDOWN,
            ("middle", False): MOUSEEVENTF_MIDDLEUP,
        }
        self._send_mouse(flags=flag_map[(btn, down)])

    def scroll_mouse(self, dy: float) -> None:
        self._scroll_rem += dy * 120.0
        wheel = int(self._scroll_rem)
        self._scroll_rem -= wheel
        if wheel == 0 or self.dry_run or sys.platform != "win32":
            return
        self._send_mouse(mouse_data=wheel, flags=MOUSEEVENTF_WHEEL)

    def set_key(self, key_name: str, down: bool, slot: int | None = None) -> None:
        k = key_name.lower()
        if k not in VK_MAP:
            return
        if slot is not None:
            s_set = self._slot_held_keys.setdefault(slot, set())
            if down:
                s_set.add(k)
            else:
                s_set.discard(k)
        if down:
            self._held_keys.add(k)
        else:
            if slot is not None and any(k in st for s, st in self._slot_held_keys.items() if s != slot):
                return
            self._held_keys.discard(k)
        if self.dry_run or sys.platform != "win32":
            return
        vk, is_ext = VK_MAP[k]
        scan = _user32.MapVirtualKeyW(vk, 0)
        flags = KEYEVENTF_SCANCODE
        if is_ext:
            flags |= KEYEVENTF_EXTENDEDKEY
        if not down:
            flags |= KEYEVENTF_KEYUP
        self._send_keyboard(wvk=0, wscan=scan, flags=flags)

    def type_text(self, text: str) -> None:
        if not text or self.dry_run or sys.platform != "win32":
            return
        for ch in text:
            if ch == "\n":
                self.set_key("enter", True)
                self.set_key("enter", False)
                continue
            if ch == "\t":
                self.set_key("tab", True)
                self.set_key("tab", False)
                continue
            code = ord(ch)
            self._send_keyboard(wvk=0, wscan=code, flags=KEYEVENTF_UNICODE)
            self._send_keyboard(wvk=0, wscan=code, flags=KEYEVENTF_UNICODE | KEYEVENTF_KEYUP)

    def reset_slot(self, slot: int) -> None:
        """Release all inputs belonging to one player slot (0..3) without disrupting other players."""
        self.set_gamepad_state(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0, slot=slot)
        for k in list(self._slot_fallback_keys.get(slot, ())):
            self.set_key(k, False, slot=slot)
        self._slot_fallback_keys[slot] = set()
        for m in list(self._slot_fallback_mouse.get(slot, ())):
            self.set_mouse_button(m, False, slot=slot)
        self._slot_fallback_mouse[slot] = set()
        for k in list(self._slot_held_keys.get(slot, ())):
            self.set_key(k, False, slot=slot)
        self._slot_held_keys[slot] = set()
        for m in list(self._slot_held_mouse.get(slot, ())):
            self.set_mouse_button(m, False, slot=slot)
        self._slot_held_mouse[slot] = set()

    def reset_all(self) -> None:
        """Release all player gamepads, held keys, and held mouse buttons."""
        for slot in range(MAX_SLOTS):
            if slot in self.gamepads or slot in self._slot_last_btns:
                self.set_gamepad_state(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0, slot=slot)
        self._slot_held_keys.clear()
        self._slot_held_mouse.clear()
        self._slot_fallback_keys.clear()
        self._slot_fallback_mouse.clear()
        for key_name in list(self._held_keys):
            self.set_key(key_name, False)
        for btn in list(self._held_mouse):
            self.set_mouse_button(btn, False)

    @staticmethod
    def _send_mouse(dx: int = 0, dy: int = 0, mouse_data: int = 0, flags: int = 0) -> None:
        inp = INPUT(
            type=INPUT_MOUSE,
            union=_INPUT_UNION(
                mi=MOUSEINPUT(
                    dx=dx,
                    dy=dy,
                    mouseData=ctypes.c_ulong(mouse_data).value,
                    dwFlags=flags,
                    time=0,
                    dwExtraInfo=0,
                )
            ),
        )
        _user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(INPUT))

    @staticmethod
    def _send_keyboard(wvk: int, wscan: int, flags: int) -> None:
        inp = INPUT(
            type=INPUT_KEYBOARD,
            union=_INPUT_UNION(
                ki=KEYBDINPUT(
                    wVk=wvk,
                    wScan=wscan,
                    dwFlags=flags,
                    time=0,
                    dwExtraInfo=0,
                )
            ),
        )
        _user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(INPUT))
