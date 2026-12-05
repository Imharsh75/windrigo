"""
WINDRIGO PC COMPANION v2.1 — Standalone Windows System Tray Edition
- Zero-trust local Wi-Fi security: fresh 6-digit PIN + QR pairing + first-time PC approval popup
- Persistent `device_token` issuance for silent Android re-authentication when sessions expire
- 30-second timed lockout with instant tray reset ("Reset Lockout & Generate New PIN")
- Dedicated 32-byte HMAC-SHA256 authenticated binary UDP trackpad server (port 5444)
- Automatic RFC-6455 WebSocket fallback on HTTPS :5443 / HTTP :5000
- Fast non-recursive `/files` browser (top-level drives + Desktop/Downloads/Documents + subfolders)
  and contextual chunked uploads into the active PC folder (default Downloads)
- Persistent Windows System Tray (`pystray`) with safe single-owner re-openable Pairing QR & PIN window
"""

import base64
from functools import wraps
import hashlib
import io
import logging
import mimetypes
import os
import queue
import secrets
import socket
import ssl
import struct
import tempfile
import threading
import time
from urllib.parse import parse_qs, unquote, urlparse
import webbrowser

from flask import Flask, Response, jsonify, request
from werkzeug.serving import ThreadedWSGIServer, WSGIRequestHandler, make_server

from windrigo_security import (
    IS_WINDOWS,
    SecurityManager,
    allocate_confined_upload_path,
    ensure_tls_certificate,
    get_downloads_dir,
    get_lan_ip,
    resolve_confined_download_path,
    resolve_safe_directory,
    resolve_safe_file_path,
)
from windrigo_system import (
    PCController,
    ensure_windows_firewall_rules,
    is_autostart_enabled,
    list_directory_shallow,
    list_top_level_roots,
    set_autostart_enabled,
)
from windrigo_udp import UdpTrackpadServer

HTTPS_PORT = 5443
HTTP_PORT = 5000
UDP_PORT = 5444
MAX_UPLOAD_BYTES = 4 * 1024 * 1024 * 1024  # 4 GB safety cap
STREAM_CHUNK_SIZE = 64 * 1024

ThreadedWSGIServer.request_queue_size = 128
ThreadedWSGIServer.daemon_threads = True
logging.getLogger("werkzeug").setLevel(logging.ERROR)

app = Flask(__name__)
app.secret_key = secrets.token_hex(24)

security = SecurityManager(udp_port=UDP_PORT)
controller = PCController()
udp_server = UdpTrackpadServer(
    security=security,
    on_move=controller.move_relative,
    on_scroll=controller.scroll,
    on_command=controller.execute_command,
    port=UDP_PORT,
)


def _extract_token() -> str:
    return (
        request.headers.get("X-Auth-Token")
        or request.args.get("token")
        or ""
    ).strip()


def require_auth(fn):
    @wraps(fn)
    def wrapper(*args, **kwargs):
        token = _extract_token()
        if not security.validate_token(token):
            return jsonify({"status": "unauthorized", "error": "Authentication required."}), 401
        return fn(*args, **kwargs)
    return wrapper


def build_pairing_url() -> str:
    ip = get_lan_ip()
    pin = security.current_pin
    return f"https://{ip}:{HTTPS_PORT}/?pin={pin}"


def generate_qr_png_bytes(payload: str) -> bytes:
    try:
        import qrcode

        qr = qrcode.QRCode(border=2, box_size=7)
        qr.add_data(payload)
        qr.make(fit=True)
        img = qr.make_image(fill_color="#0F1218", back_color="#E5D0B1")
        buf = io.BytesIO()
        img.save(buf, format="PNG")
        return buf.getvalue()
    except Exception:
        return b""


# --- Native RFC-6455 WebSocket Handler (Seamless Fallback for UDP-blocked Networks) ---

class WindrigoRequestHandler(WSGIRequestHandler):
    protocol_version = "HTTP/1.1"

    def setup(self):
        super().setup()
        try:
            self.connection.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        except OSError:
            pass

    def run_wsgi(self):
        if self.headers.get("Upgrade", "").lower() == "websocket":
            self._handle_websocket()
            return
        super().run_wsgi()

    def _recv_exact(self, n: int) -> bytes:
        buf = bytearray()
        while len(buf) < n:
            chunk = self.connection.recv(n - len(buf))
            if not chunk:
                return b""
            buf.extend(chunk)
        return bytes(buf)

    def _handle_websocket(self):
        parsed = urlparse(self.path)
        if parsed.path != "/ws":
            self.connection.sendall(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n")
            return

        qs = parse_qs(parsed.query)
        token = (qs.get("token", [""])[0] or self.headers.get("X-Auth-Token", "")).strip()
        if not security.validate_token(token):
            self.connection.sendall(b"HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n")
            return

        ws_key = self.headers.get("Sec-WebSocket-Key", "").strip()
        if not ws_key:
            self.connection.sendall(b"HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n")
            return

        accept = base64.b64encode(
            hashlib.sha1((ws_key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode("ascii")).digest()
        ).decode("ascii")

        handshake = (
            "HTTP/1.1 101 Switching Protocols\r\n"
            "Upgrade: websocket\r\n"
            "Connection: Upgrade\r\n"
            f"Sec-WebSocket-Accept: {accept}\r\n\r\n"
        )
        self.connection.sendall(handshake.encode("ascii"))
        self.close_connection = True

        while security.validate_token(token):
            header = self._recv_exact(2)
            if not header:
                break
            b1, b2 = header[0], header[1]
            opcode = b1 & 0x0F
            masked = (b2 & 0x80) != 0
            length = b2 & 0x7F

            if length == 126:
                ext = self._recv_exact(2)
                if not ext:
                    break
                length = struct.unpack("!H", ext)[0]
            elif length == 127:
                ext = self._recv_exact(8)
                if not ext:
                    break
                length = struct.unpack("!Q", ext)[0]

            if length > 65536:
                break

            mask_key = self._recv_exact(4) if masked else b""
            payload = self._recv_exact(length) if length else b""
            if masked and len(mask_key) == 4:
                payload = bytes(payload[i] ^ mask_key[i & 3] for i in range(len(payload)))

            if opcode == 0x8:  # Close
                break
            if opcode == 0x9:  # Ping -> Pong
                try:
                    self.connection.sendall(bytes([0x8A, len(payload)]) + payload)
                except OSError:
                    break
                continue
            if opcode != 0x1:  # Text frames only
                continue

            msg = payload.decode("utf-8", errors="ignore").strip()
            if msg.startswith("M:"):
                parts = msg[2:].split(",")
                if len(parts) == 2:
                    try:
                        controller.move_relative(float(parts[0]), float(parts[1]))
                    except ValueError:
                        pass
            elif msg.startswith("S:"):
                try:
                    controller.scroll(int(msg[2:]))
                except ValueError:
                    pass
            elif msg.startswith("C:"):
                controller.execute_command(msg[2:])


# --- Public Discovery & Hardened Authentication Routes ---

@app.route("/welcome", methods=["GET"])
def welcome():
    lan_ip = get_lan_ip()
    pair_url = build_pairing_url()
    qr_bytes = generate_qr_png_bytes(pair_url)
    qr_b64 = base64.b64encode(qr_bytes).decode("ascii") if qr_bytes else ""
    qr_img = (
        f'<img src="data:image/png;base64,{qr_b64}" alt="Windrigo QR" '
        f'style="width:200px;height:200px;border-radius:14px;border:2px solid #E5D0B1;"/>'
        if qr_b64 else ""
    )
    key_badge = (
        '<div style="background:#0B2E22;color:#34D399;border:1px solid #34D399;border-radius:10px;padding:8px 12px;margin:10px 0;font-size:13px;font-weight:600;">Custom Access Key Active • Direct Connect Enabled (No QR Needed)</div>'
        if security.has_custom_key()
        else '<div style="background:#262118;color:#E5D0B1;border:1px solid #E5D0B1;border-radius:10px;padding:8px 12px;margin:10px 0;font-size:12px;">Tip: Set your own Custom Access Key in the Windrigo PC window to skip QR scanning.</div>'
    )
    html_page = f"""<!doctype html>
<html><head><meta charset="utf-8"><title>WINDRIGO PC Companion</title>
<style>
body{{background:#0F1218;color:#F3F4F6;font-family:Segoe UI,Arial,sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0}}
.card{{background:#1B1E26;border:1px solid #3A4050;border-radius:18px;padding:26px 32px;text-align:center;max-width:440px;box-shadow:0 16px 40px rgba(0,0,0,0.45)}}
h1{{color:#E5D0B1;letter-spacing:3px;margin:0 0 6px 0}}
.pin{{font-size:30px;font-weight:700;letter-spacing:8px;color:#E5D0B1;background:#0F1218;padding:10px 18px;border-radius:12px;margin:12px 0}}
p{{color:#9CA3AF;font-size:13px;line-height:1.5}}
</style></head>
<body><div class="card">
<h1>WINDRIGO</h1>
<p>Encrypted Wi-Fi PC Companion • Binary UDP :{UDP_PORT}</p>
{key_badge}
{qr_img}
<div class="pin">{security.current_pin}</div>
<p>LAN IP: <b>{lan_ip}</b> (HTTPS :{HTTPS_PORT})<br/>
Connect directly with your Custom Access Key on Android, or use the optional QR code / 6-digit PIN above.</p>
</div></body></html>"""
    return Response(html_page, mimetype="text/html")


@app.route("/auth", methods=["POST"])
def auth():
    data = request.get_json(silent=True) or {}
    code, body = security.authenticate(
        pin=str(data.get("pin", "")),
        device_id=str(data.get("device_id", "")),
        device_name=str(data.get("device_name", "Android Phone")),
        device_secret=str(data.get("device_secret", "")),
        client_ip=request.remote_addr or "unknown",
        device_token=str(data.get("device_token", "")),
        access_key=str(data.get("access_key", "")),
    )
    return jsonify(body), code


@app.route("/auth/status", methods=["POST"])
def auth_status():
    data = request.get_json(silent=True) or {}
    code, body = security.poll_approval(
        request_id=str(data.get("request_id", "")),
        device_id=str(data.get("device_id", "")),
        device_secret=str(data.get("device_secret", "")),
    )
    return jsonify(body), code


@app.route("/logout", methods=["GET", "POST"])
def logout():
    security.invalidate_token(_extract_token())
    return jsonify({"status": "ok"})


# --- Protected Telemetry, Control & Live Screen Routes ---

@app.route("/sync_state", methods=["GET"])
@require_auth
def sync_state():
    return jsonify({"telemetry": controller.get_telemetry()})


@app.route("/cmd", methods=["POST"])
@require_auth
def cmd():
    data = request.get_json(silent=True) or {}
    controller.execute_command(str(data.get("cmd", "")))
    return jsonify({"status": "ok"})


@app.route("/move", methods=["POST"])
@require_auth
def move():
    data = request.get_json(silent=True) or {}
    try:
        controller.move_relative(float(data.get("dx", 0)), float(data.get("dy", 0)))
    except (TypeError, ValueError):
        pass
    return jsonify({"status": "ok"})


@app.route("/scroll", methods=["POST"])
@require_auth
def scroll():
    data = request.get_json(silent=True) or {}
    try:
        controller.scroll(int(data.get("amount", 0)))
    except (TypeError, ValueError):
        pass
    return jsonify({"status": "ok"})


@app.route("/type", methods=["POST"])
@require_auth
def type_text():
    data = request.get_json(silent=True) or {}
    controller.type_text(str(data.get("text", "")), bool(data.get("press_enter", True)))
    return jsonify({"status": "ok"})


@app.route("/slider", methods=["POST"])
@require_auth
def slider():
    data = request.get_json(silent=True) or {}
    kind = str(data.get("type", "")).lower()
    try:
        val = int(data.get("value", 50))
    except (TypeError, ValueError):
        val = 50
    if kind == "volume":
        controller.set_volume(val)
    elif kind == "brightness":
        controller.set_brightness(val)
    return jsonify({"status": "ok"})


@app.route("/toggle_screen", methods=["POST"])
@require_auth
def toggle_screen():
    data = request.get_json(silent=True) or {}
    controller.screen_enabled = bool(data.get("enabled", False))
    return jsonify({"status": "ok", "enabled": controller.screen_enabled})


@app.route("/video_feed", methods=["GET"])
@require_auth
def video_feed():
    token = _extract_token()

    def generate():
        while controller.screen_enabled and security.validate_token(token):
            frame = controller.capture_jpeg_frame()
            if frame:
                yield (
                    b"--frame\r\n"
                    b"Content-Type: image/jpeg\r\n\r\n" + frame + b"\r\n"
                )
            time.sleep(0.085)

    return Response(generate(), mimetype="multipart/x-mixed-replace; boundary=frame")


@app.route("/launch", methods=["POST"])
@require_auth
def launch():
    data = request.get_json(silent=True) or {}
    ok, label = controller.launch_shortcut(str(data.get("kind", "")), str(data.get("target", "")))
    if not ok:
        return jsonify({"status": "error", "error": label}), 400
    return jsonify({"status": "ok", "label": label})


@app.route("/clipboard", methods=["POST"])
@require_auth
def clipboard():
    data = request.get_json(silent=True) or {}
    controller.write_clipboard(str(data.get("text", "")))
    return jsonify({"status": "ok"})


@app.route("/ai_command", methods=["POST"])
@require_auth
def ai_command():
    data = request.get_json(silent=True) or {}
    intent, reply = controller.handle_smart_command(str(data.get("prompt", "")))
    return jsonify({"status": "ok", "intent": intent, "reply": reply})


@app.route("/voice_listen", methods=["POST"])
@require_auth
def voice_listen():
    return jsonify({"status": "error", "error": "Use your Android phone microphone for instant voice commands."})


@app.route("/voice_dictate", methods=["POST"])
@require_auth
def voice_dictate():
    return jsonify({"status": "error", "error": "Use your Android phone microphone for instant voice dictation."})


@app.route("/call_control", methods=["POST"])
@require_auth
def call_control():
    data = request.get_json(silent=True) or {}
    ok, msg, call_info = controller.handle_call_control(
        str(data.get("action", "")),
        str(data.get("number", "")),
    )
    return jsonify({"status": "ok" if ok else "error", "message": msg, "call": call_info})


@app.route("/call_audio_chunk", methods=["POST"])
@require_auth
def call_audio_chunk():
    raw_wav = request.get_data(cache=False)
    if IS_WINDOWS and raw_wav:
        try:
            import winsound

            tmp = tempfile.NamedTemporaryFile(delete=False, suffix=".wav")
            tmp.write(raw_wav)
            tmp.close()

            def _play_and_cleanup(path: str):
                try:
                    winsound.PlaySound(path, winsound.SND_FILENAME)
                except Exception:
                    pass
                finally:
                    try:
                        os.unlink(path)
                    except OSError:
                        pass

            threading.Thread(target=_play_and_cleanup, args=(tmp.name,), daemon=True).start()
        except Exception:
            pass
    return jsonify({"status": "ok"})


@app.route("/test_notification", methods=["POST"])
@require_auth
def test_notification():
    notif = controller.add_test_notification()
    return jsonify({"status": "ok", "notification": notif})


@app.route("/power", methods=["POST"])
@require_auth
def power():
    data = request.get_json(silent=True) or {}
    ok, msg = controller.power_action(str(data.get("action", "")))
    return jsonify({"status": "ok" if ok else "error", "message": msg})


# --- Fast Non-Recursive Local Wi-Fi File Browser & Bidirectional Transfer ---

@app.route("/files", methods=["GET"])
@app.route("/files/list", methods=["GET"])
@require_auth
def files_browse():
    """
    Fast non-recursive PC file browser:
    - No `path` (or `path=root`): O(1) top-level standard folders (Downloads, Desktop, Documents) + mounted drives
    - With `path=<dir>`: single-level shallow scandir of that directory (zero recursion)
    """
    raw_path = (request.args.get("path") or "").strip()
    if not raw_path or raw_path.lower() == "root":
        roots = list_top_level_roots()
        return jsonify({
            "path": "",
            "parent": None,
            "label": "This PC",
            "entries": roots,
            "files": [],
        })

    resolved_dir = resolve_safe_directory(raw_path)
    if not resolved_dir:
        return jsonify({"status": "error", "error": "Folder not accessible."}), 404

    return jsonify(list_directory_shallow(resolved_dir))


@app.route("/files/upload", methods=["POST"])
@require_auth
def files_upload():
    raw_header_name = unquote(request.headers.get("X-File-Name", "shared_file.bin"))
    raw_target_dir = unquote(request.headers.get("X-Target-Dir", "")).strip() or None
    try:
        final_path, final_name, folder_label = allocate_confined_upload_path(raw_header_name, raw_target_dir)
    except ValueError as err:
        return jsonify({"status": "error", "error": str(err)}), 400

    tmp_path = final_path + ".windrigo_part"
    total_written = 0
    try:
        stream = request.stream
        with open(tmp_path, "wb") as out:
            while True:
                chunk = stream.read(STREAM_CHUNK_SIZE)
                if not chunk:
                    break
                total_written += len(chunk)
                if total_written > MAX_UPLOAD_BYTES:
                    raise ValueError("File exceeds maximum transfer size.")
                out.write(chunk)
        os.replace(tmp_path, final_path)
        return jsonify({
            "status": "ok",
            "saved_as": final_name,
            "saved_dir": folder_label,
            "bytes": total_written,
        })
    except ValueError as err:
        try:
            os.unlink(tmp_path)
        except OSError:
            pass
        return jsonify({"status": "error", "error": str(err)}), 413
    except Exception:
        try:
            os.unlink(tmp_path)
        except OSError:
            pass
        return jsonify({"status": "error", "error": "Transfer interrupted."}), 500


@app.route("/files/download", methods=["GET"])
@require_auth
def files_download():
    raw_path = (request.args.get("path") or "").strip()
    raw_name = (request.args.get("name") or "").strip()

    full_path = None
    if raw_path:
        full_path = resolve_safe_file_path(raw_path)
    elif raw_name:
        full_path = resolve_confined_download_path(raw_name)

    if not full_path:
        return jsonify({"status": "error", "error": "File not found."}), 404

    file_size = os.path.getsize(full_path)
    mime, _ = mimetypes.guess_type(full_path)
    safe_dl_name = os.path.basename(full_path).replace('"', "")

    def stream_chunks():
        with open(full_path, "rb") as f:
            while True:
                chunk = f.read(STREAM_CHUNK_SIZE)
                if not chunk:
                    break
                yield chunk

    headers = {
        "Content-Length": str(file_size),
        "Content-Disposition": f'attachment; filename="{safe_dl_name}"',
    }
    return Response(stream_chunks(), mimetype=mime or "application/octet-stream", headers=headers)


# --- Single-Owner Reusable Pairing QR & PIN Window (Closes to Tray, Never Kills Server) ---

class PairingWindowController:
    """
    Runs a single dedicated tkinter thread so closing the window only hides it to the tray
    (`withdraw()`), and clicking 'Show QR & PIN Window' or 'Reset Lockout & Generate New PIN'
    from the tray reliably re-shows and refreshes it without tkinter thread crashes.
    """

    def __init__(self):
        self._cmd_queue: "queue.Queue[str]" = queue.Queue()
        self._thread: threading.Thread = threading.Thread(
            target=self._tk_loop, name="windrigo-qr-window", daemon=True
        )
        self._available = True
        self._started = False

    def start(self) -> None:
        if not self._started:
            self._started = True
            self._thread.start()

    def show_or_refresh(self, focus_key: bool = False) -> None:
        if self._available:
            self.start()
            self._cmd_queue.put("focus_key" if focus_key else "show")
        else:
            webbrowser.open(f"http://127.0.0.1:{HTTP_PORT}/welcome")

    def shutdown(self) -> None:
        if self._started and self._available:
            self._cmd_queue.put("quit")

    def _tk_loop(self) -> None:
        try:
            import tkinter as tk
            from PIL import Image, ImageTk
        except Exception:
            self._available = False
            return

        try:
            win = tk.Tk()
        except Exception:
            self._available = False
            return

        win.title("Windrigo PC — Access Key & Pairing")
        win.configure(bg="#0F1218")
        win.resizable(False, False)

        # Closing with the X button hides to System Tray — never stops the server!
        win.protocol("WM_DELETE_WINDOW", win.withdraw)

        frame = tk.Frame(win, bg="#1B1E26", padx=24, pady=18, highlightthickness=1, highlightbackground="#3A4050")
        frame.pack(padx=14, pady=14)

        tk.Label(frame, text="WINDRIGO", fg="#E5D0B1", bg="#1B1E26", font=("Segoe UI", 20, "bold")).pack()
        tk.Label(
            frame,
            text=f"Encrypted Wi-Fi Remote  •  Binary UDP :{UDP_PORT}",
            fg="#9CA3AF",
            bg="#1B1E26",
            font=("Segoe UI", 9),
        ).pack(pady=(2, 10))

        # --- Primary Section: Custom Access Key (No QR Needed) ---
        key_card = tk.Frame(frame, bg="#131720", padx=16, pady=12, highlightthickness=1, highlightbackground="#3A4050")
        key_card.pack(fill="x", pady=(0, 10))

        tk.Label(
            key_card,
            text="CUSTOM ACCESS KEY (SKIP QR SCANNING)",
            fg="#E5D0B1",
            bg="#131720",
            font=("Segoe UI", 8, "bold"),
        ).pack(anchor="w")

        key_status_var = tk.StringVar(value="")
        key_status_lbl = tk.Label(
            key_card,
            textvariable=key_status_var,
            fg="#34D399",
            bg="#131720",
            font=("Segoe UI", 9, "bold"),
            wraplength=310,
            justify="left",
        )
        key_status_lbl.pack(anchor="w", pady=(3, 8))

        key_entry_var = tk.StringVar(value="")
        confirm_entry_var = tk.StringVar(value="")
        show_key_var = tk.BooleanVar(value=False)
        key_feedback_var = tk.StringVar(value="")

        tk.Label(key_card, text="New Key (6+ characters)", fg="#9CA3AF", bg="#131720", font=("Segoe UI", 8)).pack(anchor="w")
        key_entry = tk.Entry(
            key_card,
            textvariable=key_entry_var,
            show="•",
            bg="#0F1218",
            fg="#F3F4F6",
            insertbackground="#E5D0B1",
            relief="flat",
            font=("Segoe UI", 10),
            width=34,
            highlightthickness=1,
            highlightbackground="#3A4050",
            highlightcolor="#E5D0B1",
        )
        key_entry.pack(fill="x", ipady=5, pady=(2, 6))

        tk.Label(key_card, text="Confirm Key", fg="#9CA3AF", bg="#131720", font=("Segoe UI", 8)).pack(anchor="w")
        confirm_entry = tk.Entry(
            key_card,
            textvariable=confirm_entry_var,
            show="•",
            bg="#0F1218",
            fg="#F3F4F6",
            insertbackground="#E5D0B1",
            relief="flat",
            font=("Segoe UI", 10),
            width=34,
            highlightthickness=1,
            highlightbackground="#3A4050",
            highlightcolor="#E5D0B1",
        )
        confirm_entry.pack(fill="x", ipady=5, pady=(2, 4))

        def toggle_key_mask():
            ch = "" if show_key_var.get() else "•"
            key_entry.configure(show=ch)
            confirm_entry.configure(show=ch)

        tk.Checkbutton(
            key_card,
            text="Show key while typing",
            variable=show_key_var,
            command=toggle_key_mask,
            bg="#131720",
            fg="#9CA3AF",
            selectcolor="#0F1218",
            activebackground="#131720",
            activeforeground="#E5D0B1",
            font=("Segoe UI", 8),
        ).pack(anchor="w", pady=(0, 6))

        key_feedback_lbl = tk.Label(
            key_card,
            textvariable=key_feedback_var,
            fg="#34D399",
            bg="#131720",
            font=("Segoe UI", 8, "bold"),
            wraplength=310,
            justify="left",
        )
        key_feedback_lbl.pack(anchor="w", pady=(0, 6))

        key_btn_row = tk.Frame(key_card, bg="#131720")
        key_btn_row.pack(fill="x")

        remove_key_btn = None

        def on_save_custom_key():
            k1 = key_entry_var.get().strip()
            k2 = confirm_entry_var.get().strip()
            if len(k1) < security.MIN_CUSTOM_KEY_LENGTH:
                key_feedback_lbl.configure(fg="#F87171")
                key_feedback_var.set(f"Key must be at least {security.MIN_CUSTOM_KEY_LENGTH} characters.")
                return
            if k1 != k2:
                key_feedback_lbl.configure(fg="#F87171")
                key_feedback_var.set("Keys do not match. Re-enter both fields.")
                return
            ok, msg = security.set_custom_key(k1)
            if ok:
                key_entry_var.set("")
                confirm_entry_var.set("")
                key_feedback_lbl.configure(fg="#34D399")
                key_feedback_var.set(msg)
            else:
                key_feedback_lbl.configure(fg="#F87171")
                key_feedback_var.set(msg)
            refresh_content(force_qr=False)

        def on_remove_custom_key():
            security.clear_custom_key()
            key_entry_var.set("")
            confirm_entry_var.set("")
            key_feedback_lbl.configure(fg="#FBBF24")
            key_feedback_var.set("Custom Key removed. Using 6-digit PIN & QR fallback.")
            qr_expanded["open"] = True
            update_qr_visibility()
            refresh_content(force_qr=True)

        tk.Button(
            key_btn_row,
            text="Save Custom Key",
            command=on_save_custom_key,
            bg="#E5D0B1",
            fg="#0F1218",
            font=("Segoe UI", 9, "bold"),
            relief="flat",
            padx=12,
            pady=5,
        ).pack(side="left", padx=(0, 8))

        remove_key_btn = tk.Button(
            key_btn_row,
            text="Remove Key",
            command=on_remove_custom_key,
            bg="#2B2F3A",
            fg="#F87171",
            font=("Segoe UI", 9, "bold"),
            relief="flat",
            padx=10,
            pady=5,
        )
        remove_key_btn.pack(side="left")

        # --- Secondary Section: Optional QR & 6-Digit PIN Fallback ---
        qr_expanded = {"open": not security.has_custom_key()}

        toggle_qr_btn = tk.Button(
            frame,
            text="",
            bg="#252A36",
            fg="#E5D0B1",
            font=("Segoe UI", 8, "bold"),
            relief="flat",
            padx=12,
            pady=5,
        )
        toggle_qr_btn.pack(fill="x", pady=(0, 8))

        qr_section = tk.Frame(frame, bg="#1B1E26")

        qr_lbl = tk.Label(qr_section, bg="#E5D0B1", bd=3)
        qr_lbl.pack(pady=(2, 8))

        pin_var = tk.StringVar(value=security.current_pin)
        tk.Label(qr_section, text="OPTIONAL 6-DIGIT PAIRING PIN", fg="#9CA3AF", bg="#1B1E26", font=("Segoe UI", 8, "bold")).pack()
        tk.Label(
            qr_section,
            textvariable=pin_var,
            fg="#E5D0B1",
            bg="#0F1218",
            font=("Consolas", 22, "bold"),
            padx=18,
            pady=5,
        ).pack(pady=(3, 6))

        status_var = tk.StringVar(value="")
        info_var = tk.StringVar(value="")

        status_lbl = tk.Label(frame, textvariable=status_var, fg="#34D399", bg="#1B1E26", font=("Segoe UI", 9, "bold"))
        status_lbl.pack(pady=(0, 4))

        tk.Label(
            frame,
            textvariable=info_var,
            fg="#D1D5DB",
            bg="#1B1E26",
            font=("Segoe UI", 8),
            justify="center",
        ).pack(pady=(0, 10))

        btn_row = tk.Frame(frame, bg="#1B1E26")
        btn_row.pack()

        last_rendered_pin = {"pin": ""}

        def update_qr_visibility():
            if qr_expanded["open"]:
                qr_section.pack(after=toggle_qr_btn, pady=(0, 8))
                toggle_qr_btn.configure(text="▲ Hide Optional QR & 6-Digit PIN")
            else:
                qr_section.pack_forget()
                toggle_qr_btn.configure(text="▼ Show Optional QR & 6-Digit PIN Fallback")

        def on_toggle_qr():
            qr_expanded["open"] = not qr_expanded["open"]
            update_qr_visibility()
            if qr_expanded["open"]:
                refresh_content(force_qr=True)

        toggle_qr_btn.configure(command=on_toggle_qr)
        update_qr_visibility()

        def refresh_content(force_qr: bool = False):
            cur_pin = security.current_pin
            pin_var.set(cur_pin)
            has_key = security.has_custom_key()

            if has_key:
                key_status_var.set("● Custom Key Active — Connect directly without QR")
                key_status_lbl.configure(fg="#34D399")
                remove_key_btn.configure(state="normal")
            else:
                key_status_var.set("○ No Custom Key Set — Create one below to skip QR")
                key_status_lbl.configure(fg="#E5D0B1")
                remove_key_btn.configure(state="disabled")

            lan_ip = get_lan_ip()
            info_var.set(
                f"PC Local IP: {lan_ip}  (HTTPS :{HTTPS_PORT})\n"
                "Closing this window keeps Windrigo running quietly in your System Tray."
            )
            rem = security.get_active_lockout_remaining()
            if rem > 0:
                status_var.set(f"Lockout Active — {rem}s remaining")
                status_lbl.configure(fg="#FBBF24")
            else:
                mode_str = "Custom Key Active" if has_key else "PIN Mode"
                status_var.set(f"{mode_str} • {security.trusted_device_count()} trusted phone(s)")
                status_lbl.configure(fg="#34D399")

            if qr_expanded["open"] and (force_qr or last_rendered_pin["pin"] != cur_pin):
                qr_bytes = generate_qr_png_bytes(build_pairing_url())
                if qr_bytes:
                    pil_img = Image.open(io.BytesIO(qr_bytes)).resize((176, 176))
                    tk_img = ImageTk.PhotoImage(pil_img)
                    qr_lbl.configure(image=tk_img)
                    qr_lbl.image = tk_img
                last_rendered_pin["pin"] = cur_pin

        def on_reset_click():
            security.reset_lockout_and_rotate_pin()
            refresh_content(force_qr=True)

        tk.Button(
            btn_row,
            text="Reset Lockout & New PIN",
            command=on_reset_click,
            bg="#2B2F3A",
            fg="#E5D0B1",
            font=("Segoe UI", 9, "bold"),
            relief="flat",
            padx=12,
            pady=6,
        ).pack(side="left", padx=(0, 8))

        tk.Button(
            btn_row,
            text="Hide to Tray",
            command=win.withdraw,
            bg="#E5D0B1",
            fg="#0F1218",
            font=("Segoe UI", 9, "bold"),
            relief="flat",
            padx=16,
            pady=6,
        ).pack(side="left")

        win.withdraw()

        def poll_queue():
            try:
                while True:
                    cmd = self._cmd_queue.get_nowait()
                    if cmd == "quit":
                        win.destroy()
                        return
                    if cmd in ("show", "focus_key"):
                        if cmd == "focus_key":
                            qr_expanded["open"] = False
                            update_qr_visibility()
                        refresh_content(force_qr=qr_expanded["open"])
                        win.deiconify()
                        win.lift()
                        win.attributes("-topmost", True)
                        win.after(250, lambda: win.attributes("-topmost", False))
                        if cmd == "focus_key":
                            key_entry.focus_set()
            except queue.Empty:
                pass

            if win.state() == "normal":
                refresh_content(force_qr=False)
            win.after(500, poll_queue)

        win.after(120, poll_queue)
        win.mainloop()


pairing_window = PairingWindowController()


def create_tray_icon_image():
    from PIL import Image, ImageDraw

    img = Image.new("RGBA", (64, 64), (15, 18, 24, 255))
    draw = ImageDraw.Draw(img)
    draw.rounded_rectangle([4, 4, 60, 60], radius=14, fill=(27, 30, 38, 255), outline=(229, 208, 177, 255), width=3)
    pts = [(14, 20), (23, 44), (32, 26), (41, 44), (50, 20)]
    draw.line(pts, fill=(229, 208, 177, 255), width=5, joint="curve")
    return img


def start_servers():
    ensure_windows_firewall_rules(HTTPS_PORT, HTTP_PORT, UDP_PORT)
    udp_server.start()

    cert_path, key_path = ensure_tls_certificate()
    servers = []

    if cert_path and key_path:
        try:
            ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            ctx.load_cert_chain(certfile=cert_path, keyfile=key_path)
            https_srv = make_server(
                "0.0.0.0",
                HTTPS_PORT,
                app,
                threaded=True,
                ssl_context=ctx,
                request_handler=WindrigoRequestHandler,
            )
            threading.Thread(target=https_srv.serve_forever, name="windrigo-https", daemon=True).start()
            servers.append(https_srv)
        except OSError:
            pass

    try:
        http_srv = make_server(
            "0.0.0.0",
            HTTP_PORT,
            app,
            threaded=True,
            request_handler=WindrigoRequestHandler,
        )
        threading.Thread(target=http_srv.serve_forever, name="windrigo-http", daemon=True).start()
        servers.append(http_srv)
    except OSError:
        pass

    return servers


def run_tray_app(servers) -> None:
    try:
        import pystray

        def status_label(_):
            rem = security.get_active_lockout_remaining()
            if rem > 0:
                return f"Lockout Active ({rem}s)  •  PIN: {security.current_pin}"
            if security.has_custom_key():
                return f"Custom Key Active  •  PIN: {security.current_pin}"
            return f"PIN Mode  •  PIN: {security.current_pin}"

        def on_show_qr(icon, item):
            pairing_window.show_or_refresh(focus_key=False)

        def on_set_custom_key(icon, item):
            pairing_window.show_or_refresh(focus_key=True)

        def on_reset_lockout_and_pin(icon, item):
            new_pin = security.reset_lockout_and_rotate_pin()
            icon.title = f"Windrigo PC — {'Custom Key Active' if security.has_custom_key() else 'PIN: ' + new_pin}"
            icon.update_menu()
            pairing_window.show_or_refresh(focus_key=False)

        def on_revoke_all(icon, item):
            security.revoke_all_devices()
            icon.update_menu()

        def on_open_downloads(icon, item):
            dl = get_downloads_dir()
            if IS_WINDOWS:
                os.startfile(dl)
            else:
                webbrowser.open(f"file://{dl}")

        def on_toggle_autostart(icon, item):
            set_autostart_enabled(not is_autostart_enabled())
            icon.update_menu()

        def on_quit(icon, item):
            pairing_window.shutdown()
            udp_server.stop()
            for srv in servers:
                try:
                    srv.shutdown()
                except Exception:
                    pass
            icon.stop()

        menu = pystray.Menu(
            pystray.MenuItem(status_label, None, enabled=False),
            pystray.MenuItem(
                lambda _: f"LAN IP: {get_lan_ip()}  •  Trusted: {security.trusted_device_count()}",
                None,
                enabled=False,
            ),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem("Show Access Key & QR Window", on_show_qr, default=True),
            pystray.MenuItem("Set / Change Custom Key", on_set_custom_key),
            pystray.MenuItem("Reset Lockout & Generate New PIN", on_reset_lockout_and_pin),
            pystray.MenuItem("Revoke All Trusted Phones", on_revoke_all),
            pystray.MenuItem("Open Downloads Folder", on_open_downloads),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem("Start with Windows", on_toggle_autostart, checked=lambda _: is_autostart_enabled()),
            pystray.MenuItem("Quit Windrigo", on_quit),
        )

        icon = pystray.Icon(
            "WindrigoPC",
            create_tray_icon_image(),
            title=f"Windrigo PC — {'Custom Key Active' if security.has_custom_key() else 'PIN: ' + security.current_pin}",
            menu=menu,
        )

        # Open Access Key & Pairing window on launch; closing it hides cleanly to tray
        threading.Timer(0.5, pairing_window.show_or_refresh).start()
        icon.run()
    except Exception:
        lan_ip = get_lan_ip()
        print("==================================================")
        print("  WINDRIGO PC COMPANION v2.2 (Custom Key Edition)")
        print(f"  LAN IP:      {lan_ip} (HTTPS :{HTTPS_PORT} / UDP :{UDP_PORT})")
        print(f"  Custom Key:  {'Active (scrypt hashed)' if security.has_custom_key() else 'Not set (optional)'}")
        print(f"  6-Digit PIN: {security.current_pin}")
        print(f"  Pairing URL: {build_pairing_url()}")
        print("  Press Ctrl+C to stop.")
        print("==================================================")
        try:
            while True:
                time.sleep(1)
        except KeyboardInterrupt:
            udp_server.stop()
            for srv in servers:
                srv.shutdown()


if __name__ == "__main__":
    active_servers = start_servers()
    run_tray_app(active_servers)
