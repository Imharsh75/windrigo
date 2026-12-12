"""
Windrigo v2.4 Hardware-Accelerated Low-Latency H.264 Video Streamer
- Captures the Windows desktop via FFmpeg Desktop Duplication (ddagrab) with automatic gdigrab fallback
- Encodes raw Annex-B H.264 using GPU hardware encoders in priority order:
    h264_nvenc -> h264_qsv -> h264_amf -> libx264 (-preset ultrafast -tune zerolatency)
- Adaptive Quality Profiles:
    * Wired USB Tethering ('usb') : 1920x1080 @ 60fps, ~11 Mbps (10-12 Mbps)
    * Wi-Fi ('wifi')              : 1280x720  @ 60fps, ~5 Mbps  (4-6 Mbps)
- Preserves 2-File Distribution (Windrigo.apk + WindrigoPC.exe):
    Checks bundled PyInstaller path -> %LOCALAPPDATA%\\Windrigo\\bin\\ffmpeg.exe -> PATH.
    If missing on first Stream & Play use, automatically downloads a static Windows ffmpeg.exe
    in the background over HTTPS with live progress reported to Android.
- Streams raw Annex-B H.264 over an authenticated TCP_NODELAY socket on port 5445
  (requires `AUTH <session_token>\\n` handshake verified against SecurityManager).
"""

import os
import shutil
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
import urllib.request
import zipfile
from typing import Any, Dict, List, Optional, Tuple


IS_WINDOWS = (os.name == "nt")
STREAM_TCP_PORT = 5445

# Official static Windows FFmpeg essentials archives (pinned HTTPS sources)
FFMPEG_DOWNLOAD_URLS = (
    "https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip",
    "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl.zip",
)

QUALITY_PROFILES: Dict[str, Dict[str, Any]] = {
    "usb": {
        "route": "usb",
        "width": 1920,
        "height": 1080,
        "fps": 60,
        "bitrate_kbps": 11000,
        "maxrate_kbps": 12000,
        "bufsize_kbps": 5500,
        "label": "1080p 60fps (USB)",
    },
    "wifi": {
        "route": "wifi",
        "width": 1280,
        "height": 720,
        "fps": 60,
        "bitrate_kbps": 5000,
        "maxrate_kbps": 6000,
        "bufsize_kbps": 2500,
        "label": "720p 60fps (Wi-Fi)",
    },
}

ENCODER_CANDIDATES = (
    "h264_nvenc",
    "h264_qsv",
    "h264_amf",
    "libx264",
)


def _subprocess_creation_flags() -> int:
    if IS_WINDOWS:
        return getattr(subprocess, "CREATE_NO_WINDOW", 0x08000000)
    return 0


def get_local_ffmpeg_bin_dir() -> str:
    if IS_WINDOWS:
        base = os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")
        path = os.path.join(base, "Windrigo", "bin")
    else:
        path = os.path.join(os.path.expanduser("~"), ".local", "share", "windrigo", "bin")
    os.makedirs(path, exist_ok=True)
    return path


def get_managed_ffmpeg_path() -> str:
    exe_name = "ffmpeg.exe" if IS_WINDOWS else "ffmpeg"
    return os.path.join(get_local_ffmpeg_bin_dir(), exe_name)


def find_ffmpeg_path() -> Optional[str]:
    """
    Locates ffmpeg in strict priority order:
      1. Bundled PyInstaller path (sys._MEIPASS/bin/ffmpeg.exe or beside WindrigoPC.exe)
      2. Auto-downloaded managed path (%LOCALAPPDATA%\\Windrigo\\bin\\ffmpeg.exe)
      3. System PATH
    """
    exe_name = "ffmpeg.exe" if IS_WINDOWS else "ffmpeg"
    candidates: List[str] = []

    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        candidates.append(os.path.join(meipass, "bin", exe_name))
        candidates.append(os.path.join(meipass, exe_name))

    if getattr(sys, "frozen", False):
        exe_dir = os.path.dirname(os.path.abspath(sys.executable))
        candidates.append(os.path.join(exe_dir, "bin", exe_name))
        candidates.append(os.path.join(exe_dir, exe_name))

    script_dir = os.path.dirname(os.path.abspath(__file__))
    candidates.append(os.path.join(script_dir, "bin", exe_name))
    candidates.append(get_managed_ffmpeg_path())

    for cand in candidates:
        if cand and os.path.isfile(cand):
            return cand

    which_path = shutil.which("ffmpeg")
    if which_path and os.path.isfile(which_path):
        return which_path

    return None


def safe_extract_ffmpeg_from_zip(zip_path: str, dest_dir: str) -> Optional[str]:
    """
    Extracts ONLY ffmpeg.exe from a downloaded zip archive into dest_dir,
    rejecting any archive member attempting directory traversal or unexpected paths.
    """
    os.makedirs(dest_dir, exist_ok=True)
    real_dest_dir = os.path.realpath(dest_dir)
    target_path = os.path.realpath(os.path.join(real_dest_dir, "ffmpeg.exe"))
    if not target_path.startswith(real_dest_dir + os.sep):
        raise ValueError("Invalid FFmpeg extraction destination.")

    with zipfile.ZipFile(zip_path, "r") as zf:
        chosen_member = None
        for info in zf.infolist():
            if info.is_dir():
                continue
            normalized = info.filename.replace("\\", "/")
            parts = [p for p in normalized.split("/") if p]
            if not parts or any(p == ".." for p in parts) or normalized.startswith("/"):
                continue
            if parts[-1].lower() == "ffmpeg.exe":
                chosen_member = info
                break

        if chosen_member is None:
            return None

        fd, tmp_out = tempfile.mkstemp(prefix="ffmpeg_tmp_", suffix=".exe", dir=real_dest_dir)
        os.close(fd)
        try:
            with zf.open(chosen_member, "r") as src, open(tmp_out, "wb") as dst:
                shutil.copyfileobj(src, dst, length=256 * 1024)
            os.replace(tmp_out, target_path)
            return target_path
        except Exception:
            try:
                if os.path.exists(tmp_out):
                    os.remove(tmp_out)
            except OSError:
                pass
            raise


def build_ffmpeg_command(
    ffmpeg_path: str,
    route: str,
    encoder: str,
    capture_source: str,
) -> List[str]:
    """
    Constructs a strict argument-array FFmpeg command (never shell=True) for ultra-low-latency
    raw Annex-B H.264 streaming to stdout (`pipe:1`).
    """
    profile = QUALITY_PROFILES.get(route, QUALITY_PROFILES["wifi"])
    width = int(profile["width"])
    height = int(profile["height"])
    fps = int(profile["fps"])
    bitrate = f"{int(profile['bitrate_kbps'])}k"
    maxrate = f"{int(profile['maxrate_kbps'])}k"
    bufsize = f"{int(profile['bufsize_kbps'])}k"
    gop = str(fps)  # 1-second keyframe cadence for instant join & quick recovery

    cmd: List[str] = [
        ffmpeg_path,
        "-hide_banner",
        "-loglevel", "warning",
        "-fflags", "nobuffer",
        "-flags", "low_delay",
    ]

    if capture_source == "ddagrab":
        # Windows Desktop Duplication API via lavfi ddagrab -> scale -> yuv420p
        vf_chain = (
            f"ddagrab=framerate={fps}:draw_mouse=1,"
            f"hwdownload,format=bgra,"
            f"scale={width}:{height}:flags=fast_bilinear,"
            f"format=yuv420p"
        )
        cmd.extend(["-f", "lavfi", "-i", vf_chain])
    else:
        # Windows GDI Desktop Capture fallback (works on all Windows GPUs & remote displays)
        cmd.extend([
            "-f", "gdigrab",
            "-framerate", str(fps),
            "-draw_mouse", "1",
            "-i", "desktop",
            "-vf", f"scale={width}:{height}:flags=fast_bilinear,format=yuv420p",
        ])

    cmd.extend(["-an", "-sn", "-dn"])

    if encoder == "h264_nvenc":
        cmd.extend([
            "-c:v", "h264_nvenc",
            "-preset", "p1",
            "-tune", "ull",
            "-rc", "cbr",
            "-zerolatency", "1",
            "-bf", "0",
            "-g", gop,
            "-b:v", bitrate,
            "-maxrate", maxrate,
            "-bufsize", bufsize,
            "-forced-idr", "1",
        ])
    elif encoder == "h264_qsv":
        cmd.extend([
            "-c:v", "h264_qsv",
            "-preset", "veryfast",
            "-low_power", "1",
            "-async_depth", "1",
            "-bf", "0",
            "-g", gop,
            "-b:v", bitrate,
            "-maxrate", maxrate,
            "-bufsize", bufsize,
        ])
    elif encoder == "h264_amf":
        cmd.extend([
            "-c:v", "h264_amf",
            "-quality", "speed",
            "-usage", "ultralowlatency",
            "-rc", "cbr",
            "-bf", "0",
            "-g", gop,
            "-b:v", bitrate,
            "-maxrate", maxrate,
            "-bufsize", bufsize,
        ])
    else:
        cmd.extend([
            "-c:v", "libx264",
            "-preset", "ultrafast",
            "-tune", "zerolatency",
            "-profile:v", "baseline",
            "-bf", "0",
            "-g", gop,
            "-keyint_min", gop,
            "-sc_threshold", "0",
            "-b:v", bitrate,
            "-maxrate", maxrate,
            "-bufsize", bufsize,
            "-x264-params", "repeat-headers=1:nal-hrd=cbr:sliced-threads=1",
        ])

    # Ensure SPS/PPS headers precede every IDR keyframe so MediaCodec locks immediately
    cmd.extend([
        "-bsf:v", "dump_extra=freq=keyframe",
        "-f", "h264",
        "pipe:1",
    ])
    return cmd


class VideoStreamManager:
    """
    Manages FFmpeg auto-provisioning, GPU encoder probing, capture subprocess lifecycle,
    and authenticated TCP_NODELAY H.264 delivery on port 5445.
    """

    def __init__(self, security_manager: Any, tcp_port: int = STREAM_TCP_PORT):
        self._security = security_manager
        self.tcp_port = int(tcp_port)
        self._lock = threading.RLock()

        # Runtime status
        self._status: str = "idle"  # idle | downloading | starting | streaming | error
        self._route: str = "wifi"
        self._encoder: str = ""
        self._capture_source: str = ""
        self._width: int = 1280
        self._height: int = 720
        self._fps: int = 60
        self._bitrate_kbps: int = 5000
        self._download_progress: int = 0
        self._downloaded_mb: float = 0.0
        self._total_mb: float = 0.0
        self._message: str = "Ready for Stream & Play"
        self._error: str = ""

        # Cached probes
        self._cached_ffmpeg: Optional[str] = None
        self._cached_encoder: Optional[str] = None
        self._cached_capture: Optional[str] = None

        # Background download & streaming handles
        self._download_thread: Optional[threading.Thread] = None
        self._pending_start_route: Optional[str] = None
        self._ffmpeg_proc: Optional[subprocess.Popen] = None
        self._pump_thread: Optional[threading.Thread] = None
        self._accept_thread: Optional[threading.Thread] = None
        self._server_sock: Optional[socket.socket] = None
        self._client_sock: Optional[socket.socket] = None
        self._client_lock = threading.Lock()
        self._stop_event = threading.Event()
        self._sps_pps_cache: bytes = b""

    def get_status(self) -> Dict[str, Any]:
        with self._lock:
            return {
                "ok": self._status != "error",
                "status": self._status,
                "port": self.tcp_port,
                "route": self._route,
                "width": self._width,
                "height": self._height,
                "fps": self._fps,
                "bitrate_kbps": self._bitrate_kbps,
                "encoder": self._encoder or self._cached_encoder or "auto",
                "capture_source": self._capture_source or self._cached_capture or "auto",
                "ffmpeg_ready": bool(self._cached_ffmpeg or find_ffmpeg_path()),
                "download_progress": self._download_progress,
                "downloaded_mb": round(self._downloaded_mb, 1),
                "total_mb": round(self._total_mb, 1),
                "message": self._message,
                "error": self._error,
            }

    def start_stream(self, route: str = "wifi") -> Dict[str, Any]:
        clean_route = "usb" if str(route or "").strip().lower() == "usb" else "wifi"
        profile = QUALITY_PROFILES[clean_route]

        with self._lock:
            self._route = clean_route
            self._width = profile["width"]
            self._height = profile["height"]
            self._fps = profile["fps"]
            self._bitrate_kbps = profile["bitrate_kbps"]
            self._error = ""

            # If already streaming at the requested route, reuse running pipeline seamlessly
            if (
                self._status == "streaming"
                and self._ffmpeg_proc is not None
                and self._ffmpeg_proc.poll() is None
                and self._route == clean_route
            ):
                return self.get_status()

            ffmpeg_path = find_ffmpeg_path()
            if not ffmpeg_path:
                self._pending_start_route = clean_route
                if self._download_thread and self._download_thread.is_alive():
                    return self.get_status()

                if not IS_WINDOWS:
                    self._status = "error"
                    self._error = "FFmpeg not found on this non-Windows host. Install ffmpeg to stream."
                    self._message = self._error
                    return self.get_status()

                self._status = "downloading"
                self._download_progress = 0
                self._downloaded_mb = 0.0
                self._total_mb = 0.0
                self._message = "Downloading FFmpeg video engine (one-time setup)..."
                self._download_thread = threading.Thread(
                    target=self._download_ffmpeg_worker,
                    name="windrigo-ffmpeg-setup",
                    daemon=True,
                )
                self._download_thread.start()
                return self.get_status()

            self._cached_ffmpeg = ffmpeg_path
            return self._launch_pipeline_locked(ffmpeg_path, clean_route)

    def stop_stream(self) -> Dict[str, Any]:
        with self._lock:
            self._pending_start_route = None
            self._teardown_pipeline_locked()
            if self._status != "downloading":
                self._status = "idle"
                self._message = "Stream stopped"
                self._error = ""
            return self.get_status()

    def _download_ffmpeg_worker(self) -> None:
        dest_dir = get_local_ffmpeg_bin_dir()
        last_error = "Could not download FFmpeg."
        ssl_ctx = ssl.create_default_context()

        for url in FFMPEG_DOWNLOAD_URLS:
            fd, tmp_zip = tempfile.mkstemp(prefix="windrigo_ffmpeg_", suffix=".zip", dir=dest_dir)
            os.close(fd)
            try:
                req = urllib.request.Request(
                    url,
                    headers={"User-Agent": "WindrigoPC/2.4"},
                )
                with urllib.request.urlopen(req, timeout=30, context=ssl_ctx) as resp:
                    total_bytes = int(resp.headers.get("Content-Length") or 0)
                    downloaded = 0
                    with open(tmp_zip, "wb") as out_file:
                        while True:
                            chunk = resp.read(128 * 1024)
                            if not chunk:
                                break
                            out_file.write(chunk)
                            downloaded += len(chunk)
                            pct = int(min(96, (downloaded * 96) / total_bytes)) if total_bytes > 0 else 50
                            with self._lock:
                                self._download_progress = pct
                                self._downloaded_mb = downloaded / (1024.0 * 1024.0)
                                self._total_mb = total_bytes / (1024.0 * 1024.0) if total_bytes > 0 else 0.0
                                self._message = f"Downloading FFmpeg ({pct}%)..."

                with self._lock:
                    self._download_progress = 98
                    self._message = "Extracting ffmpeg.exe..."

                extracted = safe_extract_ffmpeg_from_zip(tmp_zip, dest_dir)
                if extracted and os.path.isfile(extracted):
                    with self._lock:
                        self._cached_ffmpeg = extracted
                        self._download_progress = 100
                        self._message = "FFmpeg ready — starting hardware stream..."
                        pending = self._pending_start_route
                        self._pending_start_route = None
                        if pending:
                            self._launch_pipeline_locked(extracted, pending)
                        else:
                            self._status = "idle"
                    return
                last_error = "Downloaded archive did not contain ffmpeg.exe."
            except Exception as exc:
                last_error = f"FFmpeg download failed: {exc}"
            finally:
                try:
                    if os.path.exists(tmp_zip):
                        os.remove(tmp_zip)
                except OSError:
                    pass

        with self._lock:
            self._status = "error"
            self._error = last_error
            self._message = last_error
            self._pending_start_route = None

    def _probe_encoder(self, ffmpeg_path: str) -> str:
        if self._cached_encoder:
            return self._cached_encoder

        flags = _subprocess_creation_flags()
        for enc in ENCODER_CANDIDATES:
            if enc == "libx264":
                self._cached_encoder = "libx264"
                return "libx264"
            try:
                res = subprocess.run(
                    [
                        ffmpeg_path,
                        "-hide_banner",
                        "-loglevel", "error",
                        "-f", "lavfi",
                        "-i", "color=c=black:s=256x256:d=0.05",
                        "-frames:v", "1",
                        "-pix_fmt", "yuv420p",
                        "-c:v", enc,
                        "-f", "null",
                        "-",
                    ],
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                    timeout=5,
                    creationflags=flags,
                    check=False,
                )
                if res.returncode == 0:
                    self._cached_encoder = enc
                    return enc
            except Exception:
                continue

        self._cached_encoder = "libx264"
        return "libx264"

    def _probe_capture_source(self, ffmpeg_path: str) -> str:
        if self._cached_capture:
            return self._cached_capture

        if not IS_WINDOWS:
            self._cached_capture = "gdigrab"
            return "gdigrab"

        flags = _subprocess_creation_flags()
        try:
            res = subprocess.run(
                [
                    ffmpeg_path,
                    "-hide_banner",
                    "-loglevel", "error",
                    "-f", "lavfi",
                    "-i", "ddagrab=framerate=30:draw_mouse=1",
                    "-frames:v", "1",
                    "-f", "null",
                    "-",
                ],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                timeout=4,
                creationflags=flags,
                check=False,
            )
            if res.returncode == 0:
                self._cached_capture = "ddagrab"
                return "ddagrab"
        except Exception:
            pass

        self._cached_capture = "gdigrab"
        return "gdigrab"

    def _ensure_tcp_server_locked(self) -> bool:
        if self._server_sock is not None and self._accept_thread and self._accept_thread.is_alive():
            return True

        sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.bind(("0.0.0.0", self.tcp_port))
        sock.listen(4)
        sock.settimeout(0.5)
        self._server_sock = sock

        self._accept_thread = threading.Thread(
            target=self._accept_clients_loop,
            name="windrigo-stream-accept",
            daemon=True,
        )
        self._accept_thread.start()
        return True

    def _launch_pipeline_locked(self, ffmpeg_path: str, route: str) -> Dict[str, Any]:
        self._teardown_pipeline_locked()
        self._stop_event.clear()
        self._status = "starting"
        self._message = "Probing GPU encoder..."

        encoder = self._probe_encoder(ffmpeg_path)
        capture_source = self._probe_capture_source(ffmpeg_path)
        self._encoder = encoder
        self._capture_source = capture_source

        try:
            self._ensure_tcp_server_locked()
        except OSError as exc:
            self._status = "error"
            self._error = f"Could not bind TCP stream port {self.tcp_port}: {exc}"
            self._message = self._error
            return self.get_status()

        cmd = build_ffmpeg_command(
            ffmpeg_path=ffmpeg_path,
            route=route,
            encoder=encoder,
            capture_source=capture_source,
        )

        try:
            self._ffmpeg_proc = subprocess.Popen(
                cmd,
                stdin=subprocess.DEVNULL,
                stdout=subprocess.PIPE,
                stderr=subprocess.DEVNULL,
                bufsize=0,
                creationflags=_subprocess_creation_flags(),
            )
        except Exception as exc:
            self._teardown_pipeline_locked()
            self._status = "error"
            self._error = f"Failed to start FFmpeg: {exc}"
            self._message = self._error
            return self.get_status()

        self._pump_thread = threading.Thread(
            target=self._pump_h264_loop,
            args=(self._ffmpeg_proc,),
            name="windrigo-h264-pump",
            daemon=True,
        )
        self._pump_thread.start()

        profile = QUALITY_PROFILES[route]
        self._status = "streaming"
        self._message = f"Streaming {profile['label']} via {encoder.upper()}"
        self._error = ""
        return self.get_status()

    def _teardown_pipeline_locked(self) -> None:
        self._stop_event.set()
        self._sps_pps_cache = b""

        with self._client_lock:
            if self._client_sock is not None:
                try:
                    self._client_sock.shutdown(socket.SHUT_RDWR)
                except OSError:
                    pass
                try:
                    self._client_sock.close()
                except OSError:
                    pass
                self._client_sock = None

        if self._ffmpeg_proc is not None:
            proc = self._ffmpeg_proc
            self._ffmpeg_proc = None
            try:
                proc.terminate()
                proc.wait(timeout=2.0)
            except Exception:
                try:
                    proc.kill()
                except Exception:
                    pass

        if self._server_sock is not None:
            srv = self._server_sock
            self._server_sock = None
            try:
                srv.close()
            except OSError:
                pass

    def _accept_clients_loop(self) -> None:
        while not self._stop_event.is_set():
            srv = self._server_sock
            if srv is None:
                break
            try:
                conn, _addr = srv.accept()
            except socket.timeout:
                continue
            except OSError:
                break

            threading.Thread(
                target=self._authenticate_and_attach_client,
                args=(conn,),
                name="windrigo-stream-auth",
                daemon=True,
            ).start()

    def _authenticate_and_attach_client(self, conn: socket.socket) -> None:
        try:
            conn.settimeout(5.0)
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            try:
                conn.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 262144)
            except OSError:
                pass

            # Read `AUTH <session_token>\n` handshake (bounded to 256 bytes)
            buf = bytearray()
            while len(buf) < 256:
                ch = conn.recv(1)
                if not ch:
                    conn.close()
                    return
                if ch == b"\n":
                    break
                buf.extend(ch)

            line = buf.decode("utf-8", errors="ignore").strip()
            if not line.startswith("AUTH "):
                conn.sendall(b"ERR UNAUTHORIZED\n")
                conn.close()
                return

            token = line[5:].strip()
            if not self._security.validate_token(token):
                conn.sendall(b"ERR INVALID_TOKEN\n")
                conn.close()
                return

            with self._lock:
                header = f"OK {self._width} {self._height} {self._fps}\n".encode("ascii")
                cached_cfg = self._sps_pps_cache

            conn.sendall(header)
            if cached_cfg:
                conn.sendall(cached_cfg)

            conn.settimeout(2.0)

            with self._client_lock:
                prev = self._client_sock
                self._client_sock = conn
                if prev is not None and prev is not conn:
                    try:
                        prev.close()
                    except OSError:
                        pass
        except OSError:
            try:
                conn.close()
            except OSError:
                pass

    def _extract_sps_pps_if_present(self, data: bytes) -> None:
        """Caches SPS (type 7) and PPS (type 8) NAL units for instant MediaCodec lock."""
        idx = data.find(b"\x00\x00\x00\x01")
        if idx < 0:
            return
        sps = b""
        pps = b""
        pos = idx
        n = len(data)
        while pos < n:
            next_idx = data.find(b"\x00\x00\x00\x01", pos + 4)
            nal_end = next_idx if next_idx != -1 else n
            if pos + 4 < nal_end:
                nal_type = data[pos + 4] & 0x1F
                if nal_type == 7:
                    sps = data[pos:nal_end]
                elif nal_type == 8:
                    pps = data[pos:nal_end]
            if next_idx == -1:
                break
            pos = next_idx
        if sps and pps:
            with self._lock:
                self._sps_pps_cache = sps + pps

    def _pump_h264_loop(self, proc: subprocess.Popen) -> None:
        stdout = proc.stdout
        if stdout is None:
            return
        try:
            while not self._stop_event.is_set():
                chunk = stdout.read(32768)
                if not chunk:
                    break
                if b"\x00\x00\x00\x01" in chunk:
                    self._extract_sps_pps_if_present(chunk)

                with self._client_lock:
                    client = self._client_sock

                if client is None:
                    continue

                try:
                    client.sendall(chunk)
                except OSError:
                    with self._client_lock:
                        if self._client_sock is client:
                            self._client_sock = None
                    try:
                        client.close()
                    except OSError:
                        pass
        finally:
            if not self._stop_event.is_set():
                with self._lock:
                    if self._ffmpeg_proc is proc and self._status == "streaming":
                        self._status = "error"
                        self._error = "FFmpeg capture stopped unexpectedly. Tap Stream to retry."
                        self._message = self._error
