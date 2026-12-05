# Windrigo Android Build Recovery

Resolve the Gradle build failure (`exit status 1`) caused by missing baseline project configuration and Android resource scaffolding files, restoring a clean, compilable build without altering Windrigo's simple three-tab remote experience.

## User Review & Critical Decisions

> [!IMPORTANT]
> All of your Windrigo application code, custom adaptive launcher icon, bundled fonts, and local Wi-Fi networking logic are already intact. Only the baseline Gradle build configuration and standard Android manifest resource files need to be restored so the app compiles and launches cleanly.

- **Preserve Existing App Design & Features**: Keep the exact simple three-tab obsidian-and-gold interface, 120Hz WebSocket trackpad, live screen feed, call deck, notification mirror, AI commander, quick launcher, clipboard sync, and PC power controls unchanged.
- **Restore Standard Build & Manifest Configuration**: Re-create the missing Gradle root build setup, dependency version catalog, JVM/AndroidX build properties, secrets placeholder, platform identity metadata, ProGuard rules, base window theme, and Android backup rules using the exact tested versions from the workspace template.

## 1. Overview & Core Concept

- **What It Does**: Restores the project build pipeline so the Windrigo native Android app compiles cleanly and deploys to the preview emulator.
- **Target Audience / Persona**: Windrigo users running the companion Python remote server on their Windows PC over local Wi-Fi.
- **Key Value**: Eliminates the unresolved dependency catalog (`libs`) and missing manifest resource references so the full Windrigo remote launches reliably on Android.

## 2. User Experience & Visual Design

- **Key User Flows**:
  1. Launch Windrigo directly into the centered obsidian-and-gold Connect & PIN Unlock screen (with HTTP `:5000` / HTTPS `:5443` selection).
  2. Unlock into the live three-tab remote (`Remote Hub`, `Calls & Alerts`, `AI & Apps`) with real-time CPU, RAM, and battery telemetry.
  3. Toggle live PC screen mirroring inside the 120Hz WebSocket trackpad, control volume/brightness/shortcuts, handle calls with live phone mic streaming, view mirrored Windows notifications, run AI commands, launch apps/URLs, sync clipboard, and manage PC power.
- **Visual Identity & Theme**:
  - *Aesthetic Direction*: Luxury dark obsidian and brushed gunmetal paired with champagne-gold accents, preserving the simple, uncluttered layout of the web app.
  - *Color Palette & Mood*: Obsidian backdrop (`#1A1E29` to `#0F1218`), gunmetal cards (`#2B2F3A` to `#1B1E26`), champagne gold primary (`#E5D0B1`), live emerald status (`#4ADE80`), and crisp light text (`#F3F4F6`).
  - *Typography & Hierarchy*: Bundled `Space Grotesk` display headers paired with `Inter` for clean numeric readouts and control labels.
  - *Component Styling & Layout*: Material 3 dark color scheme with edge-to-edge system bar insets, 48dp accessible touch targets, and subtle metallic borders.
- **Interactive Feedback & Motion**: Smooth crossfade between unlock and remote views, glowing gold active tab indicator, live pointer touch halo on the trackpad, and animated top notification toast banners.

## 3. Key Product Decisions & Trade-Offs

- **Restore Baseline Configuration vs. Rewriting App Build Setup**
  - *Chosen Approach*: Restore the exact baseline Gradle plugin catalog, version catalog, and standard Android XML resource definitions matching the original workspace template.
  - *Why*: Guarantees full version compatibility with the container's Android Gradle Plugin, Kotlin Compose compiler, and signing configuration while preserving all existing Windrigo source code.
  - *Alternatives Considered*: Hardcoding dependency coordinates directly inside the app module build script was avoided because it breaks the project's version catalog conventions and leaves manifest XML references unresolved.

- **Keep Unused Dependencies Disabled**
  - *Chosen Approach*: Keep unused Room and Firebase libraries commented out while retaining Jetpack Compose, Material 3, DataStore Preferences, Coroutines, and OkHttp.
  - *Why*: Keeps build times fast and APK size minimal for a pure local-LAN remote control app.

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Architecture & Build Pipeline Diagram

```text
┌──────────────────────────────────────────────────────────┐
│                  Gradle Build Pipeline                   │
│                                                          │
│  ┌──────────────────────┐    ┌────────────────────────┐  │
│  │ Root Plugin &        │───▶│ Dependency Version     │  │
│  │ Build Configuration  │    │ Catalog (libs.*)       │  │
│  └──────────────────────┘    └───────────┬────────────┘  │
│                                          │               │
│                                          ▼               │
│  ┌────────────────────────────────────────────────────┐  │
│  │               Android App Module                   │  │
│  │  • Manifest Resources (Theme, Backup, Net Config)  │  │
│  │  • Custom Adaptive Launcher Icon & Bundled Fonts   │  │
│  │  • Compose UI (Connect Screen + 3-Tab Remote)      │  │
│  │  • ViewModel + DataStore Preferences               │  │
│  │  • OkHttp REST, 120Hz WebSocket, MJPEG & Mic PCM   │  │
│  └────────────────────────────────────────────────────┘  │
└──────────────────────────────────────────────────────────┘
```

### Data Model & State

- **Connection & Preferences State**: Persists last used PC LAN IP, HTTP/HTTPS protocol preference, trackpad sensitivity, and auto-type toggle locally via DataStore Preferences.
- **Live Remote State**: Managed in the ViewModel via `StateFlow`, combining 1.5s `/sync_state` telemetry polling, persistent 120Hz WebSocket cursor/scroll streaming, on-demand MJPEG screen frames, and 16kHz PCM microphone streaming.

### Interactive Component & State Mapping

- **Build Recovery Execution**: Restore all missing baseline Gradle configuration, version catalog, secrets placeholder, platform metadata, ProGuard rules, base Android window theme, and backup/extraction XML rules.
- **Verification**: Run a full Android compilation check to confirm zero Gradle, resource-linking, or Kotlin compiler errors so the app builds and installs cleanly.
