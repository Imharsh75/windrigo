# Windrigo PC Companion v2.2 (Windows Tray `.exe`)

Standalone Windows receiver for the **Windrigo** Android app. Once compiled to `WindrigoPC.exe`, end users simply double-click it — no Python installation, terminal windows, or manual firewall setup required.

## What It Includes
- **Custom Access Key (Skip QR Scanning):** Set your own reusable 6–64 character passphrase in the PC window or System Tray (`Set / Change Custom Key`). Stored securely as a salted `scrypt` hash in `auth_config.json`, unlocks directly on Android without QR scanning or desktop popups, and automatically trusts your phone for 1-tap & automatic reconnect.
- **Optional QR & 6-Digit PIN Fallback:** Fresh random 6-digit PIN + scannable QR code remain available anytime alongside 30-second per-IP brute-force cooldown (with instant tray reset) and persistent `device_token` silent re-authentication.
- **Zero-Lag Binary UDP Trackpad (`UDP :5444`):** 32-byte HMAC-SHA256 authenticated binary packets with monotonic sequence numbers and automatic RFC-6455 WebSocket fallback (`HTTPS :5443`).
- **Fast Local Wi-Fi File Transfer:** Instant non-recursive browsing of top-level drives and standard user folders (`Downloads`, `Desktop`, `Documents`) with single-level subfolder navigation, 1-tap downloads, and contextual chunked uploads saved into the currently open folder (defaulting to `Downloads`).
- **Resilient System Tray App:** Closing the window hides it cleanly to the Windows System Tray without stopping the server. Tray menu includes *Show Access Key & QR Window*, *Set / Change Custom Key*, *Reset Lockout & Generate New PIN*, *Revoke All Trusted Phones*, *Open Downloads Folder*, and *Start with Windows*.
- **First-Launch Firewall Auto-Setup:** Automatically opens private-network Windows Defender Firewall rules for TCP `5443`, TCP `5000`, and UDP `5444`.

## Build Single-File `WindrigoPC.exe` (Windows)
1. Double-click `build_windows_exe.bat` (or run `pyinstaller --clean WindrigoPC.spec` after `pip install -r requirements.txt`).
2. Distribute or double-click `dist\WindrigoPC.exe` on any Windows 10/11 PC.
