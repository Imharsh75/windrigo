# Windrigo Custom Access Key (No-QR Direct Connect)

Eliminate repetitive QR code scanning by letting you create your own reusable **Custom Access Key** (6+ character passphrase) on your PC and unlock directly from Android—while keeping automatic trusted-device reconnect and optional QR/PIN fallback intact.

---

## User Review & Critical Decisions

> [!IMPORTANT]
> All core behavior choices below were confirmed during clarification. Review the flow and approve to begin implementation.

- **Confirmed — Custom Key Format:** Reusable user-created passphrase (**6–64 characters**) stored securely on the PC until you change or remove it.
- **Confirmed — Direct Unlock & Optional QR:** Entering a matching Custom Access Key connects immediately in a single round-trip (skipping both QR scanning and the first-time PC approval popup). QR code + 6-digit random PIN remain available as an optional fallback.
- **Confirmed — Automatic Save & Reconnect:** After your first successful login with a Custom Access Key, the Android app securely saves your PC's trusted device credential so future launches auto-reconnect seamlessly and saved PCs reconnect in 1 tap.
- **Recommended Default — Changing or Removing the Key:** Updating or removing your Custom Access Key on the PC immediately ends active sessions so an old key stops working right away, while giving you a quick option in the tray to revoke all trusted phones whenever needed.

---

## 1. Overview & Core Concept

- **What It Does:** Adds a first-class **Custom Access Key** authentication option to both the Windrigo Windows PC companion and the Android app. Instead of scanning a QR code every time you pair or switch networks, you set your own personal key once on your PC, tap your PC in Wi-Fi Discovery on Android, enter your key once, and stay seamlessly connected via automatic reconnect.
- **Target User Context:** Everyday Windows + Android users who reconnect across home/office Wi-Fi sessions, restarts, or new devices and want fast, friction-free access without pointing their phone camera at the monitor repeatedly.
- **Key Value:** Cuts connection friction from multi-step camera QR scanning + popup clicking down to typing a memorable key once (and 0 steps on subsequent reconnects).

---

## 2. User Experience & Visual Design

### Key User Flows

1. **Setting Your Custom Key on PC (One-Time Setup):**
   - Open Windrigo from the Windows System Tray via **"Show Access Key & QR Window"** or **"Set / Change Custom Key"**.
   - In the prominent **Custom Access Key** section at the top of the Obsidian & Champagne Gold window, enter your personal passphrase (6+ characters), confirm it, and click **Save Custom Key**.
   - The status badge switches to emerald **`Custom Key Active`**, and the key persists across PC restarts until you click **Change Key** or **Remove Key**.
   - The QR code and 6-digit PIN stay neatly tucked below in a secondary **Optional QR / PIN Fallback** section for anyone who still wants to scan.

2. **Direct Connect on Android (No Camera Needed):**
   - Open Windrigo on Android. Tap **Scan Wi-Fi** (or select a nearby discovered PC).
   - Inside the Direct Connect card, the segmented selector defaults to **`Custom Key`** (with **`6-Digit PIN`** available one tap away).
   - Enter your Custom Access Key using a full text keyboard with a **Show / Hide** eye toggle and tap **Connect to PC**.
   - Because the key matches directly, the PC authenticates immediately, issues a trusted device token, and opens the Remote Hub without any QR camera prompt or desktop approval popup.

3. **Subsequent Reconnects (Zero Friction):**
   - When you reopen Windrigo later, auto-reconnect signs back in silently using the saved trusted device token.
   - If you manually tap **Lock**, your saved PC stays ready in the **Saved PCs** card for 1-tap reconnect without retyping your key or scanning a QR code.

### Visual Identity & Theme

- **Aesthetic Direction:** Preserves Windrigo's signature **Obsidian & Champagne Gold** luxury dark utility design across both Android and the Windows desktop tray window.
- **Color Palette & Surface Hierarchy:**
  - Deep obsidian canvas (`ObsidianTop` / `ObsidianBottom`) with layered gunmetal surfaces (`GunmetalCard`), hairline borders (`SubtleBorder`), and tactile Champagne Gold (`ChampagneGold`) accents for active states and primary actions.
  - Status cues use emerald (`StatusLiveGreen`) for active Custom Key & trusted connections, amber (`StatusAmber`) for the 30-second wrong-key cooldown countdown, and muted red (`DangerText`) for clear error recovery messages.
- **Typography & Interactive Polish:**
  - Clear visual hierarchy with uppercase micro-labels, readable 16sp body input text for passphrases (replacing cramped wide-spaced PIN digits when in Custom Key mode), and generous 48dp+ touch targets for the segmented mode toggle, visibility eye button, and primary connect CTA.
  - Smooth animated transitions between `Custom Key` and `6-Digit PIN` modes, plus clear inline validation feedback (e.g., minimum 6 characters on PC key creation and live lockout countdown on Android).

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1: Unified Smart Auth Endpoint with Segmented Android Input**
  - *Chosen Approach:* Offer a two-way segmented toggle (**`Custom Key`** / **`6-Digit PIN`**) in the Android Direct Connect card that adapts the keyboard type, placeholder, and show/hide toggle automatically, while sending both fields cleanly to the PC authentication route.
  - *Why:* Typing an alphanumeric passphrase into a numeric-only PIN box is impossible, while forcing 6-digit PIN users into a tiny unspaced text box hurts readability. The segmented toggle gives each mode its ideal keyboard and ergonomics while keeping one uncluttered screen.
  - *Alternatives Considered:* Separate screens for Key vs PIN (rejected—adds extra taps and duplicates IP/protocol fields).

- **Decision 2: Direct Trust Issuance on Custom Key Match**
  - *Chosen Approach:* When a phone unlocks with the PC's configured Custom Access Key, the PC immediately registers the phone as trusted and issues a persistent device token alongside the live session & UDP keys.
  - *Why:* Matches the confirmed goal of direct, popup-free login and enables effortless 1-tap and automatic reconnect on future visits without storing the raw key on the PC.
  - *Alternatives Considered:* Requiring the PC popup every time (rejected—adds back the exact friction the user wants to eliminate).

- **Decision 3: Key-First Hierarchy with Optional QR Fallback**
  - *Chosen Approach:* Elevate **Scan Wi-Fi** + **Custom Key** as the default path while keeping **Scan QR** accessible as a secondary button and keeping QR + PIN visible in the PC companion window as an optional fallback.
  - *Why:* Users who dislike QR scanning never need to open the camera, while users setting up a brand-new phone on an unfamiliar subnet can still scan once if they want.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Architecture & Component Flow

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                    WINDRIGO ANDROID CLIENT (COMPOSE)                    │
│                                                                         │
│  ┌──────────────────────┐   ┌───────────────────────┐   ┌────────────┐ │
│  │   LoginScreen UI     │   │   WindrigoViewModel   │   │ Preferences│ │
│  │ • Scan Wi-Fi / QR    │──▶│ • AuthMode state      │──▶│   Store    │ │
│  │ • [Custom Key | PIN] │   │ • Direct Key Connect  │   │ • Saved PCs│ │
│  │ • Show/Hide Eye Icon │   │ • Auto-Reconnect Flow │   │ • Device   │ │
│  │ • 30s Lockout Banner │   │ • 30s Lockout Ticker  │   │   Token    │ │
│  └──────────────────────┘   └───────────┬───────────┘   └────────────┘ │
└─────────────────────────────────────────┼───────────────────────────────┘
                                          │ HTTPS POST /auth
                                          │ { access_key | pin, device_id,
                                          │   device_secret, device_token }
                                          ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                   WINDRIGO WINDOWS PC COMPANION                         │
│                                                                         │
│  ┌──────────────────────┐   ┌───────────────────────┐   ┌────────────┐ │
│  │   Tray & Key Window  │   │    SecurityManager    │   │ Local PC   │ │
│  │ • Set / Change Key   │──▶│ • scrypt Key Verifier │──▶│ AppData    │ │
│  │ • Remove Key         │   │ • 30s IP Rate Limiter │   │ • auth_    │ │
│  │ • Optional QR & PIN  │   │ • Trusted Device Store│   │   config   │ │
│  │ • Reset Lockout Tray │   │ • Session + UDP Keys  │   │ • trusted_ │ │
│  └──────────────────────┘   └───────────────────────┘   │   devices  │ │
│                                                         └────────────┘ │
└─────────────────────────────────────────────────────────────────────────┘
```

### Data Model & State

- **PC Auth Configuration (`auth_config.json` in AppData):** Stores only the salted `scrypt` key hash, random salt, key length metadata, and updated timestamp whenever a Custom Access Key is configured—never the raw passphrase.
- **PC Trusted Devices (`trusted_devices.json`):** Continues storing per-phone salted SHA-256 hashes of issued `device_token` credentials so returning devices reconnect silently on session expiry.
- **Android Saved PC Profile & Login State:** Adds an `AuthInputMode` (`CUSTOM_KEY` default, `PIN` fallback), passphrase visibility toggle state, and remembered-key / trusted-token persistence per saved PC profile so auto-reconnect and 1-tap connect work seamlessly.

### Interactive Component & State Mapping

- **PC Key Creation / Update Form:** Validates minimum 6 characters (maximum 64), verifies both inputs match, computes salted `scrypt` hash atomically, clears active sessions so old keys cannot linger, refreshes the window status badge & System Tray menu, and confirms success inline.
- **PC Remove Key Action:** Clears the stored custom key hash so authentication falls back cleanly to the random 6-digit PIN + QR + PC approval flow, and updates the window/tray indicators immediately.
- **PC System Tray Menu:** Displays live key mode (`Custom Key Active` or `PIN Mode`), plus one-click **"Show Access Key & QR Window"**, **"Set / Change Custom Key"**, **"Reset Lockout & New PIN"**, and **"Revoke All Trusted Phones"**.
- **Android Auth Mode Switcher & Input:** Switching between **`Custom Key`** and **`6-Digit PIN`** updates keyboard mode, placeholder, masking/visibility toggle, and submits `access_key` or `pin` over TLS to `/auth`. Successful response stores the returned `device_token`, marks the PC profile as trusted, and opens the Remote Hub immediately.
- **Error & Lockout Recovery:** Invalid key attempts show a clear hint (distinguishing wrong Custom Key vs wrong PIN), enforce the 30-second timed cooldown banner with live countdown on Android, and allow instant manual lockout reset from the PC tray.

### Verified Security Safeguards

- **No Plaintext Key Storage on PC:** Your Custom Access Key is hashed with salted `scrypt` before saving to disk and verified in constant time, and is never embedded in the `/welcome` web page or QR payload.
- **Brute-Force Protection:** Repeated wrong Custom Key or PIN guesses from any local network device trigger the same 5-attempt, 30-second per-IP lockout with instant manual reset from your PC tray.
- **Immediate Session Control:** Changing or removing your Custom Access Key invalidates active sessions immediately, and **Revoke All Trusted Phones** in the PC tray cuts off every saved device token at once.
