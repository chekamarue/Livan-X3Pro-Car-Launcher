# X3Pro — Livan / CarbitLink Android Auto Car Launcher

**Android Auto and phone-screen projection for cars whose factory display only speaks CarbitLink, EasyConnection, or QDLink — wirelessly, or over USB.**

X3Pro runs on the Android phone. It creates a local Android Auto receiver session, bridges the video and touch into the car's existing phone-link protocol, and adds a car-focused launcher layer with tiles, media, themes, quick controls, diagnostics, and optional phone-integration features. No extra dongle or aftermarket head unit is required.

## Repository at a glance

- **Target cars:** Livan X3 Pro and other CarbitLink/EasyConnection/QDLink units.
- **App type:** Android launcher + Android Auto receiver + CarbitLink bridge.
- **Languages:** Kotlin, Android Views, Jetpack Compose, XML resources.
- **Minimum Android:** 10 (API 29).
- **Build target:** Android 14 (API 34).
- **License:** GPL-3.0.
- **CI:** GitHub Actions runs unit tests, debug build, and tagged release build.
- **Current version:** 1.11.4 (versionCode 53). See GitHub Releases for the latest.

## What it does

- **Android Auto on the car screen** — the phone becomes the head unit: TLS handshake, service discovery, channel negotiation, H.264 video, microphone/audio routing, and touch return through the existing car protocol.
- **Phone-screen mirroring** — mirror the phone's own screen to the car, with car-screen touch replayed back to the phone.
- **Car home launcher** — scalable 1920×720-class dashboard with configurable tiles, home widgets, quick controls, radio, Quran player, YouTube WebView, and now-playing/media controls.
- **USB and Wi-Fi paths** — use a cable or Wi-Fi Direct; keep the transport paths separate instead of forcing one into the other.
- **Day/night themes** — curated day, dusk, night, and high-contrast palettes for car and phone UI, with automatic day/night selection.
- **Optional phone integration** — opt-in notification feed, parked-only WhatsApp TTS read-aloud, favorite contacts dial tile, and media-session transport controls.
- **Diagnostics** — local connection diagnostics, protocol logging, performance counters, diagnostic bundle export, and hardware test documentation.
- **Internationalization** — English, French, and Arabic strings, including Arabic RTL.

### 1.5.6 update
- Fixed saved-car auto-connect never starting on a normal launcher tap: `MainActivity` only auto-started when the launch intent had no action, but launcher taps deliver `ACTION_MAIN`. The home card now also shows the saved car's name immediately on launch instead of the generic "your car" fallback.

### 1.5.5 update
- Fixed fresh-launch auto-connect deleting the saved car: a launch auto-start now searches for the full 2-minute window instead of 30 s, and a launch miss no longer erases the saved car or pops the manual picker. Manual saved-car attempts still drop a dead entry and open the picker.

### 1.5.4 update
- Car dashboard layout: the clock now hugs the top of the screen instead of floating in unused vertical space, and the weather card stacks directly **below** the clock card (same column) instead of beside it. Speed gauge stays top-right beside the clock.

### 1.5.3 update
- **Connect wirelessly** now always opens the discovery picker so you can pick any nearby car, including switching away from the saved one; saved-car auto-reconnect still happens automatically on app launch.
- Fixed startup auto-connect bailing out on a stale `STREAMING` snapshot, which could require a manual tap after a previous session.
- Added a **Clear diagnostic log** action to Connection diagnostics (localized en/fr/ar), so the next capture starts fresh.
- Replaced the Pixabay API key dialog's Copy button with **Paste** from clipboard (localized en/fr/ar).
- Made the car-home speed gauge non-clickable/non-focusable so it can't steal taps, and removed an AA-probe stop from the AA surface teardown path that could kill a freshly started session mid-restart.
- Diagnostics screen action labels are now localized (were hardcoded English).
- Ignore `x3pro-*.log` diagnostic exports in git (they contain car/device IDs).

### 1.5.2 update
- Reworked the under-clock weather card into a richer today + 3-day forecast card while keeping it optional, manual-city, keyless Open-Meteo, cached offline, and attributed on-screen.
- The weather fetch now uses Open-Meteo geocoding plus current `temperature_2m`, `weather_code`, `is_day`, and daily `weather_code`, `temperature_2m_max`, `temperature_2m_min` for the next 3 days.
- Added localized weather-condition labels and day-name forecast chips for English, French, and Arabic.
- App launch now auto-connects to the saved wireless car through the existing service path; **Connect wirelessly** only opens the picker when no car is saved.
- Added extra wireless end-state logging so post-connect generic failures preserve better evidence instead of only looking like a user stop.

### 1.5.1 update
- Fixed the Android Auto microphone foreground-service crash by declaring the `FOREGROUND_SERVICE_MICROPHONE` permission that the existing microphone service type already required.
- Wireless “Connect wirelessly” now reconnects directly to the saved car without an mDNS/Wi-Fi Direct scan; when that saved car is not found, X3Pro clears the stale saved-car entry and opens the manual picker.
- English is now the default app language; Android 13+ per-app language preferences are still adopted when the user chooses Arabic, French, or English.
- Added a copy action to the Pixabay API key dialog.
- Removed the unused split-home prototype setting and kept the tested top-row/bottom-tiles layout.
- Wrapped the car-home clock, weather, and speed-gauge readouts in compact elevated cards that match the active day/night theme.

### 1.5.0 update
- Added optional driving-aware car-home logic: above 15 km/h the home hides weather, message rows, and the du'a / now-playing card; after slowing below 8 km/h it waits 5 seconds before leaving driving mode, and stale/no-fix GPS falls back to parked after 60 seconds.
- Added an optional navigation card for Google Maps and Waze: it reads only the live ongoing navigation notification already on the phone, keeps the hint in memory only, and opens the nav app when tapped.
- Added pure-JVM tests for the driving-state rules (`DashboardModeTest`) and navigation-notification parsing (`NavHintTest`).

### 1.4.1 update
- Home tiles now show state badges: Android Auto shows **Running** (or **Connected** while the car link is streaming), Phone screen shows **Mirroring** while mirroring, and YouTube shows **Signed in** when its WebView has an account; the home rebuilds when YouTube sign-in/sign-out changes.
- Notification card refined: hidden entirely when the feed is empty; when parked it shows the unread count in the title, up to three rows with the messaging app's icon, and tapping a row opens that app on the phone.
- While driving the notification card collapses to a compact "N new messages" pill and keeps message content off the car screen.
- Tile badge and notification-card rules are pure and covered by JVM tests (`TileBadgesTest`, `NotificationFeedTest`).

### 1.4.0 update
- Dashboard layout overhaul: the clock and the media/du'a card now share one top row (media sits beside the clock instead of stacking below it), and the top row takes the leftover vertical space so strips and tiles are never pushed off the car screen.
- Weather is now a compact inline strip inside the clock column instead of a full-width card; turning on weather, notifications, or both shrinks the clock through a tested layout model so nothing clips on the 540dp design canvas.
- Notification card caps at three rows and uses tighter padding.
- Media card: blurred album-art backdrop (built once per artwork change, no per-frame blur), scrolling marquee for long titles, 64dp+ transport buttons, and tapping the card while music plays opens the source app.
- Split-tile prototype (`car_home_split`) was rebuilt to actually lay its two columns side by side; still off by default.
- Added pure-JVM layout tests (`HomeLayoutTest`) covering widget combinations.

### 1.3.6 update
- Fixed the Pixabay API key dialog: **Test API Key** now saves the typed key as well (the dialog dismisses on any button press, so testing previously lost the key and Refresh Now reported "Pixabay API key required").
- Renamed the save button from "Pixabay API Key" to **Save API Key**.
- Saving a key clears the stale "Pixabay API key required" status.
- Refresh failure toasts now show the real reason from the status row (for example a missing or rejected key) instead of only the generic message.

### 1.3.5 update
- Fixed Pixabay dynamic wallpaper refresh failures by following trusted Pixabay/CDN redirects during API validation and image downloads.
- Manual **Refresh Now** can proceed even when the automatic Wi-Fi gate would block a scheduled refresh; automatic daily refresh remains Wi-Fi-only.
- Refresh failures now keep the current wallpaper set and show a clearer status reason (invalid key, rate limit, timeout, no network, too few usable images, and similar cases).
- Hardened the car-home weather card so long temperature values fit correctly without clipping on the dashboard.
- Wrapped car-home tile actions in a safety guard so a tile handler failure is logged instead of crashing the full session.

### 1.3.4 update
- Fixed the dynamic wallpaper settings section so it remains visible even when the feature is off, making the enable switch and Pixabay API key row discoverable.

### 1.3.3 update
- Added the Pixabay dynamic dashboard background (off by default): ten locally stored high-quality wallpapers (automotive, roads, nature, mountains, cities, abstract), rotated on an interval (default 15 minutes), never repeating in sequence, and continuing to rotate fully offline.
- Refreshes the collection at most once per 24 hours, downloads only over Wi-Fi, and swaps in the new set atomically — if any image fails, the previous collection stays on the dashboard.
- Adds a settings screen with on/off, rotation toggle and interval, category picker, overlay intensity, prev/next/manual refresh, and a masked Pixabay API key field.
- A custom `car_background.jpg` always wins over the dynamic collection.

### 1.3.2 update
- Fixed car-home wallpaper updates by replacing the saved background atomically and ignoring unreadable partial files.
- Tightened the car-home top/bottom padding so the launcher fills more of the factory display.

### 1.3.1 update
- Fixed Wi-Fi Direct startup on Android 14 by using the connected-device foreground-service type instead of microphone for wireless sessions.

### 1.3.0 update
- Added the read-only OBD-II companion (opt-in, experimental): SAE J2012 DTC parser and explainer with pure JVM tests, read-only ELM327 mode-01 PID decoding (speed, RPM, coolant, engine load), and an opt-in Bluetooth screen behind a persistent preference. Read-only by design — never clears faults, never writes to the car, no background Bluetooth scanning.
- Added the shared `HttpGet` helper (fixed timeouts, no redirects, size caps) used by weather, Quran, radio, and update checks.

### 1.2.0 update
- Added the offline voice command parser (v1.2.0 track: pure Kotlin, no microphone capture yet).
- Audit fixes: the weather card now updates the car home on the main thread with an atomic refresh gate; the car home's live tick no longer leaks across rebuilds; radio fetch results are guarded against stale screens; the media-session listener is removed on disconnect; protocol payload logging is gated behind verbose logging; the compat dialog's Apply no longer triggers an instant AA reconnect; log writes are flushed immediately.

### 1.1.0 update
- Added the optional weather card (manual city, keyless Open-Meteo, CC-BY attribution, off by default).
- Added the premium media-center metadata layer (rich now-playing card, session picker, transport controls).

### 1.0.8 update
- Added the full Phase 0–3 feature track: automation intent, compatibility suggestions, per-profile reconnect policy, media controls, themes, tile editor, quick-control strip, configurable widgets, split home layout, notification feed, TTS read-aloud, contacts tile, and third-party media-session controls.
- Added Phase 4 hardware-gated documentation and touch-dispatch instrumentation without changing protected transport framing.
- Added research deliverables for CarPlay feasibility, steering-wheel button capture, mirror multi-touch capture, and Android Auto navigation-data availability.
- Added final implementation report and hardware-test documentation.

### 1.0.6 update
- Hardened the Wi-Fi transport: a handler exception no longer wedges the read loop; the stream still closes cleanly.
- Capped Android Auto frame reassembly at 8 MiB, bounding a malformed peer's memory allocation.
- Coalesced foreground-service notification rebuilds (max one per 250 ms) to cut redundant updates during rapid state changes.
- Removed the unused `:protocol` Gradle dependency from the app build.
- Added wire-protocol unit tests (framing, config parsing, TLS reassembly cap, transport resilience) and a CI step that runs them before every build.

### 1.0.5 update
- Redesigned the phone home screen as a modern dark dashboard with a connection status card, compact device metrics, and quick actions.
- Added direct access to connection diagnostics from the home screen.
- Added Arabic, French, and English labels for the new dashboard.
- Removed prayer-time and weather features from this distribution.

### 1.0.4 update
- Expanded the connection diagnostics screen with a local readiness check for Android Auto installation, Wi-Fi, permissions, battery optimisation, USB accessory support, and receiver identity loading.
- Added a one-tap share action for the latest local diagnostic log.
- Added build/version and Android API information to the diagnostic report.
- Diagnostics are read-only: they do not silently grant permissions, change system settings, or upload logs.


- **Android Auto on the car screen** — the phone becomes the head unit: real
  TLS handshake, service discovery, channel negotiation, and a live H.264
  video session (Maps, Spotify, messages, the lot), sent to the car.
- **Wireless or cable** — connect over **Wi-Fi Direct** (pick your car once,
  then it reconnects on its own) or plug in a USB cable. Plugging in while
  connected wirelessly switches over without restarting Android Auto.
- **Phone-screen mirroring** — mirror the phone's own screen to the car, with
  touch replayed back, for anything that isn't an Android Auto app.
- **Car home screen** — a clean dashboard shown on the car when nothing else
  is focused on connection status and quick access to core functions.
- **Built-in media** — a YouTube screen (with an on-screen keyboard and
  phone-side sign-in), internet **radio** and a **Quran** player, all on the
  car without the phone screen on.

Audio reaches the car over its Bluetooth, the same path Android Auto uses.

## Will it work in my car?

X3Pro targets head units that use **CarbitLink**, **EasyConnection** or
**QDLink** (often shown on the car as a "phone link" app). That covers many
units from Geely, Chery, Jetour, BAIC, JAC, GAC, Proton and similar. It is
not possible to guarantee a specific car without testing — if you try it,
open an issue with the car model/year, the phone-link app's name, whether you
used cable or wireless, and the result.

**You need:** an Android 10+ phone with Android Auto, a compatible head unit,
and either a USB data cable or Wi-Fi turned on.

## Setup

The app walks you through this the first time:

1. Grant notifications, location and microphone permissions.
2. Turn on Android Auto developer mode: open Android Auto's settings and tap
   **Version** ten times.
3. In the app, tap **Start head unit server**.
4. Connect:
   - **Wireless:** the first time, tap **Connect wirelessly**, pick your car, and keep the car
     screen on its phone-link page.
   - **Wireless after saving a car:** just open X3Pro and it reconnects to the saved car automatically; if that saved car is no longer found, X3Pro clears it and opens the picker again.
   - **Cable:** plug the phone into the car and choose X3Pro (and *Always*).

Every drive after that: plug in, or open X3Pro and it reconnects to your saved wireless car.

## Ground rules

No protocol detail — CarbitLink's or QDLink's wire format, or Android Auto's —
is ever guessed. Every claim traces to a decompiled-source reference, a cited
open-source implementation (`opencardev/aasdk`, `opencardev/openauto`), or a
live capture. Anything unconfirmed is marked `UNKNOWN` rather than filled in
with a plausible guess. This is personal interoperability work on hardware the
owner already owns.

## Project layout

- `app/` — the Android app: wireless/USB transport, the Android Auto receiver
  (`app/src/main/kotlin/app/x3pro/aa/`), the CarbitLink capture/video
  pipeline, the Compose phone UI, the car screens, media, settings, diagnostics.
- `claude/` — working notes: ground rules, roadmap, handoff, AA findings.

## Building

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

The debug APK installs as `app.x3pro`. A release build (`./gradlew assembleRelease`) is signed with the shared debug key so it installs over existing debug builds; CI publishes tagged releases (for example, `v1.0.8`) as GitHub Releases.

## Credits & license

X3Pro is a fork of [**CarAALink**](https://github.com/JObersi10/CarAALink),
and builds on its Android Auto receiver and CarbitLink work.

Licensed under **GPL-3.0** — see [LICENSE](LICENSE). As a derived work, this
project stays GPL-3.0.

## X3Pro system information screen

The app now includes a car-screen-only information page. It displays USB accessory
manufacturer/model metadata and the display width/height reported by the head unit
in its `CONFIG_CAPTURE` message. Connection counters/status are shown separately.
It deliberately does not infer the head unit's Android version, CPU, RAM, storage,
or firmware from the phone or USB accessory descriptors; those fields remain
unavailable until the head unit exposes a verified source for them.


## X3Pro system information update

This source package includes the car-screen-only System Information page. It displays only values actually available from the current connection/session (such as USB accessory identity, reported display dimensions, connection state, and byte counters). It does not claim that the phone's own Android/CPU/RAM values belong to the car head unit.

### Resource compilation fix

The `ui_system_info_source_note` string was rewritten in the default, Arabic, and French resource files using plain XML-safe text. This avoids the malformed Unicode escape reported by AAPT in the earlier Windows build log.

### Build on Windows

From the project root, run:

```bat
 gradlew.bat clean
 gradlew.bat :app:assembleDebug
```

The APK, if the build succeeds, is generated at `app\build\outputs\apk\debug\app-debug.apk`.

## 1.0.5 connection-counter correction

The live USB ADB transport now updates the system-information byte counters
when bytes are successfully read from the accessory and when outbound ADB
packets are successfully flushed. The counters are reset when a new USB
session starts. Previously, the displayed counters were updated by the
standalone diagnostic sniffer/probe only, so they could remain `0 B` during a
normal session even when the transport was active. These counters measure raw
ADB transport traffic; they do not by themselves prove that video frames are
being decoded or displayed by the head unit.
