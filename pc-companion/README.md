# Windrigo PC Companion v2.1 (Windows Tray `.exe`)

Standalone Windows receiver for the **Windrigo** Android app. Once compiled to `WindrigoPC.exe`, end users simply double-click it — no Python installation, terminal windows, or manual firewall setup required.

## What It Includes
- **Zero-Trust Local Wi-Fi Pairing & Silent Auto-Reconnect**: Fresh random 6-digit PIN on launch, scannable QR window, 30-second per-IP brute-force cooldown (with instant tray reset), a native Windows first-time **Allow & Trust** confirmation dialog, and a salted persistent `device_token` stored in `trusted_devices.json` so trusted phones silently re-authenticate on session expiry.
- **Zero-Lag Binary UDP Trackpad (`UDP :5444`)**: 32-byte HMAC-SHA256 authenticated binary packets with monotonic sequence numbers and automatic RFC-6455 WebSocket fallback (`HTTPS :5443`).
- **Fast Local Wi-Fi File Transfer**: Instant non-recursive browsing of top-level drives and standard user folders (`Downloads`, `Desktop`, `Documents`) with single-level subfolder navigation, 1-tap downloads, and contextual chunked uploads saved into the currently open folder (defaulting to `Downloads`).
- **Resilient System Tray App**: Closing the Pairing QR & PIN window hides it cleanly to the Windows System Tray without stopping the server. Tray menu includes *Show QR & PIN Window*, *Reset Lockout & Generate New PIN*, *Revoke All Trusted Phones*, *Open Downloads Folder*, and *Start with Windows*.
- **First-Launch Firewall Auto-Setup**: Automatically opens private-network Windows Defender Firewall rules for TCP `5443`, TCP `5000`, and UDP `5444`.

## Build Single-File `WindrigoPC.exe` (Windows)
1. Double-click `build_windows_exe.bat` (or run `pyinstaller --clean WindrigoPC.spec` after `pip install -r requirements.txt`).
2. Distribute or double-click `dist\WindrigoPC.exe` on any Windows 10/11 PC.
