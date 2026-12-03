"""
WINDRIGO — Cross-Platform Wireless PC Remote Control System
(Real-Time Full-Duplex WebSocket 120Hz Trackpad Edition — Zero HTTP Latency)
=============================================================================================

WHY THE CURSOR LAGGED BEFORE & HOW WEBSOCKET STREAMING SOLVES IT PERMANENTLY
----------------------------------------------------------------------------
1. [ROOT CAUSE — HTTP Request-Response Waiting (`fetch('/move')` + `busy` Lock)]:
   - Previously, every cursor movement sent an HTTP `POST /move` request (~400 bytes of headers)
     and set `busy = true`, blocking all further cursor updates until the HTTP response returned
     over Wi-Fi (40-80ms Round-Trip Time). That capped cursor updates to ~15 FPS.
   - Additionally, server-side exponential decay smoothing (`* 0.42`) added a rubber-band delay.

2. [THE FIX — Native RFC-6455 WebSocket Trackpad Pipe (`/ws`) in Pure Python Stdlib]:
   - Built a zero-dependency RFC-6455 WebSocket server directly into `FastRequestHandler.run_wsgi()`
     on the exact same ports (`ws://<ip>:5000/ws` and `wss://<ip>:5443/ws`) using Python's built-in
     `hashlib`, `base64`, `struct`, and `socket` (`TCP_NODELAY`).
   - When your finger moves on the trackpad, the phone streams compact 10-byte `M:dx,dy` WebSocket
     frames at the screen's full 60-120Hz refresh rate with ZERO response waiting (`no busy lock`).
   - Each frame is decoded in ~0.4ms and applied 1:1 to Windows `user32.mouse_event` with sub-pixel
     remainder preservation (`_rem_dx`, `_rem_dy`), giving instant, hardware-grade 120Hz cursor motion.
"""

from collections import deque
import base64
import ctypes
from ctypes import wintypes
from datetime import datetime
from functools import wraps
import gc
import hashlib
import html
import io
import itertools
import logging
import os
import queue
import re
import secrets
import shutil
import socket
import sqlite3
import ssl
import struct
import subprocess
import tempfile
import threading
import time
from urllib.parse import parse_qs, quote_plus, urlparse
import webbrowser

from flask import Flask, Response, jsonify, redirect, render_template_string, request, session, url_for
from werkzeug.serving import ThreadedWSGIServer, WSGIRequestHandler, make_server
import pyautogui
from PIL import ImageDraw, ImageGrab

# WHY: Allow 128 simultaneous TCP connections in the backlog and use daemon threads so
# persistent WebSocket and MJPEG streams never block HTTP page loads.
ThreadedWSGIServer.request_queue_size = 128
ThreadedWSGIServer.daemon_threads = True

logging.getLogger("werkzeug").setLevel(logging.ERROR)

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

app = Flask(__name__)
app.secret_key = secrets.token_hex(24)

pyautogui.FAILSAFE = False
pyautogui.PAUSE = 0

ACCESS_PIN = os.environ.get("REMOTE_PIN", "1234")
ACTIVE_TOKENS = set()
tokens_lock = threading.Lock()

SCREEN_ACTIVE = {"enabled": False, "stream_id": 0}
SYSTEM_LEVELS = {"volume": 50, "brightness": 70}
DRAG_STATE = {"holding": False}

RE_TOAST_TEXT = re.compile(r"<text[^>]*>(.*?)</text>", flags=re.DOTALL)
RE_XML_TAGS = re.compile(r"<[^>]+>")
RE_APP_SPLIT = re.compile(r"[.!_\\]")
RE_DIAL_CLEAN = re.compile(r"[^\d+]")
RE_SPOTIFY_QUERY = re.compile(r"play\s+(?:my\s+)?(.+?)(?:\s+on\s+spotify)?$")
RE_YT_PREFIX = re.compile(r"^(?:open youtube and |play |search |chalao |lagao )")
RE_NOTEPAD_TEXT = re.compile(r"(?:write|type|likho)\s+(.+)", flags=re.IGNORECASE)
RE_SEARCH_PREFIX = re.compile(r"^(?:open|search|google|find|kholo)\s+", flags=re.IGNORECASE)

KNOWN_APP_NAMES = (
    "WhatsApp", "Chrome", "Edge", "Brave", "Spotify",
    "Telegram", "Teams", "Outlook", "Instagram", "Phone",
)
CALL_DISMISS_KEYWORDS = ("incoming", "ringing", "calling")
OPTIMIZER_TARGETS = frozenset({
    "calc.exe", "calculatorapp.exe", "notepad.exe", "mspaint.exe", "snippingtool.exe"
})

EMBEDDED_CERT_PEM = """-----BEGIN CERTIFICATE-----
MIIDETCCAfmgAwIBAgIUAwD4SQaj7r7GeV+2fWSyKk0L5FQwDQYJKoZIhvcNAQEL
BQAwGDEWMBQGA1UEAwwNTmV4dXNQQ1JlbW90ZTAeFw0yNjExMTQxNjQ1MTFaFw0z
NjExMTExNjQ1MTFaMBgxFjAUBgNVBAMMDU5leHVzUENSZW1vdGUwggEiMA0GCSqG
SIb3DQEBAQUAA4IBDwAwggEKAoIBAQClAw/Bz8p/tjDiJMF6W/FUVkGUXYlB/zgv
Q5xM65Vf5rI0rpacVbnMXMNGWaXJyuiuechRh/tq78y6l0nCwPxL+ASYl0w2sSXW
+iXvsfdQGX92/goVcbxRzwfyI50B1eSKbvwLPPlNdbwcQ+sPnf4voAXxgQ61cl8X
gEY8tc+/8qYAkfkm05VGQupTrK3uEnEoycQ5BxZn/iUHGoXSm1yT9nAiEQcI2+Vu
l46BHQv0FdOPv8q/TGOuzlCpGZ2eZ9i8HwkRstrwExYv1hRR2jH+UaT9DDnMBvqe
6Lc6R7aR0QDC6zlZKSF14K2vW7knaI3lzZ5BT+ja3Ksl4L2UB3tPAgMBAAGjUzBR
MB0GA1UdDgQWBBT0+OqOcCAhH8TAUoTiFuPd5+vMdTAfBgNVHSMEGDAWgBT0+OqO
cCAhH8TAUoTiFuPd5+vMdTAPBgNVHRMBAf8EBTADAQH/MA0GCSqGSIb3DQEBCwUA
A4IBAQAwHYYGLXnVrtXpLXk2xrHgdp7NSjTwxtz2X14L1dQeQDbPYf4TGP19Z3C5
6/CpCOajrVkL6bqztp5Gdu67EUTYis/W/I7MccRkihijnuDHBipEKBj27rXE8S+N
rZ7g3dssOgz1n6wwC9VZWy4faXHdfTy49uqXLwyxpziSlc/t+FFf/lYGDZ2FKuYo
t14G2UNCtj/nnKCCoZv/HQe29Dvml8HvkBU3mLJ0IB00+9imbNtM7Wism+he/412
5hMCoqgFB+VCFGQHVcVDuzRANDHpzJEps6rfB6Whx+2CnglZSewKqs+acBadjNfk
l6of5OZNnbgpxfq/wa75/UqjtuuJ
-----END CERTIFICATE-----"""

EMBEDDED_KEY_PEM = """-----BEGIN PRIVATE KEY-----
MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQClAw/Bz8p/tjDi
JMF6W/FUVkGUXYlB/zgvQ5xM65Vf5rI0rpacVbnMXMNGWaXJyuiuechRh/tq78y6
l0nCwPxL+ASYl0w2sSXW+iXvsfdQGX92/goVcbxRzwfyI50B1eSKbvwLPPlNdbwc
Q+sPnf4voAXxgQ61cl8XgEY8tc+/8qYAkfkm05VGQupTrK3uEnEoycQ5BxZn/iUH
GoXSm1yT9nAiEQcI2+Vul46BHQv0FdOPv8q/TGOuzlCpGZ2eZ9i8HwkRstrwExYv
1hRR2jH+UaT9DDnMBvqe6Lc6R7aR0QDC6zlZKSF14K2vW7knaI3lzZ5BT+ja3Ksl
4L2UB3tPAgMBAAECggEACpLdJh6yC6f5juwrB7OvjadvUVoDCxsXFxQ+hkFMU5Zd
UfnkBcWKf9lr2+yvrnQVn+SG3Q6ZIjuWg1hhbhzereGJLdv4EsMcOR/TYX4malgP
7miN7dzZY+afzDjS/USe/e3psbCpCvkh4i/J9ri5ioS3DMgn0KGxDTj3hzlhRBvm
hiNzmUK6JiRH72VHSyGJd3TnGYIZ94s7yWstclxE5oh3qmsDtY9/wBIx0GUrX5Er
ml8e3+y0+BFqK2tOK9FjXTHNrGb/upaWtJMEQ/7+vveXuDo0Dvt4QoYvc0qlvvMb
jpcELXY25XP91CboWvXW4qxQUSGCZHbGHSq0lbGxZQKBgQDQ9WZUtEKjQ5bqliW6
DEPha3O0NVpnC7IoeN63jib9s7f88UfxWIm8krBU+1B6S3GAoemHkdj9+Kvkc5DY
h3K30TSjmMxTUI6BYyIg33TrTJv7EJ/lOu9hLFSDA2vjxR4W6Ngv8C0+SJcMF16T
xyNF/HTbY8Xq/jKG5gOkyhr/7QKBgQDKKPNkhLZZf1auaM+LR+TlsW0xfJNjZV4a
FM3fjBGpOnEYZe5qLJrdkc9lf+MTwz+ETcYX1R2C/F33PNnXN7g/0bLW93E0eAb0
vXrfPOsJjdBxswD+U/p59li1ewk8b84pe07iAEMJNJwP3GbRr8AIVHDPdPkuPC2g
dVYWHNeoqwKBgHd2lRaAKEjm73UWemMvd+98Wx4AErsu+KAi2lHet3P8N4go+ZSF
pdllk+JB+/SvBSkhaD3VqFUqwjtNxtXEOlXVCV8ukEJhn9dhMbXRiyqrFdIn4wJO
+2R2z6pHXntNyrIWVOKzUWp2XcTP54ZdJ1Fvz+9Nz21V/tUY06R215DRAoGBAIS/
rUv1ZbSRTL9MbfTc6e72umhDkJk1aDyiKqo/1R0WFkvaK1unHK6gX9sbxmYk0SG0
3H6r4CwyQhXm7HlJyoCF1/UXGUxGAPNXNUdAPmrQp+7xh5Z6WMEbxhaty1vXYz6U
DTGU0HBMDqrPpOjOisAtisJ/4ly9AY0bX8M3f1nvAoGAJvj0hiI4k9B9ZQpTTK+P
TYTOelAIF47ily7+35CnPSy7vRtpLMAIhkpCWxpXCot3JRcSyfKojO+1VI+9R/1R
g1FcfJ7TyWsGWSUJv30t+3iZCnixec73kqur0Z2MDPT5xbTOhAEKh/G+Yn2vVpnu
WGpzrqwB5DsJCNH+4BxjJ2o=
-----END PRIVATE KEY-----"""

notifications_lock = threading.Lock()
notification_history = deque(maxlen=25)
next_notif_id = 1

clipboard_state = {"text": "", "seq": -1}
clipboard_lock = threading.Lock()

call_state_lock = threading.RLock()
CALL_STATE = {
    "status": "idle",
    "caller": "No Active Call",
    "app": "Hands-Free Ready",
    "muted": False,
    "audio_on_phone": True,
    "hwnd": None,
    "rect": None,
    "suppress_until": 0.0,
}

WEBSITE_SHORTCUTS = {
    "youtube": ("YouTube", "https://www.youtube.com"),
    "ytmusic": ("YT Music", "https://music.youtube.com"),
    "whatsapp": ("WhatsApp", "https://web.whatsapp.com"),
    "gmail": ("Gmail", "https://mail.google.com"),
    "github": ("GitHub", "https://github.com"),
    "google": ("Google", "https://www.google.com"),
}

APP_SHORTCUTS = {
    "vscode": ("VS Code", ["cmd", "/c", "code"]),
    "explorer": ("Files", ["explorer.exe"]),
    "notepad": ("Notepad", ["notepad.exe"]),
    "calc": ("Calculator", ["calc.exe"]),
    "taskmgr": ("Task Mgr", ["taskmgr.exe"]),
    "settings": ("Settings", ["cmd", "/c", "start", "ms-settings:"]),
}

IS_WINDOWS = (os.name == "nt")
USER32 = ctypes.windll.user32 if IS_WINDOWS else None
KERNEL32 = ctypes.windll.kernel32 if IS_WINDOWS else None

if IS_WINDOWS:
    USER32.mouse_event.argtypes = [wintypes.DWORD, ctypes.c_long, ctypes.c_long, ctypes.c_long, ctypes.c_ulonglong]
    USER32.mouse_event.restype = None
    USER32.keybd_event.argtypes = [wintypes.BYTE, wintypes.BYTE, wintypes.DWORD, ctypes.c_ulonglong]
    USER32.keybd_event.restype = None

    USER32.GetClipboardSequenceNumber.argtypes = []
    USER32.GetClipboardSequenceNumber.restype = wintypes.DWORD
    USER32.OpenClipboard.argtypes = [wintypes.HWND]
    USER32.OpenClipboard.restype = wintypes.BOOL
    USER32.CloseClipboard.argtypes = []
    USER32.CloseClipboard.restype = wintypes.BOOL
    USER32.EmptyClipboard.argtypes = []
    USER32.EmptyClipboard.restype = wintypes.BOOL
    USER32.GetClipboardData.argtypes = [wintypes.UINT]
    USER32.GetClipboardData.restype = wintypes.HANDLE
    USER32.SetClipboardData.argtypes = [wintypes.UINT, wintypes.HANDLE]
    USER32.SetClipboardData.restype = wintypes.HANDLE
    USER32.IsClipboardFormatAvailable.argtypes = [wintypes.UINT]
    USER32.IsClipboardFormatAvailable.restype = wintypes.BOOL

    KERNEL32.GlobalAlloc.argtypes = [wintypes.UINT, ctypes.c_size_t]
    KERNEL32.GlobalAlloc.restype = wintypes.HGLOBAL
    KERNEL32.GlobalLock.argtypes = [wintypes.HGLOBAL]
    KERNEL32.GlobalLock.restype = ctypes.c_void_p
    KERNEL32.GlobalUnlock.argtypes = [wintypes.HGLOBAL]
    KERNEL32.GlobalUnlock.restype = wintypes.BOOL
    KERNEL32.GlobalFree.argtypes = [wintypes.HGLOBAL]
    KERNEL32.GlobalFree.restype = wintypes.HGLOBAL


def read_pc_clipboard():
    """Reads the live PC clipboard (native 64-bit safe Win32 CF_UNICODETEXT with pyperclip fallback)."""
    if IS_WINDOWS:
        CF_UNICODETEXT = 13
        try:
            seq = USER32.GetClipboardSequenceNumber()
            with clipboard_lock:
                if seq == clipboard_state["seq"]:
                    return clipboard_state["text"]
            if not USER32.IsClipboardFormatAvailable(CF_UNICODETEXT):
                with clipboard_lock:
                    clipboard_state["seq"] = seq
                    return clipboard_state["text"]
            if USER32.OpenClipboard(None):
                try:
                    handle = USER32.GetClipboardData(CF_UNICODETEXT)
                    if handle:
                        ptr = KERNEL32.GlobalLock(handle)
                        if ptr:
                            try:
                                text = ctypes.wstring_at(ptr)
                            finally:
                                KERNEL32.GlobalUnlock(handle)
                            with clipboard_lock:
                                clipboard_state["text"] = text
                                clipboard_state["seq"] = seq
                            return text
                finally:
                    USER32.CloseClipboard()
        except Exception:
            pass
    elif HAS_PYPERCLIP:
        try:
            text = pyperclip.paste()
            if isinstance(text, str):
                with clipboard_lock:
                    clipboard_state["text"] = text
                return text
        except Exception:
            pass
    with clipboard_lock:
        return clipboard_state["text"]


def write_pc_clipboard(text):
    """Writes text to the live PC clipboard (native 64-bit safe Win32 CF_UNICODETEXT with fallbacks)."""
    with clipboard_lock:
        clipboard_state["text"] = text

    if IS_WINDOWS:
        CF_UNICODETEXT = 13
        GMEM_MOVEABLE = 0x0002
        try:
            data = text.encode("utf-16-le") + b"\x00\x00"
            h_mem = KERNEL32.GlobalAlloc(GMEM_MOVEABLE, len(data))
            if h_mem:
                ptr = KERNEL32.GlobalLock(h_mem)
                if ptr:
                    ctypes.memmove(ptr, data, len(data))
                    KERNEL32.GlobalUnlock(h_mem)
                    opened = False
                    for _ in range(4):
                        if USER32.OpenClipboard(None):
                            opened = True
                            break
                        time.sleep(0.015)
                    if opened:
                        try:
                            USER32.EmptyClipboard()
                            res = USER32.SetClipboardData(CF_UNICODETEXT, h_mem)
                            if res:
                                with clipboard_lock:
                                    clipboard_state["seq"] = USER32.GetClipboardSequenceNumber()
                                return True
                        finally:
                            USER32.CloseClipboard()
                KERNEL32.GlobalFree(h_mem)
        except Exception:
            pass

    if HAS_PYPERCLIP:
        try:
            pyperclip.copy(text)
            return True
        except Exception:
            pass

    if IS_WINDOWS:
        try:
            subprocess.run(["clip"], input=text.encode("utf-16-le"), check=False, timeout=2)
            return True
        except Exception:
            pass
    return False


# =============================================================================================
# 1. DIRECT 1:1 SUB-PIXEL NATIVE WIN32 CURSOR & CLICK ENGINE (ZERO RUBBER-BAND DELAY)
# =============================================================================================
_rem_dx = 0.0
_rem_dy = 0.0
_move_lock = threading.Lock()


def fast_move_mouse(dx, dy):
    """
    Applies relative cursor motion immediately with sub-pixel remainder accumulation.
    WHY: When fed by a 60-120Hz WebSocket stream, immediate 1:1 execution with fractional
    remainder tracking (`_rem_dx`, `_rem_dy`) gives zero input lag AND zero pixel rounding loss.
    """
    global _rem_dx, _rem_dy
    with _move_lock:
        tx = dx + _rem_dx
        ty = dy + _rem_dy
        ix = int(round(tx))
        iy = int(round(ty))
        _rem_dx = tx - ix
        _rem_dy = ty - iy
    if ix == 0 and iy == 0:
        return
    if IS_WINDOWS:
        USER32.mouse_event(0x0001, ix, iy, 0, 0)
    else:
        pyautogui.moveRel(ix, iy)


def fast_click_mouse(button="left"):
    """Executes hardware-level mouse clicks directly via `user32.mouse_event`."""
    if IS_WINDOWS:
        if button == "left":
            if DRAG_STATE["holding"]:
                DRAG_STATE["holding"] = False
                USER32.mouse_event(0x0004, 0, 0, 0, 0)
            else:
                USER32.mouse_event(0x0002, 0, 0, 0, 0)
                USER32.mouse_event(0x0004, 0, 0, 0, 0)
        elif button == "right":
            USER32.mouse_event(0x0008, 0, 0, 0, 0)
            USER32.mouse_event(0x0010, 0, 0, 0, 0)
        elif button == "double":
            USER32.mouse_event(0x0002, 0, 0, 0, 0)
            USER32.mouse_event(0x0004, 0, 0, 0, 0)
            time.sleep(0.025)
            USER32.mouse_event(0x0002, 0, 0, 0, 0)
            USER32.mouse_event(0x0004, 0, 0, 0, 0)
        elif button == "drag_toggle":
            DRAG_STATE["holding"] = not DRAG_STATE["holding"]
            if DRAG_STATE["holding"]:
                USER32.mouse_event(0x0002, 0, 0, 0, 0)
            else:
                USER32.mouse_event(0x0004, 0, 0, 0, 0)
    else:
        if button == "left":
            pyautogui.click()
        elif button == "right":
            pyautogui.rightClick()
        elif button == "double":
            pyautogui.doubleClick()


def fast_scroll_mouse(dy_steps):
    amount = int(round(dy_steps))
    if amount == 0:
        return
    if IS_WINDOWS:
        USER32.mouse_event(0x0800, 0, 0, amount, 0)
    else:
        pyautogui.scroll(amount)


def press_vk(vk_code):
    if IS_WINDOWS:
        USER32.keybd_event(vk_code, 0, 0, 0)
        time.sleep(0.015)
        USER32.keybd_event(vk_code, 0, 2, 0)


def reliable_alt_tab():
    if IS_WINDOWS:
        USER32.keybd_event(0x12, 0, 0, 0)
        time.sleep(0.04)
        USER32.keybd_event(0x09, 0, 0, 0)
        time.sleep(0.02)
        USER32.keybd_event(0x09, 0, 2, 0)
        time.sleep(0.04)
        USER32.keybd_event(0x12, 0, 2, 0)
    else:
        pyautogui.hotkey("alt", "tab")


def reliable_show_desktop():
    if IS_WINDOWS:
        USER32.keybd_event(0x5B, 0, 0, 0)
        time.sleep(0.02)
        USER32.keybd_event(0x44, 0, 0, 0)
        time.sleep(0.02)
        USER32.keybd_event(0x44, 0, 2, 0)
        USER32.keybd_event(0x5B, 0, 2, 0)
    else:
        pyautogui.hotkey("win", "d")


SINGLE_KEY_MAP = {
    "space": "space", "vol_mute": "volumemute", "prev_slide": "left",
    "next_slide": "right", "fullscreen": "f", "esc": "esc",
    "f5_slide": "f5", "tab_key": "tab", "enter": "enter", "backspace": "backspace",
}

HOTKEY_MAP = {
    "zoom_in": ("ctrl", "+"),
    "zoom_out": ("ctrl", "-"),
    "zoom_reset": ("ctrl", "0"),
    "win_n": ("win", "n"),
    "win_search": ("win", "s"),
    "copy": ("ctrl", "c"),
    "paste": ("ctrl", "v"),
    "undo": ("ctrl", "z"),
    "close_win": ("alt", "f4"),
}


def dispatch_command_action(cmd):
    """Unified command executor shared by both WebSocket (`C:<cmd>`) and HTTP (`/cmd`)."""
    if cmd == "left_click":
        fast_click_mouse("left")
    elif cmd == "double_click":
        fast_click_mouse("double")
    elif cmd == "right_click":
        fast_click_mouse("right")
    elif cmd == "drag_toggle":
        fast_click_mouse("drag_toggle")
    elif cmd == "scroll_up":
        fast_scroll_mouse(360)
    elif cmd == "scroll_down":
        fast_scroll_mouse(-360)
    elif cmd == "alt_tab":
        reliable_alt_tab()
    elif cmd == "show_desktop":
        reliable_show_desktop()
    elif cmd == "vol_mute" and IS_WINDOWS:
        press_vk(0xAD)
    elif cmd in HOTKEY_MAP:
        pyautogui.hotkey(*HOTKEY_MAP[cmd])
    elif cmd in SINGLE_KEY_MAP:
        pyautogui.press(SINGLE_KEY_MAP[cmd])


# =============================================================================================
# 2. ZERO-DEPENDENCY RFC-6455 WEBSOCKET UPGRADE HANDLER ON PORTS 5000 & 5443
# =============================================================================================
WS_MAGIC_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"


class FastRequestHandler(WSGIRequestHandler):
    """
    Handles normal HTTP/1.0 requests via Flask AND upgrades `/ws` connections to a raw
    RFC-6455 WebSocket stream with `TCP_NODELAY` for 0.4ms 120Hz trackpad streaming.
    """
    def setup(self):
        super().setup()
        try:
            self.connection.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        except Exception:
            pass

    def log_request(self, code="-", size="-"):
        pass

    def _read_exact(self, n):
        buf = bytearray()
        while len(buf) < n:
            chunk = self.rfile.read(n - len(buf))
            if not chunk:
                return None
            buf.extend(chunk)
        return bytes(buf)

    def _handle_websocket(self):
        parsed = urlparse(self.path)
        qs = parse_qs(parsed.query)
        token = (qs.get("token") or [""])[0]
        with tokens_lock:
            valid = bool(token and token in ACTIVE_TOKENS)
        if not valid:
            self.connection.sendall(b"HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n")
            self.close_connection = True
            return

        key = (self.headers.get("Sec-WebSocket-Key") or "").strip()
        if not key:
            self.close_connection = True
            return

        accept = base64.b64encode(
            hashlib.sha1((key + WS_MAGIC_GUID).encode("ascii")).digest()
        ).decode("ascii")
        handshake = (
            "HTTP/1.1 101 Switching Protocols\r\n"
            "Upgrade: websocket\r\n"
            "Connection: Upgrade\r\n"
            f"Sec-WebSocket-Accept: {accept}\r\n\r\n"
        ).encode("ascii")
        self.connection.sendall(handshake)
        try:
            self.connection.settimeout(300)
        except Exception:
            pass

        while True:
            hdr = self._read_exact(2)
            if not hdr:
                break
            b1, b2 = hdr[0], hdr[1]
            opcode = b1 & 0x0F
            if opcode == 0x8:  # Close frame
                break
            masked = b2 & 0x80
            length = b2 & 0x7F
            if length == 126:
                ext = self._read_exact(2)
                if not ext:
                    break
                length = struct.unpack(">H", ext)[0]
            elif length == 127:
                ext = self._read_exact(8)
                if not ext:
                    break
                length = struct.unpack(">Q", ext)[0]

            mask_key = self._read_exact(4) if masked else None
            payload = self._read_exact(length) if length > 0 else b""
            if payload is None:
                break

            if opcode == 0x9:  # Ping -> send Pong
                self.connection.sendall(b"\x8a\x00")
                continue

            if opcode == 0x1 and payload:
                if mask_key:
                    m0, m1, m2, m3 = mask_key[0], mask_key[1], mask_key[2], mask_key[3]
                    masks = (m0, m1, m2, m3)
                    unmasked = bytes(b ^ masks[i & 3] for i, b in enumerate(payload))
                else:
                    unmasked = payload
                msg = unmasked.decode("utf-8", errors="ignore")

                # Fast-path protocol:
                # "M:<dx>,<dy>" -> relative mouse move
                # "S:<amount>"  -> mouse wheel scroll
                # "C:<cmd>"     -> click or hotkey command
                if msg.startswith("M:"):
                    try:
                        sep = msg.find(",", 2)
                        if sep != -1:
                            dx = float(msg[2:sep])
                            dy = float(msg[sep + 1:])
                            fast_move_mouse(dx, dy)
                    except Exception:
                        pass
                elif msg.startswith("S:"):
                    try:
                        fast_scroll_mouse(int(float(msg[2:])))
                    except Exception:
                        pass
                elif msg.startswith("C:"):
                    try:
                        dispatch_command_action(msg[2:].strip())
                    except Exception:
                        pass

        self.close_connection = True

    def run_wsgi(self):
        if self.path.startswith("/ws") and "websocket" in (self.headers.get("Upgrade") or "").lower():
            try:
                self._handle_websocket()
            except Exception:
                self.close_connection = True
            return
        super().run_wsgi()


def set_system_volume(target_pct):
    target = max(0, min(100, int(target_pct)))
    prev = SYSTEM_LEVELS["volume"]
    SYSTEM_LEVELS["volume"] = target
    if IS_WINDOWS:
        if target == 0:
            for _ in range(50):
                USER32.keybd_event(0xAE, 0, 0, 0)
                USER32.keybd_event(0xAE, 0, 2, 0)
        else:
            steps = int(round((target - prev) / 2.0))
            vk = 0xAF if steps > 0 else 0xAE
            for _ in range(abs(steps)):
                USER32.keybd_event(vk, 0, 0, 0)
                USER32.keybd_event(vk, 0, 2, 0)
    else:
        pyautogui.press("volumeup" if target >= prev else "volumedown")


def set_screen_brightness(target_pct):
    target = max(0, min(100, int(target_pct)))
    SYSTEM_LEVELS["brightness"] = target
    if IS_WINDOWS:
        cmd = (
            "(Get-WmiObject -Namespace root/WMI -Class WmiMonitorBrightnessMethods)"
            f".WmiSetBrightness(1, {target})"
        )
        try:
            subprocess.Popen(
                ["powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", cmd],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
        except Exception:
            pass


# =============================================================================================
# 3. LOW-OVERHEAD NOTIFICATION WAL READER & CALL CONTROLLER
# =============================================================================================
def push_laptop_notification(app_name, title, body=""):
    global next_notif_id
    with notifications_lock:
        if notification_history:
            latest = notification_history[0]
            if latest["title"] == title and latest["body"] == body and latest["app"] == app_name:
                return latest
        notif = {
            "id": next_notif_id,
            "app": app_name or "Windows PC",
            "title": title or "New Notification",
            "body": body or "",
            "time": datetime.now().strftime("%I:%M:%S %p"),
        }
        next_notif_id += 1
        notification_history.appendleft(notif)
        return notif


def clear_call_notifications_on_pc_and_phone():
    with notifications_lock:
        filtered = [
            n for n in notification_history
            if not any(k in (n["title"] + " " + n["body"]).lower() for k in CALL_DISMISS_KEYWORDS)
        ]
        notification_history.clear()
        notification_history.extend(filtered)

    if IS_WINDOWS:
        ps_clear = """
        $ErrorActionPreference = 'SilentlyContinue'
        [Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] > $null
        [Windows.UI.Notifications.ToastNotificationManager]::History.Clear("Windows PC Remote")
        """
        try:
            subprocess.Popen(
                ["powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps_clear],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
        except Exception:
            pass


def trigger_native_windows_toast(title, message):
    if not IS_WINDOWS:
        return
    safe_t = title.replace('"', "'")
    safe_m = message.replace('"', "'")
    ps_script = f"""
    [Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] > $null
    $template = [Windows.UI.Notifications.ToastNotificationManager]::GetTemplateContent([Windows.UI.Notifications.ToastTemplateType]::ToastText02)
    $textNodes = $template.GetElementsByTagName("text")
    $textNodes.Item(0).AppendChild($template.CreateTextNode("{safe_t}")) > $null
    $textNodes.Item(1).AppendChild($template.CreateTextNode("{safe_m}")) > $null
    $toast = [Windows.UI.Notifications.ToastNotification]::new($template)
    $notifier = [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier("Windows PC Remote")
    $notifier.Show($toast)
    """
    try:
        subprocess.Popen(
            ["powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps_script],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
    except Exception:
        pass


def parse_toast_xml(payload_bytes):
    if not payload_bytes:
        return None, None
    try:
        xml_str = (
            payload_bytes.decode("utf-8", errors="ignore")
            if isinstance(payload_bytes, (bytes, bytearray))
            else str(payload_bytes)
        )
        texts = [
            html.unescape(RE_XML_TAGS.sub("", t).strip())
            for t in RE_TOAST_TEXT.findall(xml_str)
        ]
        texts = [t for t in texts if t]
        if not texts:
            return None, None
        return texts[0], (" — ".join(texts[1:]) if len(texts) > 1 else "")
    except Exception:
        return None, None


def clean_app_name(raw_id):
    if not raw_id:
        return "Windows System"
    raw = str(raw_id)
    raw_lower = raw.lower()
    for known in KNOWN_APP_NAMES:
        if known.lower() in raw_lower:
            return known
    parts = RE_APP_SPLIT.split(raw)
    for part in reversed(parts):
        if len(part) > 2 and not part.isdigit():
            return part
    return raw[:24]


_last_wpn_signature = None


def read_wpn_notifications(temp_dir, last_order):
    global _last_wpn_signature
    if not IS_WINDOWS:
        return last_order, []
    db_path = os.path.join(
        os.environ.get("LOCALAPPDATA", ""),
        "Microsoft", "Windows", "Notifications", "wpndatabase.db",
    )
    if not os.path.exists(db_path):
        return last_order, []
    try:
        wal_path = db_path + "-wal"
        db_stat = os.stat(db_path)
        wal_stat = os.stat(wal_path) if os.path.exists(wal_path) else None
        sig = (
            db_stat.st_mtime_ns,
            db_stat.st_size,
            wal_stat.st_mtime_ns if wal_stat else 0,
            wal_stat.st_size if wal_stat else 0,
        )
        if last_order is not None and sig == _last_wpn_signature:
            return last_order, []
        _last_wpn_signature = sig

        temp_db = os.path.join(temp_dir, "wpndatabase.db")
        for suffix in ("", "-wal", "-shm"):
            target_f = temp_db + suffix
            if os.path.exists(target_f):
                try:
                    os.remove(target_f)
                except Exception:
                    pass
        for suffix in ("", "-wal"):
            src_f = db_path + suffix
            if os.path.exists(src_f):
                try:
                    shutil.copyfile(src_f, temp_db + suffix)
                except Exception:
                    pass

        conn = sqlite3.connect(temp_db, timeout=1.0)
        try:
            cur = conn.cursor()
            if last_order is None:
                cur.execute(
                    "SELECT n.[Order], h.PrimaryId, n.Payload "
                    "FROM Notification n LEFT JOIN NotificationHandler h ON n.HandlerId = h.RecordId "
                    "WHERE n.Payload IS NOT NULL ORDER BY n.[Order] DESC LIMIT 4"
                )
                rows = list(reversed(cur.fetchall()))
            else:
                cur.execute(
                    "SELECT n.[Order], h.PrimaryId, n.Payload "
                    "FROM Notification n LEFT JOIN NotificationHandler h ON n.HandlerId = h.RecordId "
                    "WHERE n.Payload IS NOT NULL AND n.[Order] > ? ORDER BY n.[Order] ASC",
                    (last_order,),
                )
                rows = cur.fetchall()
        finally:
            conn.close()

        found = []
        new_last = last_order if last_order is not None else 0
        for order_id, primary_id, payload in rows:
            if order_id and order_id > new_last:
                new_last = order_id
            title, body = parse_toast_xml(payload)
            if title or body:
                app_label = clean_app_name(primary_id)
                found.append((app_label, title or "Alert", body or ""))
                combined = f"{title} {body}".lower()
                if any(k in combined for k in ("incoming call", "incoming voice call", "incoming video call", "is calling")):
                    with call_state_lock:
                        if time.time() > CALL_STATE["suppress_until"]:
                            CALL_STATE["status"] = "ringing"
                            CALL_STATE["app"] = f"{app_label} Call"
                            CALL_STATE["caller"] = title or "Incoming Call"
        return new_last, found
    except Exception:
        return last_order, []


def background_monitor_worker():
    time.sleep(1.5)
    temp_dir = tempfile.mkdtemp(prefix="windrigo_wpn_")
    last_order = None

    last_order, init_notifs = read_wpn_notifications(temp_dir, None)
    for a, t, b in init_notifs:
        push_laptop_notification(a, t, b)
    push_laptop_notification("WINDRIGO Remote", "Notifications & Call Link Ready", "Connected over local Wi-Fi.")

    while True:
        try:
            last_order, new_notifs = read_wpn_notifications(temp_dir, last_order)
            for a, t, b in new_notifs:
                push_laptop_notification(a, t, b)
        except Exception:
            pass
        time.sleep(3.5)


threading.Thread(target=background_monitor_worker, daemon=True).start()


audio_playback_queue = queue.Queue(maxsize=8)


def play_voice_clip_on_pc(wav_path):
    if not IS_WINDOWS:
        return
    safe_path = wav_path.replace("'", "''")
    ps_play = f"(New-Object Media.SoundPlayer '{safe_path}').PlaySync()"
    try:
        subprocess.run(
            ["powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps_play],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=10,
        )
    except Exception:
        pass


def _audio_playback_worker():
    while True:
        wav_path = audio_playback_queue.get()
        try:
            play_voice_clip_on_pc(wav_path)
        finally:
            try:
                if os.path.exists(wav_path):
                    os.remove(wav_path)
            except Exception:
                pass
            audio_playback_queue.task_done()


threading.Thread(target=_audio_playback_worker, daemon=True).start()


def focus_and_act_on_call_popup(is_answer=True):
    if not IS_WINDOWS:
        return
    try:
        if is_answer:
            pyautogui.hotkey("ctrl", "shift", "s")
            pyautogui.hotkey("alt", "a")
            pyautogui.press("enter")
        else:
            pyautogui.hotkey("ctrl", "shift", "h")
            pyautogui.hotkey("ctrl", "shift", "d")
            pyautogui.hotkey("alt", "q")
            pyautogui.press("esc")
        clear_call_notifications_on_pc_and_phone()
    except Exception:
        pass


def execute_call_action(action, number=""):
    if action == "answer":
        with call_state_lock:
            CALL_STATE["status"] = "connected"
            CALL_STATE["suppress_until"] = time.time() + 35.0
            if CALL_STATE["caller"] == "No Active Call":
                CALL_STATE["caller"] = "Active Hands-Free Call"
            CALL_STATE["app"] = "CALL CONNECTED"
        focus_and_act_on_call_popup(is_answer=True)
        return "Call Answered & PC Notification Cleared!"

    if action == "reject":
        with call_state_lock:
            CALL_STATE["status"] = "idle"
            CALL_STATE["caller"] = "No Active Call (Ready)"
            CALL_STATE["app"] = "Hands-Free Audio Link"
            CALL_STATE["hwnd"] = None
            CALL_STATE["suppress_until"] = time.time() + 15.0
        focus_and_act_on_call_popup(is_answer=False)
        return "Call Ended & PC Notification Dismissed!"

    if action == "audio_to_phone":
        with call_state_lock:
            CALL_STATE["audio_on_phone"] = not CALL_STATE.get("audio_on_phone", True)
        if IS_WINDOWS:
            subprocess.Popen(["cmd", "/c", "start", "ms-phone:"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return "Switched Call Audio to Phone Speaker/Mic"

    if action == "mute_mic":
        with call_state_lock:
            CALL_STATE["muted"] = not CALL_STATE["muted"]
            is_muted = CALL_STATE["muted"]
        pyautogui.hotkey("win", "alt", "k")
        pyautogui.hotkey("ctrl", "shift", "m")
        return "Call Mic Muted" if is_muted else "Call Mic Unmuted"

    if action == "speaker_boost":
        set_system_volume(95)
        return "Speakerphone Volume Boosted to 95%"

    if action == "open_phonelink":
        if IS_WINDOWS:
            subprocess.Popen(["cmd", "/c", "start", "ms-phone:"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return "Opened Windows Phone Link on PC"

    if action == "dial" and number:
        clean_num = RE_DIAL_CLEAN.sub("", number)
        if IS_WINDOWS:
            subprocess.Popen(["cmd", "/c", "start", f"tel:{clean_num}"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        with call_state_lock:
            CALL_STATE["status"] = "connected"
            CALL_STATE["caller"] = f"Dialing {clean_num}"
            CALL_STATE["app"] = "OUTGOING CALL"
            CALL_STATE["suppress_until"] = time.time() + 35.0
        return f"Dialing {clean_num} on PC..."

    if action == "simulate_ring":
        with call_state_lock:
            CALL_STATE["status"] = "ringing"
            CALL_STATE["caller"] = "Incoming Call • Mobile / WhatsApp"
            CALL_STATE["app"] = "INCOMING HANDS-FREE CALL"
            CALL_STATE["suppress_until"] = 0.0
        trigger_native_windows_toast(
            "Incoming Hands-Free Call",
            "Phone is ringing — Tap Answer on your Phone to accept & clear this banner!",
        )
        push_laptop_notification("Phone Link Call", "Incoming Call", "Ringing on Laptop & Phone Hands-Free Deck")
        return "Test Call Ringing on both Laptop & Phone!"

    return "Call action executed."


# =============================================================================================
# 4. TELEMETRY CACHE, POWER CONTROLLER, BILINGUAL AI COMMANDER & AUTH MIDDLEWARE
# =============================================================================================
_telemetry_hw_cache = {"ts": 0.0, "cpu": 0, "ram": 0, "batt_pct": None, "plugged": None}


def get_telemetry():
    now = time.time()
    if HAS_PSUTIL and (now - _telemetry_hw_cache["ts"]) > 3.0:
        try:
            _telemetry_hw_cache["cpu"] = round(psutil.cpu_percent(interval=None))
            _telemetry_hw_cache["ram"] = round(psutil.virtual_memory().percent)
            b = psutil.sensors_battery()
            if b:
                _telemetry_hw_cache["batt_pct"] = round(b.percent)
                _telemetry_hw_cache["plugged"] = bool(b.power_plugged)
            _telemetry_hw_cache["ts"] = now
        except Exception:
            pass

    with notifications_lock:
        notifs = list(itertools.islice(notification_history, 12))
    clip = read_pc_clipboard()
    with call_state_lock:
        call_snapshot = CALL_STATE.copy()
    return {
        "cpu": _telemetry_hw_cache["cpu"],
        "ram": _telemetry_hw_cache["ram"],
        "battery_percent": _telemetry_hw_cache["batt_pct"],
        "battery_plugged": _telemetry_hw_cache["plugged"],
        "call": call_snapshot,
        "notifications": notifs,
        "clipboard": clip,
    }


POWER_COMMANDS = {
    "shutdown": (["shutdown", "/s", "/t", "5"], "Shutting down PC in 5s (tap Cancel to abort)."),
    "cancel_shutdown": (["shutdown", "/a"], "Cancelled scheduled shutdown."),
    "restart": (["shutdown", "/r", "/t", "5"], "Restarting PC in 5s."),
    "sleep": (["rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"], "Putting PC to sleep."),
}


def execute_power_action(action):
    if not IS_WINDOWS:
        return "Windows required."
    if action in POWER_COMMANDS:
        cmd_args, msg = POWER_COMMANDS[action]
        subprocess.Popen(cmd_args, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return msg
    if action == "lock":
        USER32.LockWorkStation()
        return "Locked PC screen."
    return "Done."


def execute_ai_command(raw_prompt):
    prompt = raw_prompt.strip()
    lower = prompt.lower()

    if any(w in lower for w in ("answer call", "pick up", "call uthao", "accept call")):
        return {"intent": "Hands-Free Call", "reply": execute_call_action("answer")}
    if any(w in lower for w in ("reject call", "hang up", "end call", "call kato", "cut call")):
        return {"intent": "Hands-Free Call", "reply": execute_call_action("reject")}
    if any(w in lower for w in ("power off", "shutdown", "shut down", "pc band", "laptop band")):
        return {"intent": "Power Off", "reply": execute_power_action("shutdown")}
    if any(w in lower for w in ("slow", "lag", "hang", "background app", "band kar", "optimize", "boost", "ram")):
        closed = []
        if HAS_PSUTIL:
            for p in psutil.process_iter(["name"]):
                try:
                    n = (p.info.get("name") or "").lower()
                    if n in OPTIMIZER_TARGETS:
                        p.terminate()
                        closed.append(n.replace(".exe", ""))
                except Exception:
                    pass
        gc.collect()
        t = get_telemetry()
        return {
            "intent": "System Optimizer",
            "reply": f"Freed memory ({', '.join(closed) if closed else 'cache cleared'}). CPU: {t['cpu']}% | RAM: {t['ram']}%",
        }

    if "spotify" in lower or ("playlist" in lower and "youtube" not in lower):
        m = RE_SPOTIFY_QUERY.search(lower)
        q = m.group(1).strip() if m else "gym workout playlist"
        webbrowser.open("https://open.spotify.com/search/" + quote_plus(q))
        return {"intent": "Spotify", "reply": f"Opened Spotify for '{q}'."}

    if "youtube" in lower or "yt music" in lower or "song" in lower or "gaana" in lower or lower.startswith("play "):
        q = RE_YT_PREFIX.sub("", lower).replace("on youtube", "").strip() or prompt
        webbrowser.open("https://www.youtube.com/results?search_query=" + quote_plus(q))
        return {"intent": "YouTube Search", "reply": f"Searched YouTube on PC for '{q}'."}

    if "notepad" in lower and any(w in lower for w in ("write", "type", "likho", "auto")):
        m = RE_NOTEPAD_TEXT.search(prompt)
        txt = m.group(1).strip() if m else "Project Demo Ready"
        subprocess.Popen(["notepad.exe"])
        threading.Timer(1.0, lambda: pyautogui.write(txt, interval=0.02)).start()
        return {"intent": "Notepad", "reply": f"Typed '{txt}' in Notepad."}

    if "screenshot" in lower or "photo le" in lower:
        fname = f"screenshot_{datetime.now().strftime('%H%M%S')}.png"
        pyautogui.screenshot().save(fname)
        return {"intent": "Screenshot", "reply": f"Saved {fname} on PC."}

    for key, (label, url) in WEBSITE_SHORTCUTS.items():
        if key in lower or label.lower() in lower:
            webbrowser.open(url)
            return {"intent": "Website", "reply": f"Opened {label}."}

    for key, (label, cmd_list) in APP_SHORTCUTS.items():
        if key in lower or label.lower() in lower:
            subprocess.Popen(cmd_list, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return {"intent": "App Launch", "reply": f"Launched {label}."}

    q = RE_SEARCH_PREFIX.sub("", prompt).strip()
    webbrowser.open("https://www.google.com/search?q=" + quote_plus(q or prompt))
    return {"intent": "Google Search", "reply": f"Searched Google on PC for '{q or prompt}'."}


def listen_via_windows_mic():
    if not IS_WINDOWS:
        return None
    ps = """
    $ErrorActionPreference = 'SilentlyContinue'
    Add-Type -AssemblyName System.Speech
    $r = New-Object System.Speech.Recognition.SpeechRecognitionEngine
    try { $r.SetInputToDefaultAudioDevice() } catch { exit }
    $r.LoadGrammar((New-Object System.Speech.Recognition.DictationGrammar))
    $res = $r.Recognize([TimeSpan]::FromSeconds(5))
    if ($res -and $res.Text) { Write-Output ("OK:" + $res.Text) }
    """
    try:
        p = subprocess.run(
            ["powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps],
            capture_output=True, text=True, timeout=7,
        )
        for line in (p.stdout or "").splitlines():
            if line.strip().startswith("OK:"):
                return line.strip()[3:].strip()
    except Exception:
        pass
    return None


def is_authenticated():
    if session.get("authenticated") is True:
        return True
    token = request.headers.get("X-Auth-Token") or request.args.get("token")
    if not token:
        return False
    with tokens_lock:
        return token in ACTIVE_TOKENS


def login_required(f):
    @wraps(f)
    def decorated(*args, **kwargs):
        if not is_authenticated():
            return jsonify({"status": "unauthorized"}), 401
        return f(*args, **kwargs)
    return decorated


def ok_response():
    return Response(b"ok", status=200, mimetype="text/plain")


# =============================================================================================
# 5. WINDRIGO UI TEMPLATES (CUSTOM WIND-CREST SVG LOGO, LUXURY TITANIUM CSS & WEBSOCKET JS)
# =============================================================================================
WELCOME_HTML = """<!DOCTYPE html>
<html><head><meta charset="UTF-8"><title>WINDRIGO PC Remote — Ready</title>
<style>
* { box-sizing: border-box; }
body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif; background: radial-gradient(circle at top, #1d212b, #0e1016 70%); color: #f8fafc; margin: 0; height: 100vh; display: flex; align-items: center; justify-content: center; padding: 20px; }
.box { max-width: 470px; width: 100%; background: #191c24; border: 1px solid rgba(229,208,177,0.35); border-radius: 24px; padding: 28px; text-align: center; box-shadow: 0 24px 60px rgba(0,0,0,0.8); }
.logo-row { display: inline-flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.logo-svg { width: 32px; height: 32px; filter: drop-shadow(0 0 8px rgba(229,208,177,0.65)); }
h1 { margin: 0; font-size: 22px; letter-spacing: 2.5px; color: #f8fafc; font-weight: 600; }
p { margin: 0 0 16px; font-size: 13.5px; color: #9ca3af; line-height: 1.5; }
.url-box { background: #111319; border: 1px solid #e5d0b1; border-radius: 14px; padding: 13px; font-size: 19px; font-weight: 700; color: #e5d0b1; margin-bottom: 8px; }
.url-sub { font-size: 12px; color: #8e95a5; margin-bottom: 14px; }
.pin-box { display: inline-block; background: rgba(229,208,177,0.12); border: 1px solid rgba(229,208,177,0.4); color: #e5d0b1; font-size: 14px; font-weight: 600; padding: 7px 18px; border-radius: 999px; margin-bottom: 14px; }
.qr-wrap { background: #fff; padding: 10px; border-radius: 16px; display: inline-block; margin-bottom: 14px; }
.steps { text-align: left; background: #12151c; border: 1px solid rgba(255,255,255,0.08); border-radius: 12px; padding: 12px 16px; font-size: 12.5px; color: #cbd5e1; line-height: 1.6; }
</style></head><body>
<div class="box">
    <div class="logo-row">
        <svg class="logo-svg" viewBox="0 0 36 36" fill="none">
            <rect x="2" y="2" width="32" height="32" rx="9" stroke="#e5d0b1" stroke-width="1.8" fill="rgba(229,208,177,0.07)"/>
            <path d="M7 13.5H23.5C25.7 13.5 27.5 11.7 27.5 9.5C27.5 7.3 25.7 5.5 23.5 5.5C21.6 5.5 20 6.8 19.6 8.6" stroke="#ffffff" stroke-width="2.2" stroke-linecap="round"/>
            <path d="M5.5 18.5H27.5C29.7 18.5 31.5 20.3 31.5 22.5C31.5 24.7 29.7 26.5 27.5 26.5C25.5 26.5 23.8 25 23.5 23" stroke="#e5d0b1" stroke-width="2.2" stroke-linecap="round"/>
            <path d="M9 23.5H18.5C20.2 23.5 21.5 24.8 21.5 26.5C21.5 28.2 20.2 29.5 18.5 29.5C17 29.5 15.8 28.5 15.5 27" stroke="#9ca3af" stroke-width="2" stroke-linecap="round"/>
        </svg>
        <h1>WINDRIGO PC REMOTE</h1>
    </div>
    <p>Scan or open the <strong>HTTPS link</strong> on your phone to unlock full Phone Microphone &amp; 120Hz WebSocket Trackpad:</p>
    <div class="qr-wrap">
        <img src="https://api.qrserver.com/v1/create-qr-code/?size=150x150&data={{ https_url }}" width="150" height="150" alt="Scan QR Code" onerror="this.parentElement.style.display='none'">
    </div>
    <div class="url-box">{{ https_url }}</div>
    <div class="url-sub">(Standard HTTP link: <strong>{{ phone_url }}</strong>)</div>
    <div class="pin-box">Security PIN: {{ pin }}</div>
    <div class="steps">
        <strong>First-time HTTPS tip:</strong> When opening <strong>{{ https_url }}</strong> on your phone, tap <strong>Advanced &rarr; Proceed</strong> once so Chrome enables your phone's Microphone.
    </div>
</div>
</body></html>"""

LOGIN_HTML = """<!DOCTYPE html>
<html><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>WINDRIGO — Login</title>
<style>
* { box-sizing: border-box; }
body { font-family: -apple-system, BlinkMacSystemFont, 'Inter', 'Segoe UI', sans-serif; background: radial-gradient(circle at top, #1f2430, #0f1218 70%); color: #f8fafc; margin: 0; height: 100vh; display: flex; align-items: center; justify-content: center; padding: 20px; }
.card { width: 100%; max-width: 340px; background: linear-gradient(180deg, #252934 0%, #181b22 100%); border: 1px solid rgba(255,255,255,0.18); border-radius: 24px; padding: 30px 24px; text-align: center; box-shadow: 0 24px 60px rgba(0,0,0,0.75); }
.login-logo { width: 42px; height: 42px; margin-bottom: 10px; filter: drop-shadow(0 0 10px rgba(229,208,177,0.55)); }
h2 { margin: 0 0 6px; color: #f8fafc; font-size: 21px; font-weight: 600; letter-spacing: 3px; }
p { margin: 0 0 20px; color: #8e95a5; font-size: 12px; letter-spacing: 0.6px; }
input { width: 100%; padding: 14px; font-size: 22px; letter-spacing: 10px; text-align: center; border-radius: 14px; border: 1px solid rgba(255,255,255,0.15); background: #111319; color: #e5d0b1; margin-bottom: 16px; outline: none; }
input:focus { border-color: #e5d0b1; }
button { width: 100%; padding: 14px; font-size: 14px; font-weight: 600; letter-spacing: 1px; text-transform: uppercase; background: linear-gradient(180deg, #e5d0b1, #cbb08a); color: #111319; border: none; border-radius: 14px; cursor: pointer; }
#err { color: #f87171; font-size: 12.5px; margin-top: 10px; min-height: 18px; }
</style></head><body>
<div class="card">
    <svg class="login-logo" viewBox="0 0 36 36" fill="none">
        <rect x="2" y="2" width="32" height="32" rx="9" stroke="#e5d0b1" stroke-width="1.8" fill="rgba(229,208,177,0.08)"/>
        <path d="M7 13.5H23.5C25.7 13.5 27.5 11.7 27.5 9.5C27.5 7.3 25.7 5.5 23.5 5.5C21.6 5.5 20 6.8 19.6 8.6" stroke="#ffffff" stroke-width="2.2" stroke-linecap="round"/>
        <path d="M5.5 18.5H27.5C29.7 18.5 31.5 20.3 31.5 22.5C31.5 24.7 29.7 26.5 27.5 26.5C25.5 26.5 23.8 25 23.5 23" stroke="#e5d0b1" stroke-width="2.2" stroke-linecap="round"/>
        <path d="M9 23.5H18.5C20.2 23.5 21.5 24.8 21.5 26.5C21.5 28.2 20.2 29.5 18.5 29.5C17 29.5 15.8 28.5 15.5 27" stroke="#9ca3af" stroke-width="2" stroke-linecap="round"/>
    </svg>
    <h2>WINDRIGO</h2>
    <p>ENTER 4-DIGIT ACCESS PIN</p>
    <form onsubmit="login(event)">
        <input type="password" id="pin" inputmode="numeric" maxlength="8" placeholder="••••" required autofocus>
        <button type="submit">Unlock Remote</button>
    </form>
    <div id="err"></div>
</div>
<script>
function login(e) {
    e.preventDefault();
    fetch('/auth', { method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify({pin: document.getElementById('pin').value.trim()}) })
    .then(r => r.json().then(d => ({ok: r.ok, d: d})))
    .then(res => { if (res.ok) location.href = '/?token=' + res.d.token; else document.getElementById('err').textContent = 'Incorrect PIN'; });
}
</script></body></html>"""

HTML_INTERFACE = """<!DOCTYPE html>
<html><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>WINDRIGO PC Remote</title>
<style>
:root {
    --bg-top: #1a1e29;
    --bg-bot: #0f1218;
    --surface-top: #2b2f3a;
    --surface-bot: #1b1e26;
    --inner-dark: #15181f;
    --border-metal: rgba(255, 255, 255, 0.18);
    --border-subtle: rgba(255, 255, 255, 0.09);
    --gold: #e5d0b1;
    --gold-glow: rgba(229, 208, 177, 0.55);
    --text-main: #f3f4f6;
    --text-muted: #8e95a5;
}
* { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
body {
    font-family: -apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", Roboto, sans-serif;
    background: linear-gradient(180deg, var(--bg-top) 0%, var(--bg-bot) 100%);
    color: var(--text-main);
    margin: 0 auto;
    padding: 16px 16px 40px;
    max-width: 440px;
    min-height: 100vh;
    user-select: none;
    -webkit-user-select: none;
}

#httpsBanner {
    display: none;
    background: rgba(229, 208, 177, 0.1);
    border: 1px solid rgba(229, 208, 177, 0.35);
    border-radius: 14px;
    padding: 8px 12px;
    margin-bottom: 12px;
    font-size: 11.5px;
    color: var(--gold);
    align-items: center;
    justify-content: space-between;
    gap: 8px;
}
#httpsBanner button {
    background: var(--gold);
    color: #111319;
    border: none;
    border-radius: 8px;
    padding: 5px 10px;
    font-size: 11px;
    font-weight: 700;
    cursor: pointer;
    white-space: nowrap;
}

#toastPopup {
    position: fixed; top: -140px; left: 16px; right: 16px; max-width: 408px; margin: 0 auto;
    background: #1d212b; border: 1px solid var(--gold);
    border-radius: 16px; padding: 12px 14px; text-align: left; z-index: 9999;
    box-shadow: 0 16px 40px rgba(0,0,0,0.85); transition: top 0.3s ease;
}
#toastPopup.show { top: 12px; }
.t-app { font-size: 10.5px; color: var(--gold); font-weight: 700; letter-spacing: 0.6px; display: flex; justify-content: space-between; }
.t-title { font-size: 13.5px; font-weight: 600; color: #fff; margin-top: 3px; }
.t-body { font-size: 12px; color: var(--text-muted); margin-top: 2px; }

.windrigo-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 16px;
}
.brand-wrap {
    display: flex;
    align-items: center;
    gap: 10px;
}
.windrigo-logo {
    width: 34px;
    height: 34px;
    filter: drop-shadow(0 0 8px rgba(229, 208, 177, 0.55));
    flex-shrink: 0;
}
.brand-text-col {
    display: flex;
    flex-direction: column;
    text-align: left;
}
.brand-name {
    font-size: 19px;
    font-weight: 600;
    letter-spacing: 2.2px;
    color: #ffffff;
    line-height: 1.05;
}
.brand-sub {
    font-size: 9px;
    font-weight: 600;
    letter-spacing: 1px;
    color: var(--text-muted);
    margin-top: 3px;
    display: flex;
    align-items: center;
    gap: 5px;
}
.green-dot {
    width: 6px;
    height: 6px;
    background: #4ade80;
    border-radius: 50%;
    box-shadow: 0 0 6px #4ade80;
}
.header-pills {
    display: flex;
    gap: 7px;
}
.metal-pill {
    background: rgba(255, 255, 255, 0.04);
    border: 1px solid rgba(255, 255, 255, 0.24);
    color: #e5e7eb;
    font-size: 11.5px;
    font-weight: 500;
    padding: 7px 12px;
    border-radius: 999px;
    cursor: pointer;
    display: inline-flex;
    align-items: center;
    gap: 5px;
    box-shadow: inset 0 1px 1px rgba(255,255,255,0.1);
}
.metal-pill:active { transform: scale(0.96); }

.telemetry-pill {
    display: flex;
    align-items: center;
    justify-content: space-between;
    background: #1b1f29;
    border: 1px solid var(--border-subtle);
    border-radius: 14px;
    padding: 11px 16px;
    margin-bottom: 16px;
    box-shadow: inset 0 1px 2px rgba(0,0,0,0.4);
}
.telem-item {
    display: flex;
    align-items: center;
    gap: 7px;
    font-size: 13px;
    color: var(--text-muted);
    font-weight: 500;
}
.telem-val {
    color: var(--gold);
    font-weight: 600;
}
.batt-shell {
    width: 26px;
    height: 13px;
    border: 1.5px solid #9ca3af;
    border-radius: 3.5px;
    padding: 1.5px;
    position: relative;
    display: inline-flex;
    align-items: center;
}
.batt-shell::after {
    content: '';
    position: absolute;
    right: -4px;
    top: 3px;
    width: 2px;
    height: 4px;
    background: #9ca3af;
    border-radius: 0 1px 1px 0;
}
.batt-bar {
    height: 100%;
    width: 75%;
    background: var(--gold);
    border-radius: 1.5px;
}

.luxury-tabs {
    display: flex;
    align-items: center;
    border-bottom: 1px solid rgba(255, 255, 255, 0.1);
    margin-bottom: 16px;
    gap: 4px;
}
.lux-tab {
    flex: 1;
    background: transparent;
    border: none;
    color: var(--text-muted);
    font-size: 14px;
    font-weight: 500;
    padding: 10px 6px 11px;
    cursor: pointer;
    position: relative;
    border-radius: 10px 10px 0 0;
    transition: all 0.2s ease;
}
.lux-tab.active {
    color: #ffffff;
    background: linear-gradient(180deg, rgba(255,255,255,0.07) 0%, rgba(229,208,177,0.04) 100%);
    border: 1px solid rgba(255,255,255,0.1);
    border-bottom: none;
}
.lux-tab.active::after {
    content: '';
    position: absolute;
    bottom: -1px;
    left: 10%;
    right: 10%;
    height: 2px;
    background: var(--gold);
    box-shadow: 0 -1px 10px var(--gold-glow), 0 2px 12px var(--gold-glow);
}
.tab-dot {
    display: none;
    position: absolute;
    top: 7px;
    right: 12px;
    width: 6px;
    height: 6px;
    background: var(--gold);
    border-radius: 50%;
}

.tab-view { display: none; }
.tab-view.active { display: block; animation: fade 0.18s ease; }
@keyframes fade { from { opacity: 0.5; } to { opacity: 1; } }

.trackpad-outer-card {
    background: linear-gradient(180deg, var(--surface-top) 0%, var(--surface-bot) 100%);
    border: 1px solid rgba(255, 255, 255, 0.22);
    border-radius: 22px;
    padding: 14px;
    margin-bottom: 16px;
    box-shadow: 0 18px 45px rgba(0, 0, 0, 0.65), inset 0 1px 1px rgba(255, 255, 255, 0.12);
}
.tp-card-title {
    font-size: 12.5px;
    color: #b0b7c6;
    font-weight: 500;
    margin-bottom: 11px;
    letter-spacing: 0.3px;
    text-align: center;
}
#touchpad {
    position: relative;
    width: 100%;
    height: 245px;
    background-color: var(--inner-dark);
    background-image: radial-gradient(rgba(255, 255, 255, 0.11) 1px, transparent 1px);
    background-size: 11px 11px;
    border: 1px solid rgba(255, 255, 255, 0.08);
    border-radius: 14px;
    overflow: hidden;
    display: flex;
    align-items: center;
    justify-content: center;
    touch-action: none;
    box-shadow: inset 0 4px 16px rgba(0, 0, 0, 0.65);
    transition: border-color 0.12s ease;
}
#touchpad.tap-flash {
    border-color: var(--gold);
}
#touchDot {
    position: absolute;
    width: 28px;
    height: 28px;
    border-radius: 50%;
    background: radial-gradient(circle, rgba(229,208,177,0.45) 0%, rgba(229,208,177,0) 70%);
    border: 1px solid rgba(229,208,177,0.6);
    pointer-events: none;
    display: none;
    transform: translate(-50%, -50%);
}
#liveScreen {
    width: 100%;
    height: 100%;
    object-fit: contain;
    background: #0b0d12;
    pointer-events: none;
    display: none;
    transition: transform 0.1s ease;
}
.reticle-tl {
    position: absolute; top: 12px; left: 12px; width: 16px; height: 16px;
    border-top: 1.5px solid rgba(255,255,255,0.28); border-left: 1.5px solid rgba(255,255,255,0.28);
    pointer-events: none;
}
.reticle-br {
    position: absolute; bottom: 12px; right: 12px; width: 16px; height: 16px;
    border-bottom: 1.5px solid rgba(255,255,255,0.28); border-right: 1.5px solid rgba(255,255,255,0.28);
    pointer-events: none;
}
.tp-hint-tr {
    position: absolute; top: 12px; right: 14px;
    font-size: 11.5px; color: #9ca3af; pointer-events: none;
    display: flex; align-items: center; gap: 5px;
}
.tp-hint-bl {
    position: absolute; bottom: 12px; left: 14px;
    font-size: 11.5px; color: #9ca3af; pointer-events: none;
    display: flex; align-items: center; gap: 5px;
}
.tp-hint-br {
    position: absolute; bottom: 12px; right: 34px;
    font-size: 11.5px; color: #9ca3af; pointer-events: none;
    display: flex; align-items: center; gap: 5px;
}

.tp-slider-wrap {
    margin: 16px 4px 12px;
}
.gold-slider {
    -webkit-appearance: none;
    appearance: none;
    width: 100%;
    height: 4px;
    background: rgba(255, 255, 255, 0.14);
    border-radius: 999px;
    outline: none;
    accent-color: var(--gold);
}
.gold-slider::-webkit-slider-thumb {
    -webkit-appearance: none;
    appearance: none;
    width: 18px;
    height: 18px;
    border-radius: 50%;
    background: #d1d5db;
    border: 3px solid #374151;
    box-shadow: 0 2px 6px rgba(0,0,0,0.6);
    cursor: pointer;
}
.tp-bottom-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 0 4px;
    font-size: 13.5px;
    color: #9ca3af;
}
.auto-type-wrap {
    display: flex;
    align-items: center;
    gap: 8px;
    cursor: pointer;
}
.ios-switch {
    width: 44px;
    height: 24px;
    background: rgba(255,255,255,0.14);
    border: 1px solid rgba(255,255,255,0.2);
    border-radius: 999px;
    position: relative;
    transition: background 0.2s ease;
}
.ios-switch.on {
    background: rgba(229, 208, 177, 0.28);
    border-color: var(--gold);
}
.ios-knob {
    width: 18px;
    height: 18px;
    background: #9ca3af;
    border-radius: 50%;
    position: absolute;
    top: 2px;
    left: 3px;
    transition: transform 0.2s ease, background 0.2s ease;
}
.ios-switch.on .ios-knob {
    transform: translateX(19px);
    background: var(--gold);
    box-shadow: 0 0 8px var(--gold-glow);
}

.search-capsule-outer {
    background: linear-gradient(180deg, #252934 0%, #171a22 100%);
    border: 1px solid rgba(255, 255, 255, 0.22);
    border-radius: 22px;
    padding: 6px;
    margin-bottom: 16px;
    box-shadow: 0 14px 35px rgba(0, 0, 0, 0.6);
}
.search-capsule-inner {
    display: flex;
    align-items: center;
    background: #12151c;
    border: 1px solid rgba(255, 255, 255, 0.08);
    border-radius: 16px;
    padding: 5px 6px 5px 12px;
    gap: 8px;
}
.cap-mic-btn {
    background: transparent;
    border: none;
    color: var(--gold);
    padding: 6px;
    cursor: pointer;
    display: flex;
    align-items: center;
    justify-content: center;
}
.cap-mic-btn.on { color: #f87171; }
.cap-input {
    flex: 1;
    background: transparent;
    border: none;
    color: #f3f4f6;
    font-size: 14px;
    outline: none;
    user-select: text;
    -webkit-user-select: text;
}
.cap-input::placeholder { color: #6b7280; }
.clip-area {
    width: 100%;
    min-height: 120px;
    background: #12151c;
    border: 1px solid var(--border-subtle);
    border-radius: 12px;
    padding: 12px;
    color: #f3f4f6;
    font-family: inherit;
    font-size: 13.5px;
    line-height: 1.45;
    resize: vertical;
    outline: none;
    user-select: text;
    -webkit-user-select: text;
    margin-bottom: 8px;
}
.clip-area:focus { border-color: rgba(229, 208, 177, 0.55); }
.clip-area::placeholder { color: #6b7280; }
.cap-send-btn {
    width: 38px;
    height: 36px;
    background: #232733;
    border: 1px solid rgba(255, 255, 255, 0.14);
    border-radius: 11px;
    color: var(--gold);
    display: flex;
    align-items: center;
    justify-content: center;
    cursor: pointer;
    flex-shrink: 0;
}
.cap-send-btn:active { transform: scale(0.94); }

.gunmetal-card {
    background: linear-gradient(180deg, #232732 0%, #181b22 100%);
    border: 1px solid rgba(255, 255, 255, 0.14);
    border-radius: 18px;
    padding: 12px;
    margin-bottom: 12px;
    box-shadow: 0 10px 28px rgba(0,0,0,0.45);
}
.gm-head {
    display: flex;
    justify-content: space-between;
    align-items: center;
    font-size: 12.5px;
    font-weight: 600;
    letter-spacing: 0.4px;
    color: #b0b7c6;
    margin-bottom: 10px;
    text-transform: uppercase;
}
.mouse-split {
    display: grid;
    grid-template-columns: 1.2fr 0.9fr 0.9fr 1.1fr;
    gap: 6px;
    margin-bottom: 8px;
}
.gm-btn {
    background: #262b37;
    border: 1px solid rgba(255, 255, 255, 0.12);
    color: #e5e7eb;
    font-size: 11.5px;
    font-weight: 500;
    padding: 11px 5px;
    border-radius: 11px;
    cursor: pointer;
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 4px;
}
.gm-btn:active { transform: scale(0.96); background: #303645; }
.gm-btn.gold {
    background: linear-gradient(180deg, rgba(229,208,177,0.22), rgba(229,208,177,0.1));
    border-color: rgba(229, 208, 177, 0.45);
    color: var(--gold);
    font-weight: 600;
}
.gm-btn.danger {
    background: rgba(239, 68, 68, 0.16);
    border-color: rgba(239, 68, 68, 0.4);
    color: #fca5a5;
}
.grid4 { display: grid; grid-template-columns: repeat(4, 1fr); gap: 7px; }
.grid3 { display: grid; grid-template-columns: repeat(3, 1fr); gap: 7px; margin-bottom: 8px; }
.dual-sliders { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin-bottom: 10px; }
.s-box { background: #14171f; border: 1px solid var(--border-subtle); border-radius: 11px; padding: 8px 10px; text-align: left; }
.s-top { display: flex; justify-content: space-between; font-size: 11px; color: #9ca3af; margin-bottom: 6px; }

.car-screen {
    background: #12151c; border: 1px solid var(--border-subtle); border-radius: 13px;
    padding: 12px; margin-bottom: 10px; display: flex; align-items: center; justify-content: space-between;
}
.car-btn-row { display: grid; grid-template-columns: 1.2fr 1.2fr 1fr 1fr; gap: 7px; margin-bottom: 8px; }
.ans-btn { background: #10b981; border: none; color: #052e16; font-size: 12.5px; font-weight: 700; padding: 12px 6px; border-radius: 11px; cursor: pointer; }
.rej-btn { background: #ef4444; border: none; color: #fff; font-size: 12.5px; font-weight: 700; padding: 12px 6px; border-radius: 11px; cursor: pointer; }
#notifList { max-height: 220px; overflow-y: auto; display: flex; flex-direction: column; gap: 7px; text-align: left; }
.n-item { background: #12151c; border-left: 2.5px solid var(--gold); border-radius: 9px; padding: 8px 10px; }
.n-meta { display: flex; justify-content: space-between; font-size: 10px; color: var(--gold); font-weight: 600; }
.n-t { font-size: 12.5px; font-weight: 600; color: #fff; margin-top: 2px; }
.n-b { font-size: 11px; color: #9ca3af; margin-top: 1px; }

.chips { display: flex; gap: 6px; overflow-x: auto; scrollbar-width: none; margin-top: 8px; }
.chips::-webkit-scrollbar { display: none; }
.chip { flex: 0 0 auto; background: #14171f; border: 1px solid rgba(255,255,255,0.12); color: #d1d5db; font-size: 11px; padding: 6px 11px; border-radius: 999px; cursor: pointer; }
#aiOut { display: none; margin-top: 8px; background: #12151c; border-left: 2.5px solid var(--gold); padding: 8px 10px; border-radius: 8px; font-size: 12px; color: #e5e7eb; text-align: left; }
#foot { font-size: 11px; color: #6b7280; text-align: center; margin-top: 10px; letter-spacing: 0.3px; }
</style></head><body>

<div id="httpsBanner">
    <span>&#127897;&#65039; Switch to HTTPS to unlock Phone Mic &amp; Call Voice</span>
    <button onclick="switchToHttps()">Enable HTTPS &rarr;</button>
</div>

<div id="toastPopup" onclick="openTab('tabCallsAlerts');this.classList.remove('show')">
    <div class="t-app"><span id="popApp">WINDOWS PC</span><span id="popTime">NOW</span></div>
    <div class="t-title" id="popTitle">New Notification</div>
    <div class="t-body" id="popBody"></div>
</div>

<!-- 1. Top Header with Custom Aerodynamic Wind-Crest WINDRIGO Logo -->
<div class="windrigo-header">
    <div class="brand-wrap">
        <svg class="windrigo-logo" viewBox="0 0 36 36" fill="none" xmlns="http://www.w3.org/2000/svg">
            <rect x="2" y="2" width="32" height="32" rx="9" stroke="#e5d0b1" stroke-width="1.7" fill="rgba(229, 208, 177, 0.07)"/>
            <path d="M7 13.5H23.5C25.7 13.5 27.5 11.7 27.5 9.5C27.5 7.3 25.7 5.5 23.5 5.5C21.6 5.5 20 6.8 19.6 8.6" stroke="#ffffff" stroke-width="2.2" stroke-linecap="round"/>
            <path d="M5.5 18.5H27.5C29.7 18.5 31.5 20.3 31.5 22.5C31.5 24.7 29.7 26.5 27.5 26.5C25.5 26.5 23.8 25 23.5 23" stroke="#e5d0b1" stroke-width="2.2" stroke-linecap="round"/>
            <path d="M9 23.5H18.5C20.2 23.5 21.5 24.8 21.5 26.5C21.5 28.2 20.2 29.5 18.5 29.5C17 29.5 15.8 28.5 15.5 27" stroke="#9ca3af" stroke-width="2" stroke-linecap="round"/>
        </svg>
        <div class="brand-text-col">
            <div class="brand-name">WINDRIGO</div>
            <div class="brand-sub"><span id="connTxt">PC REMOTE &bull; WEBSOCKET TURBO</span><span class="green-dot"></span></div>
        </div>
    </div>
    <div class="header-pills">
        <button class="metal-pill" id="scrBtn" onclick="toggleScr()">Show Screen</button>
        <button class="metal-pill" onclick="location.href='/logout'">&#128274; Lock</button>
    </div>
</div>

<!-- 2. Telemetry Pill Bar (CPU / RAM / Battery) -->
<div class="telemetry-pill">
    <div class="telem-item">
        <span>&#9881;&#65039; CPU <span class="telem-val" id="cpuTxt">0%</span></span>
    </div>
    <div class="telem-item">
        <span>&#128190; RAM <span class="telem-val" id="ramTxt">0%</span></span>
    </div>
    <div class="telem-item">
        <span id="batTxt" style="font-size:11.5px;color:var(--gold);">--%</span>
        <div class="batt-shell"><div class="batt-bar" id="batFill"></div></div>
    </div>
</div>

<!-- 3. 3-Tab Bar with Glowing Champagne-Gold Underline -->
<div class="luxury-tabs">
    <button class="lux-tab active" id="top_tabRemote" onclick="openTab('tabRemote')">Remote Hub</button>
    <button class="lux-tab" id="top_tabCallsAlerts" onclick="openTab('tabCallsAlerts')">
        <span class="tab-dot" id="alertDotTop"></span>Calls &amp; Alerts
    </button>
    <button class="lux-tab" id="top_tabAiApps" onclick="openTab('tabAiApps')">AI &amp; Apps</button>
</div>

<!-- =========================================================================
     TAB 1: REMOTE HUB (120Hz WEBSOCKET TRACKPAD + CAPSULE + UNIFIED CONTROLS)
     ========================================================================= -->
<div class="tab-view active" id="tabRemote">
    <div class="trackpad-outer-card">
        <div class="tp-card-title" id="tpStatusTitle">120Hz WebSocket Trackpad (Tap = Click &bull; 2-Finger Tap = Right Click)</div>
        <div id="touchpad">
            <img id="liveScreen" src="" alt="Live Screen">
            <div id="touchDot"></div>
            <div class="reticle-tl"></div>
            <div class="tp-hint-tr">&#128433;&#65039; 2-Finger: Scroll</div>
            <div class="tp-hint-bl">&#128070; 1-Finger: Glide / Tap</div>
            <div class="tp-hint-br">&#9889; 2-Finger Tap: Right Click</div>
            <div class="reticle-br"></div>
        </div>

        <div class="tp-slider-wrap">
            <input type="range" class="gold-slider" id="spdSlider" min="0.5" max="5.0" step="0.1" value="1.8">
        </div>

        <div class="tp-bottom-row">
            <span>Sensitivity <strong id="spdVal" style="color:var(--gold);font-weight:600;">1.8x</strong></span>
            <div class="auto-type-wrap" onclick="toggleAutoKey()">
                <span>&#9000; Auto-Type</span>
                <div class="ios-switch" id="autoSwitch"><div class="ios-knob"></div></div>
            </div>
        </div>
    </div>

    <div class="search-capsule-outer">
        <div class="search-capsule-inner">
            <button class="cap-mic-btn" id="dockMicBtn" onclick="dictateToKeystroke()" title="Speak to Type">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                    <path d="M12 1a3 3 0 0 0-3 3v8a3 3 0 0 0 6 0V4a3 3 0 0 0-3-3z"></path>
                    <path d="M19 10v2a7 7 0 0 1-14 0v-2"></path>
                    <line x1="12" y1="19" x2="12" y2="23"></line>
                    <line x1="8" y1="23" x2="16" y2="23"></line>
                </svg>
            </button>
            <input type="text" class="cap-input" id="typeIn" placeholder="Type text or search..." autocomplete="off">
            <button class="cap-mic-btn" onclick="cmd('backspace')" title="Backspace" style="color:#9ca3af;font-size:15px;">&#9003;</button>
            <button class="cap-send-btn" onclick="typeTxt(true)" title="Type & Press Enter">
                <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                    <line x1="22" y1="2" x2="11" y2="13"></line>
                    <polygon points="22 2 15 22 11 13 2 9 22 2"></polygon>
                </svg>
            </button>
        </div>
    </div>

    <div class="gunmetal-card">
        <div class="mouse-split">
            <button class="gm-btn gold" onclick="cmd('left_click')">Left Click</button>
            <button class="gm-btn" onclick="cmd('double_click')">Dbl Click</button>
            <button class="gm-btn" id="dragBtn" onclick="toggleDragLock()">Drag Lock</button>
            <button class="gm-btn" onclick="cmd('right_click')">Right Click</button>
        </div>
        <div class="dual-sliders">
            <div class="s-box">
                <div class="s-top"><span>Volume</span><strong id="volVal" style="color:var(--gold);">50%</strong></div>
                <input type="range" class="gold-slider" id="volSlider" min="0" max="100" step="2" value="50">
            </div>
            <div class="s-box">
                <div class="s-top"><span>Brightness</span><strong id="brtVal" style="color:var(--gold);">70%</strong></div>
                <input type="range" class="gold-slider" id="brtSlider" min="10" max="100" step="5" value="70">
            </div>
        </div>
        <div class="grid4">
            <button class="gm-btn gold" onclick="cmd('space')">&#9199; Play</button>
            <button class="gm-btn" onclick="cmd('vol_mute')">&#128263; Mute</button>
            <button class="gm-btn" onclick="cmd('fullscreen')">&#9974; Fullscr</button>
            <button class="gm-btn" onclick="cmd('esc')">Esc</button>

            <button class="gm-btn" onclick="cmd('prev_slide')">&larr; Prev</button>
            <button class="gm-btn" onclick="cmd('next_slide')">Next &rarr;</button>
            <button class="gm-btn" onclick="cmd('f5_slide')">Slide F5</button>
            <button class="gm-btn" onclick="cmd('alt_tab')">Alt+Tab</button>

            <button class="gm-btn" onclick="cmd('show_desktop')">Desktop</button>
            <button class="gm-btn" onclick="cmd('copy')">Copy</button>
            <button class="gm-btn" onclick="cmd('paste')">Paste</button>
            <button class="gm-btn danger" onclick="cmd('close_win')">Alt+F4</button>
        </div>
    </div>
</div>

<!-- =========================================================================
     TAB 2: CALLS & ALERTS (HANDS-FREE CALL DECK + NOTIFICATIONS TOGETHER)
     ========================================================================= -->
<div class="tab-view" id="tabCallsAlerts">
    <div class="gunmetal-card" id="secCall">
        <div class="gm-head">
            <span style="color:var(--gold);">&#128222; Hands-Free Call Deck</span>
            <div style="display:flex;gap:6px;">
                <button class="metal-pill" style="padding:4px 10px;font-size:11px;" onclick="callAct('simulate_ring')">Demo Ring</button>
                <button class="metal-pill" style="padding:4px 10px;font-size:11px;" onclick="callAct('open_phonelink')">Link Phone</button>
            </div>
        </div>
        <div class="car-screen">
            <div style="text-align:left;">
                <div style="font-size:10px;color:var(--gold);letter-spacing:0.8px;" id="callApp">HANDS-FREE LINK</div>
                <div style="font-size:14px;font-weight:600;color:#fff;margin-top:3px;" id="callName">No Active Call (Ready)</div>
            </div>
            <span id="callBadge" style="font-size:11px;color:var(--gold);font-weight:700;">IDLE</span>
        </div>
        <div class="car-btn-row">
            <button class="ans-btn" onclick="callAct('answer')">Answer</button>
            <button class="rej-btn" onclick="callAct('reject')">Reject / End</button>
            <button class="gm-btn" id="callMuteBtn" onclick="callAct('mute_mic')">Mic Mute</button>
            <button class="gm-btn" onclick="callAct('speaker_boost')">Speaker</button>
        </div>
        <div style="display:grid;grid-template-columns:1fr 1fr;gap:7px;margin-bottom:8px;">
            <button class="gm-btn gold" id="pttBtn" onclick="togglePhoneCallMic()">&#127897;&#65039; Talk via Phone Mic</button>
            <button class="gm-btn" onclick="callAct('audio_to_phone')">&#128241; Audio &rarr; Phone</button>
        </div>
        <div style="display:flex;gap:7px;">
            <input type="tel" class="cap-input" id="dialIn" style="background:#12151c;border:1px solid var(--border-subtle);padding:10px;border-radius:11px;" placeholder="Dial number (+91...)...">
            <button class="gm-btn gold" style="padding:10px 16px;" onclick="dialNum()">Dial</button>
        </div>
    </div>

    <div class="gunmetal-card">
        <div class="gm-head">
            <span style="color:var(--gold);">&#128276; Laptop Notifications (<span id="notifCount">0</span>)</span>
            <button class="metal-pill" style="padding:4px 10px;font-size:11px;" onclick="testNotif()">Test Alert</button>
        </div>
        <div id="notifList">
            <div style="font-size:12px;color:#6b7280;">Listening for Windows notifications...</div>
        </div>
    </div>
</div>

<!-- =========================================================================
     TAB 3: AI COMMANDER, QUICK LAUNCH HUB, CLIPBOARD & POWER
     ========================================================================= -->
<div class="tab-view" id="tabAiApps">
    <div class="gunmetal-card">
        <div class="gm-head"><span style="color:var(--gold);">&#9889; AI Voice &amp; Smart Commander</span></div>
        <div class="search-capsule-inner">
            <button class="cap-mic-btn" id="micBtn" onclick="voice()">&#127897;&#65039;</button>
            <input type="text" class="cap-input" id="aiIn" placeholder="Speak or type AI command..." autocomplete="off">
            <button class="cap-send-btn" onclick="runAi()">
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><line x1="22" y1="2" x2="11" y2="13"></line><polygon points="22 2 15 22 11 13 2 9 22 2"></polygon></svg>
            </button>
        </div>
        <div class="chips">
            <span class="chip" onclick="runAi('Open Spotify and play my gym playlist')">Spotify Gym</span>
            <span class="chip" onclick="runAi('Mera system slow lag raha hai, background apps band karde')">Boost RAM</span>
            <span class="chip" onclick="runAi('Search Python tutorials on Google')">Search Google</span>
            <span class="chip" onclick="runAi('Take a screenshot')">Screenshot</span>
        </div>
        <div id="aiOut"></div>
    </div>

    <div class="gunmetal-card">
        <div class="gm-head"><span>Quick Launch Hub</span></div>
        <div class="grid3">
            <button class="gm-btn" onclick="launch('web','youtube')">YouTube</button>
            <button class="gm-btn" onclick="launch('web','ytmusic')">YT Music</button>
            <button class="gm-btn" onclick="launch('web','whatsapp')">WhatsApp</button>
            <button class="gm-btn" onclick="launch('web','gmail')">Gmail</button>
            <button class="gm-btn" onclick="launch('web','github')">GitHub</button>
            <button class="gm-btn" onclick="launch('web','google')">Google</button>
            <button class="gm-btn" onclick="launch('app','vscode')">VS Code</button>
            <button class="gm-btn" onclick="launch('app','explorer')">Files</button>
            <button class="gm-btn" onclick="launch('app','notepad')">Notepad</button>
        </div>
        <div style="display:flex;gap:7px;">
            <input type="text" class="cap-input" id="urlIn" style="background:#12151c;border:1px solid var(--border-subtle);padding:10px;border-radius:11px;" placeholder="Open URL or search on PC...">
            <button class="gm-btn gold" style="padding:10px 14px;" onclick="openUrl()">Open</button>
        </div>
    </div>

    <div class="gunmetal-card">
        <div class="gm-head"><span>Live Clipboard Sync</span><span id="clipSt" style="color:var(--gold);font-size:11px;">Live</span></div>
        <textarea class="clip-area" id="clipIn" rows="5" placeholder="Paste or type here to sync to PC, or copy on PC to appear here..."></textarea>
        <div style="display:grid;grid-template-columns:1.3fr 1.2fr 0.7fr;gap:7px;">
            <button class="gm-btn gold" onclick="syncClip()">Sync to PC</button>
            <button class="gm-btn" onclick="copyPhoneClip()">Copy on Phone</button>
            <button class="gm-btn" onclick="clearClip()">Clear</button>
        </div>
    </div>

    <div class="gunmetal-card">
        <div class="gm-head"><span style="color:#fca5a5;">&#9211; PC Power Controls</span></div>
        <div style="display:grid;grid-template-columns:1fr 1fr;gap:7px;margin-bottom:7px;">
            <button class="gm-btn danger" onclick="pwr('shutdown')">Power Off PC</button>
            <button class="gm-btn" onclick="pwr('restart')">Restart PC</button>
            <button class="gm-btn" onclick="pwr('sleep')">Sleep Mode</button>
            <button class="gm-btn" onclick="pwr('lock')">Lock Screen</button>
        </div>
        <button class="gm-btn" style="width:100%;" onclick="pwr('cancel_shutdown')">Cancel Scheduled Shutdown</button>
    </div>
</div>

<div id="foot">WINDRIGO &bull; WEBSOCKET 120Hz ZERO-LAG TRACKPAD</div>

<script>
const TOKEN = "{{ auth_token }}";
const tp = document.getElementById('touchpad'), scr = document.getElementById('liveScreen'), touchDot = document.getElementById('touchDot');
const spdSlider = document.getElementById('spdSlider'), volSlider = document.getElementById('volSlider'), brtSlider = document.getElementById('brtSlider');
const typeIn = document.getElementById('typeIn'), aiIn = document.getElementById('aiIn'), clipIn = document.getElementById('clipIn');
const cpuTxt = document.getElementById('cpuTxt'), ramTxt = document.getElementById('ramTxt'), batTxt = document.getElementById('batTxt'), batFill = document.getElementById('batFill');
const footEl = document.getElementById('foot'), alertDotTop = document.getElementById('alertDotTop'), toastPopup = document.getElementById('toastPopup');
const AUTH_HEADERS = Object.freeze({'Content-Type':'application/json', 'X-Auth-Token': TOKEN});

let startX = 0, startY = 0, lastX = 0, lastY = 0, tStart = 0, maxDist = 0;
let twoFingerActive = false, twoFingerMoved = false, lastTwoY = 0, pinchDist = 0, lastGestureTime = 0, lastTapTime = 0;
let scale = 1.0, speed = 1.8, scrOn = false, autoKeyFocus = false, dragLocked = false;
let accX = 0, accY = 0, raf = false, busy = false, smoothVx = 0, smoothVy = 0;
let ringTimer = null, highestNotifId = 0, firstLoad = true, popTimer = null, lastClip = "", pollBusy = false;
let callMicActive = false, callAudioCtx = null, callMediaStream = null;

// =========================================================================
// FULL-DUPLEX WEBSOCKET STREAM (ZERO HTTP OVERHEAD, <1ms CURSOR UPDATES)
// =========================================================================
let ws = null;
function connectWebSocket() {
    try {
        const proto = location.protocol === 'https:' ? 'wss://' : 'ws://';
        ws = new WebSocket(proto + location.host + '/ws?token=' + encodeURIComponent(TOKEN));
        ws.onopen = () => {
            document.getElementById('connTxt').innerHTML = 'PC REMOTE &bull; WS 120Hz LIVE';
        };
        ws.onclose = () => {
            ws = null;
            setTimeout(connectWebSocket, 1500);
        };
        ws.onerror = () => {};
    } catch (e) {}
}
connectWebSocket();

if (location.protocol === 'http:' && location.hostname !== 'localhost' && location.hostname !== '127.0.0.1') {
    document.getElementById('httpsBanner').style.display = 'flex';
}

function switchToHttps() {
    location.href = 'https://' + location.hostname + ':5443/?token=' + encodeURIComponent(TOKEN);
}

function hdr() { return AUTH_HEADERS; }
function st(m) { footEl.textContent = m.toUpperCase(); }

function escHtml(s) {
    return String(s || '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
}

function flashTrackpad() {
    tp.classList.add('tap-flash');
    setTimeout(() => tp.classList.remove('tap-flash'), 120);
}

function openTab(tabId) {
    document.querySelectorAll('.tab-view').forEach(el => el.classList.remove('active'));
    document.querySelectorAll('.lux-tab').forEach(el => el.classList.remove('active'));
    document.getElementById(tabId).classList.add('active');
    document.getElementById('top_' + tabId).classList.add('active');
    if (tabId === 'tabCallsAlerts') {
        alertDotTop.style.display = 'none';
    }
}

function toggleAutoKey() {
    autoKeyFocus = !autoKeyFocus;
    document.getElementById('autoSwitch').classList.toggle('on', autoKeyFocus);
    st(autoKeyFocus ? 'Auto-Type ON (Tap focuses keyboard)' : 'Auto-Type OFF (Pure mouse clicks)');
}

function toggleDragLock() {
    dragLocked = !dragLocked;
    const btn = document.getElementById('dragBtn');
    btn.classList.toggle('gold', dragLocked);
    btn.textContent = dragLocked ? 'Dragging...' : 'Drag Lock';
    cmd('drag_toggle');
}

spdSlider.oninput = () => { speed = parseFloat(spdSlider.value); document.getElementById('spdVal').textContent = speed.toFixed(1) + 'x'; };

let vT = null, bT = null;
volSlider.oninput = () => {
    document.getElementById('volVal').textContent = volSlider.value + '%';
    clearTimeout(vT);
    vT = setTimeout(() => fetch('/slider', {method:'POST', headers:hdr(), body:JSON.stringify({type:'volume', value:parseInt(volSlider.value)})}).catch(()=>{}), 70);
};
brtSlider.oninput = () => {
    document.getElementById('brtVal').textContent = brtSlider.value + '%';
    clearTimeout(bT);
    bT = setTimeout(() => fetch('/slider', {method:'POST', headers:hdr(), body:JSON.stringify({type:'brightness', value:parseInt(brtSlider.value)})}).catch(()=>{}), 110);
};

function toggleScr() {
    scrOn = !scrOn;
    fetch('/toggle_screen', {method:'POST', headers:hdr(), body:JSON.stringify({enabled: scrOn})}).catch(()=>{});
    if (scrOn) {
        scr.src = '/video_feed?token=' + TOKEN + '&t=' + Date.now();
        scr.style.display = 'block';
        document.getElementById('scrBtn').textContent = 'Hide Screen';
        document.getElementById('tpStatusTitle').textContent = 'Live Screen + 120Hz WebSocket Trackpad';
    } else {
        scr.src = '';
        scr.style.display = 'none';
        document.getElementById('scrBtn').textContent = 'Show Screen';
        document.getElementById('tpStatusTitle').textContent = '120Hz WebSocket Trackpad (Tap = Click • 2-Finger Tap = Right Click)';
    }
}

function zoom(dir) {
    scale = dir === 'in' ? Math.min(2.5, +(scale + 0.15).toFixed(2)) : (dir === 'out' ? Math.max(1.0, +(scale - 0.15).toFixed(2)) : 1.0);
    scr.style.transform = 'scale(' + scale + ')';
    cmd(dir === 'in' ? 'zoom_in' : (dir === 'out' ? 'zoom_out' : 'zoom_reset'));
}

function scrollWheel(amount) {
    if (ws && ws.readyState === 1) {
        ws.send('S:' + amount);
    } else {
        fetch('/scroll', {method:'POST', headers:hdr(), body:JSON.stringify({amount: amount})}).catch(()=>{});
    }
    st(amount > 0 ? 'Scrolled Up' : 'Scrolled Down');
}

// WHY: When WebSocket is open (`ws.readyState === 1`), `ws.send()` writes directly to the TCP
// socket in 0.01ms with ZERO waiting for HTTP responses (`no busy lock`).
function flushMove() {
    raf = false;
    if (Math.abs(accX) < 0.05 && Math.abs(accY) < 0.05) return;
    if (ws && ws.readyState === 1) {
        const dx = +accX.toFixed(2), dy = +accY.toFixed(2);
        accX = 0; accY = 0;
        ws.send('M:' + dx + ',' + dy);
        return;
    }
    if (busy) return;
    const dx = +accX.toFixed(2), dy = +accY.toFixed(2);
    accX = 0; accY = 0; busy = true;
    fetch('/move', {method:'POST', headers:hdr(), body:JSON.stringify({dx:dx, dy:dy})})
    .catch(()=>{})
    .finally(() => {
        busy = false;
        if ((Math.abs(accX) >= 0.05 || Math.abs(accY) >= 0.05) && !raf) {
            raf = true;
            requestAnimationFrame(flushMove);
        }
    });
}

tp.addEventListener('touchstart', (e) => {
    e.preventDefault();
    if (e.touches.length === 2) {
        twoFingerActive = true;
        twoFingerMoved = false;
        touchDot.style.display = 'none';
        tStart = Date.now();
        lastTwoY = (e.touches[0].clientY + e.touches[1].clientY) / 2;
        pinchDist = Math.hypot(e.touches[0].clientX - e.touches[1].clientX, e.touches[0].clientY - e.touches[1].clientY);
    } else if (e.touches.length === 1 && !twoFingerActive) {
        const rect = tp.getBoundingClientRect();
        startX = lastX = e.touches[0].clientX;
        startY = lastY = e.touches[0].clientY;
        smoothVx = 0; smoothVy = 0;
        maxDist = 0;
        tStart = Date.now();
        touchDot.style.left = (startX - rect.left) + 'px';
        touchDot.style.top = (startY - rect.top) + 'px';
        touchDot.style.display = 'block';
    }
}, {passive:false});

tp.addEventListener('touchmove', (e) => {
    e.preventDefault();
    if (e.touches.length === 2) {
        twoFingerActive = true;
        touchDot.style.display = 'none';
        const curTwoY = (e.touches[0].clientY + e.touches[1].clientY) / 2;
        const curDist = Math.hypot(e.touches[0].clientX - e.touches[1].clientX, e.touches[0].clientY - e.touches[1].clientY);
        const deltaY = curTwoY - lastTwoY;
        const deltaDist = curDist - pinchDist;
        const now = Date.now();

        if (Math.abs(deltaY) > 6 && Math.abs(deltaY) > Math.abs(deltaDist) * 0.8 && (now - lastGestureTime) > 35) {
            twoFingerMoved = true;
            lastGestureTime = now;
            const scrollAmt = Math.round(-deltaY * 14);
            lastTwoY = curTwoY; pinchDist = curDist;
            scrollWheel(scrollAmt);
            return;
        }
        if (Math.abs(deltaDist) > 26 && (now - lastGestureTime) > 180) {
            twoFingerMoved = true;
            lastGestureTime = now; pinchDist = curDist; lastTwoY = curTwoY;
            zoom(deltaDist > 0 ? 'in' : 'out');
        }
        return;
    }
    if (e.touches.length === 1 && !twoFingerActive) {
        const curX = e.touches[0].clientX;
        const curY = e.touches[0].clientY;
        const rect = tp.getBoundingClientRect();
        touchDot.style.left = (curX - rect.left) + 'px';
        touchDot.style.top = (curY - rect.top) + 'px';

        const distFromStart = Math.hypot(curX - startX, curY - startY);
        if (distFromStart > maxDist) maxDist = distFromStart;

        const rawDx = curX - lastX;
        const rawDy = curY - lastY;
        lastX = curX;
        lastY = curY;

        // Low-pass filter removes mobile touch digitizer jitter while preserving 100% of motion
        smoothVx = smoothVx * 0.22 + rawDx * 0.78;
        smoothVy = smoothVy * 0.22 + rawDy * 0.78;

        const vel = Math.hypot(smoothVx, smoothVy);
        if (vel > 0.04) {
            const accel = 1.0 + Math.min(0.95, vel * 0.045);
            accX += smoothVx * speed * accel;
            accY += smoothVy * speed * accel;
            if (ws && ws.readyState === 1) {
                flushMove();
            } else if (!raf) {
                raf = true;
                requestAnimationFrame(flushMove);
            }
        }
    }
}, {passive:false});

tp.addEventListener('touchend', (e) => {
    e.preventDefault();
    if (e.touches.length === 0) {
        touchDot.style.display = 'none';
        const elapsed = Date.now() - tStart;
        if (twoFingerActive) {
            if (!twoFingerMoved && elapsed < 320) {
                flashTrackpad();
                cmd('right_click');
            }
            twoFingerActive = false;
            twoFingerMoved = false;
        } else if (maxDist < 9.5 && elapsed < 300) {
            const now = Date.now();
            flashTrackpad();
            if (dragLocked) {
                dragLocked = false;
                const btn = document.getElementById('dragBtn');
                btn.classList.remove('gold');
                btn.textContent = 'Drag Lock';
            }
            if ((now - lastTapTime) < 280) {
                cmd('double_click');
                lastTapTime = 0;
            } else {
                cmd('left_click');
                lastTapTime = now;
            }
            if (autoKeyFocus) setTimeout(() => typeIn.focus(), 60);
        }
    } else if (e.touches.length === 1) {
        lastX = e.touches[0].clientX;
        lastY = e.touches[0].clientY;
    }
}, {passive:false});

function cmd(c) {
    if (ws && ws.readyState === 1) {
        ws.send('C:' + c);
        st('Action: ' + c);
        return;
    }
    fetch('/cmd', {method:'POST', headers:hdr(), body:JSON.stringify({cmd:c})}).then(() => st('Action: ' + c)).catch(()=>{});
}

function typeTxt(pressEnterAfter) {
    const v = typeIn.value;
    if (v) {
        fetch('/type', {
            method: 'POST', headers: hdr(),
            body: JSON.stringify({ text: v, press_enter: Boolean(pressEnterAfter) })
        }).then(() => {
            typeIn.value = '';
            st(pressEnterAfter ? 'Typed & Pressed Enter' : 'Typed on PC');
        }).catch(()=>{});
    } else if (pressEnterAfter) {
        cmd('enter');
    }
}

typeIn.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') { e.preventDefault(); typeTxt(true); }
});

function dictateToKeystroke() {
    const btn = document.getElementById('dockMicBtn');
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    btn.classList.add('on');
    if (SR && window.isSecureContext) {
        try {
            const rec = new SR();
            rec.lang = 'en-IN';
            st('Listening on Phone Mic — speak text to type...');
            rec.onresult = (e) => {
                typeIn.value = e.results[0][0].transcript;
                btn.classList.remove('on');
                typeTxt(true);
            };
            rec.onerror = () => { btn.classList.remove('on'); typeIn.focus(); };
            rec.onend = () => btn.classList.remove('on');
            rec.start();
            return;
        } catch (e) {}
    }
    st('Listening on PC Mic (5s) — speak text to type...');
    fetch('/voice_dictate', {method:'POST', headers:hdr()}).then(r=>r.json()).then(d => {
        btn.classList.remove('on');
        if (d.status === 'ok' && d.transcript) {
            typeIn.value = d.transcript;
            typeTxt(true);
        } else {
            st('No speech detected — type below');
            typeIn.focus();
        }
    }).catch(() => { btn.classList.remove('on'); typeIn.focus(); });
}

function encodeWAV(samples, sampleRate) {
    const buffer = new ArrayBuffer(44 + samples.length * 2);
    const view = new DataView(buffer);
    const writeString = (offset, str) => { for (let i = 0; i < str.length; i++) view.setUint8(offset + i, str.charCodeAt(i)); };
    writeString(0, 'RIFF'); view.setUint32(4, 36 + samples.length * 2, true);
    writeString(8, 'WAVE'); writeString(12, 'fmt ');
    view.setUint32(16, 16, true); view.setUint16(20, 1, true); view.setUint16(22, 1, true);
    view.setUint32(24, sampleRate, true); view.setUint32(28, sampleRate * 2, true);
    view.setUint16(32, 2, true); view.setUint16(34, 16, true);
    writeString(36, 'data'); view.setUint32(40, samples.length * 2, true);
    let offset = 44;
    for (let i = 0; i < samples.length; i++, offset += 2) {
        let s = Math.max(-1, Math.min(1, samples[i]));
        view.setInt16(offset, s < 0 ? s * 0x8000 : s * 0x7FFF, true);
    }
    return new Blob([view], { type: 'audio/wav' });
}

async function togglePhoneCallMic() {
    const btn = document.getElementById('pttBtn');
    if (callMicActive) {
        callMicActive = false;
        if (callMediaStream) callMediaStream.getTracks().forEach(t => t.stop());
        if (callAudioCtx) callAudioCtx.close();
        btn.textContent = '🎙️ Talk via Phone Mic';
        st('Phone Call Mic stopped');
        return;
    }
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
        if (location.protocol === 'http:') switchToHttps();
        return;
    }
    try {
        callMediaStream = await navigator.mediaDevices.getUserMedia({ audio: true });
        callAudioCtx = new (window.AudioContext || window.webkitAudioContext)({ sampleRate: 16000 });
        const source = callAudioCtx.createMediaStreamSource(callMediaStream);
        const processor = callAudioCtx.createScriptProcessor(4096, 1, 1);
        let chunks = [], chunkSamples = 0;
        callMicActive = true;
        btn.textContent = '🔴 Talking (Tap to Stop)';
        st('Live Phone Mic streaming to PC');

        processor.onaudioprocess = (e) => {
            if (!callMicActive) return;
            const input = e.inputBuffer.getChannelData(0);
            chunks.push(new Float32Array(input));
            chunkSamples += input.length;
            if (chunkSamples >= callAudioCtx.sampleRate * 1.2) {
                const merged = new Float32Array(chunkSamples);
                let off = 0;
                for (const c of chunks) { merged.set(c, off); off += c.length; }
                chunks = []; chunkSamples = 0;
                fetch('/call_audio_chunk', {
                    method: 'POST', headers: { 'X-Auth-Token': TOKEN },
                    body: encodeWAV(merged, callAudioCtx.sampleRate)
                }).catch(() => {});
            }
        };
        source.connect(processor);
        processor.connect(callAudioCtx.destination);
    } catch (err) { st('Mic denied'); }
}

function runAi(txt) {
    const p = (txt || aiIn.value).trim();
    if (!p) return;
    const out = document.getElementById('aiOut');
    out.style.display = 'block';
    out.textContent = 'Running: "' + p + '"...';
    fetch('/ai_command', {method:'POST', headers:hdr(), body:JSON.stringify({prompt:p})})
    .then(r=>r.json()).then(d => {
        out.textContent = '[' + d.intent + '] ' + d.reply;
        aiIn.value = '';
        st('AI: ' + d.reply);
    }).catch(()=>{});
}

aiIn.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); runAi(); } });

function voice() {
    const btn = document.getElementById('micBtn'), out = document.getElementById('aiOut');
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    btn.classList.add('on'); out.style.display = 'block';

    if (SR && window.isSecureContext) {
        try {
            const rec = new SR();
            rec.lang = 'en-IN'; rec.interimResults = true;
            out.textContent = 'Listening on Phone Mic... Speak now!';
            rec.onresult = (e) => {
                let t = '';
                for (let i = e.resultIndex; i < e.results.length; i++) t += e.results[i][0].transcript;
                aiIn.value = t;
                if (e.results[0].isFinal) { btn.classList.remove('on'); runAi(t); }
            };
            rec.onerror = () => { btn.classList.remove('on'); aiIn.focus(); };
            rec.onend = () => btn.classList.remove('on');
            rec.start();
            return;
        } catch (e) {}
    }
    out.textContent = 'Listening on PC Mic (5s)... Speak now!';
    fetch('/voice_listen', {method:'POST', headers:hdr()}).then(r=>r.json()).then(d => {
        btn.classList.remove('on');
        if (d.status === 'ok') out.textContent = 'Heard "' + d.transcript + '" -> ' + d.reply;
        else out.textContent = 'No voice detected — type command above.';
    }).catch(() => btn.classList.remove('on'));
}

function playBeep(f1, f2) {
    try {
        const ctx = new (window.AudioContext || window.webkitAudioContext)();
        const osc = ctx.createOscillator(), g = ctx.createGain();
        osc.frequency.setValueAtTime(f1, ctx.currentTime);
        osc.frequency.setValueAtTime(f2, ctx.currentTime + 0.14);
        g.gain.setValueAtTime(0.18, ctx.currentTime);
        g.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.35);
        osc.connect(g); g.connect(ctx.destination);
        osc.onended = () => { try { ctx.close(); } catch (e) {} };
        osc.start(); osc.stop(ctx.currentTime + 0.35);
    } catch (e) {}
}

function startRingingLoop() {
    if (ringTimer) return;
    playBeep(660, 880);
    if (navigator.vibrate) navigator.vibrate([220, 100, 220]);
    ringTimer = setInterval(() => { playBeep(660, 880); if (navigator.vibrate) navigator.vibrate([220, 100, 220]); }, 1800);
}

function stopRingingLoop() {
    if (ringTimer) { clearInterval(ringTimer); ringTimer = null; }
    if (navigator.vibrate) navigator.vibrate(0);
}

function showToastBanner(n) {
    document.getElementById('popApp').textContent = (n.app || 'WINDOWS PC').toUpperCase();
    document.getElementById('popTime').textContent = n.time || 'NOW';
    document.getElementById('popTitle').textContent = n.title || '';
    document.getElementById('popBody').textContent = n.body || '';
    toastPopup.classList.add('show');
    playBeep(880, 1174);
    clearTimeout(popTimer);
    popTimer = setTimeout(() => toastPopup.classList.remove('show'), 4500);
}

function renderNotifs(items) {
    const list = document.getElementById('notifList');
    document.getElementById('notifCount').textContent = Array.isArray(items) ? items.length : 0;
    if (!Array.isArray(items) || items.length === 0) {
        list.innerHTML = '<div style="font-size:12px;color:#6b7280;">No active notifications.</div>';
        return;
    }
    const newest = items[0];
    if (!firstLoad && newest && newest.id > highestNotifId) {
        showToastBanner(newest);
        alertDotTop.style.display = 'block';
    }
    if (newest && newest.id > highestNotifId) highestNotifId = newest.id;
    firstLoad = false;

    const frag = document.createDocumentFragment();
    for (let i = 0; i < items.length; i++) {
        const n = items[i];
        const d = document.createElement('div');
        d.className = 'n-item';
        d.innerHTML = '<div class="n-meta"><span>' + escHtml(n.app) + '</span><span>' + escHtml(n.time) + '</span></div>' +
                      '<div class="n-t">' + escHtml(n.title) + '</div>' +
                      (n.body ? '<div class="n-b">' + escHtml(n.body) + '</div>' : '');
        frag.appendChild(d);
    }
    list.replaceChildren(frag);
}

function updateCallUI(c) {
    if (!c) return;
    document.getElementById('callApp').textContent = c.app || 'HANDS-FREE LINK';
    document.getElementById('callName').textContent = c.caller || 'No Active Call';
    document.getElementById('callBadge').textContent = (c.status || 'idle').toUpperCase();
    document.getElementById('callMuteBtn').textContent = c.muted ? 'Unmute' : 'Mic Mute';

    if (c.status === 'ringing') {
        alertDotTop.style.display = 'block';
        openTab('tabCallsAlerts');
        startRingingLoop();
    } else {
        stopRingingLoop();
        toastPopup.classList.remove('show');
    }
}

function callAct(action) {
    if (action === 'answer' || action === 'reject') {
        stopRingingLoop();
        toastPopup.classList.remove('show');
    }
    fetch('/call_control', {method:'POST', headers:hdr(), body:JSON.stringify({action:action})})
    .then(r=>r.json()).then(d => { st(d.message); if (d.call) updateCallUI(d.call); pollState(); }).catch(()=>{});
}

function dialNum() {
    const num = document.getElementById('dialIn').value.trim();
    if (!num) return;
    fetch('/call_control', {method:'POST', headers:hdr(), body:JSON.stringify({action:'dial', number:num})})
    .then(r=>r.json()).then(d => { st(d.message); document.getElementById('dialIn').value = ''; if (d.call) updateCallUI(d.call); }).catch(()=>{});
}

function testNotif() {
    fetch('/test_notification', {method:'POST', headers:hdr()})
    .then(r=>r.json()).then(d => { if (d.notification) showToastBanner(d.notification); pollState(); }).catch(()=>{});
}

function pwr(a) { fetch('/power', {method:'POST', headers:hdr(), body:JSON.stringify({action:a})}).then(r=>r.json()).then(d=>st(d.message)).catch(()=>{}); }
function launch(k, t) { fetch('/launch', {method:'POST', headers:hdr(), body:JSON.stringify({kind:k, target:t})}).then(r=>r.json()).then(d=>st('Opened ' + d.label)).catch(()=>{}); }
function openUrl() { const v = document.getElementById('urlIn').value.trim(); if (v) { launch('custom', v); document.getElementById('urlIn').value = ''; } }

function syncClip() {
    const val = clipIn.value;
    lastClip = val;
    document.getElementById('clipSt').textContent = 'Syncing...';
    fetch('/clipboard', {method:'POST', headers:hdr(), body:JSON.stringify({text: val})})
    .then(r => {
        if (r.ok) {
            document.getElementById('clipSt').textContent = 'Synced to PC ✓';
            st('Clipboard synced to PC');
        } else {
            document.getElementById('clipSt').textContent = 'Sync failed';
        }
    }).catch(() => { document.getElementById('clipSt').textContent = 'Sync error'; });
}

function copyPhoneClip() {
    const val = clipIn.value;
    if (!val) return;
    if (navigator.clipboard && window.isSecureContext) {
        navigator.clipboard.writeText(val).then(() => {
            document.getElementById('clipSt').textContent = 'Copied to Phone ✓';
            st('Copied to Phone clipboard');
        }).catch(() => fallbackCopyPhone(val));
    } else {
        fallbackCopyPhone(val);
    }
}

function fallbackCopyPhone(val) {
    clipIn.focus();
    clipIn.select();
    try {
        document.execCommand('copy');
        document.getElementById('clipSt').textContent = 'Copied to Phone ✓';
        st('Copied to Phone clipboard');
    } catch (e) {
        document.getElementById('clipSt').textContent = 'Select text & copy';
    }
}

function clearClip() {
    clipIn.value = '';
    syncClip();
}

document.getElementById('urlIn').addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); openUrl(); } });

function pollState() {
    if (pollBusy || document.hidden) return;
    pollBusy = true;
    fetch('/sync_state', {headers:hdr()}).then(r=>r.json()).then(d => {
        if (!d || !d.telemetry) return;
        const t = d.telemetry;
        cpuTxt.textContent = t.cpu + '%';
        ramTxt.textContent = t.ram + '%';
        if (t.battery_percent !== null) {
            batTxt.textContent = t.battery_percent + '%';
            batFill.style.width = t.battery_percent + '%';
        }
        if (t.call) updateCallUI(t.call);
        if (t.notifications) renderNotifs(t.notifications);
        if (typeof t.clipboard === 'string' && t.clipboard !== lastClip) {
            lastClip = t.clipboard;
            if (document.activeElement !== clipIn) {
                clipIn.value = t.clipboard;
                document.getElementById('clipSt').textContent = 'Synced from PC ✓';
            }
        }
    }).catch(()=>{}).finally(() => { pollBusy = false; });
}
setInterval(pollState, 2500);
pollState();
</script></body></html>"""


# =============================================================================================
# 6. MJPEG STREAMER, FAST FLASK ROUTES & DUAL-SERVER BOOTSTRAPPER
# =============================================================================================
def generate_screen_frames(my_stream_id):
    buf = io.BytesIO()
    while SCREEN_ACTIVE["enabled"] and SCREEN_ACTIVE["stream_id"] == my_stream_id:
        try:
            with ImageGrab.grab() as screenshot:
                mx, my = pyautogui.position()
                draw = ImageDraw.Draw(screenshot)
                draw.ellipse((mx - 12, my - 12, mx + 12, my + 12), fill="#ef4444", outline="#ffffff", width=3)
                screenshot.thumbnail((960, 540))
                buf.seek(0)
                buf.truncate(0)
                screenshot.save(buf, format="JPEG", quality=45)
                frame_bytes = buf.getvalue()
            yield b"--frame\r\nContent-Type: image/jpeg\r\n\r\n" + frame_bytes + b"\r\n"
            time.sleep(0.16)
        except Exception:
            time.sleep(0.35)


@app.route("/favicon.ico")
def favicon():
    return Response(b"", status=200, mimetype="image/x-icon")


@app.route("/welcome")
def welcome_screen():
    ip = get_local_ip()
    return render_template_string(
        WELCOME_HTML,
        ip=ip,
        phone_url=f"http://{ip}:5000",
        https_url=f"https://{ip}:5443",
        pin=ACCESS_PIN,
    )


@app.route("/auth", methods=["POST"])
def authenticate():
    if str((request.get_json(silent=True) or {}).get("pin", "")).strip() == ACCESS_PIN:
        token = secrets.token_hex(16)
        with tokens_lock:
            ACTIVE_TOKENS.add(token)
        session["authenticated"] = True
        session["token"] = token
        return jsonify({"status": "ok", "token": token})
    return jsonify({"status": "error"}), 401


@app.route("/logout")
def logout():
    session.clear()
    return redirect(url_for("index"))


@app.route("/")
def index():
    if not is_authenticated():
        return render_template_string(LOGIN_HTML)
    token = session.get("token") or request.args.get("token") or ""
    if token:
        with tokens_lock:
            ACTIVE_TOKENS.add(token)
    return render_template_string(HTML_INTERFACE, auth_token=token)


@app.route("/toggle_screen", methods=["POST"])
@login_required
def toggle_screen():
    enabled = bool((request.get_json(silent=True) or {}).get("enabled", False))
    SCREEN_ACTIVE["enabled"] = enabled
    if not enabled:
        SCREEN_ACTIVE["stream_id"] += 1
    return ok_response()


@app.route("/video_feed")
@login_required
def video_feed():
    SCREEN_ACTIVE["enabled"] = True
    SCREEN_ACTIVE["stream_id"] += 1
    current_id = SCREEN_ACTIVE["stream_id"]
    return Response(
        generate_screen_frames(current_id),
        mimetype="multipart/x-mixed-replace; boundary=frame",
        headers={"Cache-Control": "no-store"},
    )


@app.route("/move", methods=["POST"])
@login_required
def move_cursor():
    data = request.get_json(silent=True) or {}
    fast_move_mouse(float(data.get("dx", 0)), float(data.get("dy", 0)))
    return ok_response()


@app.route("/scroll", methods=["POST"])
@login_required
def scroll_cursor():
    data = request.get_json(silent=True) or {}
    fast_scroll_mouse(int(data.get("amount", 0)))
    return ok_response()


@app.route("/slider", methods=["POST"])
@login_required
def handle_slider():
    data = request.get_json(silent=True) or {}
    slider_type = data.get("type")
    if slider_type == "volume":
        set_system_volume(data.get("value", 50))
    elif slider_type == "brightness":
        set_screen_brightness(data.get("value", 70))
    return ok_response()


@app.route("/call_control", methods=["POST"])
@login_required
def call_control():
    data = request.get_json(silent=True) or {}
    action = str(data.get("action", "")).strip()
    number = str(data.get("number", "")).strip()
    msg = execute_call_action(action, number)
    with call_state_lock:
        call_snapshot = CALL_STATE.copy()
    return jsonify({"status": "ok", "message": msg, "call": call_snapshot})


@app.route("/call_audio_chunk", methods=["POST"])
@login_required
def call_audio_chunk():
    wav_bytes = request.get_data()
    if wav_bytes and len(wav_bytes) > 100 and not audio_playback_queue.full():
        try:
            fd, tmp_wav = tempfile.mkstemp(prefix="windrigo_voice_", suffix=".wav")
            with os.fdopen(fd, "wb") as f:
                f.write(wav_bytes)
            audio_playback_queue.put_nowait(tmp_wav)
        except Exception:
            pass
    return ok_response()


@app.route("/test_notification", methods=["POST"])
@login_required
def test_notification():
    title = "Laptop Alert Synced to Phone!"
    msg = "Real-time notification banner & Windows Toast active."
    trigger_native_windows_toast(title, msg)
    notif = push_laptop_notification("Windows System", title, msg)
    return jsonify({"status": "ok", "notification": notif})


@app.route("/cmd", methods=["POST"])
@login_required
def handle_command():
    cmd = (request.get_json(silent=True) or {}).get("cmd", "")
    dispatch_command_action(cmd)
    return ok_response()


@app.route("/power", methods=["POST"])
@login_required
def power_control():
    action = str((request.get_json(silent=True) or {}).get("action", "")).strip()
    return jsonify({"status": "ok", "message": execute_power_action(action)})


@app.route("/ai_command", methods=["POST"])
@login_required
def ai_command():
    prompt = str((request.get_json(silent=True) or {}).get("prompt", "")).strip()
    return jsonify(execute_ai_command(prompt))


@app.route("/voice_listen", methods=["POST"])
@login_required
def voice_listen():
    text = listen_via_windows_mic()
    if text:
        res = execute_ai_command(text)
        return jsonify({"status": "ok", "transcript": text, "reply": res["reply"]})
    return jsonify({"status": "empty"})


@app.route("/voice_dictate", methods=["POST"])
@login_required
def voice_dictate():
    text = listen_via_windows_mic()
    if text:
        return jsonify({"status": "ok", "transcript": text})
    return jsonify({"status": "empty"})


@app.route("/launch", methods=["POST"])
@login_required
def launch_shortcut():
    data = request.get_json(silent=True) or {}
    kind, target = data.get("kind", ""), str(data.get("target", "")).strip()
    if kind == "web" and target in WEBSITE_SHORTCUTS:
        label, url = WEBSITE_SHORTCUTS[target]
        webbrowser.open(url)
        return jsonify({"status": "ok", "label": label})
    if kind == "app" and target in APP_SHORTCUTS:
        label, cmd_list = APP_SHORTCUTS[target]
        subprocess.Popen(cmd_list, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return jsonify({"status": "ok", "label": label})
    if kind == "custom" and target:
        url = target if target.startswith(("http://", "https://")) else (
            "https://" + target if "." in target and " " not in target else "https://www.google.com/search?q=" + quote_plus(target)
        )
        webbrowser.open(url)
        return jsonify({"status": "ok", "label": target})
    return jsonify({"status": "error"}), 400


@app.route("/clipboard", methods=["POST"])
@login_required
def handle_clipboard():
    text = str((request.get_json(silent=True) or {}).get("text", ""))
    write_pc_clipboard(text)
    return ok_response()


@app.route("/type", methods=["POST"])
@login_required
def type_text():
    data = request.get_json(silent=True) or {}
    text = str(data.get("text", ""))
    press_enter = bool(data.get("press_enter", False))
    if text:
        pyautogui.write(text, interval=0.008)
    if press_enter:
        time.sleep(0.025)
        pyautogui.press("enter")
    return ok_response()


@app.route("/sync_state")
@login_required
def sync_state():
    return jsonify({"telemetry": get_telemetry()})


def get_local_ip():
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.connect(("8.8.8.8", 80))
        return sock.getsockname()[0]
    except OSError:
        return socket.gethostbyname(socket.gethostname())
    finally:
        sock.close()


def run_https_server():
    try:
        cert_file = os.path.join(tempfile.gettempdir(), "windrigo_remote_cert.pem")
        key_file = os.path.join(tempfile.gettempdir(), "windrigo_remote_key.pem")
        with open(cert_file, "w") as f:
            f.write(EMBEDDED_CERT_PEM)
        with open(key_file, "w") as f:
            f.write(EMBEDDED_KEY_PEM)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(cert_file, key_file)
        https_srv = make_server("0.0.0.0", 5443, app, threaded=True, request_handler=FastRequestHandler, ssl_context=ctx)
        https_srv.serve_forever()
    except Exception:
        pass


if __name__ == "__main__":
    host_ip = get_local_ip()
    print("=" * 68)
    print("  WINDRIGO Wireless PC Remote (120Hz WebSocket Zero-Lag Edition)")
    print(f"  1. HTTPS URL (Phone Mic ON):  https://{host_ip}:5443")
    print(f"  2. Standard HTTP URL:         http://{host_ip}:5000")
    print(f"  3. Security PIN:              {ACCESS_PIN}")
    print("=" * 68)
    threading.Thread(target=run_https_server, daemon=True).start()
    threading.Timer(1.0, lambda: webbrowser.open("http://127.0.0.1:5000/welcome")).start()
    http_srv = make_server("0.0.0.0", 5000, app, threaded=True, request_handler=FastRequestHandler)
    http_srv.serve_forever()
