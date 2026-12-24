# LUN-Gx3pro Comparative Audit

> **Date:** 2026-12-24 · **Method:** full source clones of both repositories
> (our `main` @ `a9dd9c5` = v1.5.6; LUN `main` @ `a2861b3`), file-by-file
> diff of all 58 shared Kotlin files, manifest/dependency/build-config
> comparison, website claims verified against source. No repository was
> modified during the audit (clones were made in a temp directory).

## 1. Executive summary

**LUN-Gx3pro is not a competitor — it is a fork of the same upstream
codebase** (`osnmoh007/X3Pro` → `JObersi10/CarAALink`), and in fact the
shared-file diff shows our tree and LUN's tree have been diverging from a
common ancestor that already contained 58 identical-path Kotlin files.
Both apps share: CarbitLink/EasyConnection/QDLink transport, USB AOA,
Wi-Fi Direct wireless, H.264 mirroring, Quran, radio, YouTube account,
onboarding, Compose phone UI, and Media3 audio.

The headline finding: **LUN's published source does not match its
advertised v1.9.2 release.** The tag `v1.9.2` (and `v1.9.1`) points at
commit `a2861b3`, whose own commit message and `app/build.gradle.kts`
declare **v1.8.0** (versionCode 55, `applicationId com.lun.gx3pro`).
LUN's website advertises v1.9.2 with features (a theme gallery preview,
YouTube Music emphasis) that are not distinguishable from the v1.8.0
source. Additionally, tags `v1.3.0`–`v1.6.1` all point at a single
commit `fc40c93`, and the whole history is two squashed "clean public
source" commits — there is no real version history to audit.

**LUN has no Android Auto receiver.** Its README and release notes
(v1.7.13) explicitly say Android Auto was *removed* for a lighter build.
Our `aa/` package (TLS, framing, protobuf, video, audio, mic, touch,
reconnection) is the single largest architectural advantage we hold,
and LUN's `protocol/` module is an intentionally empty placeholder
object. LUN's strengths are entirely in the **car-display UX layer**:
prayer times, a Gemini voice assistant with offline gating, theme/icon
packs, ambient edge lighting, and a CVT dashboard driven by a Bluetooth
ELM327 client.

**Recommendation:** do not copy LUN's transport/session code — ours is
a superset (AA + mirror). Adopt selectively from the UX layer
(prayer times, voice gating pattern, theme packs, OBD-II read-only
client, ambient edge, CVT dashboard), in the order of §7.

---

## 2. Source completeness & build configuration

| Aspect | Ours (v1.5.6, `a9dd9c5`) | LUN (HEAD `a2861b3`, claims v1.9.2) |
|---|---|---|
| Declared version in `app/build.gradle.kts` | `versionCode 28`, `1.5.6` | `versionCode 55`, `1.8.0` — **does not match v1.9.2 tag** |
| `applicationId` | `app.x3pro` | `com.lun.gx3pro` (renamed in v1.8.0) |
| compileSdk / minSdk / targetSdk | 34 / 29 / 34 | 34 / 29 / 34 (identical) |
| Modules | `:app` only | `:app` + `:protocol` |
| `protocol/` module | n/a | **One 13-line empty `object CarbitLinkProtocol`** — an explicit "intentionally empty isolation boundary", no implementation |
| Dependencies | Compose BOM 2024.06.00, Material 1.12.0, Media3 1.4.1, junit, mockito, `org.json` test dep | Identical except **no `org.json` test dep** and adds `:protocol` (empty) |
| Submodules | none | none |
| Git history | full release history (tags v1.5.0–v1.5.6 each on distinct commits) | **2 commits total**, both "clean public source" squashes; tags v1.3.0–v1.6.1 recycled to one commit |
| Assets | `assets/aa` (AA cert/key material), `assets/cars.json` | `assets/prayer` (4.4 MB city DB), `assets/wallpapers` (3× 21:9 JPGs), `assets/quran`, **no `assets/aa`** (deleted in v1.7.14) |
| CI | GitHub Actions: `testDebugUnitTest` + `assembleDebug` | Same, plus `lintDebug` |
| Kotlin files / LOC | 137 files, ~20,152 LOC main | 112 files, ~23,478 LOC main |
| Unit tests | **36 test files, ~2,612 LOC** | 13 test files, ~929 LOC |
| License | (see repo LICENSE) | GPL-3.0, credits osnmoh007/X3Pro → JObersi10/CarAALink → opencardev/aasdk |

**Website verification (lun-gx3pro.github.io):** claims "تحميل v1.9.2",
a v1.9.2 theme-gallery preview, "عداد CVT", OBD-II, prayer times,
Gemini assistant, 3 built-in 21:9 wallpapers, and a security card
claiming minSdk 29 / targetSdk 34 / `allowBackup` off / read-only OBD.
The SDK/backup/OBD claims are accurate for the v1.8.0 source. The
v1.9.2-specific presentation is **not verifiable from published
source** — the source *is* v1.8.0. The theme-pack catalog URL
(`lun-gx3pro.github.io/themes/catalog.json`) is referenced by code but
cannot be validated from the repo alone.

**Missing/generated components:** LUN ships no `.aar`/`.jar` binaries;
nothing is generated at build time beyond standard Gradle outputs.
The empty `:protocol` module is the only "missing" piece — it is a
deliberate stub, not a packaging error.

---

## 3. Architecture comparison

### 3.1 Android Auto receiver & protocol
- **Ours:** full hand-written AA stack in `app/x3pro/aa/` (17 files,
  ~3,500 LOC): `AaTlsChannel`/`AaTlsReceiver` (TLS with pinned cert),
  `AaFraming`, `AaProtobuf`, `AaSessionProbe` (1,084 LOC — handshake,
  service discovery, AV ACK, touch, video sink), `AaVideoDecoder`,
  `AaAudioPlayer`, `AaMicCapture`, `AaServiceDiscovery`,
  `AaReconnectBus`, `AaIdentity`, `H264Sps`, `NightMode`, version and
  session probes. `CarSession` has an `aaDirect` fast path
  (`DIRECT_PULL_QUEUE`) and an `aaWatchdog` tick.
- **LUN:** **none.** No `aa/` package, no `assets/aa`, manifest still
  declares `com.google.android.projection.gearhead` (leftover), and
  v1.7.13 release notes state Android Auto was deleted entirely.
  `protocol/CarbitLinkProtocol.kt` is an empty placeholder.

### 3.2 CarbitLink / EasyConnection / QDLink, USB AOA, Wi-Fi Direct
Both share the same transport architecture (`link/AdbTransport.kt`,
`PxcChannel.kt`, `MirrorChannels.kt`, `SocketTransport.kt`,
`CarTransport.kt`, `CarSession.kt`, `usb/UsbAccessoryConnection.kt`,
`wireless/WirelessLink.kt`, `wireless/CarHello.kt`,
`wireless/NearbyDevices.kt`). These 47 of 58 shared files differ, but
the deltas are feature wiring (tiles, weather, voice), not protocol
work — LUN's `CarSession.kt` diff is dominated by prayer/voice/theme
hooks; ours adds the AA-direct path and tile badges. Neither has
per-session crypto/auth for CarbitLink — both rely on ADB-over-TCP
port 5555 + PXC channels exactly as the upstream did.

### 3.3 Video / audio / microphone / touch
Shared: `video/VideoEncoder.kt`, `CarVideoEncoder.kt`,
`CarAudioRouter.kt`, `MirrorPresentation.kt`, `CarDisplay.kt`.
Ours adds `AaVideoDecoder`/`AaAudioPlayer`/`AaMicCapture` (AA media).
LUN adds `voice/BluetoothMicRouter.kt` (Bluetooth HFP mic routing for
the assistant) and `voice/SilentMicMonitor.kt` (energy-gated
`AudioRecord` wake-up, see §5). Touch handling is shared via
`CarSession` + `CarNavBar`; LUN's `CarMotion.kt` adds press-scale
animation only.

### 3.4 Reconnection, watchdogs, session lifecycle
Shared: `UsbLinkForegroundService`, `CarSession` reconnect loops,
`ConnectionState`. Ours: `AaReconnectBus`, `aaWatchdog` tick,
`BootReceiver`, `CarCompat`, reconnect-policy tests
(`CarProfilesReconnectPolicyTest`). LUN: `wireless/BluetoothAutoConnectReceiver`
(A2DP/ACL connect triggers auto-connect), `usb/UsbAttachReceiver`
(USB accessory attach → auto-start), `AppIntegrityGuard` signature
check at startup. **LUN's USB/BT attach auto-connect is a genuine
gap in ours** — ours waits for the user or ACTION_MAIN auto-start.

### 3.5 Dashboard rendering & customization
- **Ours:** `CarHomePresentation` + pure `HomeLayout` plan rules,
  `DashboardMode` (driving detection), `HomeWidgets`, `TileBadges`,
  `QuickControls`, `DynamicWallpaper` (Pixabay), `SpeedGauge`,
  `WeatherCard` (Open-Meteo + cache).
- **LUN:** `CarHomePresentation` + `WeatherProvider` (127 LOC,
  simpler than our `WeatherCard`), `TileIconThemes` (4 icon shapes:
  free/circle/rounded-square/hexagon, accent color),
  `ThemePackManager` (downloadable `.zip` theme/icon/wallpaper packs
  from a catalog, zip-slip protected), `AmbientEdgeView` (animated
  RGB edge lighting + `Visualizer` music reactivity),
  `CarDoorsEffectView`, `SiriGeminiOrbView`, `WordPillsFlowView`,
  `CarPreviewActivity` (phone-side preview of the car UI),
  `SettingsCarPresentation` (968 LOC — full settings rendered on the
  car screen, 4 sections), `CvtDashboardPresentation` (0–220 km/h
  CVT gauge with P R N D S + OBD-II readings), `ReadingsCarPresentation`.

### 3.6 OBD-II
- **Ours:** `vehicle/Obd.kt`, `ObdTransport.kt` (126 LOC),
  `ObdCompanionActivity`, `DtcParser` — Bluetooth ELM327, read-only
  PIDs + DTC parse, plus tests.
- **LUN:** `obd/ObdClient.kt` (357 LOC, single thread + Handler
  callback, 2.5 s reconnect backoff): live polling of speed/RPM/
  coolant/load/`ATRV`, mode-03 DTC scan with "positive reply only"
  guard, and a **read-only advanced diagnostics** routine (ELM327
  identity, supported-PID map, VIN probe, UDS `22 F190` read-only
  BCM header probe with `ATSH7DF` restore) saving a text report to
  `filesDir/diagnostics/`. `clearFaults()` clears the *display* only —
  no service-04 write. This is strictly more capable than ours and
  is the best single file to port.

### 3.7 Weather, wallpapers, assets
Both use Open-Meteo (keyless). LUN's `WeatherProvider` is a thin
fetch+cache; ours' `WeatherCard` has forecast days, stale/loading
states, JSON cache round-trip. LUN bundles 3 21:9 wallpapers and a
theme-pack system; ours has `DynamicWallpaper` (Pixabay, off by
default). Neither is clearly superior; LUN's offline bundled
wallpapers are more robust than our network dependency.

### 3.8 Voice assistant & external integrations
- **Ours:** `voice/CommandParser.kt` — local, offline command parsing
  only (136 LOC). No cloud assistant, no wake word.
- **LUN:** a full stack: `VoiceBrain` (318 LOC — fixed offline-first
  decision order: local action → host-screen command → OFFLINE mode →
  no-key → no-network → Gemini with 12 s budget, always degrading to
  a friendly local reply), `GeminiClient` (231 LOC, REST),
  `VoiceCommandRouter`, `QuranVoiceControl`, `VoiceOverlayController`
  (769 LOC — overlay, word pills, orb), `GeminiAssistantPresentation`,
  `SilentMicMonitor` + `EnergyGate` (pure, unit-tested adaptive
  threshold), `BluetoothMicRouter`, `CarTelemetryStore` (cached
  weather/speed for offline voice answers), `ConnectivityGate`,
  `EnergyGate`. API key stored via `KeystoreCrypto`
  (AndroidKeyStore AES/GCM). This is LUN's most developed subsystem
  and the largest capability gap vs ours.

---

## 4. Feature gap matrix

### 4.1 Features LUN has, we do not

| Feature | LUN source | Implemented? | Deps / permissions | Compatibility notes | Complexity |
|---|---|---|---|---|---|
| Prayer times (offline solar algorithm, 4.4 MB city DB, method angles) | `prayer/PrayerTimes.kt`, `PrayerCityDb.kt`, `CityIndex.kt`, `PrayerPrefs.kt`, `PrayerMethods.kt`, `PrayerCarPresentation.kt`, `settings/PrayerLocationActivity.kt`, `assets/prayer/` | Yes, fully (pure Kotlin, offline) | Location (optional, IANA tz derived); no API key | Pure math port — hardware-independent; city DB is a data asset, not code | **Low–Medium** |
| Gemini voice assistant (offline-first `VoiceBrain`, 12 s budget, graceful fallback) | `voice/VoiceBrain.kt`, `GeminiClient.kt`, `VoiceCommandRouter.kt`, `QuranVoiceControl.kt`, `video/VoiceOverlayController.kt`, `GeminiAssistantPresentation.kt`, `SiriGeminiOrbView.kt`, `WordPillsFlowView.kt` | Yes (needs user-supplied Gemini API key) | `RECORD_AUDIO`; `INTERNET`; Keystore | Works offline for commands; degrades cleanly. Key handling via `KeystoreCrypto` worth copying | **High** (assistant UI ~1,100 LOC + voice core ~800 LOC) |
| Silent wake-word gate (energy-based, adaptive threshold, no continuous recognizer) | `voice/SilentMicMonitor.kt`, `EnergyGate.kt` (pure + tested), `BluetoothMicRouter.kt` | Yes | `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, Bluetooth HFP | Avoids recognizer beeps/focus ducking; battery-friendlier than always-on ASR | **Medium** |
| OBD-II advanced diagnostics (read-only UDS probe, report file) | `obd/ObdClient.kt` (whole file), `video/ReadingsCarPresentation.kt` | Yes (requires ELM327 BT adapter) | `BLUETOOTH_CONNECT` | Read-only by design; our `vehicle/` stack can absorb it | **Low** (port one file + UI) |
| CVT dashboard (0–220 km/h, P R N D S, OBD-II live) | `video/CvtDashboardPresentation.kt` (490 LOC), `CarDoorsEffectView.kt` | Yes | OBD-II adapter for readings; gear state from OBD/app settings | Livan/Geely CVT only; our `SpeedGauge` is the base | **Medium** |
| Downloadable theme/icon/wallpaper packs (`.zip` + remote catalog) | `video/ThemePackManager.kt`, `ThemePackPaths.kt`, `TileIconThemes.kt` | Yes (catalog hosted on lun-gx3pro.github.io; local import also supported) | `INTERNET`; zip-slip guards present (MAX_ENTRY/TOTAL_BYTES) | Catalog is LUN-hosted — adopting means hosting our own catalog or import-only | **Medium** |
| Ambient edge lighting (RGB sweep + Visualizer music reactivity) | `video/AmbientEdgeView.kt` (315 LOC) | Yes | `RECORD_AUDIO` for visualizer (optional) | Continuous animation — conflicts with our no-continuous-animation rule; gate behind a setting | **Low–Medium** |
| Settings rendered on car screen (4-section) | `video/SettingsCarPresentation.kt` (968 LOC) | Yes | none extra | Duplicates phone Settings; useful for the head unit, heavy | **High** |
| Phone-side car-screen preview | `video/CarPreviewActivity.kt` | Yes | none extra | Reuses `CarHomePresentation` builder | **Low** |
| App integrity signature guard | `security/AppIntegrityGuard.kt` | Yes (SHA-256 cert check) | none | Cheap, defense-in-depth; ours has no equivalent | **Low** |
| Keystore-encrypted API keys | `settings/KeystoreCrypto.kt` | Yes (AES/GCM, migrates plaintext) | none extra | Directly applicable to our Pixabay key | **Low** |
| BT/USB attach auto-connect | `wireless/BluetoothAutoConnectReceiver.kt`, `usb/UsbAttachReceiver.kt` | Yes | `BLUETOOTH`/`BLUETOOTH_CONNECT`, USB accessory intent | Fills a real gap: ours only auto-starts on ACTION_MAIN / manual tap | **Low** |
| Quran favorites | `quran/QuranFavorites.kt` | Yes | none | Our `QuranCatalog` lacks favorites | **Low** |
| Car guide / help presentation | `video/CarGuidePresentation.kt` (353 LOC) | Yes | none | On-car help pages | **Low** |
| Telemetry store for offline voice answers | `voice/CarTelemetryStore.kt`, `TelemetryRules.kt` | Yes | none | Only useful with the voice stack | **Low** |

### 4.2 Features we have, LUN does not

| Feature | Our source | Why it matters |
|---|---|---|
| **Android Auto receiver** (TLS, framing, protobuf, video/audio/mic/touch, reconnect watchdog) | `aa/*` (17 files), `video/AaCarPresentation.kt` | The core reason users install this app; LUN deleted it |
| AA direct video fast path in `CarSession` (`DIRECT_PULL_QUEUE`, `aaWatchdog`) | `link/CarSession.kt` | Lower latency AA mirroring |
| `BootReceiver` (auto-start after reboot) | `service/BootReceiver.kt` | LUN relies on attach receivers only |
| Contacts dialer | `contacts/ContactsDialActivity.kt` | `READ_CONTACTS` permission; LUN has none |
| Diagnostic bundle export + head-unit inspector | `diagnostics/DiagnosticBundle.kt`, `HeadUnitInspectorActivity.kt` | Field debugging; LUN has a sniffer but no bundle |
| `DashboardMode` (driving detection → auto layout) | `video/DashboardMode.kt`, `HomeLayout.kt` | Safety-oriented layout switching |
| `QuickControls` strip, `TileBadges` (AA/link/mirror state), `MediaCenter`, `NavHint`, `NotificationFeed` | `video/QuickControls.kt`, `video/TileBadges.kt`, `widgets/*` | Richer home UX than LUN's tile grid |
| `DynamicWallpaper` (Pixabay, off by default) | `video/DynamicWallpaper.kt` | LUN only has 3 bundled wallpapers + packs |
| `CarCompat` / reconnect-policy tests | `settings/CarCompat.kt` | Per-car compatibility handling |
| `NightMode` for AA | `aa/NightMode.kt` | AA night mode; LUN's night mode is prayer-time-driven for its own UI only |
| Stronger test coverage | 36 test files / ~2,612 LOC vs LUN's 13 / ~929 | Our `aa/`, `vehicle/`, `video/` logic is covered; LUN tests mostly `link/` + voice logic |
| `org.json` JVM test dependency | `app/build.gradle.kts` | Lets us test JSON cache code properly (LUN's `WeatherProvider` cache code is untested for this reason) |

---

## 5. Code quality & reliability

**Strengths (both):** shared lineage, no TODO/FIXME debt in either
tree, CI runs unit tests before build, `runCatching` used liberally,
read-only OBD policy in both, zero analytics/ads.

**Ours is stronger on:**
- **Testing:** 2.8× the test LOC, and tests cover the riskiest code
  (AA framing/protobuf/TLS, OBD parsing, dashboard layout). LUN's
  tests cluster on `link/` and voice logic; its biggest files
  (`CarHomePresentation`, `SettingsCarPresentation`, `ObdClient`
  transport loop) are untested.
- **Lifecycle hygiene:** single-owner tick handler pattern in
  `CarHomePresentation` (replaced roots don't leak handlers — a bug
  we already found and fixed once), detach-scoped receivers.
- **AA robustness:** dedicated reconnect bus, watchdog tick, and
  probes (`AaSessionProbe`, `AaVersionProbe`) with hardware-derived
  constants — LUN has no equivalent surface at all.

**LUN is stronger on:**
- **Security hardening:** `AppIntegrityGuard` (signature SHA-256),
  `KeystoreCrypto` (API keys), non-exported `BluetoothAutoConnectReceiver`,
  tightened `FileProvider`, redaction of keys/MACs/emails in logs
  (v1.7.14), crash-save disabled by default. Ours logs more freely
  and stores the Pixabay key in plaintext prefs.
- **Voice gating design:** `EnergyGate` is pure and unit-tested;
  `VoiceBrain`'s fixed offline-first order is a genuinely good
  pattern (never block local commands on network).
- **OBD safety details:** "positive reply only" DTC guard, header
  restore in `finally`, display-only clear — all better than ours.

**Weaknesses / potential bugs discovered:**

1. **LUN v1.9.2 tag is a lie** (see §2): any user building from the
   v1.9.2 tag gets v1.8.0. This is a release-integrity problem, not
   a code bug — but it means LUN's "latest" features cannot be
   audited from source.
2. **LUN `ObdClient` polls sequentially with 350 ms timeouts + 150 ms
   sleep** — a full cycle is ~1.9 s; acceptable, but the same thread
   also handles DTC/advanced scans, so a scan stalls live readings
   (by design, but undocumented in the UI).
3. **LUN `AmbientEdgeView` runs an infinite `ValueAnimator`** — a
   continuous animation that will drain battery on the head unit;
   ours deliberately avoids continuous animations.
4. **LUN's `protocol/` module is a decoy**: it suggests a clean
   protocol abstraction that does not exist; the real CarbitLink
   code lives inline in `link/`. Copying LUN's structure would
   inherit this fiction.
5. **Both trees share `CarSession`'s ADB-over-TCP assumption** —
   neither verifies the head unit's ADB auth state beyond the
   handshake probe. If the car revokes the pairing, both fail the
   same way (known issue, not a regression).
6. **LUN `WeatherProvider` (127 LOC) is strictly weaker than ours**
   (no forecast, no stale/loading states, no cache round-trip) —
   do not port it; port the *idea* of a single `Weather` data class
   if anything.
7. **Ours: `DynamicWallpaper` stores the Pixabay API key in plain
   SharedPreferences** — LUN's `KeystoreCrypto` pattern should be
   adopted here.
8. **Ours: no signature-integrity guard** — a repackaged APK would
   run silently. LUN's `AppIntegrityGuard` is ~73 LOC and portable.

---

## 6. Best ideas worth adopting (ranked)

1. **OBD-II advanced diagnostics + read-only UDS probe** — port
   `ObdClient.kt`'s scan/report logic into `vehicle/`; keep our
   `DtcParser` (already tested). Low risk, high value for the
   community's ELM327 users.
2. **Prayer times (offline)** — pure math + a city asset; fits our
   audience (en/fr/ar) and needs no network. Port
   `prayer/PrayerTimes.kt` + `CityIndex` + a `PrayerCarPresentation`
   tile.
3. **Voice gating pattern** — adopt `EnergyGate` + `SilentMicMonitor`
   as the foundation for a wake-word feature; keep our
   `CommandParser` as the offline brain. Do **not** adopt Gemini
   wholesale until a privacy review (key storage, cloud dependency).
4. **Keystore-encrypted keys + `AppIntegrityGuard`** — two small
   files, immediate security wins.
5. **BT/USB attach auto-connect** — small receivers that close the
   "car connects, nothing happens" gap our ACTION_MAIN fix only
   partially covers.
6. **Theme/icon packs (import-only first)** — adopt
   `ThemePackManager`'s zip format + `TileIconThemes` shapes, but
   skip the remote catalog until we host one; keep our
   `DynamicWallpaper` for wallpapers.
7. **CVT dashboard** — build on our `SpeedGauge` + ported OBD
   client; gate behind a CVT car-type setting (we already have
   `CarProfiles`).
8. **Ambient edge lighting** — only behind an explicit opt-in
   setting (our no-continuous-animation rule), theme-color mode
   only, no `Visualizer` initially.

**Do not adopt:** LUN's `protocol/` stub structure, its
`WeatherProvider`, its `SettingsCarPresentation` (968 LOC of
duplicated settings UI), or any of its `CarSession`/`link/` code —
ours is a superset there.

---

## 7. Prioritized implementation roadmap

### P0 — Security & correctness (days)
- [ ] Port `KeystoreCrypto` pattern; encrypt Pixabay API key.
- [ ] Port `AppIntegrityGuard` (signature check, fail-open with log).
- [ ] Add `usb/UsbAttachReceiver` + `wireless/BluetoothAutoConnectReceiver`
      auto-start, reusing our existing `maybeAutoStartSavedWireless()` path.

### P1 — High-value features (1–2 weeks)
- [ ] Port OBD-II advanced diagnostics (read-only) into `vehicle/`;
      add a Readings screen fed by the live client.
- [ ] Prayer times: port `PrayerTimes` + city index, add a prayer
      tile + `PrayerCarPresentation`.
- [ ] Quran favorites (`QuranFavorites` is 80 LOC).

### P2 — Voice (2–4 weeks, gated on privacy review)
- [ ] `EnergyGate` + `SilentMicMonitor` wake-word gate (pure logic
      first, unit tests ported).
- [ ] Offline-first `VoiceBrain`-style decision order on top of our
      `CommandParser`; cloud assistant only as an opt-in with
      Keystore-stored key.

### P3 — Polish (opportunistic)
- [ ] Theme/icon packs (import-only) + `TileIconThemes` shapes.
- [ ] CVT dashboard on `SpeedGauge` + OBD client.
- [ ] Phone-side car preview (`CarPreviewActivity` pattern).
- [ ] Ambient edge lighting (opt-in, theme color only).

### Explicitly deferred
- Gemini assistant full UI (word pills, orb) until P2 privacy
  review passes; LUN's hosted theme catalog (needs our own host);
  any LUN `link/`/`CarSession` code (ours is ahead).

---

## Appendix — audit method & reproducibility

Clones were made with `git clone` into a temp directory, then
`git ls-remote` was used for tag/commit verification and a
file-by-file `diff` over the 58 shared Kotlin paths. LUN's history
was deepened (`git fetch --unshallow`) to confirm only two commits
exist. The website was fetched and its claims cross-checked against
`app/build.gradle.kts`, `AndroidManifest.xml`, and the
`ThemePackManager` catalog constant. Line counts are from
`wc -l` over `app/src/main/kotlin` and `app/src/test`.
