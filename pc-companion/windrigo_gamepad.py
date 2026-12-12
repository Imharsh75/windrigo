"""
Windrigo v3 PC Gamepad Emulation Engine
- Primary: Native Xbox 360 & DualShock 4 virtual controller via `vgamepad` (ViGEmBus)
- First-Run Setup: Detects missing ViGEmBus driver on Windows and prompts user to run
  the bundled installer (via Win32 ShellExecuteW elevation, never shell=True)
- Automatic Fallback: Responsive FPS/Action Keyboard & Mouse mapping
  (Left Stick -> WASD, Right Stick -> Mouse Look, R2/L2 -> Left/Right Click,
   A -> Space, B -> Ctrl, X -> R, Y -> E, L1 -> Q, R1 -> F, L3 -> Shift,
   Start -> Esc, Select -> Tab, D-Pad -> 1/2/3/4)
- Safety Watchdog: Releases all held sticks/keys automatically on stop or 1.5s idle timeout
"""

import ctypes
from ctypes import wintypes
import glob
import os
import sys
import threading
import time
from typing import Dict, Optional, Set, Tuple

IS_WINDOWS = (os.name == "nt")

# Bitmask matching Android GamepadState (uint16 big-endian)
BTN_A = 1 << 0          # Xbox A / PS Cross
BTN_B = 1 << 1          # Xbox B / PS Circle
BTN_X = 1 << 2          # Xbox X / PS Square
BTN_Y = 1 << 3          # Xbox Y / PS Triangle
BTN_L1 = 1 << 4         # LB / L1
BTN_R1 = 1 << 5         # RB / R1
BTN_SELECT = 1 << 6     # View / Share
BTN_START = 1 << 7      # Menu / Options
BTN_L3 = 1 << 8         # Left Stick Click
BTN_R3 = 1 << 9         # Right Stick Click
BTN_DPAD_UP = 1 << 10
BTN_DPAD_DOWN = 1 << 11
BTN_DPAD_LEFT = 1 << 12
BTN_DPAD_RIGHT = 1 << 13
BTN_GUIDE = 1 << 14     # Xbox Guide / PS Button

LAYOUT_XBOX = 0
LAYOUT_PLAYSTATION = 1

try:
    import vgamepad as vg
    HAS_VGAMEPAD = True
except Exception:
    vg = None
    HAS_VGAMEPAD = False

try:
    from pynput.keyboard import Controller as PynputKeyboard, Key as PynputKey
    from pynput.mouse import Button as PynputMouseButton, Controller as PynputMouse
    HAS_PYNPUT = True
except Exception:
    PynputKeyboard = None
    PynputKey = None
    PynputMouseButton = None
    PynputMouse = None
    HAS_PYNPUT = False


USER32 = ctypes.windll.user32 if IS_WINDOWS else None
if IS_WINDOWS and USER32 is not None:
    USER32.keybd_event.argtypes = [wintypes.BYTE, wintypes.BYTE, wintypes.DWORD, ctypes.c_ulonglong]
    USER32.keybd_event.restype = None
    USER32.mouse_event.argtypes = [wintypes.DWORD, ctypes.c_long, ctypes.c_long, ctypes.c_long, ctypes.c_ulonglong]
    USER32.mouse_event.restype = None

KEYEVENTF_KEYUP = 0x0002
MOUSEEVENTF_MOVE = 0x0001
MOUSEEVENTF_LEFTDOWN = 0x0002
MOUSEEVENTF_LEFTUP = 0x0004
MOUSEEVENTF_RIGHTDOWN = 0x0008
MOUSEEVENTF_RIGHTUP = 0x0010

# Virtual Key codes for FPS/Action fallback on Windows
VK_MAP: Dict[str, int] = {
    "w": 0x57,
    "a": 0x41,
    "s": 0x53,
    "d": 0x44,
    "space": 0x20,
    "ctrl": 0xA2,   # VK_LCONTROL
    "shift": 0xA0,  # VK_LSHIFT
    "r": 0x52,
    "e": 0x45,
    "q": 0x51,
    "f": 0x46,
    "v": 0x56,
    "esc": 0x1B,
    "tab": 0x09,
    "1": 0x31,
    "2": 0x32,
    "3": 0x33,
    "4": 0x34,
}


def find_bundled_vigembus_installer() -> Optional[str]:
    """
    Locates a bundled ViGEmBus installer executable from PyInstaller's _MEIPASS,
    the local drivers/ folder, or inside the installed vgamepad package.
    """
    search_roots = []
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        search_roots.append(meipass)
        search_roots.append(os.path.join(meipass, "drivers"))
        search_roots.append(os.path.join(meipass, "vgamepad"))

    base_dir = os.path.dirname(os.path.abspath(__file__))
    search_roots.append(os.path.join(base_dir, "drivers"))
    search_roots.append(base_dir)

    if HAS_VGAMEPAD and vg is not None:
        vg_dir = os.path.dirname(os.path.abspath(vg.__file__))
        search_roots.append(vg_dir)

    patterns = ("*ViGEmBus*.exe", "*ViGEmBus*.msi", "*vigem*.exe")
    for root in search_roots:
        if not root or not os.path.isdir(root):
            continue
        for pat in patterns:
            matches = glob.glob(os.path.join(root, "**", pat), recursive=True)
            for match in matches:
                real = os.path.realpath(match)
                if os.path.isfile(real):
                    return real
    return None


class FpsKeyboardMouseFallback:
    """
    Low-latency FPS/Action Keyboard & Mouse fallback used when ViGEmBus is
    unavailable or the user skips driver installation.
    """

    STICK_DEADZONE = 9500
    LOOK_DEADZONE = 4200
    LOOK_SENSITIVITY = 22.0
    TRIGGER_THRESHOLD = 64

    def __init__(self):
        self._held_keys: Set[str] = set()
        self._left_mouse_down: bool = False
        self._right_mouse_down: bool = False
        self._rem_mx: float = 0.0
        self._rem_my: float = 0.0
        self._pynput_kb = PynputKeyboard() if (not IS_WINDOWS and HAS_PYNPUT) else None
        self._pynput_mouse = PynputMouse() if (not IS_WINDOWS and HAS_PYNPUT) else None

    def apply_state(self, buttons: int, lx: int, ly: int, rx: int, ry: int, l2: int, r2: int) -> None:
        desired: Set[str] = set()

        # Left Stick -> WASD movement
        if ly > self.STICK_DEADZONE:
            desired.add("w")
        elif ly < -self.STICK_DEADZONE:
            desired.add("s")
        if lx < -self.STICK_DEADZONE:
            desired.add("a")
        elif lx > self.STICK_DEADZONE:
            desired.add("d")

        # Face, shoulder, stick click, start/select & D-pad -> FPS/Action bindings
        if buttons & BTN_A:
            desired.add("space")
        if buttons & BTN_B:
            desired.add("ctrl")
        if buttons & BTN_X:
            desired.add("r")
        if buttons & BTN_Y:
            desired.add("e")
        if buttons & BTN_L1:
            desired.add("q")
        if buttons & BTN_R1:
            desired.add("f")
        if buttons & BTN_L3:
            desired.add("shift")
        if buttons & BTN_R3:
            desired.add("v")
        if buttons & BTN_START:
            desired.add("esc")
        if buttons & BTN_SELECT:
            desired.add("tab")
        if buttons & BTN_DPAD_UP:
            desired.add("1")
        if buttons & BTN_DPAD_RIGHT:
            desired.add("2")
        if buttons & BTN_DPAD_DOWN:
            desired.add("3")
        if buttons & BTN_DPAD_LEFT:
            desired.add("4")

        # Release unpressed keys first, then press newly active keys
        for key in list(self._held_keys - desired):
            self._emit_key(key, down=False)
            self._held_keys.discard(key)
        for key in list(desired - self._held_keys):
            self._emit_key(key, down=True)
            self._held_keys.add(key)

        # Analog Triggers -> R2 = Fire (Left Click), L2 = Aim (Right Click)
        want_left = r2 >= self.TRIGGER_THRESHOLD
        want_right = l2 >= self.TRIGGER_THRESHOLD
        if want_left != self._left_mouse_down:
            self._emit_mouse_button(left=True, down=want_left)
            self._left_mouse_down = want_left
        if want_right != self._right_mouse_down:
            self._emit_mouse_button(left=False, down=want_right)
            self._right_mouse_down = want_right

        # Right Stick -> Smooth quadratic mouse look
        mag_x = 0.0 if abs(rx) < self.LOOK_DEADZONE else (rx / 32767.0)
        mag_y = 0.0 if abs(ry) < self.LOOK_DEADZONE else (-ry / 32767.0)  # screen Y+ is down
        if mag_x != 0.0 or mag_y != 0.0:
            dx = mag_x * abs(mag_x) * self.LOOK_SENSITIVITY
            dy = mag_y * abs(mag_y) * self.LOOK_SENSITIVITY
            self._rem_mx += dx
            self._rem_my += dy
            ix = int(self._rem_mx)
            iy = int(self._rem_my)
            if ix != 0 or iy != 0:
                self._rem_mx -= ix
                self._rem_my -= iy
                self._emit_mouse_move(ix, iy)
        else:
            self._rem_mx = 0.0
            self._rem_my = 0.0

    def release_all(self) -> None:
        for key in list(self._held_keys):
            self._emit_key(key, down=False)
        self._held_keys.clear()
        if self._left_mouse_down:
            self._emit_mouse_button(left=True, down=False)
            self._left_mouse_down = False
        if self._right_mouse_down:
            self._emit_mouse_button(left=False, down=False)
            self._right_mouse_down = False
        self._rem_mx = 0.0
        self._rem_my = 0.0

    def _emit_key(self, key: str, down: bool) -> None:
        if IS_WINDOWS and USER32 is not None:
            vk = VK_MAP.get(key)
            if vk is not None:
                flags = 0 if down else KEYEVENTF_KEYUP
                try:
                    USER32.keybd_event(vk, 0, flags, 0)
                except Exception:
                    pass
            return

        if self._pynput_kb is not None and PynputKey is not None:
            special = {
                "space": PynputKey.space,
                "ctrl": PynputKey.ctrl_l,
                "shift": PynputKey.shift_l,
                "esc": PynputKey.esc,
                "tab": PynputKey.tab,
            }
            target = special.get(key, key)
            try:
                if down:
                    self._pynput_kb.press(target)
                else:
                    self._pynput_kb.release(target)
            except Exception:
                pass

    def _emit_mouse_button(self, left: bool, down: bool) -> None:
        if IS_WINDOWS and USER32 is not None:
            if left:
                flag = MOUSEEVENTF_LEFTDOWN if down else MOUSEEVENTF_LEFTUP
            else:
                flag = MOUSEEVENTF_RIGHTDOWN if down else MOUSEEVENTF_RIGHTUP
            try:
                USER32.mouse_event(flag, 0, 0, 0, 0)
            except Exception:
                pass
            return

        if self._pynput_mouse is not None and PynputMouseButton is not None:
            btn = PynputMouseButton.left if left else PynputMouseButton.right
            try:
                if down:
                    self._pynput_mouse.press(btn)
                else:
                    self._pynput_mouse.release(btn)
            except Exception:
                pass

    def _emit_mouse_move(self, dx: int, dy: int) -> None:
        if IS_WINDOWS and USER32 is not None:
            try:
                USER32.mouse_event(MOUSEEVENTF_MOVE, dx, dy, 0, 0)
            except Exception:
                pass
            return

        if self._pynput_mouse is not None:
            try:
                self._pynput_mouse.move(dx, dy)
            except Exception:
                pass


class GamepadEngine:
    """
    Thread-safe controller emulation manager for Windrigo Gaming Mode.
    Tries native ViGEmBus (`vgamepad`) first, offers a safe first-run installer
    prompt on Windows if missing, and falls back seamlessly to WASD + Mouse Look.
    """

    IDLE_RESET_SECONDS = 1.5

    def __init__(self):
        self._lock = threading.RLock()
        self._active = False
        self._layout = LAYOUT_XBOX
        self._mode = "idle"  # "xbox360" | "ds4" | "wasd_fallback" | "idle"
        self._vigembus_installed = False
        self._prompted_installer = False
        self._pad = None
        self._fallback = FpsKeyboardMouseFallback()
        self._last_packet_ts = 0.0
        self._watchdog_thread: Optional[threading.Thread] = None
        self._stop_watchdog = threading.Event()

    @property
    def driver_mode(self) -> str:
        with self._lock:
            return self._mode

    @property
    def vigembus_installed(self) -> bool:
        with self._lock:
            return self._vigembus_installed

    def start_session(self, layout: str = "xbox") -> Dict[str, object]:
        """
        Activates Gaming Mode in the requested layout ('xbox' or 'playstation').
        Performs first-run ViGEmBus driver detection and falls back cleanly to
        FPS/Action WASD + Mouse Look if ViGEmBus is absent or user declines setup.
        """
        desired_layout = LAYOUT_PLAYSTATION if str(layout).lower().startswith("play") else LAYOUT_XBOX
        with self._lock:
            self._layout = desired_layout
            self._active = True
            self._last_packet_ts = time.monotonic()

            if self._init_vgamepad_locked(desired_layout):
                self._start_watchdog_locked()
                label = "DualShock 4 (ViGEmBus)" if desired_layout == LAYOUT_PLAYSTATION else "Xbox 360 (ViGEmBus)"
                return {
                    "ok": True,
                    "driver_mode": self._mode,
                    "vigembus_installed": True,
                    "message": f"Native {label} controller active.",
                }

            # ViGEmBus missing on Windows -> prompt user once on first launch
            should_prompt = IS_WINDOWS and not self._prompted_installer
            if should_prompt:
                self._prompted_installer = True

        if should_prompt:
            installer_launched = self._prompt_vigembus_install()
            if installer_launched:
                # Re-check once after installer returns in case user finished quickly
                with self._lock:
                    if self._init_vgamepad_locked(desired_layout):
                        self._start_watchdog_locked()
                        label = "DualShock 4 (ViGEmBus)" if desired_layout == LAYOUT_PLAYSTATION else "Xbox 360 (ViGEmBus)"
                        return {
                            "ok": True,
                            "driver_mode": self._mode,
                            "vigembus_installed": True,
                            "message": f"ViGEmBus installed! Native {label} controller active.",
                        }

        # Seamless FPS/Action WASD + Mouse Look fallback
        with self._lock:
            self._teardown_vgamepad_locked()
            self._mode = "wasd_fallback"
            self._vigembus_installed = False
            self._start_watchdog_locked()
            return {
                "ok": True,
                "driver_mode": "wasd_fallback",
                "vigembus_installed": False,
                "message": "ViGEmBus not active — using FPS/Action WASD + Mouse Look fallback.",
            }

    def stop_session(self) -> None:
        with self._lock:
            self._active = False
            self._stop_watchdog.set()
            self._fallback.release_all()
            self._teardown_vgamepad_locked()
            self._mode = "idle"

    def apply_packet(
        self,
        layout_flag: int,
        buttons: int,
        lx: int,
        ly: int,
        rx: int,
        ry: int,
        l2: int,
        r2: int,
    ) -> None:
        """Applies a verified 12-byte binary UDP gamepad state frame."""
        with self._lock:
            if not self._active:
                # Auto-arm fallback/vgamepad if UDP frames arrive directly
                self._active = True
                if not self._init_vgamepad_locked(layout_flag):
                    self._mode = "wasd_fallback"
                self._start_watchdog_locked()

            self._last_packet_ts = time.monotonic()

            # Switch virtual controller type on the fly if user toggles Xbox/PS in HUD
            if layout_flag in (LAYOUT_XBOX, LAYOUT_PLAYSTATION) and layout_flag != self._layout:
                self._layout = layout_flag
                if self._vigembus_installed:
                    self._init_vgamepad_locked(layout_flag)

            if self._pad is not None and HAS_VGAMEPAD and vg is not None:
                try:
                    if self._mode == "ds4":
                        self._apply_ds4_locked(buttons, lx, ly, rx, ry, l2, r2)
                    else:
                        self._apply_x360_locked(buttons, lx, ly, rx, ry, l2, r2)
                    return
                except Exception:
                    # Driver dropped mid-session -> fall back safely
                    self._teardown_vgamepad_locked()
                    self._mode = "wasd_fallback"

            self._fallback.apply_state(buttons, lx, ly, rx, ry, l2, r2)

    def _init_vgamepad_locked(self, layout: int) -> bool:
        if not IS_WINDOWS or not HAS_VGAMEPAD or vg is None:
            return False
        target_mode = "ds4" if layout == LAYOUT_PLAYSTATION else "xbox360"
        if self._pad is not None and self._mode == target_mode:
            return True
        self._teardown_vgamepad_locked()
        try:
            if layout == LAYOUT_PLAYSTATION:
                self._pad = vg.VDS4Gamepad()
                self._mode = "ds4"
            else:
                self._pad = vg.VX360Gamepad()
                self._mode = "xbox360"
            self._vigembus_installed = True
            return True
        except Exception:
            self._pad = None
            self._vigembus_installed = False
            return False

    def _teardown_vgamepad_locked(self) -> None:
        if self._pad is not None:
            try:
                self._pad.reset()
                self._pad.update()
            except Exception:
                pass
            self._pad = None

    def _apply_x360_locked(self, buttons: int, lx: int, ly: int, rx: int, ry: int, l2: int, r2: int) -> None:
        pad = self._pad
        pad.reset()
        xb = vg.XUSB_BUTTON
        mapping = (
            (BTN_A, xb.XUSB_GAMEPAD_A),
            (BTN_B, xb.XUSB_GAMEPAD_B),
            (BTN_X, xb.XUSB_GAMEPAD_X),
            (BTN_Y, xb.XUSB_GAMEPAD_Y),
            (BTN_L1, xb.XUSB_GAMEPAD_LEFT_SHOULDER),
            (BTN_R1, xb.XUSB_GAMEPAD_RIGHT_SHOULDER),
            (BTN_SELECT, xb.XUSB_GAMEPAD_BACK),
            (BTN_START, xb.XUSB_GAMEPAD_START),
            (BTN_L3, xb.XUSB_GAMEPAD_LEFT_THUMB),
            (BTN_R3, xb.XUSB_GAMEPAD_RIGHT_THUMB),
            (BTN_DPAD_UP, xb.XUSB_GAMEPAD_DPAD_UP),
            (BTN_DPAD_DOWN, xb.XUSB_GAMEPAD_DPAD_DOWN),
            (BTN_DPAD_LEFT, xb.XUSB_GAMEPAD_DPAD_LEFT),
            (BTN_DPAD_RIGHT, xb.XUSB_GAMEPAD_DPAD_RIGHT),
            (BTN_GUIDE, xb.XUSB_GAMEPAD_GUIDE),
        )
        for bit, code in mapping:
            if buttons & bit:
                pad.press_button(button=code)

        pad.left_trigger(value=max(0, min(255, int(l2))))
        pad.right_trigger(value=max(0, min(255, int(r2))))
        pad.left_joystick(x_value=max(-32768, min(32767, int(lx))), y_value=max(-32768, min(32767, int(ly))))
        pad.right_joystick(x_value=max(-32768, min(32767, int(rx))), y_value=max(-32768, min(32767, int(ry))))
        pad.update()

    def _apply_ds4_locked(self, buttons: int, lx: int, ly: int, rx: int, ry: int, l2: int, r2: int) -> None:
        pad = self._pad
        pad.reset()
        ds = vg.DS4_BUTTONS
        mapping = (
            (BTN_A, ds.DS4_BUTTON_CROSS),
            (BTN_B, ds.DS4_BUTTON_CIRCLE),
            (BTN_X, ds.DS4_BUTTON_SQUARE),
            (BTN_Y, ds.DS4_BUTTON_TRIANGLE),
            (BTN_L1, ds.DS4_BUTTON_SHOULDER_LEFT),
            (BTN_R1, ds.DS4_BUTTON_SHOULDER_RIGHT),
            (BTN_SELECT, ds.DS4_BUTTON_SHARE),
            (BTN_START, ds.DS4_BUTTON_OPTIONS),
            (BTN_L3, ds.DS4_BUTTON_THUMB_LEFT),
            (BTN_R3, ds.DS4_BUTTON_THUMB_RIGHT),
        )
        for bit, code in mapping:
            if buttons & bit:
                pad.press_button(button=code)

        if buttons & BTN_GUIDE:
            try:
                pad.press_special_button(special_button=vg.DS4_SPECIAL_BUTTONS.DS4_SPECIAL_BUTTON_PS)
            except Exception:
                pass

        # 8-way D-Pad hat mapping
        up = bool(buttons & BTN_DPAD_UP)
        down = bool(buttons & BTN_DPAD_DOWN)
        left = bool(buttons & BTN_DPAD_LEFT)
        right = bool(buttons & BTN_DPAD_RIGHT)
        dpad = vg.DS4_DPAD_DIRECTIONS
        if up and right:
            pad.directional_pad(direction=dpad.DS4_BUTTON_DPAD_NORTHEAST)
        elif up and left:
            pad.directional_pad(direction=dpad.DS4_BUTTON_DPAD_NORTHWEST)
        elif down and right:
            pad.directional_pad(direction=dpad.DS4_BUTTON_DPAD_SOUTHEAST)
        elif down and left:
            pad.directional_pad(direction=dpad.DS4_BUTTON_DPAD_SOUTHWEST)
        elif up:
            pad.directional_pad(direction=dpad.DS4_BUTTON_DPAD_NORTH)
        elif down:
            pad.directional_pad(direction=dpad.DS4_BUTTON_DPAD_SOUTH)
        elif left:
            pad.directional_pad(direction=dpad.DS4_BUTTON_DPAD_WEST)
        elif right:
            pad.directional_pad(direction=dpad.DS4_BUTTON_DPAD_EAST)
        else:
            pad.directional_pad(direction=dpad.DS4_BUTTON_DPAD_NONE)

        pad.left_trigger(value=max(0, min(255, int(l2))))
        pad.right_trigger(value=max(0, min(255, int(r2))))
        # DS4 expects float (-1..1) or 0..255; left_joystick_float handles cross-version cleanly
        pad.left_joystick_float(
            x_value_float=max(-1.0, min(1.0, lx / 32767.0)),
            y_value_float=max(-1.0, min(1.0, -ly / 32767.0)),
        )
        pad.right_joystick_float(
            x_value_float=max(-1.0, min(1.0, rx / 32767.0)),
            y_value_float=max(-1.0, min(1.0, -ry / 32767.0)),
        )
        pad.update()

    def _prompt_vigembus_install(self) -> bool:
        """
        Shows a native Windows prompt asking whether to install the bundled ViGEmBus driver.
        Uses ShellExecuteW ('runas') on a verified bundled installer path (never shell=True).
        """
        if not IS_WINDOWS:
            return False
        installer = find_bundled_vigembus_installer()
        title = "Windrigo Gaming — Install ViGEmBus Controller Driver?"
        if installer:
            body = (
                "Native Xbox 360 / DualShock 4 emulation requires the ViGEmBus driver.\n\n"
                "Click YES to launch the bundled ViGEmBus installer now, or NO to use "
                "automatic FPS/Action Keyboard & Mouse fallback (WASD + Mouse Look)."
            )
        else:
            body = (
                "ViGEmBus virtual controller driver was not detected on this PC.\n\n"
                "Windrigo will automatically use FPS/Action Keyboard & Mouse fallback "
                "(WASD + Mouse Look). You can install ViGEmBus anytime to enable native console emulation."
            )

        try:
            MB_YESNO = 0x00000004
            MB_OK = 0x00000000
            MB_ICONINFORMATION = 0x00000040
            MB_TOPMOST = 0x00040000
            IDYES = 6
            flags = (MB_YESNO if installer else MB_OK) | MB_ICONINFORMATION | MB_TOPMOST
            res = ctypes.windll.user32.MessageBoxW(None, body, title, flags)
            if installer and res == IDYES:
                # Safe elevated launch without invoking any command shell
                ret = ctypes.windll.shell32.ShellExecuteW(None, "runas", installer, None, os.path.dirname(installer), 1)
                return int(ret) > 32
        except Exception:
            pass
        return False

    def _start_watchdog_locked(self) -> None:
        if self._watchdog_thread and self._watchdog_thread.is_alive():
            return
        self._stop_watchdog.clear()
        self._watchdog_thread = threading.Thread(
            target=self._watchdog_loop,
            name="windrigo-gamepad-watchdog",
            daemon=True,
        )
        self._watchdog_thread.start()

    def _watchdog_loop(self) -> None:
        while not self._stop_watchdog.wait(0.4):
            with self._lock:
                if not self._active:
                    break
                if self._last_packet_ts > 0 and (time.monotonic() - self._last_packet_ts) > self.IDLE_RESET_SECONDS:
                    # Zero held inputs safely if connection drops mid-press
                    self._fallback.release_all()
                    if self._pad is not None:
                        try:
                            self._pad.reset()
                            self._pad.update()
                        except Exception:
                            pass
                    self._last_packet_ts = 0.0
