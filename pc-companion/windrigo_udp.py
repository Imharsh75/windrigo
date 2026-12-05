"""
Windrigo v2 Authenticated Binary UDP Trackpad Server
Wire format (32 bytes, Big-Endian: '!2sBBIIffhH8s'):
  [0..1]   magic        = b'WG'
  [2]      type         = 1:MOVE, 2:SCROLL, 3:BUTTON, 4:PING, 5:PONG
  [3]      flags        = button code (1:left, 2:right, 3:double, 4:drag_toggle, 5:zoom_in, 6:zoom_out)
  [4..7]   session_id   = uint32 issued by /auth
  [8..11]  seq          = uint32 strictly monotonic sequence number
  [12..15] dx           = float32
  [16..19] dy           = float32
  [20..21] scroll       = int16
  [22..23] reserved     = uint16 (0)
  [24..31] hmac_tag     = HMAC-SHA256(udp_key, bytes[0..23])[:8]
"""

import hashlib
import hmac
import math
import socket
import struct
import threading
from typing import Callable, Optional

from windrigo_security import SecurityManager


PACKET_STRUCT = struct.Struct("!2sBBIIffhH8s")
HEADER_STRUCT = struct.Struct("!2sBBIIffhH")
PACKET_SIZE = 32
MAGIC = b"WG"

TYPE_MOVE = 1
TYPE_SCROLL = 2
TYPE_BUTTON = 3
TYPE_PING = 4
TYPE_PONG = 5

BUTTON_MAP = {
    1: "left_click",
    2: "right_click",
    3: "double_click",
    4: "drag_toggle",
    5: "zoom_in",
    6: "zoom_out",
}


class UdpTrackpadServer:
    """Dedicated background UDP socket listener for zero-lag cursor/scroll/click streaming."""

    def __init__(
        self,
        security: SecurityManager,
        on_move: Callable[[float, float], None],
        on_scroll: Callable[[int], None],
        on_command: Callable[[str], None],
        port: int = 5444,
    ):
        self.security = security
        self.on_move = on_move
        self.on_scroll = on_scroll
        self.on_command = on_command
        self.port = port

        self._stop_event = threading.Event()
        self._sock: Optional[socket.socket] = None
        self._thread: Optional[threading.Thread] = None

    def start(self) -> bool:
        if self._thread and self._thread.is_alive():
            return True
        self._stop_event.clear()
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            try:
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 262144)
            except OSError:
                pass
            sock.bind(("0.0.0.0", self.port))
            sock.settimeout(0.5)
            self._sock = sock
        except OSError:
            return False

        self._thread = threading.Thread(target=self._serve_loop, name="windrigo-udp-rx", daemon=True)
        self._thread.start()
        return True

    def stop(self) -> None:
        self._stop_event.set()
        if self._sock:
            try:
                self._sock.close()
            except OSError:
                pass
            self._sock = None

    def _serve_loop(self) -> None:
        sock = self._sock
        if not sock:
            return

        while not self._stop_event.is_set():
            try:
                data, addr = sock.recvfrom(128)
            except socket.timeout:
                continue
            except OSError:
                break

            if len(data) != PACKET_SIZE:
                continue

            magic, pkt_type, flags, session_id, seq, dx, dy, scroll, _res, tag = PACKET_STRUCT.unpack(data)
            if magic != MAGIC:
                continue

            is_ping = (pkt_type == TYPE_PING)
            key_bytes = self.security.verify_and_advance_udp(
                session_id=session_id,
                seq=seq,
                header_bytes=data[:24],
                tag_bytes=tag,
                allow_same_seq=is_ping,
            )
            if key_bytes is None:
                continue

            if is_ping:
                self._send_pong(sock, addr, session_id, seq, key_bytes)
            elif pkt_type == TYPE_MOVE:
                if math.isfinite(dx) and math.isfinite(dy):
                    clamped_dx = max(-600.0, min(600.0, dx))
                    clamped_dy = max(-600.0, min(600.0, dy))
                    self.on_move(clamped_dx, clamped_dy)
            elif pkt_type == TYPE_SCROLL:
                if scroll != 0:
                    self.on_scroll(int(scroll))
            elif pkt_type == TYPE_BUTTON:
                cmd = BUTTON_MAP.get(flags)
                if cmd:
                    self.on_command(cmd)

    @staticmethod
    def _send_pong(
        sock: socket.socket,
        addr,
        session_id: int,
        seq: int,
        key_bytes: bytes,
    ) -> None:
        header = HEADER_STRUCT.pack(MAGIC, TYPE_PONG, 0, session_id, seq, 0.0, 0.0, 0, 0)
        tag = hmac.new(key_bytes, header, hashlib.sha256).digest()[:8]
        try:
            sock.sendto(header + tag, addr)
        except OSError:
            pass
