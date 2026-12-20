# X3Pro — Feature Research

Research date: 2026-12-20 · Repo: `chekamarue/Livan-X3Pro-Car-Launcher` (v1.0.7, code 9)

Goal: expand X3Pro into a premium Android Auto experience for Livan X3 Pro and other
CarbitLink / EasyConnection / QDLink head units, without breaking the working transport
stack. This document compares each candidate feature against the six reference repos and
X3Pro's current implementation. Priorities, sequencing and effort live in
`FEATURE_ROADMAP.md`; file-level reuse and licenses live in `REUSE_ANALYSIS.md`.

## 0. Ground rules carried over from `claude/claude.md`

- **No fabricated protocol details.** Every wire-format claim must trace to a decompiled
  source, a cited open-source implementation, or a live capture. Unconfirmed = `UNKNOWN`.
- **Never break CarbitLink/EasyConnection/QDLink functionality.** Features must not modify
  the confirmed transport paths (`AdbTransport`, `PxcChannel`, `MirrorChannels`, `CarHello`)
  or add competing GPS/USB listeners.
- X3Pro is GPL-3.0 (fork of osnmoh007/X3Pro ← CarAALink). Reuse from GPL/AGPL repos is
  fine with attribution; OpenDashboard has **no license** → design ideas only, no code.

## 1. Reference repos at a glance

| Repo | What it is | Why it matters to X3Pro |
|---|---|---|
| osnmoh007/X3Pro | Upstream fork parent (GPL-3.0, Kotlin) | Same codebase; upstream fixes flow in |
| open-headunit (andreknieriem) | AA **+ CarPlay** head-unit receiver for tablets/phones (AGPL-3.0, 3.8k★, very active) | Best-documented wireless transport options, CarPlay feasibility evidence, reconnect tricks, automation intents |
| F-Auto (malashhab) | Phone-hosted AA with its own car UI; USB/wireless; GPL-3.0 | Richest feature pattern library: layouts, themes, notification read-aloud, favorites, wheel-button, driving restrictions |
| BetterAuto (simoneluconi) | AA protocol rewritten from scratch in Kotlin; GPL-3.0 | Deep AA-protocol knowledge; but targets cert-lenient head units (Crankshaft/OpenAuto), **not** CarbitLink units |
| openauto (f1xpl) | C++/Qt AA emulator on Linux/RPi (GPLv3, dormant since 2024) | Historical protocol reference; SW encoder prior art |
| OpenDashboard (JanRi3D) | Dashboard/launcher for a specific ADAYO head unit; **no license** | Dashboard design patterns (editor, widgets, design-canvas scaling) — reimplement, don't copy |

## 2. Feature comparison

Status key: ✅ implemented · 🟡 partial · ❌ absent · 🔬 research needed

### 2.1 Connectivity

#### C1. Intelligent auto-reconnect
- **X3Pro:** ✅ USB capped/backoff reconnect (`UsbLinkForegroundService.scheduleTransportReconnect`),
  wireless reconnect within `RECONNECT_WINDOW_MS`, profile auto-load by identity.
- **References:** F-Auto retries ≤5× while BT-bonded; open-headunit cycles its own BT radio once
  per failed attempt for units with a separate BT module (documented Android ≤12 workaround).
- **Proposal:** none required. Optional: make retry budget/behavior per-profile (a "flaky car"
  profile can use longer windows) — rides `CarProfiles`, no transport change.
- **Complexity:** S (as an extension) · **Dependencies:** none · **Risks:** low.
- **Hardware testing:** none for base feature; only if per-profile policies added.

#### C2. Multi-car profiles
- **X3Pro:** ✅ `CarProfiles.kt` — named 10-key snapshots + `identity::` auto-mapping
  (`CarbitDriverOversea` identity).
- **References:** F-Auto "My cars" screen (per-car defaults, list UI).
- **Proposal:** borrow the *UI pattern* (car list with per-car defaults) in Settings; storage
  already exists.
- **Complexity:** S–M · **Dependencies:** none · **Risks:** low (UI only).
- **Hardware testing:** two-car bench or two identities via spoofed accessory strings.

#### C3. Seamless USB/Wi-Fi switching
- **X3Pro:** 🟡 Both transports work, but they are separate start paths in
  `UsbLinkForegroundService` (USB via attach intent; wireless via `beginWireless`). No
  handoff logic while a session is live.
- **References:** open-headunit treats USB/wireless as pluggable transports under one session
  owner (wiki "Wireless Connection Options"); F-Auto similar.
- **Proposal:** on accessory-attach while wireless is streaming: pause wireless, reopen
  session over AOA, resume stream — reusing the existing `CarSession` (transport-agnostic by
  the `CarTransport` interface). **This is the highest-value connectivity item** and the one
  most likely to disturb working code — schedule with a hardware test plan.
- **Complexity:** M–L · **Dependencies:** `CarTransport` abstraction already exists; no new perms.
- **Risks:** medium — session teardown/rebuild ordering; watchdog interaction (`AA_WATCHDOG_STALL_MS`).
- **Hardware testing:** required — mid-session unplug-while-wireless and cable-plug-while-wireless
  on the real head unit.

#### C4. Connection watchdog
- **X3Pro:** 🟡 `CarSession.AA_WATCHDOG_STALL_MS = 10 s` stall detection + PerfStats counters;
  no unified "health → recover" policy across both transports.
- **References:** open-headunit's documented failure modes (BT wake dead after session, Wi-Fi
  Assistant killing links) → recovery recipes.
- **Proposal:** single watchdog state machine: detect stall/disconnect → choose recovery
  (rescan, re-hello, BT nudge where applicable) → cap attempts → surface in diagnostics bundle.
- **Complexity:** M · **Dependencies:** PerfStats, DiagnosticLogger exist.
- **Risks:** medium — a wrong recovery loop can fight the existing reconnect logic; must be
  additive, not replacing.
- **Hardware testing:** required (kill Wi-Fi mid-drive, pull cable, BT off/on scenarios).

#### C5. Automatic startup
- **X3Pro:** ✅ `BootReceiver` (wireless-only, `auto_start_session_boot` pref, default off);
  USB handled by OS attach flow; head-unit-server auto-start via accessibility service.
- **References:** open-headunit "Connect when plugged in" + `headunit://connect` intent URI
  for Tasker/MacroDroid/ADB automation.
- **Proposal:** optional intent-URI trigger (`x3pro://connect`) so users can automate via
  Tasker — small, no transport change.
- **Complexity:** S · **Dependencies:** manifest intent-filter only · **Risks:** low.
- **Hardware testing:** none (intent handling) + one on-device sanity check.

#### C6. Compatibility database
- **X3Pro:** ❌ No per-unit data beyond the `CarProfiles` identity match.
- **References:** F-Auto wireless-adapter compatibility mode (Auto/On/Off, guessed from BT
  name); open-headunit per-unit transport routes (ZLink/FYT/HCT/ESP32); F-Auto + open-headunit
  both use GitHub issue templates for car reports.
- **Proposal:** JSON compatibility table (head-unit model → transport quirks → known-good
  settings) shipped as an asset, updated via app update; plus a "report my car" flow that
  pre-fills the diagnostics bundle. **Data only — no protocol logic.**
- **Complexity:** M (data + schema + lookup) · **Dependencies:** none new.
- **Risks:** low; must never *force* settings — suggest only.
- **Hardware testing:** community reports + spot-check on the owner's unit.

### 2.2 User experience

#### U1. Customizable dashboard
- **X3Pro:** 🟡 Fixed tile grid (`CarHomePresentation`: AA, mirror, YouTube, radio, Quran +
  gauge/battery/now-playing). 540dp design canvas already scales via `FitHeightCanvas`.
- **References:** OpenDashboard (widget cards, app grid with favorites, editor, replace/remove/
  reorder — but **no license, patterns only**); F-Auto (Classic/Dusk layouts, collapsible rail).
- **Proposal:** tile editor: enable/reorder/remove tiles, persisted in prefs; keep the canvas
  scaling rule. Do not copy OpenDashboard code.
- **Complexity:** M · **Dependencies:** none.
- **Risks:** low–medium (car-screen layout regression on other units; test fit/fill modes).
- **Hardware testing:** required on the real 1920×720-class panel + one phone preview.

#### U2. Split-screen navigation + media
- **X3Pro:** ❌ One mode at a time (`CarDisplay.Mode`).
- **References:** F-Auto "Map+Music" toggle on home.
- **Proposal:** a second home layout: nav surface + media strip side-by-side. Note X3Pro's nav
  comes *through the AA receiver*, so a true split view means embedding AA video beside a media
  widget — feasible via the existing virtual-display compositor, but touches `CarDisplay` modes.
- **Complexity:** L · **Dependencies:** U1 layout engine helps · **Risks:** medium (encoder
  surface sharing, fps budget split).
- **Hardware testing:** required — split layouts are the easiest way to exhaust encoder fps.

#### U3. Multiple themes
- **X3Pro:** 🟡 One theme + `car_background` appearance pref; RTL + ar/fr locales done.
- **References:** F-Auto: 6 color themes × 2 layouts; open-headunit: minimal theming.
- **Proposal:** 3–4 curated themes (day, dusk, night, high-contrast) applied to car + phone UI
  from one palette source; reuse existing theme plumbing (`ui/theme/Theme.kt`, themes.xml).
- **Complexity:** M · **Dependencies:** none · **Risks:** low (cosmetic); locale/contrast checks.
- **Hardware testing:** light on — one panel check per theme for contrast.

#### U4. Automatic day/night mode
- **X3Pro:** 🟡 `NightMode.kt` (sun-position formula) already pushes AA's night_mode sensor
  (`AaSessionProbe.kt:534`) — but the car UI is not themed by it.
- **References:** F-Auto night theme; open-headunit none.
- **Proposal:** feed the same `NightMode` signal into U3's theme selector → car UI follows
  sunset/sunrise automatically, manual override kept.
- **Complexity:** S (after U3) · **Dependencies:** U3 · **Risks:** low.
- **Hardware testing:** drive-at-dusk sanity check.

#### U5. Floating quick controls
- **X3Pro:** ❌ No overlay layer on the car screen.
- **References:** F-Auto's collapsible glass rail + "continue playing" pill; OpenDashboard
  quick tiles.
- **Proposal:** a small always-on-top control strip (back/home/mic/volume) collapsible to an
  edge handle, on top of any mode. New view layer inside the existing Presentation host —
  no transport impact.
- **Complexity:** M · **Dependencies:** none · **Risks:** low; touch-target size rules on car
  panel (ai-design-check applies).
- **Hardware testing:** required (touch accuracy on the real panel).

#### U6. Configurable widgets
- **X3Pro:** ❌ Fixed home content.
- **References:** OpenDashboard (clock/radio/vehicle/favorites cards, per-layout slots);
  F-Auto widget home.
- **Proposal:** subset of U1: home shows 2–4 configurable widgets (clock, gauge, next turn from
  AA NAV data if available, now-playing). Defer full editor.
- **Complexity:** M–L · **Dependencies:** U1 · **Risks:** medium (data sources: GPS, AA sensor
  channel — verify what NAV data the receiver actually receives before promising "next turn").
- **Hardware testing:** required for any AA-sourced widget.

### 2.3 Smartphone integration

#### S1. Media session integration (control, not just display)
- **X3Pro:** 🟡 `MediaListenerService` + `NowPlayingInfo` display title/artist only (listener
  deliberately reads no notification content). Radio/Quran already run on media3/ExoPlayer.
- **References:** F-Auto (media3/`MediaBrowserService` apps appear as media sources);
  BetterAuto (full music UI).
- **Proposal:** extend the car home now-playing tile with transport controls (play/pause/skip)
  for the app's own players first (media3 `Player` control), then optional `MediaSession`
  control for third-party players via `MediaSessionManager` (already permitted).
- **Complexity:** M (own players) / M–L (third-party control) · **Dependencies:** media3 present.
- **Risks:** medium for third-party (session lifetimes, audio focus battles with AA media).
- **Hardware testing:** required (BT A2DP routing + focus interplay with an active AA session).

#### S2. Notification center (read)
- **X3Pro:** ❌ By design — listener holds permission only.
- **References:** F-Auto reads notifications for messaging; open-headunit none.
- **Proposal:** opt-in notification list on the car (app icon, title, body, tap → open app),
  gated by driving restriction + explicit setting. Privacy: never logged, never bundled in
  diagnostics without explicit consent.
- **Complexity:** M · **Dependencies:** existing `MediaListenerService` permission pattern;
  notification content API.
- **Risks:** medium (privacy UX, OEM notification quirks); **must stay opt-in**.
- **Hardware testing:** required (reading on car screen while parked; restrictions while driving).

#### S3. WhatsApp read-aloud
- **X3Pro:** ❌ No TTS anywhere.
- **References:** F-Auto (conversations read aloud, marked read, answered parked).
- **Proposal:** after S2: TTS (platform `TextToSpeech`, no dep) reads new messaging
  notifications aloud when driving; reply via existing `CarKeyboard` when parked.
- **Complexity:** M (after S2) · **Dependencies:** S2, TTS engine, Arabic voice availability
  check (locale-aware).
- **Risks:** medium — TTS quality/voices vary; audio focus vs AA media; do not auto-reply.
- **Hardware testing:** required (BT A2DP ducking of AA audio while reading).

#### S4. Favorite contacts
- **X3Pro:** ❌ No telephony surface.
- **References:** F-Auto (recent calls, starred contacts, dial pad; calls route through the
  car's BT hands-free link; speakerphone-force option for adapters with no real mic).
- **Proposal:** phone tile: favorites list → `ACTION_DIAL`/`ACTION_CALL` via car keyboard;
  call audio already flows over BT A2DP/HFP by the OS. Needs `READ_CONTACTS` (opt-in).
- **Complexity:** M · **Dependencies:** new permission (opt-in at first use).
- **Risks:** medium — call handling differs per OEM; keep to dial intents, no in-app calling.
- **Hardware testing:** required (call audio path, mic routing during calls).

#### S5. Voice assistant
- **X3Pro:** 🟡 Voice rides the AA input channel (`AaMicCapture`, VOICE_RECOGNITION, BT-aware) —
  that is the assistant path *inside AA apps*. No wheel-button mapping (unconfirmed on wire).
- **References:** F-Auto maps steering-wheel voice button → default assistant.
- **Proposal:** keep current path; 🔬 capture wheel-button `EPBtnCode` via ProtocolSniffer first
  (see A2). No new code until captured.
- **Complexity:** S if button code confirmed; 🔬 research first.
- **Risks:** low if capture-only.
- **Hardware testing:** required for any button mapping.

#### S6. Audio focus & mic routing
- **X3Pro:** ✅ `CarAudioRouter` pins app audio to BT A2DP (silent AudioTrack keep-alive for
  WebView); `aa_audio_route` pref; mic source selection. CarbitLink wire carries **no audio** —
  BT A2DP is by design, not a gap.
- **References:** open-headunit Wi-Fi-scan-drop notes; F-Auto speakerphone-force option.
- **Proposal:** small: pause competing Wi-Fi scans during wireless streaming (open-headunit's
  idea); document focus behavior in diagnostics.
- **Complexity:** S · **Dependencies:** none · **Risks:** low.
- **Hardware testing:** one wireless-drive check.

### 2.4 Performance

#### P1. Adaptive video resolution / FPS config
- **X3Pro:** ✅ Resolution/fps/bitrate prefs, adaptive bitrate loop, 75 fps pull floor,
  `video_downscale_720p`, AA picks from 9 fixed types. x264/SW encoder mentioned in handoff
  notes **did not land** (no ffmpeg dep in tree).
- **References:** openauto (480p/720p/1080p @30/60, RPi HW decode) — prior art only.
- **Proposal:** none. If wireless lag persists, the documented lead is the adapter
  "3–15% repeat-ratio dead zone" — investigate with PerfStats data, don't guess.
- **Complexity:** — · **Risks:** — (changing fps/bitrate ceilings without data = regression).

#### P2. Hardware acceleration
- **X3Pro:** ✅ MediaCodec HW encode (mirror) + decode (AA). **Status: done.**

#### P3. Touch latency improvements
- **X3Pro:** 🟡 30 ms move coalescing in preview; known unresolved: `permitSendHIDTouchEvent`
  OEM noise (299/299 touches, also with stock dongle — not app-fixable), swipe-direction
  symptom, 10 s stall watchdog.
- **References:** none portable (latency fixes are head-unit-side in the others).
- **Proposal:** 🔬 measure first: extend PerfStats with touch→render latency counters, then
  decide. No blind changes.
- **Complexity:** M (instrumentation) · **Risks:** low for instrumentation.
- **Hardware testing:** required for any latency claim.

#### P4. Memory & battery optimization
- **X3Pro:** 🟡 Wake locks disciplined; foreground-service types correct. No scan-pause or
  doze handling documented.
- **References:** open-headunit pauses Android's auto Wi-Fi scans during native wireless (via
  Shizuku, off by default).
- **Proposal:** small: avoid redundant Wi-Fi scans during an active wireless session; respect
  doze for the reconnect window. Battery-drain measurement via `dumpsys batterystats` before/after.
- **Complexity:** S–M · **Risks:** low.
- **Hardware testing:** one 30-min wireless drive with battery stats.

### 2.5 Advanced

#### A1. Apple CarPlay feasibility
- **X3Pro:** ❌ Not attempted. Target units speak CarbitLink, not AA/CarPlay natively.
- **References:** open-headunit = only working CarPlay-on-Android evidence (experimental; needs
  user-imported MFi identity; wired USB + wireless 5 GHz Wi-Fi Direct; built on LIVI). But its
  targets are generic AA head units/dongles — **not** CarbitLink mirror units.
- **Proposal:** 🔬 research spike only: write up whether a CarbitLink head unit could accept
  CarPlay (it almost certainly cannot — the unit's phone-link app expects CarbitLink framing).
  Deliverable: a feasibility note in `docs/`, **no code**. Do not bundle MFi material; never
  invent protocol.
- **Complexity:** research S; implementation out of scope.
- **Risks:** legal/ToS if it ever proceeded (MFi); keep as written research.
- **Hardware testing:** none (research).

#### A2. Steering-wheel control support
- **X3Pro:** 🟡 `EPBtnCode` struct confirmed at Java level (roadmap.md); on-wire encoding
  unconfirmed. ProtocolSniffer + HeadUnitInspector exist for capture.
- **References:** openauto handles buttons; F-Auto wheel-button → assistant.
- **Proposal:** 🔬 capture wheel-button events (sniffer) → map to car-side actions
  (home/back/mic/volume) **only after** wire codes are confirmed. No invented mappings.
- **Complexity:** M after capture; capture is S.
- **Risks:** medium (mapping wrong codes could fire actions unexpectedly — gate behind a pref).
- **Hardware testing:** required (each wheel button on the owner's car).

#### A3. Multi-touch gesture support
- **X3Pro:** 🟡 AA side: real multi-pointer (`AaCarPresentation`, `touch_location` repeated
  field). Mirror side: gesture-level stroke replay (`onPhoneStroke`), not raw multi-touch.
- **References:** AA docs (mrmees) support multi-touch; openauto native.
- **Proposal:** leave AA path as-is (it's correct); mirror-mode multi-touch would need wire-level
  confirmation of CarbitLink touch events (`EPTouchEventData{type,x,y,slot}` has a `slot` —
  multi-touch plausible but **unconfirmed**; capture via sniffer first).
- **Complexity:** 🔬 capture S, implementation M.
- **Risks:** medium — touch path is live-confirmed working today; any change needs regression
  testing on the real unit.
- **Hardware testing:** required.

#### A4. Offline navigation integration
- **X3Pro:** n/a as scoped — navigation arrives through the AA receiver (Google Maps etc. run
  as AA apps on the phone). GPS passthrough to the head unit already exists (`CarFeatures`
  0x10430 reply).
- **References:** F-Auto uses AndroidX Car App Library (Google Maps excluded by Google's own
  host verification).
- **Proposal:** none — duplicating AA's nav inside X3Pro would add a second nav stack for no
  user benefit. Revisit only if the AA receiver path is ever retired.

## 3. What X3Pro already does well (do not re-implement)

- Full CarbitLink transport stack (USB AOA + Wi-Fi Direct + PXC + mirror channels) — evidence-
  sourced, working on hardware.
- AA receiver with live video/audio/touch on the real car tile; night-mode sensor; driving-status
  sensor; NAV focus request.
- Adaptive bitrate + perf HUD + diagnostics bundle + crash markers.
- Car profiles, speed gauge + limit warning, trip logger, boot auto-start, update checker,
  i18n (ar/fr/RTL), radio/Quran/YouTube/mirror screens.

## 4. Summary tables

### Quick wins (no core-transport modification)

| # | Feature | Ref | Complexity |
|---|---|---|---|
| Q1 | Intent-URI connect trigger (`x3pro://connect`) | open-headunit | S |
| Q2 | Day/night theming of car UI from existing `NightMode` | F-Auto | S (after U3 palettes) |
| Q3 | Wi-Fi-scan pause during wireless session | open-headunit | S |
| Q4 | Per-profile reconnect policy (data only) | F-Auto | S |
| Q5 | Compatibility database (JSON asset + lookup, suggest-only) | F-Auto/open-headunit | M |
| Q6 | Media transport controls for own media3 players (radio/Quran) | F-Auto | M |

### High-risk / research-required (protocol or hardware gating)

| # | Feature | Why risky | Gate |
|---|---|---|---|
| H1 | Seamless USB↔Wi-Fi mid-session switch | Session teardown/rebuild ordering; watchdog interaction | Hardware test plan before merge |
| H2 | Unified connection watchdog | Recovery loops can fight existing reconnect logic | Additive design + hardware scenarios |
| H3 | Steering-wheel button mapping | Wire encoding unconfirmed (`EPBtnCode`) | ProtocolSniffer capture first |
| H4 | Mirror-mode multi-touch | `slot` field semantics unconfirmed | Capture first; live touch path is working |
| H5 | Touch latency changes | OEM `permitSendHIDTouchEvent` noise not app-fixable | Measure via PerfStats first |
| H6 | CarPlay | Different protocol class entirely; no evidence for CarbitLink units | Written feasibility note only |
| H7 | Split-screen nav+media | Encoder fps budget; `CarDisplay` mode refactor | Prototype behind pref |
| H8 | Notification read-aloud (S2+S3) | Privacy + audio focus vs AA media | Opt-in, parked-only reading, hardware test |