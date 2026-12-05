# Windrigo — Native Android PC Remote Control App

Windrigo converts your Python-powered wireless PC remote into a fast, native Android companion app with effortless phone-to-PC pairing and full protocol compatibility with your existing `final_windrigo.py` server. It combines 1-tap Wi-Fi auto-discovery, QR code scanning, and saved PC profiles with the full Windrigo control suite—120Hz WebSocket trackpad, live screen mirror, hands-free call deck, laptop notifications, native voice commander, quick launch hub, live clipboard sync, and PC power controls.

---

## User Review & Critical Decisions

> [!IMPORTANT]
> Your confirmed preferences from our setup questions are locked into this plan, alongside a critical compatibility upgrade so the Android app speaks your exact `final_windrigo.py` API without requiring changes to your Python server.

- **Confirmed — Connection Flow**: Automatic local Wi-Fi network scanning + in-app QR code scanner (compatible with your PC's `/welcome` QR screen) + saved PC profiles with optional remembered PIN and 1-tap auto-reconnect.
- **Confirmed — Feature Scope**: Full Windrigo suite—Remote Hub (120Hz Trackpad, Live Screen, Keyboard/Dictation, Media/Volume/Brightness/Shortcuts), Calls & Alerts (Hands-Free Call Deck, Live Phone Mic to PC, Windows Notifications Mirror), and AI & Apps (Smart Voice Commander, Quick Launch Hub, Bidirectional Clipboard Sync, PC Power Controls).
- **Confirmed — Visual Aesthetic**: Signature **Titanium Dark & Champagne Gold** palette (`#1A1E29` obsidian-gunmetal gradients, `#E5D0B1` champagne gold accents, brushed metallic borders, custom Wind-Crest emblem, and Space Grotesk + Inter typography).
- **Confirmed — Smart Voice Commander**: Native Android speech recognition (`SpeechRecognizer` / `RecognizerIntent` with automatic PC microphone fallback) routed directly to your Windrigo PC server's bilingual English/Hinglish command engine.
- **Critical Protocol Fix (Recommended Default)**: Full alignment with `final_windrigo.py`'s exact endpoints (`/auth`, `/cmd`, `/power`, `/toggle_screen`, `/sync_state` telemetry envelope, `/launch` shortcut keys, plain-text `ok` responses, and `drag_toggle`) plus automatic HTTPS `:5443` ↔ HTTP `:5000` negotiation using your server's embedded `NexusPCRemote` certificate.

---

## 1. Overview & Core Concept

- **What It Does**: Turns any Android phone or tablet into a zero-lag wireless remote and continuity bridge for your Windows PC running Windrigo. Instead of opening a mobile browser, dismissing self-signed HTTPS warnings, typing IP addresses, and re-entering a PIN each session, the app discovers your PC on Wi-Fi automatically (or pairs via QR scan) and reconnects in a single tap.
- **Target Audience / Persona**: Windows PC users who control media, presentations, desktop apps, calls, notifications, and clipboard text from across the room or desk using their Android phone.
- **Key Value**: Eliminates connection friction while upgrading responsiveness and ergonomics with native multi-touch gestures, tactile haptic feedback, native Android voice dictation, direct Android clipboard access, and clean hardware-grade controls.

---

## 2. User Experience & Visual Design

### Key User Flows

1. **Effortless Pairing & Launch Flow (Connect Hub)**
   - **Returning User (1-Tap / Auto-Reconnect)**: On launch, if a saved PC has *Auto-Reconnect* enabled with a remembered PIN, Windrigo silently authenticates and lands directly in the Remote Hub. Otherwise, saved PC cards appear at the top for 1-tap unlock.
   - **Auto Wi-Fi Discovery**: A live "Nearby PCs on Wi-Fi" radar automatically scans the phone's active Wi-Fi subnet for running Windrigo servers (probing both HTTPS `:5443` and HTTP `:5000` and verifying the Windrigo `/welcome` signature). Discovered PCs appear immediately as tappable titanium cards showing IP and transport status.
   - **QR Code Pairing**: Tapping **Scan PC QR** opens a sleek full-screen viewfinder with Champagne Gold corner reticles. Pointing it at the QR code on the PC's `/welcome` page extracts the URL, protocol, and port automatically and pre-fills the unlock card.
   - **Manual Fallback & PIN Unlock**: An expandable manual IP/port option remains available for custom networks. Entering the 4-digit PIN (default `1234`) with an optional **Remember PIN** switch authenticates over `/auth`, saves the PC profile, and transitions smoothly into the Remote Hub.

2. **Remote Hub Flow (Primary Screen)**
   - **Top Brand & Status Strip**: Wind-Crest emblem, live connection indicator dot (Emerald for active 120Hz WebSocket, Amber while reconnecting), PC profile quick-switcher / Lock button, and **Show Screen** toggle.
   - **Live Telemetry Bar**: Real-time PC CPU %, RAM %, and Battery gauge with charging indicator.
   - **120Hz WebSocket Trackpad & Live Screen**: Full-width tactile dot-grid surface with gold corner reticles and radial finger glow. Supports 1-finger glide with velocity acceleration, 1-finger tap (left click), rapid double-tap (double click), 2-finger tap (right click), 2-finger vertical drag (smooth scroll), and 2-finger pinch (PC + preview zoom). When **Show Screen** is enabled, the live MJPEG PC feed renders directly on the pad, with a button to expand into a dedicated full-screen landscape/zoom view.
   - **Voice & Keyboard Capsule**: Speak via native Android mic (or fallback PC mic) or type directly to PC with instant Backspace and Send/Enter actions, plus an **Auto-Type** switch that brings up the keyboard automatically after tapping a field on the PC.
   - **Unified Gunmetal Control Deck**: Mouse split bar (Left, Double, Drag Lock, Right), side-by-side PC Volume and Brightness gold sliders, and a 4×3 shortcut matrix (Play/Pause, Mute, Fullscreen, Esc, Prev/Next Slide, Slide F5, Alt+Tab, Desktop, Copy, Paste, Alt+F4).

3. **Calls & Alerts Flow**
   - **Hands-Free Call Deck**: Car-console style caller readout that shifts to a pulsing gold border on incoming calls (with vibration and ring tone) and emerald when connected. Includes Answer, Reject/End, Mic Mute, Speaker Boost, **Talk via Phone Mic** (live 16kHz PCM audio streaming from Android mic to PC speakers), Audio-to-Phone routing, Demo Ring, Phone Link launch, and a Quick Dialer.
   - **Windows Notification Mirror**: Live list of PC toast alerts with app badge, timestamp, and body text. Incoming notifications also pop an animated sliding Champagne Gold toast banner at the top of any tab and light up the unread indicator dot.

4. **AI & Apps Flow**
   - **Native Voice & Smart Commander**: Tap the microphone to dictate commands in English or Hinglish using Android's native speech recognizer, or tap quick chips (*Spotify Gym*, *Boost RAM*, *Search Google*, *Screenshot*). Results display the detected intent and PC reply in a gold-accented readout.
   - **Quick Launch Hub**: 3×3 grid for YouTube, YT Music, WhatsApp, Gmail, GitHub, Google, VS Code, Files, and Notepad, plus a custom URL / Google Search bar.
   - **Bidirectional Clipboard Sync**: View live PC clipboard text, paste from Android clipboard and push to PC in one tap, copy PC text to Android clipboard, or clear.
   - **PC Power Controls**: Power Off, Restart, Sleep, Lock Screen, and Cancel Scheduled Shutdown—with a safety confirmation dialog before triggering Power Off or Restart.

### Visual Identity & Theme

- **Aesthetic Direction**: *Luxury Titanium Instrument* — dark, tactile hardware aesthetic modeled after precision studio controllers and luxury automotive decks, preserving the exact identity of the Windrigo web app while refining spacing, elevation, and touch precision for native Android.
- **Color Palette & Semantic Tokens**:
  - *Canvas Background*: Deep Obsidian vertical gradient (`#1A1E29` → `#0F1218`) and Recessed Wells (`#12151C`, `#15181F`).
  - *Elevated Surfaces*: Brushed Gunmetal cards (`#2B2F3A` → `#1B1E26`) framed by crisp metallic borders (`rgba(255,255,255,0.18)` and `rgba(255,255,255,0.09)`).
  - *Primary Accent*: Champagne Gold (`#E5D0B1`) with warm glow tint (`rgba(229,208,177,0.16)`) for active controls, sliders, reticles, and primary CTAs.
  - *Status & Semantic Colors*: Live WebSocket Green (`#4ADE80`), Call Answer Emerald (`#10B981`), Reconnecting Amber (`#FBBF24`), Destructive/End-Call Crimson (`#FCA5A5` on `#2E1418`).
- **Typography & Hierarchy**:
  - *Display & Headings*: **Space Grotesk** (geometric, sharp tracking for brand wordmark, numeric telemetry readouts, and section headers).
  - *Body & Controls*: **Inter** (crisp legibility at compact button densities and notification bodies, scaled cleanly in `sp`).
- **Component Styling & Adaptive Layout**:
  - Material 3 components styled with custom metallic gradients, minimum `48dp` touch targets, edge-to-edge system bar handling (`statusBarsPadding`, `navigationBarsPadding`, `imePadding`), and adaptive layouts—single-column vertical flow on phones (`Compact`) transitioning to a side Navigation Rail and spacious centered/two-pane workspace on tablets and foldables (`Medium`/`Expanded`).

### Interactive Feedback & Motion

- **Haptic Precision**: Subtle Android haptic ticks on trackpad taps, 2-finger right-click, drag-lock toggle, and power confirmations.
- **Responsive Micro-Animations**: Spring-animated tab indicators, gold border pulse on trackpad clicks and incoming calls, radar sweep animation during Wi-Fi PC discovery, sliding notification toast overlays, and smooth crossfades between Connection Hub and Remote Workspace.
- **Resilient Error & Empty States**: Clear inline guidance when Wi-Fi is off, no PCs are found on the subnet (with a 1-tap rescan + quick setup checklist), permissions are denied (Camera for QR or Mic for voice), or a PC session expires.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1 — Zero-Change Compatibility with Existing `final_windrigo.py` Server**
  - *Chosen Approach*: Keep 100% compatibility with the user's current Python server by fixing every endpoint/payload contract (`/auth`, `/cmd`, `/power`, `/toggle_screen`, `/sync_state` telemetry envelope, `/launch` keys, and plain-text `ok` responses) and discovering PCs via fast local-subnet HTTP/HTTPS `/welcome` signature probing + parsing the existing `/welcome` QR code.
  - *Why*: The user can run their existing `final_windrigo.py` script immediately without installing extra Python packages (like `zeroconf`) or editing server code.
  - *Alternatives Considered*: Adding mDNS/UDP broadcast discovery requiring a rewritten Python backend; passed over so the app works out-of-the-box with the attached server.

- **Decision 2 — Smart Protocol Negotiation & Pinned Local TLS**
  - *Chosen Approach*: Automatically attempt HTTPS (`:5443`) verified against Windrigo's embedded `NexusPCRemote` certificate on private LAN IPs, with automatic fallback to HTTP (`:5000`) if `:5443` is unavailable.
  - *Why*: Eliminates the browser's "Your connection is not private → Advanced → Proceed" friction and removes manual HTTP/HTTPS guesswork for end users while keeping LAN traffic encrypted whenever possible.
  - *Alternatives Considered*: Trusting all certificates globally (insecure) or forcing manual HTTP-only setup (unnecessary friction).

- **Decision 3 — Pure-Kotlin/Java QR Decoding (CameraX + ZXing Core)**
  - *Chosen Approach*: Pair AndroidX CameraX preview/analysis with lightweight `zxing-core` QR decoding directly on-device.
  - *Why*: Fast, offline, works on every Android device regardless of Google Play Services availability, and keeps APK size small while scanning the `/welcome` QR code instantaneously.
  - *Alternatives Considered*: Full ML Kit bundled barcode models (larger APK footprint) or external scanner intents (breaks seamless in-app UX).

- **Decision 4 — Local Profile Persistence via Preferences DataStore**
  - *Chosen Approach*: Store saved PC profiles (nickname, host IP, preferred protocol, optional remembered PIN, last-used timestamp, auto-reconnect preference) and trackpad preferences (sensitivity, auto-type, haptics) locally in Android Preferences DataStore.
  - *Why*: LAN PC addresses and session settings are strictly local-network device preferences—storing them locally enables instant launch without forcing a cloud login gate.
  - *Alternatives Considered*: Cloud database (unnecessary login barrier for a local Wi-Fi remote) or Room SQLite (overkill for a small list of saved PC profiles).

- **Decision 5 — Modular Screen Architecture**
  - *Chosen Approach*: Split the UI cleanly into dedicated feature screens and components (Connect Hub, QR Scanner Sheet, Remote Hub Tab, Calls & Alerts Tab, AI & Apps Tab, Trackpad Surface, and Fullscreen Live Screen Viewer) so every module stays focused, testable, and maintainable.
  - *Why*: Keeps each screen responsive, prevents recomposition bottlenecks during 120Hz trackpad gestures and live MJPEG frames, and ensures clean back-navigation handling.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Architecture & Component Diagram

```text
┌────────────────────────────────────────────────────────────────────────────┐
│                       WINDRIGO ANDROID APP (MVVM)                          │
├────────────────────────────────────────────────────────────────────────────┤
│  UI Layer (Jetpack Compose • Material 3 • Titanium & Champagne Gold)       │
│  ┌──────────────────────┐   ┌───────────────────────────────────────────┐  │
│  │ Connect Hub Screen   │   │ Remote Workspace (Adaptive Rail / Tabs)   │  │
│  │ ├─ Saved PCs (1-Tap) │   │ ├─ Top Brand Bar + Live Telemetry Strip   │  │
│  │ ├─ Wi-Fi Radar Scan  │   │ ├─ Sliding Notification Toast Banner      │  │
│  │ ├─ CameraX QR Modal  │   │ ├─ Tab 1: Remote Hub (120Hz Trackpad,     │  │
│  │ └─ PIN / Manual Card │   │ │         Live Screen, Keyboard, Deck)    │  │
│  └──────────┬───────────┘   │ ├─ Tab 2: Calls & Alerts (Call Deck,      │  │
│             │               │ │         Phone Mic Stream, Notif Mirror) │  │
│             │               │ └─ Tab 3: AI & Apps (Native Voice Cmd,    │  │
│             │               │           Quick Launch, Clipboard, Power) │  │
│             └───────┬───────┴──────────────────────┬────────────────────┘  │
│                     ▼                              ▼                       │
│           ┌─────────────────────────────────────────────────┐              │
│           │              WindrigoViewModel                  │              │
│           │  (StateFlow<WindrigoUiState>, Loops, Haptics)   │              │
│           └──────┬──────────────┬──────────────┬────────────┘              │
│                  ▼              ▼              ▼                           │
│  ┌────────────────────┐ ┌──────────────┐ ┌──────────────────────────────┐  │
│  │ LanDiscoveryEngine │ │ Profiles &   │ │ WindrigoClient (OkHttp)      │  │
│  │ Subnet /24 Probe   │ │ Settings     │ │ ├─ REST API (/auth, /cmd,    │  │
│  │ (:5443 & :5000)    │ │ (DataStore)  │ │ │   /power, /sync_state...)  │  │
│  └─────────┬──────────┘ └──────────────┘ │ ├─ RFC-6455 WebSocket (/ws)  │  │
│            │                             │ ├─ MJPEG Decoder (/video)    │  │
│            │   ┌────────────────────┐    │ └─ Pinned LAN TLS Cert       │  │
│            │   │ PhoneMicStreamer   │────┤    (NexusPCRemote :5443)     │  │
│            │   │ 16kHz PCM → WAV    │    └──────────────┬───────────────┘  │
│            │   └────────────────────┘                   │                  │
└────────────┼────────────────────────────────────────────┼──────────────────┘
             │             Local Wi-Fi LAN                │
             ▼                                            ▼
┌────────────────────────────────────────────────────────────────────────────┐
│              WINDOWS PC SERVER (final_windrigo.py — Unmodified)            │
│   HTTPS :5443 & HTTP :5000  │  WebSocket /ws  │  MJPEG /video_feed         │
│   Win32 Input • WPN Toast DB • Clipboard • Phone Link • Power • AI Router  │
└────────────────────────────────────────────────────────────────────────────┘
```

### Data Model & State

- **SavedPcProfile**: `id`, `name`, `host`, `port`, `useHttps`, `rememberedPin` (nullable), `autoReconnect`, `lastConnectedAt`. Serialized cleanly into Preferences DataStore.
- **DiscoveredPc**: `host`, `httpAvailable`, `httpsAvailable`, `preferredPort`, `displayUrl`, `latencyMs`. Populated live by the Wi-Fi subnet scanner.
- **WindrigoUiState**: Single immutable `StateFlow` backing all screens—tracks connection phase (`Disconnected`, `Scanning`, `Connecting`, `Connected`), saved & discovered PCs, QR scanner visibility, active WebSocket health, live MJPEG bitmap + fullscreen viewer toggle, trackpad sensitivity / auto-type / drag lock, PC telemetry (`cpu`, `ram`, `battery`, `plugged`, `volume`, `brightness`), active `CallInfo`, `PcNotification` history + unread badge + floating toast, voice listening flags, AI response card, clipboard text, and pending power confirmation dialog.

### Interactive Component & State Mapping

- **Wi-Fi Discovery Radar**: Launching Connect Hub or tapping *Scan Wi-Fi* detects the active Wi-Fi IPv4 interface, dispatches bounded concurrent probes across the `/24` subnet (checking port `5443` and `5000` `/welcome` for `"WINDRIGO"`), streams discovered PCs into state in real time, and lets the user tap any card to select and unlock.
- **QR Scanner Overlay**: Requests `CAMERA` permission via `ActivityResultContracts.RequestPermission`, binds CameraX `Preview` + `ImageAnalysis` with ZXing QR decoding, parses `https://<ip>:5443` or `http://<ip>:5000` (plus optional PIN query param), closes automatically with haptic confirmation, and triggers connection or focuses the PIN field.
- **1-Tap Saved PC & Auto-Reconnect**: Selecting a saved PC loads its host/protocol/PIN and calls `POST /auth`. On success, persists updated timestamp/PIN, opens WebSocket `/ws?token=...` with automatic backoff reconnect, and starts the 2-second `/sync_state` telemetry poll.
- **120Hz Trackpad & Live Screen**: Pointer events compute smoothed, velocity-accelerated deltas sent directly over WebSocket (`M:dx,dy`, `S:amount`, `C:left_click|double_click|right_click|drag_toggle`) with automatic HTTP fallback (`/move`, `/scroll`, `/cmd`). Toggling Show Screen calls `POST /toggle_screen` (`enabled: true/false`) and starts/stops the MJPEG stream decoder.
- **Voice, Calls, Clipboard & Power**:
  - Voice buttons invoke Android `RecognizerIntent` (`en-IN`) for zero-latency phone dictation/commands, falling back cleanly to PC `/voice_dictate` or `/voice_listen` if speech services aren't available.
  - *Talk via Phone Mic* requests `RECORD_AUDIO`, captures 16kHz mono PCM, encodes 1.2s WAV frames, and uploads to `/call_audio_chunk`.
  - Power Off and Restart open an M3 confirmation dialog before calling `POST /power`, while Sleep, Lock, and Cancel Shutdown execute immediately and update the status footer with the PC's confirmation message.
  - Clipboard syncs bidirectionally without overwriting text while the user is actively typing in the clipboard editor, plus 1-tap *Paste from Phone & Sync* and *Copy to Phone* actions.
