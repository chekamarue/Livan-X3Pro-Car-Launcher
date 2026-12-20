# X3Pro — Reuse Analysis

Research date: 2026-12-20 · Target repo: `chekamarue/Livan-X3Pro-Car-Launcher` (v1.0.7, code 9, commit `2ab9e52`)

X3Pro is a GPL-3.0 fork of [osnmoh007/X3Pro](https://github.com/osnmoh007/X3Pro) (itself a fork of
CarAALink). Root `LICENSE` verified: **GPL-3.0**. Any code reuse from the reference repos below must
respect that: GPL-3.0 and AGPL-3.0 sources can be reused (derivative stays GPL-compatible); code with
**no license file is "all rights reserved" by default and cannot be copied** — that includes
OpenDashboard.

## 1. License summary of reference repos

| Repo | License | Stars | Language | Last push | Reuse verdict |
|---|---|---|---|---|---|
| [osnmoh007/X3Pro](https://github.com/osnmoh007/X3Pro) | GPL-3.0 | 20 | Kotlin | 2026-11-30 | **Upstream fork.** Code-level reuse is the normal case here. |
| [andreknieriem/open-headunit](https://github.com/andreknieriem/open-headunit) | **AGPL-3.0** | 3.8k | Kotlin | 2026-12-20 | Reuse allowed (AGPL is GPL-compatible one-way) but network-copyleft triggers on SaaS use of modified versions; not relevant for a sideloaded phone app, but keep the AGPL notice if any code is copied. Ideas/patterns: free. |
| [malashhab/F-Auto](https://github.com/malashhab/F-Auto) | GPL-3.0 | 66 | Kotlin | 2026-12-17 | Reusable with attribution. Best source of *feature patterns* for a phone-hosted car UI. |
| [simoneluconi/BetterAuto](https://github.com/simoneluconi/BetterAuto) | GPL-3.0 | 28 | Kotlin | 2026-12-18 | Reusable with attribution. Best source for AA-protocol-from-scratch knowledge; note it targets non-cert-checking head units (Crankshaft/OpenAuto), **not** CarbitLink-style units — different target class. |
| [f1xpl/openauto](https://github.com/f1xpl/openauto) | GPLv3 (per `Readme.md`; no LICENSE file) | 3.0k | C++/Qt | 2024-12-12 | Historical protocol reference (aasdk-based). Not Android; nothing directly portable except protocol facts, which X3Pro already cites via aasdk. |
| [JanRi3D/OpenDashboard](https://github.com/JanRi3D/OpenDashboard) | **none (no license file)** | 0 | Kotlin | 2026-12-16 | **Do not copy code.** Design patterns (fixed design-canvas scaling) may be re-implemented from scratch; its dashboard ideas can inform design but its code is not licenseable. |
| X3Pro (this repo) | GPL-3.0 | — | Kotlin | — | — |

## 2. X3Pro baseline (what exists, verified in the tree)

Gradle modules: `app` + `protocol` (the latter intentionally empty, `protocol/src/main/kotlin/app/aadrive/protocol/CarbitLinkProtocol.kt`, per the repo's no-fabricated-protocol rule in `claude/claude.md`).

Key packages under `app/src/main/kotlin/app/x3pro/`:

| Package | Role |
|---|---|
| `aa/` | AA receiver: `AaSessionProbe` (session orchestration), `AaTlsReceiver`/`AaTlsChannel` (TLS, 8 MiB cap), `AaFraming`, `AaIdentity` (aasdk-derived cert, provenance in `assets/aa/PROVENANCE.md`), `AaVideoDecoder`, `AaAudioPlayer`, `AaMicCapture`, `NightMode`, `H264Sps` + `aa_direct_video` passthrough |
| `link/` | CarbitLink transport: `CarSession` (1,069 lines; wires PXC control 10922, mirror control 10921, mirror data, encoder, watchdog `AA_WATCHDOG_STALL_MS = 10 s`), `AdbTransport` (device-side AOA-ADB), `SocketTransport`, `PxcChannel`, `MirrorChannels`, `CarFeatures` (GPS/networking PXC replies) |
| `wireless/` | `WirelessLink` (Wi-Fi Direct), `CarHello` (mDNS `ECP_PXC_MDNS_RESPOND` port 10930), `NearbyDevices` (`RememberedCar`, `CarMatch`, `findCar`) |
| `usb/` | `UsbAccessoryConnection` (raw AOA fd) |
| `service/` | `UsbLinkForegroundService` (682 lines: session owner, wake lock, detach receiver, capped USB reconnect, wireless orchestration + reconnect window), `BootReceiver`, `ProjectionRequestActivity` |
| `video/` | `CarDisplay` (virtual display, Mode enum HOME/MIRROR/AA/WEB/RADIO/QURAN), `CarHomePresentation`, `MirrorPresentation`, `AaCarPresentation` (multi-pointer touch), `CarVideoEncoder` (HW H.264), `CarAudioRouter` (BT A2DP pinning), `SpeedGauge` + `SpeedLimitWarning` (line 128), `CarKeyboard`, `CarNavBar` |
| `diagnostics/` | `DiagnosticLogger`, `DiagnosticBundle`, `TripLogger`, `PerfStats` (+`attachHud`), `CrashMarker`, `ProtocolSniffer`, dev/diagnostics activities |
| `widgets/` | `MediaListenerService` (holds `MediaSessionManager` permission; never reads notification content), `NowPlayingInfo` |
| `settings/` | `SettingsActivity`, `AppSettings` (typed prefs), `CarProfiles` (named per-car snapshots, `identity::` mapping) |
| UI/i18n | `MainActivity`/`HomeScreen` (Compose), `ui/theme/Theme.kt`, `values-ar`/`values-fr` + Cairo/Amiri fonts |

Transport facts (from `docs/CarbitLink-Protocol.md` + `claude/roadmap.md`): phone = USB **accessory**,
head unit = USB **host**; AOA accessory match (manufacturer `Carbit`, model `CarbitDriverOversea`);
wire protocol is ADB stream multiplexing with CarbitLink services on top; video is HW H.264
(encode for mirror, decode for AA receiver); CarbitLink wire carries **no audio** (BT A2DP by design).

Settings keys live in `res/xml/root_preferences.xml` + `AppSettings.kt` (video resolution/fps/bitrate,
`aa_*` group, `speed_limit_kmh`, `auto_reconnect_usb`, `auto_start_session_boot`, etc.).

## 3. Per-feature reuse map

Format: feature → reference source (file/class where known) → X3Pro status → reuse action.

### Connectivity

- **Intelligent auto-reconnect** — X3Pro already has capped/backoff USB reconnect
  (`UsbLinkForegroundService.scheduleTransportReconnect`) and wireless reconnect inside a
  `RECONNECT_WINDOW_MS` window (same file, `wirelessListener.onLinkLost`). F-Auto retries up to
  5× while still BT-bonded (README, "Automatic reconnect"). **Status: implemented.** Reuse: none
  needed; possible refinement = profile-scoped retry budgets (see ROADMAP R3).
- **Multi-car profiles** — X3Pro `settings/CarProfiles.kt` (10 keys per profile + `identity::`
  auto-load). **Status: implemented.** F-Auto's "My cars" screen is a UI pattern worth borrowing
  (list + per-car defaults), not a protocol feature.
- **Seamless USB/Wi-Fi switching** — README claims it; code shows the two transports are separate
  start paths in `UsbLinkForegroundService` (USB via accessory-attach intent, wireless via
  `beginWireless`) with no handoff logic between them. **Status: partial** (both work; switching
  mid-session unverified/likely not seamless). open-headunit's transport-abstraction wiki is the
  closest documentation. Reuse: architecture idea only (single session owner, pluggable transport).
- **Connection watchdog** — X3Pro has `AA_WATCHDOG_STALL_MS` (10 s stall detection) in `CarSession`
  and PerfStats counters. open-headunit's "reconnect does nothing until Bluetooth is restarted"
  note documents a BT-power-cycle trick (useful for wireless units with separate BT modules).
  **Status: partial.** Reuse: the stall watchdog exists; a full "session health → auto-recover"
  policy is new (ROADMAP R3).
- **Automatic startup** — X3Pro `service/BootReceiver.kt` (wireless-only, pref-gated). open-headunit
  has "Connect when plugged in" + intent-based automation (`headunit://connect?ip=`). **Status:
  implemented (wireless).** USB relies on OS attach flow.
- **Compatibility database** — does not exist in X3Pro. F-Auto's wireless-adapter compatibility
  mode (Auto/On/Off, guessed from BT name) and open-headunit's per-unit transport routes
  (ZLink/FYT/HCT/ESP32) are prior art. **Status: absent.** Roadmap P1 (data only, low risk).

### UX

- **Customizable dashboard** — X3Pro has a fixed tile grid (`CarHomePresentation`). OpenDashboard
  (design-canvas scaling, editor patterns, `docs/HANDOFF.md` scaling rule) and F-Auto (Classic vs
  Dusk layouts, collapsible rail) are the models. X3Pro already uses a 540dp design canvas scaled
  by `FitHeightCanvas` — same idea as OpenDashboard's, so the canvas pattern is already in-house.
  **Status: partial (fixed layout).** Roadmap P2.
- **Split-screen nav + media** — X3Pro renders one mode at a time (`CarDisplay.Mode`). F-Auto's
  "Map+Music" home toggle is the prior art. **Status: absent.** Roadmap P2, car-screen layout work.
- **Themes** — X3Pro has one theme + car background pref (`ui/theme/Theme.kt`, `car_background`).
  F-Auto ships 6 themes × 2 layouts. **Status: partial.** Roadmap P2.
- **Automatic day/night** — X3Pro `aa/NightMode.kt` (sun-position formula) is wired into the AA
  session (`AaSessionProbe.kt:534` night_mode sensor push) but the car UI itself is not themed by
  it. **Status: partial (AA side only).** Cheap win: drive car-UI theme from the same source.
- **Floating quick controls** — F-Auto's collapsible glass rail / "continue playing" pill.
  **Status: absent.** Roadmap P2.
- **Configurable widgets** — OpenDashboard's app-grid favorites + widget cards; F-Auto's widget
  home. **Status: absent** (fixed tiles only). Roadmap P2/P3.

### Smartphone integration

- **Media session integration** — X3Pro: `MediaListenerService` + `NowPlayingInfo` (title/artist
  only, 3 s refresh on car home). F-Auto/BetterAuto: full media players with browse trees,
  queue control. **Status: partial (now-playing display only).** Roadmap P3: control needs
  `MediaSession` transport controls — feasible for own-player apps (radio/Quran already use media3).
- **Notification center** — X3Pro's notification listener *deliberately* reads nothing
  (`MediaListenerService` only holds the permission). F-Auto reads notifications for messaging
  (WhatsApp/Signal/SMS read-aloud, answer parked). **Status: absent (by design).** Roadmap P3,
  privacy-sensitive; needs explicit opt-in + car-side restrictions.
- **WhatsApp read-aloud** — F-Auto pattern (notification content → TTS). **Status: absent.**
  Roadmap P3; depends on notification center above; driving-restriction gating required.
- **Favorite contacts** — F-Auto phone panel (recent calls, starred contacts, dial pad; telephony
  routing through car BT HFP). **Status: absent** (X3Pro has no telephony surface). Roadmap P3,
  needs `READ_CALL_LOG`/`READ_CONTACTS` + dialer intents; call audio already flows via BT.
- **Voice assistant** — X3Pro routes voice through the AA input channel (`AaMicCapture`,
  VOICE_RECOGNITION source) — that *is* the assistant path for AA apps. Steering-wheel button:
  unconfirmed in handoff notes. F-Auto maps the wheel button to the default assistant.
  **Status: partial.** Roadmap: keep as-is; wheel-button mapping needs hardware research.
- **Audio focus / mic routing** — X3Pro: `CarAudioRouter` (A2DP pinning), `aa_audio_route` pref
  (bt_preferred), `AaMicCapture` BT_PREFERRED vs DEVICE_ONLY. **Status: implemented.** open-headunit
  docs on WiFi-assistant drops are worth a diagnostics note; no code reuse.

### Performance

- **Adaptive video resolution / FPS config** — X3Pro: resolution/fps/bitrate prefs + adaptive
  bitrate loop in `CarSession` (`VIDEO_MAX_BITRATE`, 75 fps floor in pull mode, starvation
  fallback). AA side picks from AA's 9 fixed resolution types. **Status: implemented.**
- **Hardware acceleration** — `CarVideoEncoder`/`AaVideoDecoder` are MediaCodec HW. The x264/FFmpeg
  encoder mentioned in handoff round 9 **did not land** (no `CarVideoEncoderX264.kt`, no ffmpeg
  dep). openauto (RaspberryPI) is the prior art for SW encoding — not needed for X3Pro's targets.
  **Status: implemented (HW); SW fallback absent.**
- **Touch latency** — X3Pro coalesces AA move events (30 ms in preview); known unresolved issues:
  `permitSendHIDTouchEvent` OEM log noise, "swipe-wrong-direction" symptom, 10 s stall watchdog.
  F-Auto/F-Auto-class latency work is head-unit-side, not portable. **Status: partial; research item.**
- **Memory/battery optimization** — F-G: wake-lock discipline already in place; open-headunit's
  "pause Wi-Fi scans during connection (Shizuku)" idea maps to X3Pro's wireless link (avoid
  competing scans). **Status: partial; small win.**

### Advanced

- **Apple CarPlay** — only open-headunit has it (experimental, requires user-imported MFi cert;
  built on LIVI). X3Pro targets CarbitLink units that don't speak AA/CarPlay natively; CarPlay on
  these units would mean speaking Apple's protocol to a CarbitLink head unit — **no public evidence
  this is possible; treat as feasibility research only, not a roadmap commitment.** Roadmap: research
  spike, deliverable = written feasibility note, no code.
- **Steering-wheel controls** — key events arrive via CarbitLink `EPBtnCode` (Java-level struct
  confirmed, wire encoding unconfirmed per roadmap.md). openauto handles buttons natively.
  **Status: research item** — capture wheel-button codes first (ProtocolSniffer exists for this).
- **Multi-touch** — AA side already multi-pointer (`AaCarPresentation`); mirror side is gesture-level
  (`onPhoneStroke`). openauto/AA docs support multi-touch fields. **Status: partial (AA ok).**
- **Offline navigation** — F-Auto uses the AndroidX Car App Library for nav apps; X3Pro renders AA
  apps through the receiver instead. Car App Library integration would duplicate AA's own nav.
  **Status: not applicable as scoped; revisit only if AA receiver path is retired.**

## 4. Dependency notes

- X3Pro's dependency set is deliberately small (androidx core/appcompat/preference/recyclerview/
  material, Compose BOM 2024.06.00, media3 1.4.1, junit/mockito). No networking lib (URLConnection
  only), no ffmpeg, no protocol-module dep.
- Candidates if roadmap proceeds: **AndroidX Car App Library** (only if a non-AA nav surface is ever
  built), **TTS** (platform, no dep) for read-aloud, **protobuf** — *avoid*: X3Pro hand-rolls
  `AaProtobuf.Writer` deliberately; adding protoc would contradict the minimal-dep stance.
- Third-party *knowledge* reuse (field numbers, protocol facts) is already governed by
  `claude/claude.md`'s citation rule: aasdk/mrmees (GPL-3.0) facts are cited, never vendored.
  The AA head-unit cert is aasdk's public cert with `assets/aa/PROVENANCE.md` documentation.

## 5. Compatibility constraints (do not break)

1. **Never touch the confirmed transport paths** (`AdbTransport` framing, `PxcChannel` heartbeat,
   `MirrorChannels` frame pull, `CarHello` port 10930) — every byte is evidence-sourced; the
   no-fabrication rule in `claude/claude.md` applies to any new protocol-adjacent code.
2. New features must not add GPS/Bluetooth/USB permissions or listeners that fight the existing
   ones (e.g. F2 rides `CarFeatures`' listener on purpose — second listeners caused drift before).
3. Car screen is a 540dp design canvas scaled by `FitHeightCanvas` — new car UI must fit that rule.
4. RTL/ar-fr locales: every new string needs `strings_car.xml` / `strings_ui.xml` /
   `strings_settings.xml` + `values-fr` + `values-ar`.
5. minSdk 29, CI-only builds (no local JDK) — features must be verifiable by JVM unit tests or
   explicit hardware test plans, since there is no instrumented test setup.