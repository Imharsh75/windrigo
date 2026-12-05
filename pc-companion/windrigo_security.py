"""
Windrigo v2.2 Security & Trust Manager
- User-created reusable Custom Access Key (6-64 chars) stored as salted scrypt hash in auth_config.json
  for direct unlock without QR scanning or first-time PC popup
- Optional fresh cryptographically random 6-digit pairing PIN per launch (rotatable)
- Per-IP timed lockout (5 failures -> 30-second cooldown) with instant manual reset from PC tray
- Persistent `device_token` stored as salted SHA-256 hash in %APPDATA%/Windrigo/trusted_devices.json
  for silent re-authentication when short-lived session tokens expire
- Native first-time Windows PC approval popup ("Allow & Trust" / "Deny") for PIN fallback
- Session token + per-session HMAC-SHA256 UDP key issuance & revocation
- Per-machine self-signed X.509 TLS certificate (CN=WindrigoPC) with no hardcoded keys
- Safe canonical path validation for drives, standard user folders, subfolders, uploads & downloads
"""

from datetime import datetime, timedelta, timezone
import ctypes
import hashlib
import hmac
import ipaddress
import json
import os
import re
import secrets
import socket
import threading
import time
from typing import Any, Dict, List, Optional, Tuple


IS_WINDOWS = (os.name == "nt")

SAFE_FILENAME_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]')
WINDOWS_RESERVED_NAMES = frozenset({
    "CON", "PRN", "AUX", "NUL",
    "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
})


def get_app_data_dir() -> str:
    if IS_WINDOWS:
        base = os.environ.get("APPDATA") or os.path.expanduser("~")
        path = os.path.join(base, "Windrigo")
    else:
        path = os.path.join(os.path.expanduser("~"), ".config", "windrigo")
    os.makedirs(path, exist_ok=True)
    return path


def get_downloads_dir() -> str:
    path = os.path.realpath(os.path.join(os.path.expanduser("~"), "Downloads"))
    os.makedirs(path, exist_ok=True)
    return path


def get_standard_user_folders() -> List[Tuple[str, str]]:
    """Returns O(1) list of standard user folders (Downloads, Desktop, Documents) that exist."""
    home = os.path.expanduser("~")
    candidates = [
        ("Downloads", os.path.join(home, "Downloads")),
        ("Desktop", os.path.join(home, "Desktop")),
        ("Documents", os.path.join(home, "Documents")),
    ]
    result: List[Tuple[str, str]] = []
    for label, raw in candidates:
        real = os.path.realpath(raw)
        if label == "Downloads":
            os.makedirs(real, exist_ok=True)
        if os.path.isdir(real):
            result.append((label, real))
    return result


def get_lan_ip() -> str:
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.connect(("8.8.8.8", 80))
        ip = sock.getsockname()[0]
        sock.close()
        return ip
    except Exception:
        return "127.0.0.1"


def ensure_tls_certificate() -> Tuple[Optional[str], Optional[str]]:
    """
    Generates and persists a unique per-machine self-signed TLS certificate
    with Subject CN=WindrigoPC (matching WindrigoClient's LAN certificate pin).
    Never embeds or reuses a hardcoded private key.
    """
    data_dir = get_app_data_dir()
    cert_path = os.path.join(data_dir, "windrigo_cert.pem")
    key_path = os.path.join(data_dir, "windrigo_key.pem")

    if os.path.isfile(cert_path) and os.path.isfile(key_path):
        return cert_path, key_path

    try:
        from cryptography import x509
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import rsa
        from cryptography.x509.oid import NameOID

        key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        subject = issuer = x509.Name([
            x509.NameAttribute(NameOID.COMMON_NAME, "WindrigoPC"),
            x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Windrigo Local LAN"),
        ])

        now = datetime.now(timezone.utc)
        san_entries = [
            x509.DNSName("localhost"),
            x509.IPAddress(ipaddress.IPv4Address("127.0.0.1")),
        ]
        lan_ip = get_lan_ip()
        try:
            san_entries.append(x509.IPAddress(ipaddress.ip_address(lan_ip)))
        except ValueError:
            pass

        cert = (
            x509.CertificateBuilder()
            .subject_name(subject)
            .issuer_name(issuer)
            .public_key(key.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(now - timedelta(days=1))
            .not_valid_after(now + timedelta(days=3650))
            .add_extension(x509.SubjectAlternativeName(san_entries), critical=False)
            .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
            .sign(key, hashes.SHA256())
        )

        with open(key_path, "wb") as f:
            f.write(
                key.private_bytes(
                    encoding=serialization.Encoding.PEM,
                    format=serialization.PrivateFormat.PKCS8,
                    encryption_algorithm=serialization.NoEncryption(),
                )
            )
        try:
            os.chmod(key_path, 0o600)
        except OSError:
            pass

        with open(cert_path, "wb") as f:
            f.write(cert.public_bytes(serialization.Encoding.PEM))

        return cert_path, key_path
    except Exception:
        return None, None


def sanitize_filename(raw_name: str) -> str:
    base = os.path.basename(raw_name.replace("\\", "/")).strip()
    cleaned = SAFE_FILENAME_RE.sub("_", base).strip(". ")
    stem_upper = os.path.splitext(cleaned)[0].upper()
    if not cleaned or cleaned in (".", "..") or stem_upper in WINDOWS_RESERVED_NAMES:
        cleaned = f"windrigo_file_{int(time.time())}"
    return cleaned[:180]


def _is_raw_or_unsafe_path_input(raw_path: str) -> bool:
    if not raw_path or "\x00" in raw_path:
        return True
    stripped = raw_path.strip()
    # Reject Windows raw device namespaces and UNC network paths
    if stripped.startswith("\\\\") or stripped.startswith("//"):
        return True
    # Reject explicit parent traversal segments ("..") in user-supplied paths
    normalized_parts = re.split(r"[\\/]+", stripped)
    if any(part == ".." for part in normalized_parts):
        return True
    return False


def resolve_safe_directory(raw_path: str) -> Optional[str]:
    """
    Validates and resolves a browsable directory path (mounted drives & user subfolders).
    Rejects null bytes, UNC/device paths, '..' traversal segments, and non-directories.
    """
    if _is_raw_or_unsafe_path_input(raw_path):
        return None
    candidate = os.path.realpath(raw_path.strip())
    if not os.path.isdir(candidate):
        return None
    return candidate


def resolve_safe_file_path(raw_path: str) -> Optional[str]:
    """
    Validates and resolves a regular file path for authenticated download.
    Rejects traversal segments, device namespaces, and non-regular files.
    """
    if _is_raw_or_unsafe_path_input(raw_path):
        return None
    candidate = os.path.realpath(raw_path.strip())
    if not os.path.isfile(candidate):
        return None
    base_upper = os.path.splitext(os.path.basename(candidate))[0].upper()
    if base_upper in WINDOWS_RESERVED_NAMES:
        return None
    return candidate


def resolve_confined_download_path(filename: str) -> Optional[str]:
    """
    Backward-compatible resolver strictly confined inside the user's Downloads directory
    when clients pass ?name=<basename> instead of ?path=<full_path>.
    """
    downloads_root = get_downloads_dir()
    base = os.path.basename(filename.replace("\\", "/"))
    if not base or base != filename or base in (".", ".."):
        return None
    candidate = os.path.realpath(os.path.join(downloads_root, base))
    try:
        if os.path.commonpath([downloads_root, candidate]) != downloads_root:
            return None
    except ValueError:
        return None
    if not os.path.isfile(candidate):
        return None
    return candidate


def allocate_confined_upload_path(raw_name: str, target_dir: Optional[str] = None) -> Tuple[str, str, str]:
    """
    Allocates a unique, non-colliding file path inside the chosen target directory
    (defaulting to PC Downloads if target_dir is empty or invalid).
    Returns (final_full_path, final_display_name, resolved_dir_label).
    """
    if target_dir and target_dir.strip():
        resolved_dir = resolve_safe_directory(target_dir)
        if not resolved_dir:
            raise ValueError("Invalid upload target folder")
    else:
        resolved_dir = get_downloads_dir()

    safe_name = sanitize_filename(raw_name)
    stem, ext = os.path.splitext(safe_name)

    candidate_name = safe_name
    counter = 1
    while True:
        full_path = os.path.realpath(os.path.join(resolved_dir, candidate_name))
        if os.path.commonpath([resolved_dir, full_path]) != resolved_dir:
            raise ValueError("Unsafe upload destination")
        if not os.path.exists(full_path):
            folder_label = os.path.basename(resolved_dir.rstrip("\\/")) or resolved_dir
            return full_path, candidate_name, folder_label
        candidate_name = f"{stem}_({counter}){ext}"
        counter += 1


class SecurityManager:
    """Thread-safe zero-trust auth, persistent device_token trust, 30s timed lockout, and sessions."""

    MAX_FAILED_ATTEMPTS = 5
    LOCKOUT_SECONDS = 30
    APPROVAL_TTL_SECONDS = 60
    MIN_CUSTOM_KEY_LENGTH = 6
    MAX_CUSTOM_KEY_LENGTH = 64

    def __init__(self, udp_port: int = 5444):
        self.udp_port = udp_port
        self._lock = threading.RLock()
        self._pin: str = self._generate_pin()
        data_dir = get_app_data_dir()
        self._trust_file = os.path.join(data_dir, "trusted_devices.json")
        self._auth_config_file = os.path.join(data_dir, "auth_config.json")
        self._trusted_devices: Dict[str, Dict[str, Any]] = self._load_trusted_devices()
        self._auth_config: Dict[str, Any] = self._load_auth_config()

        # token -> {"device_id", "device_name", "udp_session_id", "created_at"}
        self._sessions: Dict[str, Dict[str, Any]] = {}
        # udp_session_id (int) -> {"token", "key_bytes", "last_seq", "device_id"}
        self._udp_sessions: Dict[int, Dict[str, Any]] = {}
        # request_id -> {"device_id", "device_name", "device_secret", "client_ip", "status", "issued_device_token", "expires_at"}
        self._pending_approvals: Dict[str, Dict[str, Any]] = {}
        # client_ip -> {"count": int, "locked_until": float}
        self._rate_limits: Dict[str, Dict[str, Any]] = {}

    @staticmethod
    def _generate_pin() -> str:
        return f"{secrets.randbelow(900000) + 100000:06d}"

    @staticmethod
    def _hash_secret(salt_hex: str, secret: str) -> str:
        return hashlib.sha256(f"{salt_hex}:{secret}".encode("utf-8")).hexdigest()

    @staticmethod
    def _hash_custom_key(salt_hex: str, raw_key: str) -> str:
        """Derives a strong memory-hard scrypt hash for user-created access keys."""
        derived = hashlib.scrypt(
            raw_key.encode("utf-8"),
            salt=bytes.fromhex(salt_hex),
            n=2**14,
            r=8,
            p=1,
            dklen=32,
        )
        return derived.hex()

    def _load_auth_config(self) -> Dict[str, Any]:
        try:
            if os.path.isfile(self._auth_config_file):
                with open(self._auth_config_file, "r", encoding="utf-8") as f:
                    data = json.load(f)
                if isinstance(data, dict):
                    return data
        except Exception:
            pass
        return {}

    def _save_auth_config(self) -> None:
        try:
            tmp = self._auth_config_file + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump(self._auth_config, f, indent=2)
            os.replace(tmp, self._auth_config_file)
        except Exception:
            pass

    def has_custom_key(self) -> bool:
        with self._lock:
            return bool(
                self._auth_config.get("custom_key_salt")
                and self._auth_config.get("custom_key_hash")
            )

    def set_custom_key(self, raw_key: str) -> Tuple[bool, str]:
        """
        Validates and saves a user-created reusable Custom Access Key (6-64 chars)
        as a salted scrypt hash. Immediately invalidates live sessions and clears lockouts.
        """
        cleaned = (raw_key or "").strip()
        if len(cleaned) < self.MIN_CUSTOM_KEY_LENGTH:
            return False, f"Custom key must be at least {self.MIN_CUSTOM_KEY_LENGTH} characters."
        if len(cleaned) > self.MAX_CUSTOM_KEY_LENGTH:
            return False, f"Custom key must be {self.MAX_CUSTOM_KEY_LENGTH} characters or fewer."

        salt_hex = secrets.token_hex(16)
        key_hash = self._hash_custom_key(salt_hex, cleaned)

        with self._lock:
            self._auth_config = {
                "custom_key_salt": salt_hex,
                "custom_key_hash": key_hash,
                "kdf": "scrypt",
                "key_length": len(cleaned),
                "updated_at": int(time.time()),
            }
            self._save_auth_config()
            # Invalidate active sessions so an older key stops working immediately
            self._sessions.clear()
            self._udp_sessions.clear()
            self._rate_limits.clear()
        return True, "Custom Access Key saved! Enter it once in the Windrigo Android app."

    def clear_custom_key(self) -> None:
        """Removes the Custom Access Key and returns to PIN + QR fallback mode."""
        with self._lock:
            self._auth_config = {}
            self._save_auth_config()
            self._sessions.clear()
            self._udp_sessions.clear()

    def verify_custom_key(self, candidate: str) -> bool:
        """Constant-time verification of a candidate passphrase against stored scrypt hash."""
        cleaned = (candidate or "").strip()
        if not cleaned or len(cleaned) > self.MAX_CUSTOM_KEY_LENGTH:
            return False
        with self._lock:
            salt_hex = str(self._auth_config.get("custom_key_salt", ""))
            expected_hash = str(self._auth_config.get("custom_key_hash", ""))
        if not salt_hex or not expected_hash:
            return False
        try:
            computed = self._hash_custom_key(salt_hex, cleaned)
            return hmac.compare_digest(computed, expected_hash)
        except Exception:
            return False

    @property
    def current_pin(self) -> str:
        with self._lock:
            return self._pin

    def rotate_pin(self) -> str:
        with self._lock:
            self._pin = self._generate_pin()
            return self._pin

    def reset_lockout_and_rotate_pin(self) -> str:
        """Instantly clears all active IP lockouts and issues a fresh 6-digit PIN."""
        with self._lock:
            self._rate_limits.clear()
            self._pin = self._generate_pin()
            return self._pin

    def get_active_lockout_remaining(self) -> int:
        """Returns the maximum remaining lockout seconds across any locked IP, or 0 if clear."""
        with self._lock:
            now = time.time()
            max_rem = 0
            expired_ips = []
            for ip, entry in self._rate_limits.items():
                rem = int(entry.get("locked_until", 0.0) - now)
                if rem > 0:
                    if rem > max_rem:
                        max_rem = rem
                elif entry.get("locked_until", 0.0) > 0:
                    expired_ips.append(ip)
            for ip in expired_ips:
                self._rate_limits.pop(ip, None)
            return max_rem

    def trusted_device_count(self) -> int:
        with self._lock:
            return len(self._trusted_devices)

    def active_session_count(self) -> int:
        with self._lock:
            return len(self._sessions)

    def revoke_all_devices(self) -> None:
        with self._lock:
            self._trusted_devices.clear()
            self._sessions.clear()
            self._udp_sessions.clear()
            self._pending_approvals.clear()
            self._save_trusted_devices()

    def _load_trusted_devices(self) -> Dict[str, Dict[str, Any]]:
        try:
            if os.path.isfile(self._trust_file):
                with open(self._trust_file, "r", encoding="utf-8") as f:
                    data = json.load(f)
                if isinstance(data, dict):
                    return data
        except Exception:
            pass
        return {}

    def _save_trusted_devices(self) -> None:
        try:
            tmp = self._trust_file + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump(self._trusted_devices, f, indent=2)
            os.replace(tmp, self._trust_file)
        except Exception:
            pass

    def _check_lockout(self, client_ip: str) -> int:
        entry = self._rate_limits.get(client_ip)
        if not entry:
            return 0
        remaining = int(entry.get("locked_until", 0.0) - time.time())
        if remaining > 0:
            return remaining
        if entry.get("locked_until", 0.0) > 0:
            self._rate_limits.pop(client_ip, None)
        return 0

    def _record_failure(self, client_ip: str) -> int:
        now = time.time()
        entry = self._rate_limits.get(client_ip) or {"count": 0, "locked_until": 0.0}
        if entry["locked_until"] > 0 and now >= entry["locked_until"]:
            entry = {"count": 0, "locked_until": 0.0}
        entry["count"] += 1
        if entry["count"] >= self.MAX_FAILED_ATTEMPTS:
            entry["locked_until"] = now + self.LOCKOUT_SECONDS
            entry["count"] = 0
            self._rate_limits[client_ip] = entry
            return self.LOCKOUT_SECONDS
        self._rate_limits[client_ip] = entry
        return 0

    def _clear_failures(self, client_ip: str) -> None:
        self._rate_limits.pop(client_ip, None)

    def _verify_trusted_credentials(
        self,
        device_id: str,
        device_token: str,
        device_secret: str,
    ) -> Tuple[bool, Optional[str]]:
        """
        Verifies a returning trusted device via persistent `device_token` (preferred)
        or legacy `device_secret`. Returns (is_trusted, newly_issued_device_token_if_upgraded).
        """
        if not device_id:
            return False, None
        record = self._trusted_devices.get(device_id)
        if not record:
            return False, None

        # 1. Preferred: verify server-issued persistent device_token
        token_salt = str(record.get("token_salt", ""))
        token_hash = str(record.get("token_hash", ""))
        if device_token and token_salt and token_hash:
            if hmac.compare_digest(self._hash_secret(token_salt, device_token), token_hash):
                record["last_seen_at"] = int(time.time())
                return True, None

        # 2. Backward-compatible: verify legacy device_secret and upgrade to device_token
        salt = str(record.get("salt", ""))
        expected = str(record.get("secret_hash", ""))
        if device_secret and salt and expected:
            if hmac.compare_digest(self._hash_secret(salt, device_secret), expected):
                new_token = secrets.token_urlsafe(36)
                new_tsalt = secrets.token_hex(16)
                record["token_salt"] = new_tsalt
                record["token_hash"] = self._hash_secret(new_tsalt, new_token)
                record["last_seen_at"] = int(time.time())
                self._save_trusted_devices()
                return True, new_token

        return False, None

    def _trust_device(self, device_id: str, device_name: str, device_secret: str) -> str:
        """Persists a trusted device with a freshly generated high-entropy `device_token`."""
        device_token = secrets.token_urlsafe(36)
        token_salt = secrets.token_hex(16)
        secret_salt = secrets.token_hex(16)
        now_ts = int(time.time())

        self._trusted_devices[device_id] = {
            "name": (device_name or "Android Phone")[:48],
            "salt": secret_salt,
            "secret_hash": self._hash_secret(secret_salt, device_secret) if device_secret else "",
            "token_salt": token_salt,
            "token_hash": self._hash_secret(token_salt, device_token),
            "paired_at": now_ts,
            "last_seen_at": now_ts,
        }
        self._save_trusted_devices()
        return device_token

    def _issue_session_payload(
        self,
        device_id: str,
        device_name: str,
        device_token: Optional[str] = None,
    ) -> Dict[str, Any]:
        token = secrets.token_urlsafe(32)
        udp_key_bytes = secrets.token_bytes(32)
        udp_session_id = secrets.randbelow(0x7FFFFFFE) + 1
        while udp_session_id in self._udp_sessions:
            udp_session_id = secrets.randbelow(0x7FFFFFFE) + 1

        self._sessions[token] = {
            "device_id": device_id,
            "device_name": device_name,
            "udp_session_id": udp_session_id,
            "created_at": time.time(),
        }
        self._udp_sessions[udp_session_id] = {
            "token": token,
            "key_bytes": udp_key_bytes,
            "last_seq": 0,
            "device_id": device_id,
        }
        payload: Dict[str, Any] = {
            "status": "ok",
            "token": token,
            "udp_port": self.udp_port,
            "udp_session_id": udp_session_id,
            "udp_key": udp_key_bytes.hex(),
        }
        if device_token:
            payload["device_token"] = device_token
        return payload

    def authenticate(
        self,
        pin: str,
        device_id: str,
        device_name: str,
        device_secret: str,
        client_ip: str,
        device_token: str = "",
        access_key: str = "",
    ) -> Tuple[int, Dict[str, Any]]:
        """
        Handles POST /auth:
        1. Enforces per-IP 30-second timed lockout (429)
        2. Grants instant silent session to trusted devices presenting valid `device_token` (or legacy secret)
        3. Direct Custom Access Key unlock: if a Custom Key is configured and matches `access_key`
           (or `pin` fallback), trusts the phone immediately and returns 200 OK + persistent `device_token`
           with no QR scanning and no desktop popup!
        4. Optional 6-digit PIN fallback: validates current PIN in constant time and prompts PC approval (202)
        """
        with self._lock:
            locked_sec = self._check_lockout(client_ip)
            if locked_sec > 0:
                return 429, {
                    "status": "locked_out",
                    "retry_after": locked_sec,
                    "error": f"Too many wrong attempts. Retry in {locked_sec}s or reset from PC tray.",
                }

            clean_device_id = (device_id or "").strip()[:64]
            clean_device_name = (device_name or "Android Phone").strip()[:48]
            clean_secret = (device_secret or "").strip()[:128]
            clean_token = (device_token or "").strip()[:128]
            clean_pin = (pin or "").strip()
            clean_key = (access_key or "").strip()

            # 1. Trusted phone silently re-authenticates without QR/PIN/Key
            trusted, upgraded_token = self._verify_trusted_credentials(
                clean_device_id, clean_token, clean_secret
            )
            if trusted:
                self._clear_failures(client_ip)
                return 200, self._issue_session_payload(
                    clean_device_id, clean_device_name, device_token=upgraded_token
                )

            # 2. Direct Custom Access Key unlock (skips QR and first-time PC approval popup)
            key_configured = self.has_custom_key()
            candidate_key = clean_key or (clean_pin if key_configured else "")
            if key_configured and candidate_key and self.verify_custom_key(candidate_key):
                self._clear_failures(client_ip)
                effective_dev_id = clean_device_id or f"key-{secrets.token_hex(6)}"
                issued_device_token = self._trust_device(
                    effective_dev_id, clean_device_name, clean_secret
                )
                payload = self._issue_session_payload(
                    effective_dev_id,
                    clean_device_name,
                    device_token=issued_device_token,
                )
                payload["auth_method"] = "custom_key"
                return 200, payload

            # 3. Silent re-auth attempt without credentials whose device_token was revoked/unknown
            if not clean_pin and not clean_key and clean_token:
                lock_after = self._record_failure(client_ip)
                if lock_after > 0:
                    return 429, {
                        "status": "locked_out",
                        "retry_after": lock_after,
                        "error": f"Too many invalid attempts. Retry in {lock_after}s or reset from PC tray.",
                    }
                return 401, {
                    "status": "revoked",
                    "error": (
                        "Trusted pairing was revoked on PC. Enter your Custom Access Key or 6-digit PIN."
                        if key_configured
                        else "Trusted pairing was revoked on PC. Scan QR or enter the 6-digit PIN."
                    ),
                }

            # 4. If user submitted Custom Key mode but no custom key is configured on PC yet
            if clean_key and not key_configured:
                return 401, {
                    "status": "no_custom_key",
                    "error": "No Custom Key is set on this PC yet. Open Windrigo in your PC tray to create one, or switch to 6-Digit PIN.",
                }

            # 5. Optional 6-digit PIN fallback -> validates current random PIN + PC approval popup
            if not clean_pin or not hmac.compare_digest(clean_pin, self._pin):
                lock_after = self._record_failure(client_ip)
                if lock_after > 0:
                    return 429, {
                        "status": "locked_out",
                        "retry_after": lock_after,
                        "error": f"Too many wrong attempts. Retry in {lock_after}s or reset from PC tray.",
                    }
                if clean_key:
                    return 401, {
                        "status": "error",
                        "error": "Incorrect Custom Access Key. Double-check your key or update it from your PC tray.",
                    }
                return 401, {
                    "status": "error",
                    "error": (
                        "Incorrect key or 6-digit PIN. Enter your Custom Access Key or open your PC tray."
                        if key_configured
                        else "Incorrect 6-digit PIN. Open 'Show Access Key & QR Window' in your PC system tray."
                    ),
                }

            self._clear_failures(client_ip)

            # First-time untrusted phone via PIN -> create pending approval request & prompt user on PC
            request_id = secrets.token_urlsafe(18)
            self._pending_approvals[request_id] = {
                "device_id": clean_device_id or f"anon-{request_id[:8]}",
                "device_name": clean_device_name,
                "device_secret": clean_secret,
                "client_ip": client_ip,
                "status": "pending",
                "issued_device_token": None,
                "expires_at": time.time() + self.APPROVAL_TTL_SECONDS,
            }

        threading.Thread(
            target=self._prompt_pc_approval,
            args=(request_id, clean_device_name, client_ip),
            daemon=True,
        ).start()

        return 202, {
            "status": "pending_approval",
            "request_id": request_id,
        }

    def _prompt_pc_approval(self, request_id: str, device_name: str, client_ip: str) -> None:
        approved = False
        prompt_text = (
            f"A new device is requesting remote access to your PC:\n\n"
            f"Device: {device_name}\n"
            f"Local IP: {client_ip}\n\n"
            f"Click YES to Allow & Trust this device, or NO to block it."
        )
        title = "Windrigo — Approve New Phone?"

        if IS_WINDOWS:
            try:
                MB_YESNO = 0x00000004
                MB_ICONQUESTION = 0x00000020
                MB_TOPMOST = 0x00040000
                MB_SETFOREGROUND = 0x00010000
                IDYES = 6
                res = ctypes.windll.user32.MessageBoxW(
                    None,
                    prompt_text,
                    title,
                    MB_YESNO | MB_ICONQUESTION | MB_TOPMOST | MB_SETFOREGROUND,
                )
                approved = (res == IDYES)
            except Exception:
                approved = False
        else:
            try:
                import tkinter as tk
                from tkinter import messagebox

                root = tk.Tk()
                root.withdraw()
                root.attributes("-topmost", True)
                approved = bool(messagebox.askyesno(title, prompt_text))
                root.destroy()
            except Exception:
                approved = False

        with self._lock:
            req = self._pending_approvals.get(request_id)
            if not req or time.time() > req["expires_at"]:
                self._pending_approvals.pop(request_id, None)
                return
            if approved:
                req["status"] = "approved"
                req["issued_device_token"] = self._trust_device(
                    req["device_id"], req["device_name"], req["device_secret"]
                )
            else:
                req["status"] = "denied"

    def poll_approval(
        self,
        request_id: str,
        device_id: str,
        device_secret: str,
    ) -> Tuple[int, Dict[str, Any]]:
        with self._lock:
            self._prune_expired_approvals()
            req = self._pending_approvals.get(request_id)
            if not req:
                return 403, {
                    "status": "denied",
                    "error": "Approval request expired or not found.",
                }
            if req["device_id"] != (device_id or "").strip()[:64]:
                return 403, {"status": "denied", "error": "Device identity mismatch."}
            if req["device_secret"] and not hmac.compare_digest(
                req["device_secret"], (device_secret or "").strip()[:128]
            ):
                return 403, {"status": "denied", "error": "Device secret mismatch."}

            status = req["status"]
            if status == "pending":
                return 202, {"status": "pending_approval", "request_id": request_id}

            self._pending_approvals.pop(request_id, None)
            if status == "approved":
                return 200, self._issue_session_payload(
                    req["device_id"],
                    req["device_name"],
                    device_token=req.get("issued_device_token"),
                )
            return 403, {
                "status": "denied",
                "error": "Connection request was denied on your PC.",
            }

    def _prune_expired_approvals(self) -> None:
        now = time.time()
        expired = [k for k, v in self._pending_approvals.items() if now > v["expires_at"]]
        for k in expired:
            self._pending_approvals.pop(k, None)

    def validate_token(self, token: Optional[str]) -> bool:
        if not token:
            return False
        with self._lock:
            return token in self._sessions

    def invalidate_token(self, token: Optional[str]) -> None:
        if not token:
            return
        with self._lock:
            sess = self._sessions.pop(token, None)
            if sess:
                self._udp_sessions.pop(sess["udp_session_id"], None)

    def verify_and_advance_udp(
        self,
        session_id: int,
        seq: int,
        header_bytes: bytes,
        tag_bytes: bytes,
        allow_same_seq: bool = False,
    ) -> Optional[bytes]:
        with self._lock:
            sess = self._udp_sessions.get(session_id)
            if not sess:
                return None
            key_bytes = sess["key_bytes"]
            expected_tag = hmac.new(key_bytes, header_bytes, hashlib.sha256).digest()[:8]
            if not hmac.compare_digest(tag_bytes, expected_tag):
                return None
            if not allow_same_seq:
                if seq <= sess["last_seq"]:
                    return None
                sess["last_seq"] = seq
            return key_bytes
