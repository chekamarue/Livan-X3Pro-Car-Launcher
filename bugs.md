# Bug Report — Livan X3Pro Car Launcher (link/session pipeline & behavior modules) — 2026-12-30

## Summary
- Critical: 0 open, 2 fixed
- Intermediate: 0 open, 3 fixed
- Normal: 0 open, 5 fixed

## 🔴 Critical

### BUG-001: OBD-II Connect reads bonded devices before asking for BLUETOOTH_CONNECT, and treats an API 31+ permission as required on API 29–30
- **File:** app/src/main/kotlin/app/x3pro/vehicle/ObdCompanionActivity.kt:173
- **Issue:** `connect()` calls `adapter.bondedDevices` at line 173 before checking/requesting `BLUETOOTH_CONNECT` at lines 178–181. On Android 12+ `getBondedDevices()` requires the runtime `BLUETOOTH_CONNECT` permission and throws `SecurityException` when it has not been granted yet. Separately, `ObdTransport.hasConnectPermission()` (`app/src/main/kotlin/app/x3pro/vehicle/ObdTransport.kt:174-175`) and the activity check at line 178 unconditionally require `BLUETOOTH_CONNECT`, although `minSdk = 29` and that permission only exists from API 31 (`BLUETOOTH` is the install-time permission on API 29–30).
- **Trigger:** Open Developer tools → OBD-II companion, enable the companion, and tap Connect: on Android 12+ with Bluetooth on and at least one paired device; on Android 10–11 after granting nothing (the runtime request cannot grant an unknown permission).
- **Impact:** On Android 12+ the app crashes with `SecurityException` before its own permission-request dialog runs. On Android 10–11 `checkSelfPermission(BLUETOOTH_CONNECT)` is always denied, so the connect flow returns immediately and the OBD companion can never connect on supported API levels.
- **Suggested Fix:** Check/request `BLUETOOTH_CONNECT` before accessing `bondedDevices`. Gate the `BLUETOOTH_CONNECT` check and request on `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S`; on older releases rely on the manifest `BLUETOOTH` permission (and keep the permission check in `ObdTransport` consistent).
- **Status:** Fixed

### BUG-002: USB transport-error auto-reconnect is cancelled by the synchronous ERROR listener and runs on a destroyed service
- **File:** app/src/main/kotlin/app/x3pro/service/UsbLinkForegroundService.kt:409
- **Issue:** `maybeScheduleReconnect()` (called from `updateNotification()` → `stateListener` at lines 119, 470–471) posts `stopSelfCleanly()` for every `ConnectionPhase.ERROR` snapshot when `snapshot.link != CarLink.WIRELESS` (`shouldStopServiceOnError`, lines 834–835). USB sessions never set `CarLink.CABLE` anywhere in `app/src/main`, so `link` stays `NONE` and the condition is always true for USB. `ConnectionStateHolder.update` notifies listeners synchronously (`app/src/main/kotlin/app/x3pro/connection/ConnectionState.kt:52-60`), and `CarSession.onTransportClosed` updates to ERROR at `app/src/main/kotlin/app/x3pro/link/CarSession.kt:301` **before** calling `onEnded` at line 302. The posted `stopSelfCleanly()` therefore runs on the main looper before the session-ended callback that would call `scheduleTransportReconnect()`. In the `s.start() == false` path (`UsbLinkForegroundService.kt:276-293`), the ERROR update at line 278 posts `stopSelfCleanly()`, which then removes the reconnect runnable just posted at line 289. `onDestroy()` also does not remove `transportReconnectRunnable`.
- **Trigger:** A USB transport I/O failure (`read failed` / `write failed` in `CarSession.onTransportClosed`) or an `openAccessory()` null return during a reconnect attempt.
- **Impact:** The transport-reconnect budget is defeated. For an I/O failure, `stopSelfCleanly()` stops the service first, then the stale session-ended callback files `scheduleTransportReconnect()`, which fires 2 s later on the destroyed service (`beginSession()` runs without a foreground notification, wake lock, or state listener). For an `openAccessory()` failure the scheduled retry is removed by `stopSelfCleanly()` and never runs. USB recovery requires a manual replug.
- **Suggested Fix:** Let the session-ended callback own the stop-vs-retry decision: do not call `stopSelfCleanly()` from `maybeScheduleReconnect` for retryable transport I/O failures (or mark the snapshot/error as retryable and skip the listener stop). Cancel `transportReconnectRunnable` in `onDestroy()`, and set `stopping = true` inside `stopSelfCleanly()` so pending callbacks cannot restart the session.
- **Status:** Fixed

## 🟡 Intermediate

### BUG-003: USB `beginSession` lacks a stale-session guard, so the previous session's callback kills the new session
- **File:** app/src/main/kotlin/app/x3pro/service/UsbLinkForegroundService.kt:264
- **Issue:** The `CarSession` callback created at lines 264–274 unconditionally sets `session = null` and calls `stopSelfCleanly()` (or schedules a reconnect) without checking that `session` still points to that `CarSession`. `beginSession()` stops the old session at line 259 (whose `onEnded` is posted asynchronously via `handler.post`) and then installs the new session at line 275. The old callback later runs against the new session. The wireless path already has the required identity guard at line 576 (`if (session === s)`).
- **Trigger:** `ACTION_START_SESSION` arrives while an existing USB `CarSession` is active (for example, a duplicate USB accessory attach/chooser result or a new attach intent before the old session has fully torn down).
- **Impact:** After the new session starts, the old session's queued callback sets `session = null` and, because its reason is `"stopped by user"` (not an I/O failure), calls `stopSelfCleanly()`, immediately killing the new session and the service. If the old reason looks like an I/O failure it schedules a competing reconnect and orphans the new session.
- **Suggested Fix:** Capture the new `CarSession` instance in the callback and guard all mutations/teardown with `if (session === s)`, mirroring `startWirelessSession()` at line 576.
- **Status:** Fixed

### BUG-004: `CarSession.release()` does not cancel delayed Android Auto restarts or the in-flight startup thread
- **File:** app/src/main/kotlin/app/x3pro/link/CarSession.kt:325
- **Issue:** `release()` only removes `aaWatchdogTick`. The restart lambdas posted via `aaWatchdog.postDelayed({ openAndroidAuto() }, ...)` at lines 520 and 533, and the delayed settings-change restart at line 550, are untracked and never removed. The `AA-server-check` background thread started by `openAndroidAuto()` (lines 392–463) also has no cancellation or released check: it can sleep (up to 2.5 s at line 406 and 2 s at line 435), then still create/start a new `AaSessionProbe` at line 456 and post `showAaSurface()` at line 462 after `release()` has already stopped the previous probe.
- **Trigger:** The car transport closes or the user stops the session while an AA watchdog/settings restart callback is pending (1.5 s window) or while `openAndroidAuto()`'s background check is sleeping.
- **Impact:** A fresh `AaSessionProbe` starts with no live `CarSession` to stop it; `showAaSurface()` re-arms the watchdog and `AaReconnectBus` callback on the released session/display, leaving AA running/leaking in the background after the car link is gone and potentially restarting itself.
- **Suggested Fix:** Track and remove every AA restart runnable in `release()`, and add a released/generation check in the `AA-server-check` thread before creating/starting a probe or posting `showAaSurface()`. Also remove the pending callback posted by `aaSettingsCallback`.
- **Status:** Fixed

### BUG-005: `onCaptureConfig` overwrites `videoMode` before the duplicate-config early return
- **File:** app/src/main/kotlin/app/x3pro/link/CarSession.kt:701
- **Issue:** Every `CONFIG_CAPTURE`, including the periodic identical repeats that return early at lines 720–723, executes `videoMode = display.mode == CarDisplay.Mode.WEB`. That predicate only treats `Mode.WEB` as video, but `openIptv()` selects `Mode.IPTV` and calls `setVideoMode(true)` (lines 656–660), while `openYouTubeMusic()` selects `Mode.WEB` and calls `setVideoMode(false)` (lines 634–640). `display.mode` is also read from the transport thread.
- **Trigger:** The head unit's periodic `CONFIG_CAPTURE` (documented as repeating roughly every 9 s) arrives while the IPTV or YouTube Music screen is active.
- **Impact:** In IPTV, `videoMode` flips to `false` after the first periodic config, disabling congestion backoff and bitrate ramp while `pullQueueLimit` remains in the deep video queue. In YouTube Music, `videoMode` flips to `true` despite the audio-only pull queue, leaving the adaptive-bitrate state and logging inconsistent with the selected mode.
- **Suggested Fix:** Keep `videoMode` owned by `setVideoMode()` (update both `videoMode` and `pullQueueLimit` through one helper if it must be synchronized); do not recompute it from `display.mode` inside `onCaptureConfig`, or at minimum only do so after the duplicate check and with the correct mode mapping.
- **Status:** Fixed

## 🟢 Normal

### BUG-006: Launcher wireless auto-start guard ignores an active USB streaming session
- **File:** app/src/main/kotlin/app/x3pro/MainActivity.kt:258
- **Issue:** `maybeAutoStartSavedWireless()` skips auto-start only when `snapshot.link == CarLink.WIRELESS` or `(snapshot.phase == ConnectionPhase.STREAMING && snapshot.link != CarLink.NONE)`. USB sessions never leave `link` set to `CarLink.NONE` (see BUG-002), so the second condition is false during an active USB stream.
- **Trigger:** A saved wireless car exists, a USB session is streaming, and `MainActivity` is freshly created from the launcher (for example after the activity was destroyed while the foreground service kept running).
- **Impact:** The app sends `ACTION_START_WIRELESS`, which starts a second session; `startWirelessSession()` stops the existing USB session and replaces it, tearing down a working cable connection just because the app was opened.
- **Suggested Fix:** Set `link = CarLink.CABLE` when starting a USB session (and reset it when the session ends), or simplify the guard to treat any `ConnectionPhase.STREAMING` session as already linked.
- **Status:** Fixed

### BUG-007: Encoder startup failure leaks the newly created `MediaCodec` and `HandlerThread`
- **File:** app/src/main/kotlin/app/x3pro/link/CarSession.kt:128
- **Issue:** `buildAndAttachEncoder()` releases the previous encoder at line 127, constructs a new `CarVideoEncoder` at line 128 (whose constructor immediately starts a `HandlerThread` and creates a `MediaCodec` at `app/src/main/kotlin/app/x3pro/video/CarVideoEncoder.kt:24-25`), then calls `enc.start()` inside `try`. If `start()` throws, the catch block at lines 131–138 only sets `encoder = null` and returns `false`; it never calls `enc.release()`.
- **Trigger:** `MediaCodec.configure()` or `start()` throws (for example, the hints-configure fallback at `CarVideoEncoder.kt:88-97` fails on a particular device, or codec resources are briefly exhausted).
- **Impact:** Each failed attempt leaks one live `HandlerThread` and native `MediaCodec`; because `encoder` is null, every subsequent `CONFIG_CAPTURE` retries and leaks another. Until a retry succeeds, the display remains attached to the released encoder's surface.
- **Suggested Fix:** Create and start the encoder under one `try` and call `runCatching { enc.release() }` in the catch before returning `false`.
- **Status:** Fixed

### BUG-008: PXC reassembly accepts an unbounded declared message length
- **File:** app/src/main/kotlin/app/x3pro/link/PxcChannel.kt:84
- **Issue:** `onData()` validates only that the header checksum matches and `total >= 16`; there is no upper bound on `total`. The buffer is repeatedly rebuilt with `buf + data` (lines 79 and 94) and kept in `buffers` until `buf.size >= total`, so a declared length far larger than any real PXC message causes unbounded allocation and quadratic copying.
- **Trigger:** A peer on the USB ADB transport or the Wi-Fi Direct `tcp:10922` stream sends a 16-byte header with `total` set to a huge value and the matching `cmd xor total`, followed by data chunks.
- **Impact:** Memory grows without limit, and each chunk copies the whole accumulated buffer, allowing a malformed or hostile peer to exhaust memory/CPU and OOM the app and active car session.
- **Suggested Fix:** Reject/reset buffers when `total` exceeds a sane maximum (matching the existing `AdbTransport`/`AaTlsChannel` caps), log the bad header, and optionally close the stream.
- **Status:** Fixed

### BUG-009: M3U `EXTINF` display name is split at a comma inside a quoted attribute
- **File:** app/src/main/kotlin/app/x3pro/iptv/M3uParser.kt:48
- **Issue:** `parseExtinf()` uses `line.indexOf(',')` to find the separator before the channel name. Commas are legal inside the quoted attribute values that precede it (for example `group-title="News, World"` or `tvg-name="A, B"`), so the first comma found can be inside an attribute rather than the separator.
- **Trigger:** A playlist entry such as `#EXTINF:-1 group-title="News, World",BBC News` followed by its URL.
- **Impact:** The parsed channel name becomes `World",BBC News` (and similarly corrupted for other attributes containing commas), so channel names in the IPTV list are wrong even though the URL and group parse correctly.
- **Suggested Fix:** Find the separator comma outside quoted attribute values (scan once tracking quotes), or start searching after the last closing quote.
- **Status:** Fixed

### BUG-010: `CarFeatures.start()` leaves earlier location listeners registered when a later provider throws
- **File:** app/src/main/kotlin/app/x3pro/link/CarFeatures.kt:42
- **Issue:** `start()` loops over every location provider calling `requestLocationUpdates()` inside one `try`, but sets `started = true` only after the loop (line 44). If `requestLocationUpdates()` throws `SecurityException` (or `IllegalArgumentException`) for a later provider after an earlier provider was registered, the catch swallows it and leaves `started` false while the earlier listener stays registered. `stop()` (lines 49–53) starts with `if (!started) return`, so it never calls `removeUpdates(listener)`.
- **Trigger:** `lm.getProviders(true)` returns more than one provider and a provider later in the list rejects registration while an earlier one succeeded (for example, permission revoked mid-session, provider disabled between listing and registration, or a provider requiring a finer/location-specific permission).
- **Impact:** The listener registered on the earlier provider keeps receiving GPS fixes indefinitely with no active car session (`started == false` prevents `stop()` from removing it), draining battery; the next `start()` also registers a duplicate listener for that provider.
- **Suggested Fix:** On failure, remove updates for the listener before returning (e.g., call `lm.removeUpdates(listener)` in the catch), or set `started = true`/track registered providers as soon as the first registration succeeds and make `stop()` always remove updates.
- **Status:** Fixed

## ✅ Resolved

None.
