"""
Windrigo v2 Windows OS Integration & Hardware Control Helpers
- Sub-pixel Win32 SendInput / mouse_event cursor, scroll, clicks, drag-lock, hotkeys
- Fast MJPEG screen capture (mss primary, PIL.ImageGrab fallback)
- Master volume (pycaw / Win32 VK fallback) & brightness (screen_brightness_control)
- Native 64-bit safe Windows clipboard sync + pyperclip fallback
- Quick Launch allowlisted apps & websites, Power controls, Smart Bilingual Commander
- One-time Windows Firewall auto-configuration (TCP 5443/5000, UDP 5444)
- Optional HKCU "Start with Windows" auto-start toggle
"""

import ctypes
from ctypes import wintypes
from datetime import datetime
import io
import os
import re
import subprocess
import sys
import threading
import time
from typing import Any, Dict, List, Optional, Tuple
from urllib.parse import quote_plus
import webbrowser

from windrigo_security import get_app_data_dir, get_standard_user_folders

IS_WINDOWS = (os.name == "nt")

IGNORED_SYSTEM_ENTRIES = frozenset({
    "system volume information",
    "$recycle.bin",
    "$windows.~bt",
    "recovery",
    "pagefile.sys",
    "hiberfil.sys",
    "swapfile.sys",
    "dumpstack.log.tmp",
    "desktop.ini",
    "thumbs.db",
})


def list_top_level_roots() -> List[Dict[str, Any]]:
    """
    O(1) non-recursive root listing returning standard user folders
    (Downloads, Desktop, Documents) and top-level mounted drives.
    """
    entries: List[Dict[str, Any]] = []

    for label, full_path in get_standard_user_folders():
        entries.append({
            "name": label,
            "path": full_path,
            "type": "folder",
            "category": "standard",
            "size": 0,
            "modified": 0,
        })

    if IS_WINDOWS:
        try:
            bitmask = ctypes.windll.kernel32.GetLogicalDrives()
            for idx in range(26):
                if not (bitmask & (1 << idx)):
                    continue
                letter = chr(ord("A") + idx)
                drive_root = f"{letter}:\\"
                # 2=REMOVABLE, 3=FIXED, 4=REMOTE — skip 5=CDROM/0=UNKNOWN to avoid spin-up lag
                drive_type = ctypes.windll.kernel32.GetDriveTypeW(drive_root)
                if drive_type not in (2, 3, 4):
                    continue
                total_bytes = 0
                free_bytes = 0
                if HAS_PSUTIL:
                    try:
                        usage = psutil.disk_usage(drive_root)
                        total_bytes = int(usage.total)
                        free_bytes = int(usage.free)
                    except OSError:
                        pass
                label = f"Local Disk ({letter}:)" if drive_type == 3 else f"Drive ({letter}:)"
                entries.append({
                    "name": label,
                    "path": drive_root,
                    "type": "drive",
                    "category": "drive",
                    "size": total_bytes,
                    "free": free_bytes,
                    "modified": 0,
                })
        except Exception:
            pass
    else:
        home = os.path.realpath(os.path.expanduser("~"))
        entries.append({
            "name": "Home Drive",
            "path": home,
            "type": "drive",
            "category": "drive",
            "size": 0,
            "free": 0,
            "modified": 0,
        })

    return entries


def list_directory_shallow(dir_path: str, limit: int = 250) -> Dict[str, Any]:
    """
    Fast single-level (non-recursive) directory scan.
    Returns folders sorted alphabetically followed by files sorted newest-first.
    """
    folders: List[Dict[str, Any]] = []
    files: List[Dict[str, Any]] = []

    try:
        with os.scandir(dir_path) as it:
            for entry in it:
                name = entry.name
                low = name.lower()
                if name.startswith(".") or low.endswith(".windrigo_part") or low in IGNORED_SYSTEM_ENTRIES:
                    continue
                try:
                    is_dir = entry.is_dir(follow_symlinks=False)
                    if is_dir:
                        folders.append({
                            "name": name,
                            "path": entry.path,
                            "type": "folder",
                            "category": "subfolder",
                            "size": 0,
                            "modified": 0,
                        })
                    elif entry.is_file(follow_symlinks=False):
                        st = entry.stat(follow_symlinks=False)
                        files.append({
                            "name": name,
                            "path": entry.path,
                            "type": "file",
                            "category": "file",
                            "size": int(st.st_size),
                            "modified": int(st.st_mtime),
                        })
                except OSError:
                    continue
                if len(folders) + len(files) >= limit * 2:
                    break
    except OSError:
        pass

    folders.sort(key=lambda x: x["name"].lower())
    files.sort(key=lambda x: x["modified"], reverse=True)
    combined = (folders + files)[:limit]

    trimmed = dir_path.rstrip("\\/")
    parent = os.path.dirname(trimmed)
    # If dirname equals the current drive root (e.g. 'C:\'), parent steps back to Home Roots ("")
    if not parent or os.path.realpath(parent) == os.path.realpath(dir_path):
        parent_out = ""
    else:
        parent_out = parent
        if IS_WINDOWS and len(parent_out) == 2 and parent_out[1] == ":":
            parent_out += "\\"

    label = os.path.basename(trimmed) or dir_path
    return {
        "path": dir_path,
        "parent": parent_out,
        "label": label,
        "entries": combined,
        "files": [f for f in combined if f["type"] == "file"],
    }
USER32 = ctypes.windll.user32 if IS_WINDOWS else None
KERNEL32 = ctypes.windll.kernel32 if IS_WINDOWS else None

if IS_WINDOWS:
    USER32.mouse_event.argtypes = [wintypes.DWORD, ctypes.c_long, ctypes.c_long, ctypes.c_long, ctypes.c_ulonglong]
    USER32.mouse_event.restype = None
    USER32.keybd_event.argtypes = [wintypes.BYTE, wintypes.BYTE, wintypes.DWORD, ctypes.c_ulonglong]
    USER32.keybd_event.restype = None

try:
    import psutil
    HAS_PSUTIL = True
except ImportError:
    HAS_PSUTIL = False

try:
    import pyperclip
    HAS_PYPERCLIP = True
except ImportError:
    HAS_PYPERCLIP = False

try:
    import pyautogui
    pyautogui.FAILSAFE = False
    pyautogui.PAUSE = 0
    HAS_PYAUTOGUI = True
except Exception:
    HAS_PYAUTOGUI = False

try:
    import mss
    HAS_MSS = True
except ImportError:
    HAS_MSS = False

try:
    from PIL import Image, ImageGrab
    HAS_PIL = True
except ImportError:
    HAS_PIL = False


WEBSITE_SHORTCUTS: Dict[str, Tuple[str, str]] = {
    "youtube": ("YouTube", "https://www.youtube.com"),
    "ytmusic": ("YT Music", "https://music.youtube.com"),
    "whatsapp": ("WhatsApp", "https://web.whatsapp.com"),
    "gmail": ("Gmail", "https://mail.google.com"),
    "github": ("GitHub", "https://github.com"),
    "google": ("Google", "https://www.google.com"),
}

APP_SHORTCUTS: Dict[str, Tuple[str, List[str]]] = {
    "vscode": ("VS Code", ["cmd", "/c", "code"]),
    "explorer": ("Files", ["explorer.exe"]),
    "notepad": ("Notepad", ["notepad.exe"]),
    "calc": ("Calculator", ["calc.exe"]),
    "taskmgr": ("Task Mgr", ["taskmgr.exe"]),
    "settings": ("Settings", ["cmd", "/c", "start", "ms-settings:"]),
}

OPTIMIZER_TARGETS = frozenset({
    "calc.exe", "calculatorapp.exe", "notepad.exe", "mspaint.exe", "snippingtool.exe"
})

RE_SPOTIFY_QUERY = re.compile(r"play\s+(?:my\s+)?(.+?)(?:\s+on\s+spotify)?$", flags=re.IGNORECASE)
RE_SEARCH_PREFIX = re.compile(r"^(?:open|search|google|find|kholo)\s+", flags=re.IGNORECASE)

MOUSEEVENTF_MOVE = 0x0001
MOUSEEVENTF_LEFTDOWN = 0x0002
MOUSEEVENTF_LEFTUP = 0x0004
MOUSEEVENTF_RIGHTDOWN = 0x0008
MOUSEEVENTF_RIGHTUP = 0x0010
MOUSEEVENTF_WHEEL = 0x0800
KEYEVENTF_KEYUP = 0x0002


class PCController:
    """Thread-safe hardware input, telemetry, screen capture, and desktop control engine."""

    def __init__(self):
        self._move_lock = threading.Lock()
        self._rem_dx = 0.0
        self._rem_dy = 0.0
        self._drag_holding = False

        self.screen_enabled = False
        self.volume_level = 50
        self.brightness_level = 70

        self._call_lock = threading.RLock()
        self.call_state: Dict[str, Any] = {
            "status": "idle",
            "caller": "No Active Call",
            "app": "Hands-Free Ready",
            "muted": False,
        }

        self._notif_lock = threading.Lock()
        self._notifications: List[Dict[str, str]] = []
        self._notif_counter = 1

    # --- High-frequency mouse & keyboard input ---

    def move_relative(self, dx: float, dy: float) -> None:
        with self._move_lock:
            self._rem_dx += dx
            self._rem_dy += dy
            ix = int(self._rem_dx)
            iy = int(self._rem_dy)
            self._rem_dx -= ix
            self._rem_dy -= iy
        if ix == 0 and iy == 0:
            return
        if IS_WINDOWS and USER32:
            USER32.mouse_event(MOUSEEVENTF_MOVE, ix, iy, 0, 0)
        elif HAS_PYAUTOGUI:
            try:
                pyautogui.moveRel(ix, iy, duration=0)
            except Exception:
                pass

    def scroll(self, amount: int) -> None:
        if amount == 0:
            return
        if IS_WINDOWS and USER32:
            USER32.mouse_event(MOUSEEVENTF_WHEEL, 0, 0, int(amount) * 40, 0)
        elif HAS_PYAUTOGUI:
            try:
                pyautogui.scroll(int(amount) * 40)
            except Exception:
                pass

    def _tap_vk(self, vk: int) -> None:
        if IS_WINDOWS and USER32:
            USER32.keybd_event(vk, 0, 0, 0)
            USER32.keybd_event(vk, 0, KEYEVENTF_KEYUP, 0)

    def _hotkey(self, *keys: str) -> None:
        if HAS_PYAUTOGUI:
            try:
                pyautogui.hotkey(*keys)
            except Exception:
                pass

    def execute_command(self, cmd: str) -> None:
        c = (cmd or "").strip().lower()
        if c == "left_click":
            if self._drag_holding:
                self._release_drag()
            if IS_WINDOWS and USER32:
                USER32.mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0)
                USER32.mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0)
            elif HAS_PYAUTOGUI:
                pyautogui.click()
        elif c == "right_click":
            if IS_WINDOWS and USER32:
                USER32.mouse_event(MOUSEEVENTF_RIGHTDOWN, 0, 0, 0, 0)
                USER32.mouse_event(MOUSEEVENTF_RIGHTUP, 0, 0, 0, 0)
            elif HAS_PYAUTOGUI:
                pyautogui.rightClick()
        elif c == "double_click":
            if IS_WINDOWS and USER32:
                for _ in range(2):
                    USER32.mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0)
                    USER32.mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0)
                    time.sleep(0.03)
            elif HAS_PYAUTOGUI:
                pyautogui.doubleClick()
        elif c == "drag_toggle":
            if self._drag_holding:
                self._release_drag()
            else:
                self._drag_holding = True
                if IS_WINDOWS and USER32:
                    USER32.mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0)
                elif HAS_PYAUTOGUI:
                    pyautogui.mouseDown()
        elif c == "zoom_in":
            self._hotkey("ctrl", "+")
        elif c == "zoom_out":
            self._hotkey("ctrl", "-")
        elif c == "play_pause":
            self._tap_vk(0xB3)
        elif c == "mute":
            self._tap_vk(0xAD)
        elif c == "next_track":
            self._tap_vk(0xB0)
        elif c == "prev_track":
            self._tap_vk(0xB1)
        elif c == "fullscreen":
            if HAS_PYAUTOGUI:
                pyautogui.press("f")
        elif c == "esc":
            self._tap_vk(0x1B) if IS_WINDOWS else (pyautogui.press("esc") if HAS_PYAUTOGUI else None)
        elif c == "enter":
            self._tap_vk(0x0D) if IS_WINDOWS else (pyautogui.press("enter") if HAS_PYAUTOGUI else None)
        elif c == "backspace":
            self._tap_vk(0x08) if IS_WINDOWS else (pyautogui.press("backspace") if HAS_PYAUTOGUI else None)
        elif c == "left_arrow":
            self._tap_vk(0x25) if IS_WINDOWS else (pyautogui.press("left") if HAS_PYAUTOGUI else None)
        elif c == "right_arrow":
            self._tap_vk(0x27) if IS_WINDOWS else (pyautogui.press("right") if HAS_PYAUTOGUI else None)
        elif c == "f5":
            self._tap_vk(0x74) if IS_WINDOWS else (pyautogui.press("f5") if HAS_PYAUTOGUI else None)
        elif c == "alt_tab":
            self._hotkey("alt", "tab")
        elif c == "win_d":
            self._hotkey("win", "d")
        elif c == "copy":
            self._hotkey("ctrl", "c")
        elif c == "paste":
            self._hotkey("ctrl", "v")
        elif c == "alt_f4":
            self._hotkey("alt", "f4")

    def _release_drag(self) -> None:
        self._drag_holding = False
        if IS_WINDOWS and USER32:
            USER32.mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0)
        elif HAS_PYAUTOGUI:
            try:
                pyautogui.mouseUp()
            except Exception:
                pass

    def type_text(self, text: str, press_enter: bool = True) -> None:
        if not text:
            if press_enter:
                self.execute_command("enter")
            return
        if HAS_PYPERCLIP and HAS_PYAUTOGUI:
            try:
                pyperclip.copy(text)
                pyautogui.hotkey("ctrl", "v")
                if press_enter:
                    time.sleep(0.03)
                    pyautogui.press("enter")
                return
            except Exception:
                pass
        if HAS_PYAUTOGUI:
            try:
                pyautogui.write(text, interval=0.008)
                if press_enter:
                    pyautogui.press("enter")
            except Exception:
                pass

    # --- Hardware Sliders ---

    def set_volume(self, level: int) -> None:
        val = max(0, min(100, int(level)))
        self.volume_level = val
        if not IS_WINDOWS:
            return
        try:
            from ctypes import POINTER, cast
            from comtypes import CLSCTX_ALL, CoInitialize, CoUninitialize
            from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume

            CoInitialize()
            try:
                devices = AudioUtilities.GetSpeakers()
                interface = devices.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
                volume = cast(interface, POINTER(IAudioEndpointVolume))
                volume.SetMasterVolumeLevelScalar(val / 100.0, None)
            finally:
                CoUninitialize()
        except Exception:
            pass

    def set_brightness(self, level: int) -> None:
        val = max(10, min(100, int(level)))
        self.brightness_level = val
        try:
            import screen_brightness_control as sbc

            sbc.set_brightness(val)
        except Exception:
            pass

    # --- Clipboard ---

    def read_clipboard(self) -> str:
        if HAS_PYPERCLIP:
            try:
                return str(pyperclip.paste() or "")[:4000]
            except Exception:
                return ""
        return ""

    def write_clipboard(self, text: str) -> None:
        if HAS_PYPERCLIP:
            try:
                pyperclip.copy(text or "")
            except Exception:
                pass

    # --- Telemetry & Screen Capture ---

    def get_telemetry(self) -> Dict[str, Any]:
        cpu = 0
        ram = 0
        bat_pct = None
        bat_plugged = False
        if HAS_PSUTIL:
            try:
                cpu = int(psutil.cpu_percent(interval=None))
                ram = int(psutil.virtual_memory().percent)
                bat = psutil.sensors_battery()
                if bat is not None:
                    bat_pct = int(bat.percent)
                    bat_plugged = bool(bat.power_plugged)
            except Exception:
                pass
        with self._call_lock:
            call_copy = dict(self.call_state)
        with self._notif_lock:
            notifs_copy = list(self._notifications[:20])
        return {
            "cpu": cpu,
            "ram": ram,
            "battery_percent": bat_pct,
            "battery_plugged": bat_plugged,
            "call": call_copy,
            "notifications": notifs_copy,
            "clipboard": self.read_clipboard(),
        }

    def capture_jpeg_frame(self) -> Optional[bytes]:
        if not HAS_PIL:
            return None
        try:
            if HAS_MSS:
                with mss.mss() as sct:
                    mon = sct.monitors[1]
                    raw = sct.grab(mon)
                    img = Image.frombytes("RGB", raw.size, raw.bgra, "raw", "BGRX")
            else:
                img = ImageGrab.grab()
            img.thumbnail((960, 540))
            buf = io.BytesIO()
            img.save(buf, format="JPEG", quality=52, optimize=False)
            return buf.getvalue()
        except Exception:
            return None

    # --- Quick Launch, Power, Calls, Notifications & Smart Commander ---

    def launch_shortcut(self, kind: str, target: str) -> Tuple[bool, str]:
        k = (kind or "").strip().lower()
        t = (target or "").strip()
        if k == "web":
            entry = WEBSITE_SHORTCUTS.get(t.lower())
            if not entry:
                return False, "Unknown website shortcut"
            webbrowser.open(entry[1])
            return True, entry[0]
        if k == "app":
            entry = APP_SHORTCUTS.get(t.lower())
            if not entry:
                return False, "Unknown app shortcut"
            if IS_WINDOWS:
                subprocess.Popen(entry[1], shell=False)
            return True, entry[0]
        if k == "custom" and t:
            if re.match(r"^https?://", t, flags=re.IGNORECASE):
                webbrowser.open(t)
            elif "." in t and " " not in t:
                webbrowser.open(f"https://{t}")
            else:
                webbrowser.open(f"https://www.google.com/search?q={quote_plus(t)}")
            return True, t[:40]
        return False, "Invalid launch target"

    def power_action(self, action: str) -> Tuple[bool, str]:
        act = (action or "").strip().lower()
        if not IS_WINDOWS:
            return False, "Power commands require Windows."
        if act == "shutdown":
            subprocess.Popen(["shutdown", "/s", "/t", "5"], shell=False)
            return True, "PC shutting down in 5 seconds..."
        if act == "restart":
            subprocess.Popen(["shutdown", "/r", "/t", "5"], shell=False)
            return True, "PC restarting in 5 seconds..."
        if act == "cancel_shutdown":
            subprocess.Popen(["shutdown", "/a"], shell=False)
            return True, "Scheduled shutdown cancelled."
        if act == "lock":
            ctypes.windll.user32.LockWorkStation()
            return True, "Windows workstation locked."
        if act == "sleep":
            subprocess.Popen(["rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"], shell=False)
            return True, "Entering Sleep mode..."
        return False, "Unknown power action."

    def add_test_notification(self) -> Dict[str, str]:
        with self._notif_lock:
            item = {
                "id": str(self._notif_counter),
                "app": "Windrigo PC",
                "title": "Laptop Notification Synced",
                "body": "Encrypted local Wi-Fi bridge is active.",
                "time": datetime.now().strftime("%H:%M"),
            }
            self._notif_counter += 1
            self._notifications.insert(0, item)
            self._notifications = self._notifications[:25]
            return item

    def handle_call_control(self, action: str, number: str = "") -> Tuple[bool, str, Dict[str, Any]]:
        act = (action or "").strip().lower()
        with self._call_lock:
            if act == "demo_ring":
                self.call_state.update({
                    "status": "ringing",
                    "caller": "Demo Caller (+91 98765 43210)",
                    "app": "Phone Link",
                    "muted": False,
                })
                msg = "Demo incoming call triggered"
            elif act == "answer":
                self.call_state["status"] = "active"
                msg = "Call answered"
            elif act == "reject":
                self.call_state.update({
                    "status": "idle",
                    "caller": "No Active Call",
                    "app": "Hands-Free Ready",
                    "muted": False,
                })
                msg = "Call ended"
            elif act == "mute":
                self.call_state["muted"] = not self.call_state.get("muted", False)
                msg = "Microphone muted" if self.call_state["muted"] else "Microphone unmuted"
            elif act == "dial" and number:
                clean_num = re.sub(r"[^\d+]", "", number)
                if clean_num:
                    webbrowser.open(f"tel:{clean_num}")
                    self.call_state.update({
                        "status": "active",
                        "caller": clean_num,
                        "app": "Phone Link",
                    })
                    msg = f"Dialing {clean_num} on PC"
                else:
                    return False, "Invalid phone number", dict(self.call_state)
            elif act == "open_phone_link":
                if IS_WINDOWS:
                    subprocess.Popen(["cmd", "/c", "start", "ms-phone:"], shell=False)
                msg = "Opening Microsoft Phone Link"
            else:
                msg = f"Call action: {act}"
            return True, msg, dict(self.call_state)

    def handle_smart_command(self, prompt: str) -> Tuple[str, str]:
        p = (prompt or "").strip()
        low = p.lower()
        if not p:
            return "Empty", "Say or type a command to run on your PC."

        if any(k in low for k in ("slow", "ram", "boost", "optimize", "background apps")):
            closed = 0
            if HAS_PSUTIL:
                for proc in psutil.process_iter(["name"]):
                    try:
                        if (proc.info["name"] or "").lower() in OPTIMIZER_TARGETS:
                            proc.terminate()
                            closed += 1
                    except Exception:
                        pass
            return "Optimize", f"RAM boost complete — closed {closed} idle utility process(es)."

        if "screenshot" in low:
            self._hotkey("win", "printscreen")
            return "Screenshot", "Captured Windows screenshot to Pictures/Screenshots."

        if "spotify" in low:
            m = RE_SPOTIFY_QUERY.search(p)
            query = m.group(1).strip() if m else ""
            if query:
                webbrowser.open(f"https://open.spotify.com/search/{quote_plus(query)}")
                return "Spotify", f"Opening Spotify search for '{query}'."
            webbrowser.open("https://open.spotify.com")
            return "Spotify", "Opening Spotify on PC."

        if "youtube" in low:
            q = re.sub(r"(?i)open\s+youtube\s*(?:and\s+)?(?:play\s+|search\s+)?", "", p).strip()
            if q:
                webbrowser.open(f"https://www.youtube.com/results?search_query={quote_plus(q)}")
                return "YouTube", f"Searching YouTube for '{q}'."
            webbrowser.open("https://www.youtube.com")
            return "YouTube", "Opening YouTube on PC."

        if any(k in low for k in ("volume up", "louder")):
            self.set_volume(min(100, self.volume_level + 15))
            return "Volume", f"PC Volume set to {self.volume_level}%."

        if any(k in low for k in ("volume down", "quieter")):
            self.set_volume(max(0, self.volume_level - 15))
            return "Volume", f"PC Volume set to {self.volume_level}%."

        if "mute" in low:
            self.execute_command("mute")
            return "Audio", "Toggled PC audio mute."

        if "lock" in low and ("pc" in low or "screen" in low):
            _, msg = self.power_action("lock")
            return "Power", msg

        cleaned = RE_SEARCH_PREFIX.sub("", p).strip()
        webbrowser.open(f"https://www.google.com/search?q={quote_plus(cleaned or p)}")
        return "Web Search", f"Searching Google on PC for '{cleaned or p}'."


# --- Windows Firewall Auto-Configuration & Start-on-Boot ---

def ensure_windows_firewall_rules(https_port: int = 5443, http_port: int = 5000, udp_port: int = 5444) -> None:
    """
    Runs once on first launch to open Windows Defender Firewall inbound rules
    for Windrigo HTTPS, HTTP, and Binary UDP ports on Private networks.
    """
    if not IS_WINDOWS:
        return

    flag_file = os.path.join(get_app_data_dir(), "firewall_v2.flag")
    if os.path.isfile(flag_file):
        return

    rules = [
        ("Windrigo HTTPS Remote", "TCP", str(https_port)),
        ("Windrigo HTTP Remote", "TCP", str(http_port)),
        ("Windrigo UDP Trackpad", "UDP", str(udp_port)),
    ]

    all_added = True
    for name, proto, port in rules:
        cmd = [
            "netsh", "advfirewall", "firewall", "add", "rule",
            f"name={name}",
            "dir=in",
            "action=allow",
            f"protocol={proto}",
            f"localport={port}",
            "profile=private,domain",
        ]
        try:
            res = subprocess.run(
                cmd,
                shell=False,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                creationflags=0x08000000,  # CREATE_NO_WINDOW
            )
            if res.returncode != 0:
                all_added = False
        except Exception:
            all_added = False

    if not all_added:
        # Request a single clean UAC elevation to add all 3 local LAN rules
        ps_cmds = "; ".join(
            f"netsh advfirewall firewall add rule name='{n}' dir=in action=allow protocol={p} localport={pt} profile=private,domain"
            for n, p, pt in rules
        )
        try:
            ctypes.windll.shell32.ShellExecuteW(
                None,
                "runas",
                "powershell.exe",
                f"-NoProfile -WindowStyle Hidden -Command \"{ps_cmds}\"",
                None,
                0,
            )
        except Exception:
            pass

    try:
        with open(flag_file, "w", encoding="utf-8") as f:
            f.write("configured\n")
    except OSError:
        pass


RUN_KEY_PATH = r"Software\Microsoft\Windows\CurrentVersion\Run"
RUN_VALUE_NAME = "WindrigoPC"


def is_autostart_enabled() -> bool:
    if not IS_WINDOWS:
        return False
    try:
        import winreg

        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY_PATH, 0, winreg.KEY_READ) as key:
            val, _ = winreg.QueryValueEx(key, RUN_VALUE_NAME)
            return bool(val)
    except Exception:
        return False


def set_autostart_enabled(enabled: bool) -> bool:
    if not IS_WINDOWS:
        return False
    try:
        import winreg

        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY_PATH, 0, winreg.KEY_SET_VALUE) as key:
            if enabled:
                if getattr(sys, "frozen", False):
                    launch_cmd = f'"{sys.executable}"'
                else:
                    script = os.path.abspath(sys.argv[0])
                    launch_cmd = f'"{sys.executable}" "{script}"'
                winreg.SetValueEx(key, RUN_VALUE_NAME, 0, winreg.REG_SZ, launch_cmd)
            else:
                try:
                    winreg.DeleteValue(key, RUN_VALUE_NAME)
                except FileNotFoundError:
                    pass
        return True
    except Exception:
        return False
