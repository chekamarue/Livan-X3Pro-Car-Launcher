# Bug Report — Livan X3Pro Car Launcher — whole-codebase adversarial audit — 2026-12-30

## Summary
- Critical: 0 open (3 fixed earlier as BUG-001/002/008)
- Intermediate: 0 open (BUG-011…BUG-022 all fixed 2027-01-01)
- Normal: 0 open (BUG-023…BUG-042 all fixed 2027-01-01)
- Resolved: BUG-001…BUG-042 (all fixed; see ✅ Resolved)
- New findings start at BUG-043; IDs are sequential and never reused.
- OBD constraint re-verified: only `ATZ`, `ATSP0`, `03`, `0902`, `01xx` mode-01 PIDs are ever sent — read-only.

## 🔴 Critical

_None open. The three former Criticals (BUG-001 OBD permission order, BUG-002 USB reconnect race, BUG-008 PXC unbounded length) are verified fixed and listed under ✅ Resolved._

## 🟡 Intermediate

_None open — BUG-011…BUG-022 are fixed (2027-01-01) and listed under ✅ Resolved._

## 🟢 Normal

_None open — BUG-023…BUG-042 are fixed (2027-01-01) and listed under ✅ Resolved._

## ✅ Resolved

All earlier findings were re-verified against the current tree and are fixed. BUG-011…BUG-042 were fixed on 2027-01-01 following this audit (original detailed descriptions kept in git history at the audit commit):

- **BUG-001** — OBD connect permission order (`ObdCompanionActivity.kt`): `BLUETOOTH_CONNECT` now requested before `bondedDevices`; API-gated for S+. ✅
- **BUG-002** — USB transport-error reconnect race (`UsbLinkForegroundService.kt`): session callback owns stop-vs-retry; `onDestroy` removes `transportReconnectRunnable`; `stopping` set in `stopSelfCleanly`. Residual interleaving noted as BUG-030. ✅
- **BUG-003** — USB `beginSession` stale-session guard: `if (session === s)` identity guard added, mirroring the wireless path. ✅
- **BUG-004** — `CarSession.release()` AA restart/runnable cleanup: restart runnables tracked and removed; `AA-server-check` thread checks released state. ✅
- **BUG-005** — `onCaptureConfig` videoMode overwrite: `videoMode` owned by `setVideoMode()`; recompute removed/moved after the duplicate check. ✅
- **BUG-006** — Wireless auto-start guard ignores USB streaming: guard treats any `STREAMING` session as linked. ✅
- **BUG-007** — Encoder startup failure leak: created encoder released in the catch before returning false. ✅
- **BUG-008** — PXC unbounded declared length: `total` capped against sane maximum, bad header logged/reset. ✅
- **BUG-009** — M3U `EXTINF` comma-in-attribute split: separator now found outside quoted attributes. ✅
- **BUG-010** — `CarFeatures.start()` partial-registration leak: listener removed on failure / `stop()` always removes updates. ✅

- **BUG-011** — `KeystoreCrypto.encrypt` now rethrows on failure instead of returning plaintext (fail closed). Deviation from suggestion: caller (`DynamicWallpaper.setApiKey`) does not catch, so a keystore failure surfaces as a visible save error rather than persisting cleartext. ✅ (fixed 2027-01-01)
- **BUG-012** — `CarProfiles.currentIdentity()` builds identity via `listOfNotNull(...)`; wireless `carName` fallback works again, no `"null/null"` collision. ✅ (fixed 2027-01-01)
- **BUG-013** — `CarDisplay.leaveMirrorIfNeeded(next)` extracted; `showHome`, `showAa`, `showWeb`, `showRadio`, `showIptv`, `showPodcast`, `showMap`, `showPhone`, `showObd`, `showQuran` all stop the projection/mirrorDisplay when leaving MIRROR. ✅ (fixed 2027-01-01)
- **BUG-014** — `CarAudioRouter.start()`: track build and play wrapped in try/catch; releases the partial track and returns without setting `running`/`keepAlive` on failure. ✅ (fixed 2027-01-01)
- **BUG-015** — `UsbLinkForegroundService.onDestroy()` cancels wireless timeout/retry runnables and calls `closeWireless(disconnect = true)`. ✅ (fixed 2027-01-01)
- **BUG-016** — `AaSessionProbe`: VERSION_RESPONSE u16 reads gated on `payload.size >= 6`; control-path `copyOfRange(2, size)` guarded by `payload.size >= 2`. ✅ (fixed 2027-01-01)
- **BUG-017** — `DynamicWallpaper.downloadCollectionInternal`: missing `active` dir no longer fails activation. ✅ (fixed 2027-01-01)
- **BUG-018** — `DynamicWallpaper.stopTick()` nulls `tickHandler`/`tickRunnable` so a later `startLifecycle()` re-posts the tick. ✅ (fixed 2027-01-01)
- **BUG-019** — `CarHomePresentation` gates `WeatherCard.loadCache`/`refresh` on `WeatherCard.enabled(context)`; blank city already handled inside `refresh`. ✅ (fixed 2027-01-01)
- **BUG-020** — `ObdTransport.drainLines` keeps post-prompt bytes (splits at the prompt, retains the tail) instead of clearing pending. ✅ (fixed 2027-01-01)
- **BUG-021** — `MapCarPresentation`: new `routeStateLock` guards `stepIndex`/`lastRouteGeneration`/`spokenCues`/`offRouteSince` across the GPS listener, `showRouteOn`, `checkOffRoute`, `speakDueCues`. ✅ (fixed 2027-01-01)
- **BUG-022** — `IconLoader`: byte-sized LruCache (32 MB, `sizeOf = byteCount`); `shutdown()` is now reversible (next `load` re-arms `alive`). ✅ (fixed 2027-01-01)
- **BUG-023** — `AaProtobuf.parse` FIXED32/FIXED64 branches now `require` the bounds, same typed error as LENGTH. ✅ (fixed 2027-01-01)
- **BUG-024** — `CarProfiles.loadProfile` wraps `JSONObject(json)` in `runCatching`, falls back to "no profile". ✅ (fixed 2027-01-01)
- **BUG-025** — `AppIntegrityGuard` documented as DORMANT BY DESIGN (comment updated, activation path noted). Deviation from suggestion: cert hash deliberately not hardcoded — a wrong-but-present value would falsely flag legit installs; activate by setting RELEASE_SIG_SHA256 in the build file when the real fingerprint is confirmed. ✅ (resolved as documented 2027-01-01)
- **BUG-026** — `DiagnosticLogger.logDir` falls back to `context.filesDir` when `getExternalFilesDir(null)` is null. ✅ (fixed 2027-01-01)
- **BUG-027** — `AaSessionProbe.stop()` clears `active` only in the deferred teardown worker, after the shutdown-ack wait/socket close. ✅ (fixed 2027-01-01)
- **BUG-028** — `QuranCatalog.refreshIfNeeded` sanity floor raised to 90% (`merged.size >= snapshot.size * 9 / 10`). ✅ (fixed 2027-01-01)
- **BUG-029** — `IptvRepository.epg` validates `epgCacheUrl == url` on read (takeIf), so the cache is keyed by its source URL. ✅ (fixed 2027-01-01)
- **BUG-030** — `maybeScheduleReconnect`'s posted stop now also skips when `wirelessRetry != null` (in addition to `transportReconnectRunnable`/`session`), closing the wireless-side ordering of the same race. ✅ (fixed 2027-01-01)
- **BUG-031** — `WirelessLink.onConnectionInfo` re-runs the owner/mDNS resolution on EVERY group-form event, not just the first. ✅ (fixed 2027-01-01)
- **BUG-032** — `SocketTransport.start()` returns Boolean and resets `running` when no ports bound; `CarSession.startWireless()` routes a bind-all-failed through `onTransportClosed("socket bind failed")` so the session-end path retries. ✅ (fixed 2027-01-01)
- **BUG-033** — `MirrorChannels` REQ_SCREEN_EVENT replies `RLY_UN_SUPPORT` for unknown evType values. ✅ (fixed 2027-01-01)
- **BUG-034** — `AaIdentity.checkTrusted` logs a warning (Log.w) when accepting a peer with no pinned CA; permissive trust stays intentional until a CA chain ships with the identity. ✅ (fixed 2027-01-01)
- **BUG-035** — `CarKeyboard.install`'s delayed `evaluateJavascript` guarded on `web.isAttachedToWindow`. ✅ (fixed 2027-01-01)
- **BUG-036** — `WebCarPresentation.togglePlayPause` JS now returns whether it acted; `isPlaying` only flips on a confirmed action. ✅ (fixed 2027-01-01)
- **BUG-037** — `TripLogger.end()` resets `startedAt`/`endedAt` after logging. ✅ (fixed 2027-01-01)
- **BUG-038** — `ObdCompanionActivity.connect()` clears `vinFragments` before a new connection. ✅ (fixed 2027-01-01)
- **BUG-039** — `AaPreviewActivity.surfaceCreated` only reuses an active probe when `it.config.preview` matches (probe re-reads resolution from settings per session). ✅ (fixed 2027-01-01)
- **BUG-040** — `DeveloperToolsActivity.saveBundle` falls back to `filesDir` when `getExternalFilesDir(null)` is null. ✅ (fixed 2027-01-01)
- **BUG-041** — Fixed by the BUG-022 reversible-shutdown change: a re-attached `IptvCarPresentation` re-arms its IconLoader on next `load`. ✅ (fixed 2027-01-01)
- **BUG-042** — `UpdateChecker` numeric-compares dotted versions (`isNewer`); only strictly newer releases are offered. ✅ (fixed 2027-01-01)
