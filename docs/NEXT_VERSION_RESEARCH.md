# Next-version research: seven Android automotive projects

Audited on 2026-12-21 against X3Pro v1.0.8 (`versionCode = 10`, commit `224610a`).

## Scope and method

This document records source-based findings from seven public Android automotive repositories, not screenshots, stars or README claims alone. For each project I inspected the license file, Gradle/build files, source layout and concrete implementation files relevant to X3Pro: car launcher UI, Android Auto receiver behavior, media sessions, widgets, weather, voice, vehicle/OBD data, automation and head-unit integration.

Local clone root used for this audit:

`C:\Users\chekamarue\AppData\Local\Temp\opencode\x3pro-next-research`

X3Pro constraints kept in mind throughout:

- Do not modify or refactor the protected CarbitLink transport stack: `AdbTransport`, `PxcChannel`, `MirrorChannels`, `CarHello`, `CarSession`.
- Preserve working USB AOA, Wi‑Fi Direct, PXC, mirror, Android Auto, touch, audio and reconnect behavior.
- Do not invent undocumented protocol changes or competing listeners.
- Keep minSdk 29, GPL-3.0, English/French/Arabic translations and Arabic RTL support.
- Hardware-gated items must stay research/test-plan only until tested on the real Livan X3 Pro head unit.

## Current X3Pro v1.0.8 baseline

Confirmed from source:

| Area | Current state | Source evidence |
|---|---|---|
| Version/build | `versionCode = 10`, `versionName = "1.0.8"`, minSdk 29, target/compile SDK 34 | `app/build.gradle.kts` |
| Car home | 1920×720 custom View layout with clock/date, GPS speed gauge, middle media/duʿa card, tiles and optional split layout | `app/src/main/kotlin/app/x3pro/video/CarHomePresentation.kt`, `SpeedGauge.kt`, `HomeWidgets.kt` |
| Tile customization | Stable tile IDs, factory catalog, stored order/visibility in preferences, settings editor | `app/src/main/kotlin/app/x3pro/video/CarHomeTiles.kt`, `SettingsActivity.kt`, `CarSession.kt` |
| Media session | Notification-listener-backed active media session; title/artist/play-state holder; previous/toggle/next controls on car home | `MediaListenerService.kt`, `NowPlayingInfo.kt`, `CarHomePresentation.kt` |
| Notifications | Opt-in parked-only messaging feed, in-memory only, no notification logging to disk/diagnostics | `NotificationFeed.kt`, `MediaListenerService.kt` |
| Voice/TTS | Existing WhatsApp read-aloud when parked; no general offline command parser | `MediaListenerService.kt`, `NotificationFeed.kt` |
| Radio/Quran | Internet radio via Radio-Browser and Quran player, routed to car audio path | `radio/RadioApi.kt`, `video/RadioCarPresentation.kt`, `QuranCarPresentation.kt` |
| Trip/diagnostics | GPS-backed trip distance/duration/average/max speed; connection/perf diagnostics | `diagnostics/TripLogger.kt`, `PerfStats.kt`, `ConnectionDiagnosticsActivity.kt` |
| Contacts | Dial activity using `ACTION_DIAL`; no call-service integration found in inspected code | `contacts/ContactsDialActivity.kt` |
| Android Auto receiver | Existing AA implementation under `aa/`; protected transport stack must remain untouched | `aa/*`, `link/AdbTransport.kt`, `link/PxcChannel.kt`, `link/MirrorChannels.kt`, `wireless/CarHello.kt`, `link/CarSession.kt` |
| Privacy | Notification content filtered to messaging apps; no notification-content logging; sensitive permissions optional in manifest | `AndroidManifest.xml`, `NotificationFeed.kt` |

Not found in X3Pro v1.0.8 during this audit:

- Real third-party `AppWidgetHost` embedding.
- Weather provider/card.
- OBD-II/ELM327/BT vehicle data or DTC explanation UI.
- Offline launcher command parser / general voice actions.
- Smart-home/Home Assistant/MQTT/Tasker-style automation API.
- Album-art extraction and artwork-derived visual treatment for the media card.
- Multi-media-session selection with sticky user choice.

## Repository snapshot and license summary

Licenses were checked from local `LICENSE` files and GitHub repository metadata on 2026-12-21.

| Repo | Inspected commit | License found | Reuse decision for GPL-3.0 X3Pro |
|---|---:|---|---|
| Dashline (`metehankaygsz/dashline`) | `64ef23f` | GPL-3.0-only / SPDX headers | Compatible with X3Pro if notices/source obligations are preserved. Clean-room implementation is still safer for small features. |
| AARE (`prototux/AARE`) | `6414325` | GPL-3.0 text; project notes describe GPL-3.0-or-later style compatibility | Compatible with GPL-3.0 X3Pro if obligations are preserved. Do not copy protocol code into protected transport areas without separate review. |
| AutoOSLauncher (`MertCicen/AutoOSLauncher`) | `55d6267` | MIT | Permissive; safest direct adaptation source if attribution is kept. |
| BetterAuto (`simoneluconi/BetterAuto`) | `e66e3fd` | GPLv3 | Compatible with X3Pro GPL-3.0 if obligations are preserved. Good architecture reference, but avoid copying protocol internals into X3Pro’s protected stack. |
| open-headunit (`andreknieriem/open-headunit`) | `9b676f5` | AGPL-3.0 | Not safe for direct code reuse into GPL-only X3Pro. Use as behavioral/protocol research only unless licensing is deliberately revisited. |
| Dashwheel (`deviloufr-ai/Dashwheel`) | `e80fad5` | Custom restrictive “source available” license, no OSI SPDX assertion | Not compatible for code reuse. Current source may be read for product ideas only; do not copy code or assets. |
| car-launcher (`wpfyorg/car-launcher`) | `0f14c7b` | AGPL-3.0-only | Not safe for direct code reuse into GPL-only X3Pro. Use architecture/product inspiration only unless licensing is deliberately revisited. |

Important correction from earlier research notes: open-headunit and car-launcher are AGPL-3.0 in the inspected snapshots, not plain GPLv3. Dashwheel’s current license explicitly forbids copying source into other projects.

## 1. Dashline

### What it is

Minimal Android launcher for aftermarket head units. It targets very old devices through legacy flavors and uses classic Views/ViewBinding rather than Compose.

Source/build evidence:

- `dashline/app/build.gradle.kts`: minSdk 19/21 flavors, Java 8, ViewBinding, minimal dependencies.
- `dashline/app/src/main/java/com/dashline/launcher/*`: launcher home, app drawer, customization and media monitor code.

### Concrete implementations worth noting

| Feature | Source path | Notes |
|---|---|---|
| Real third-party widget hosting | `app/src/main/java/com/dashline/launcher/WidgetHost.kt` | Uses `AppWidgetHost`, `AppWidgetHostView` and user consent via `ACTION_APPWIDGET_BIND`. Main-thread lifecycle code. |
| Keyless weather | `app/src/main/java/com/dashline/launcher/WeatherRepository.kt` | Open-Meteo forecast/current weather, no API key, throttled refresh. |
| Media monitor with artwork and seek data | `app/src/main/java/com/dashline/launcher/MediaMonitor.kt` | Active media session selection, title/artist/art/package, duration and estimated position. |
| App drawer/search/hiding | `AppRepository.kt`, `AppDrawerActivity.kt` | Launcher activity query and locale-aware collation. |
| Live customization preview | `CustomizeActivity.kt` | Inflates real home layout for preview instead of a mockup. |

### X3Pro compatibility assessment

- **Good fit:** weather card, artwork/progress media card, third-party widget host as an experimental launcher feature.
- **Caution:** Dashline’s old minSdk strategy is not relevant to X3Pro because X3Pro must stay minSdk 29.
- **License:** GPL-3.0-only; direct code reuse is possible with compliance, but small features can be implemented independently using public Android APIs.

## 2. AARE

### What it is

Open-source Android Auto replacement for the phone side. It implements a large AAP protocol surface and has many projection/audio/certificate features.

Source/build evidence:

- `AARE/app/build.gradle.kts`: Compose, Media3 session/ExoPlayer, Car App Library, Shizuku, minSdk 23.
- `AARE/aap/*`: protobuf-based AAP module.
- `AARE/app/src/main/java/net/prototux/aare/*`: projection service, car session, transport, OBD and calibration code.

### Concrete implementations worth noting

| Feature | Source path | Notes |
|---|---|---|
| Touch calibration math | `app/src/main/java/net/prototux/aare/car/calibration/TouchCalibration.kt` | 10-parameter affine map plus visible-area margins; pure/testable. |
| OBD/ELM327 read-only data | `car/obd/Elm327.kt`, `car/obd/ObdReader.kt`, `car/CarData.kt` | Read-only ELM327 mode 01 PIDs and simulator support. |
| Dashboard faces/cards | `faces/FaceStore.kt` | User-customizable JSON card files with atomic writes. |
| Smart-home presets | `home/HomePresets.kt`, `home/HomeModel.kt` | Home Assistant REST/webhook and MQTT command/state ideas. |
| Audio routing fallbacks | `audio/PcmSources.kt`, `audio/CarAudioOut.kt`, `audio/MicRouter.kt` | Multiple paths depending on privileges; not relevant to X3Pro’s protected CarbitLink transport. |
| UI config merge semantics | `aap/src/main/kotlin/net/prototux/aare/aap/channels/UiConfigUpdate.kt` | Protocol-level behavior only; research/test-plan for X3Pro, not a direct change target. |

### X3Pro compatibility assessment

- **Good fit:** pure calibration math as a future user-facing diagnostic/calibration tool if hardware capture confirms need.
- **Research only:** AAP protocol/channel details, audio routing and certificate behavior. Do not touch X3Pro’s protected transport stack or add speculative protocol changes.
- **License:** GPL-compatible, but protocol code should be treated separately because X3Pro uses CarbitLink/EasyConnection plus existing AA receiver code.

## 3. AutoOSLauncher

### What it is

Simple landscape car launcher with app menu, media controls, GPS/trip features and a session-scoped software equalizer.

Source/build evidence:

- `AutoOSLauncher/app/build.gradle.kts`: AndroidX, lifecycle coroutines, minSdk 23, Java 11.
- `AutoOSLauncher/app/src/main/java/com/autoos/launcher/*`: flat Activity-based launcher code.

### Concrete implementations worth noting

| Feature | Source path | Notes |
|---|---|---|
| Session-scoped software EQ | `EqManager.kt` | Uses `android.media.audiofx.Equalizer` on player-announced sessions; explicitly avoids global session 0. |
| Media artwork repository | `MediaArtworkRepository.kt` | Holds album art bitmap, title/artist/art URI/source package and notification-access state. |
| Trip timer | `TripTimer.kt` | Simpler than X3Pro’s existing trip logger. |
| Speed-limit matcher | `SpeedLimitMatcher.kt` | Location + SQLite matching; likely needs careful data/legal review before any X3Pro use. |

### X3Pro compatibility assessment

- **Best immediate candidate:** album-art/media metadata enrichment and session-scoped EQ are small, local and outside the protected transport stack.
- **Caution:** speed-limit data sources can have licensing/accuracy issues; treat as research unless a trustworthy source is chosen.
- **License:** MIT; most reusable of all seven repos if attribution is preserved.

## 4. BetterAuto

### What it is

Advanced custom launcher/Android Auto implementation with Compose UI, widgets, map/navigation, media, voice, smart home and vehicle data features.

Source/build evidence:

- `BetterAuto/app/build.gradle.kts`: Compose, protobuf, Media3 session, Palette, Shizuku, OkHttp, MapLibre, minSdk 29, Java 17.
- `BetterAuto/app/src/main/java/com/simoneluconi/betterauto/*`: feature-separated packages for `aap`, `car`, `media`, `voice`, `smarthome`, `ui/widgets`, `map`.

### Concrete implementations worth noting

| Feature | Source path | Notes |
|---|---|---|
| Widget dashboard editor | `ui/widgets/HomeEditor.kt`, `WidgetArea.kt`, `HomeWidgets.kt`, `HomeGeometry.kt` | Configurable widget-based home, layout/editor stack. |
| Weather via hosted phone widget | `home/WeatherWidgetHost.kt`, `home/WeatherProviders.kt`, `ui/widgets/WeatherWidget.kt` | Finds installed weather widgets by package/class/label heuristics; tests in `WeatherProvidersTest.kt`. |
| Media and artwork | `media/MediaListenerService.kt`, `NowPlaying.kt`, `Artwork.kt`, `MediaLibrary.kt`, `PlayerButtons.kt` | Rich media UI and artwork handling. |
| Voice commands | `voice/CommandParser.kt`, `Speech.kt`, `Dictation.kt`, `VoiceAssistant.kt`, `CarMicPipe.kt` | Offline-ish command parser for call/play/pause/open/navigation/notification actions. |
| DTC explanation | `car/FaultCodes.kt`, tests in `app/src/test/java/.../FaultCodesTest.kt` | Parses text/binary OBD-II codes and explains generic structure with localized catalog. |
| Vehicle data merge | `car/VehicleData.kt`, `VehicleMerger.kt`, `CarState.kt`, `CarGps.kt`, `CarMotion.kt` | Combines multiple sources into UI-readable state. |
| Smart home/geofence | `smarthome/SmartHomeProvider.kt`, `ArrivalWatcher.kt`, `Geofence.kt`, `homeassistant/HomeAssistantProvider.kt` | Home Assistant and arrival/garage/gate scenes. |
| Touch calibration | `car/TouchCalibration.kt`, `ui/launcher/TouchCalibrationOverlay.kt` | Similar affine calibration idea to AARE. |

### X3Pro compatibility assessment

- **Strongest product inspiration** for premium dashboard, voice commands, smart home and DTC explanation.
- **Good fit after isolation:** weather widget host selection, DTC parser/explainer as pure logic, media artwork state, command parser as pure tests.
- **Caution:** BetterAuto’s AAP/transport code must not be mixed into X3Pro’s protected CarbitLink stack. Use it as reference, not a drop-in protocol source.
- **License:** GPLv3; compatible with X3Pro if obligations are preserved.

## 5. open-headunit

### What it is

Android Auto receiver/head-unit app with broad wired/wireless AA support, native decoding/audio paths and many vendor-specific integrations.

Source/build evidence:

- `open-headunit/app/build.gradle.kts`: NDK/CMake, protobuf, Conscrypt/BouncyCastle, Shizuku/libsu, minSdk 16/21 flavors.
- `open-headunit/app/src/main/java/com/andrerinas/openheadunit/*`: large AA receiver codebase.

### Concrete implementations worth noting

| Feature | Source path | Notes |
|---|---|---|
| Intent contract for keys/location/media/navigation | `contract/src/main/java/com/andrerinas/openheadunit/contract/HeadUnitIntent.kt` | Broadcast/intent surface for external integrations. |
| AA navigation status handling | `aap/AapNavigation.kt`, `AapNavigationHelper.kt`, `protocol/proto/NavigationStatus.java` | Navigation-status channel dispatch and UI/broadcast handling. |
| Service discovery capability snapshot | `aap/protocol/messages/ServiceDiscoveryResponse.kt` | Codec/audio/nav/media/BT capabilities announced at session setup. |
| Version negotiation policy | `AapVersionNegotiation.kt`, `GalVersionPolicy.kt` | Conservative modern-profile request and legacy retry idea. |
| Transport abstraction | `connection/projection/ProjectionConnection.kt`, USB/socket implementations | Useful architecture reference only; X3Pro transport stack is protected. |
| Vendor key/car integrations | `connection/carkey/fyt/*`, other vendor receivers | Hardware-specific and often root/proprietary; research only for X3Pro. |
| Second-screen output docs | `tools/second-screen/BUILDERS-GUIDE.md`, `USB-DISPLAY-PROTOCOL.md` | Interesting but separate product surface, not near-term. |

### X3Pro compatibility assessment

- **Research/test-plan only** for protocol behavior because AGPL and reverse-engineered AA internals create license/compatibility risk.
- **Potential future idea:** navigation status display or media playback status display if X3Pro can observe it through existing supported receiver paths without changing protected transport code.
- **Do not copy** open-headunit code into X3Pro unless licensing is deliberately revisited.

## 6. Dashwheel

### What it is

Very broad head-unit launcher/product with dashboards, OBD/CAN/TPMS, phone link, second screen, automation and AI features. Current source is public but not open source.

Source/build evidence:

- `Dashwheel/app/build.gradle.kts`: Compose, MapLibre, Filament, OkHttp/Gson, Shizuku/dadb/HiddenApiBypass in GitHub flavor, minSdk 28.
- `Dashwheel/LICENSE`: custom restrictive license; explicitly says source is not open source and copying into other projects is not allowed.

### Concrete implementations worth noting as product inspiration only

| Feature | Source path | Notes |
|---|---|---|
| Dashboard templates/design system | `DashboardGrid.kt`, `DashboardModel.kt`, `DashDesigner.kt`, `WidgetCatalog.kt`, `WidgetDesigns.kt` | Rich template/share/import direction. |
| Automation broadcast API | `Automation.kt` | Tasker/MacroDroid/Automate-style commands/events. |
| OBD gauges and demand-driven polling | `vehicle/Gauges.kt`, `ObdData.kt`, related vehicle files | UI asks for keys; subscription drives polling. |
| AI client/mechanic | `AiClient.kt`, `AiMechanic.kt` | Provider abstraction and warning-light explanation ideas. |
| Vendor radio integration | `unit/TopwayRadio.kt` | Hardware-specific OEM radio path. |

### X3Pro compatibility assessment

- **Do not reuse code or assets.** Current license blocks copying into X3Pro.
- **Good product benchmark** for automation, dashboard templates, AI mechanic and vehicle companion concepts.
- Any X3Pro implementation must be clean-room and avoid Dashwheel-specific naming/structure where possible.

## 7. car-launcher

### What it is

Compose-based Android car launcher with feature-first architecture, media session selection, trip recording/history and OBD repository abstractions.

Source/build evidence:

- `car-launcher/app/build.gradle.kts`: Compose BOM, DataStore Preferences, coroutines, minSdk 28, Java 17.
- `car-launcher/app/src/main/java/org/wpfy/carlauncher/*`: feature-first packages under `core`, `data`, `design`, `feature`.

### Concrete implementations worth noting

| Feature | Source path | Notes |
|---|---|---|
| Design tokens/layout system | `design/theme/CarTokens.kt` | Radius/type/shape tokens for consistent surfaces. |
| Platform capability detection | `core/platform/PlatformDetector.kt` | Device/head-unit capability checks. |
| Pinned app persistence | `data/persistence/PinnedAppsRepository.kt` | Persisted pinned apps/library behavior. |
| Multi-session media selection | `feature/media/ActiveMediaSelection.kt`, `MediaSessionController.kt`, `MediaSessionSelection.kt` | Sticky source selection and active session control. |
| Trip recorder/history/GPX | `feature/trip/TripRecorder.kt`, `TripRepository.kt`, `TripGpx.kt`, `TripStats.kt` | More persistent trip pipeline than X3Pro’s current in-memory/session summary. |
| OBD repository lifecycle | `feature/obd/ObdRepository.kt`, `ObdRepositoryFactory.kt`, `ObdModels.kt` | Good interface shape for start/select/disconnect/read/clear lifecycle. |

### X3Pro compatibility assessment

- **Architecture inspiration only** unless AGPL licensing is deliberately accepted.
- **Good ideas:** explicit repository interfaces, persistent trip history, sticky media selection and design tokens.
- **Do not copy** code into GPL-only X3Pro without a license decision.

## Cross-repo feature map for X3Pro

| Focus area | Best references | X3Pro current gap | Recommended treatment |
|---|---|---|---|
| Premium dashboard | BetterAuto widget editor, Dashline live preview/customization, car-launcher design tokens | Tile order/visibility and middle-card toggles exist, but no full widget grid/editor or third-party widgets | Roadmap in phases; start with pure layout/model tests before UI rewrite. |
| Advanced media center | AutoOSLauncher artwork/EQ, Dashline media monitor, BetterAuto media/artwork, car-launcher sticky selection | X3Pro has title/artist/play state and transport controls, but no art, progress, source selection or EQ | Highest-value near-term candidate; isolate from transport. |
| AI/voice | BetterAuto command parser/voice, Dashwheel AI client/mechanic | X3Pro only has parked WhatsApp TTS | Split into offline command parser (safe) and cloud AI/OBD explanation (privacy/hardware gated). |
| Vehicle companion/OBD-II | AARE ELM327, BetterAuto DTC explainer, Dashwheel gauges, car-launcher OBD repository | X3Pro has GPS trip only; no vehicle bus/OBD data | Roadmap behind explicit opt-in and hardware test plan; read-only first. |
| Smart automotive experience | BetterAuto smart home/geofence, Dashwheel automation, open-headunit intent contract | No Tasker/HA/MQTT or arrival scenes | Roadmap as opt-in external integration; avoid broad permission creep. |
| Advanced Android Auto integration | open-headunit/BetterAuto/AARE protocol references | X3Pro already has AA receiver; protected stack must remain stable | Research/test-plan only unless a narrow, documented, hardware-verified issue exists. |

## Recommended post-1.0.8 direction

1. **Ship small, isolated media improvements first**: album art, duration/position if available, source package label and pure tests for metadata extraction. This improves the “premium dashboard/media center” feel without touching transport.
2. **Add a pure offline command parser prototype** with tests before any microphone/voice UI. Keep it launcher-local and opt-in.
3. **Prototype weather as keyless Open-Meteo or hosted widget selection**, behind explicit location permission and off by default.
4. **Design OBD/DTC as read-only and hardware-gated**: start with pure DTC parsing/explanation tests, then an ELM327 adapter plan, then real-car validation.
5. **Keep AA protocol work in research mode** until a concrete X3Pro hardware failure or documented compatibility requirement justifies touching that area.