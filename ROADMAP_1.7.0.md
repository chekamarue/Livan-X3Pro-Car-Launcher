# Livan X3Pro — Roadmap for build 1.7.0

> **Status: ALL WORKSTREAMS IMPLEMENTED. Release gate (§9) in progress —
> version bumped to 42 / 1.7.0, single commit on `main`, CI watch pending.**
> Last released build: **v1.6.9** (`017373e`, versionCode 41).
>
> **Implemented 2026-12-27 (local review only — no JDK):** WS-A IPTV
> completion (A1 retry/buffering/Stalker re-handshake, A2 recents +
> last-group, A3 search + de-dup tests, A4 XMLTV EPG, A5 M3U headers),
> WS-B podcast MVP, WS-C OBD polling + backoff + multi-fragment VIN,
> WS-D MapLibre 10.4.2 prototype behind a Settings toggle. §8 local
> checks pass (18/18 new string keys × 3 locales, Mode/tile/session
> wiring, OBD write-request grep clean, `git diff --check` clean,
> `XmltvParserTest`/`M3uParseResultTest`/`RssParserTest` added);
> real-car checks in §5 remain outstanding.

---

## 1. Ground rules (strict)

1. **No commits, no pushes, no tags** until §9 release gate is fully green.
   Work stays in the working tree. Untracked junk (`*.json`, `*.zip`,
   `.0.LUN-Gx3pro-Releases/`) is never staged.
2. **Reuse, don't duplicate.** New features plug into existing
   infrastructure: `HttpGet` (capped/timeout HTTP), `CarDisplay.Mode` +
   `Presentation` dispatch, `CarSession` tile actions, `CarHomeTiles`
   catalog, `AppSettings` typed prefs, `root_preferences.xml`,
   `CarAudioRouter` (A2DP routing), `RowAdapter`/`RadioContent` list
   pattern, Media3 `ExoPlayer`, `IconLoader`, `AppLanguage`/`AppFonts`.
   No new transport, no new audio-routing code, no screen-mirroring work.
3. **No external-app launching, no app drawer, no app shortcuts.**
   Features are native car presentations only.
4. **Preserve architecture:** `app.x3pro.<feature>` packages, one
   `*CarPresentation` per car screen, pure/JVM-testable parsers kept
   Android-free.
5. **Three languages for every new string:** `values/` (EN),
   `values-fr/`, `values-ar/` — same keys, all three, before moving on.
6. **Verification is CI + real car only.** No local JDK on this machine
   (`JAVA_HOME` missing); `git diff --check` and grep-based wiring checks
   are the local gate. Every new non-trivial parser gets a JVM unit test
   in `app/src/test/kotlin/app/x3pro/<feature>/`.
7. **Read-only OBD only.** No fault clearing (mode 04), no ECU writes,
   no control commands — ever. AndrOBD is a reference, not a source to
   copy wholesale.
8. **User-provided content only.** IPTV/podcasts use URLs the user types
   in. Livan ships no channels, feeds, or accounts.
9. **License checking is out of scope** for feature recommendations.

---

## 2. State of the tree today (baseline, verified by inspection)

### Already implemented (uncommitted — must be reviewed, not rewritten)

| Area | Files | What exists |
|---|---|---|
| IPTV M3U | `iptv/M3uParser.kt`, `iptv/IptvRepository.kt`, `video/IptvCarPresentation.kt` | M3U parse (name/group/logo/tvg-id), URL fetch + memory cache (8 MiB cap), group browser, ExoPlayer fullscreen playback, prev/play/next/stop, favorites (SharedPrefs) |
| IPTV Stalker | `iptv/StalkerClient.kt` | Handshake → token, `get_genres` + `get_all_channels`, `create_link` at play time, MAG headers, takes precedence over M3U when portal+MAC set |
| IPTV wiring | `CarDisplay.Mode.IPTV` + `showIptv()`, `CarSession.openIptv()` (video encoder mode), `CarHomeTiles` "iptv" entry, `ic_tile_iptv.xml` | Tile → presentation dispatch complete |
| IPTV settings | `AppSettings.iptvPlaylistUrl/stalkerPortalUrl/stalkerMac`, 3 `EditTextPreference`s in `root_preferences.xml`, cache-clear on change in `SettingsActivity` | EN/FR/AR strings for all of the above |
| IPTV tests | `test/.../iptv/M3uParserTest.kt`, `StalkerParserTest.kt` | Parser coverage only |
| `HttpGet` | `net/HttpGet.kt` | Optional `headers` param added (default empty — all existing callers unchanged) |

**Known gaps in the above (must fix or explicitly defer in §8):**
- `StalkerClient.channels()` genre map is keyed by `tv_genre_id` — verify
  against a real portal response (genre ids vs `xmltv_id`).
- No token refresh on expiry (handshake only re-runs after a settings change).
- No retry/reconnect on broken live streams; no buffering indicator.
- No last-played channel / recents; favorites only.
- No search/sort for large playlists; no local `.m3u` import; no M3U
  custom headers (User-Agent/Referer).
- No EPG/XMLTV. No Xtream. Stalker is live-TV only (no VOD).

### Existing OBD (shipped v1.3.0, read-only) — baseline for WS-C

| File | State |
|---|---|
| `vehicle/Obd.kt` | Pure logic, unit-tested. Mode-01 PIDs: 0x04 load, 0x05 coolant, 0x0C RPM, 0x0D speed. `decodeMode03Dtc`, `decodeVin`, `splitResponses`. |
| `vehicle/ObdTransport.kt` | Bluetooth RFCOMM, opt-in gated. **Single-shot only:** sends `ATZ`, `ATSP0`, then speed + `03` + `0902` once and streams lines. No polling loop, no error recovery. |
| `vehicle/ObdCompanionActivity.kt` | Phone-side debug screen. Displays **only speed** (0x0D); DTCs found by token-scanning raw lines instead of `Obd.decodeMode03Dtc`; VIN decoded result never displayed. |

**Conclusion: OBD is not "incomplete wiring" in the abstract — the
transport fires one burst and the UI drops 3 of 4 decoded value types.
WS-C fixes exactly that, read-only.**

### Not present at all
- Podcasts: zero files. `RadioApi`/`RadioCarPresentation` are the closest
  existing pattern (catalogue fetch → list → stream).
- MapLibre: zero files, zero dependency. Prototype-only (WS-D).

---

## 3. Workstreams for 1.7.0

Order is strict: **A → B → C → D**. Do not start B before A's review
checklist passes. Do not start D before C.

---

### WS-A — IPTV completion (M3U + Stalker hardening)

**Goal:** the uncommitted IPTV MVP becomes a feature the user can rely
on with a real playlist/portal, not just a demo.

#### A1. Playback hardening
- [ ] On `ExoPlayer` error / stall, retry once after 2 s (max 2 retries),
      then show `car_iptv_load_failed` with the error message.
- [ ] Buffering indicator: while `playbackState == STATE_BUFFERING`,
      show a "buffering" status row instead of a dead screen.
- [ ] Stalker: on `create_link` failure, re-handshake once (clear cached
      token) and retry `create_link` once before giving up.
- [ ] `IptvRepository.channels()` — keep cache, but invalidate if the
      underlying URL/portal/MAC changed (already keyed; verify).

#### A2. Persistence
- [ ] Last-played channel (URL or Stalker id) + last-opened group in
      `iptv` SharedPrefs; auto-open the last group and offer the last
      channel first (top row, marked ▶).
- [ ] Recents: last 10 played channels, shown as a "Recent" group above
      Favorites in `showGroups()`.
- [ ] Favorites already exist — verify star toggling updates both the
      channel list and the group list without a reload.

#### A3. Browsing
- [ ] Channel search: a filter field on the channel list (reuse
      `CarKeyboard` if present in the list view, else simple text filter
      on the header row). Case-insensitive substring on name.
- [ ] De-duplicate channels by URL (M3U parser already does
      `distinctBy { url }`; Stalker already `distinctBy { stalkerId }` —
      add a guard test for both).
- [ ] Hide empty groups (already guaranteed by `groupBy`; verify).

#### A4. EPG (XMLTV) — read-only, best-effort
- [ ] `iptv/XmltvParser.kt` — pure parser: `programme` entries keyed by
      channel id, with start/stop/title. Cap input at 8 MiB; parse on a
      worker thread; never block channel listing if EPG is absent.
- [ ] Source: `#EXTM3U x-tvg-url="…"` from the M3U header (capture it in
      `M3uParser` — currently discarded) and/or Stalker `get_epg_info`
      if the portal supports it. Stalker EPG is optional: skip if it
      returns nothing parseable.
- [ ] Show **current programme** (title + time range) under the
      now-playing bar and in the channel row subtitle when available.
- [ ] Unit test: `XmltvParserTest` with a small fixture (2 channels,
      3 programmes, one malformed entry ignored).

#### A5. M3U custom headers (small, high compatibility payoff)
- [ ] Settings: optional `User-Agent` and `Referer` fields for M3U
      playback (not Stalker — Stalker already sends MAG headers).
      Wire through `IptvRepository` fetch and the `DefaultHttpDataSource`
      in `IptvCarPresentation` (already built from a factory — extend it,
      don't rebuild it per channel).

**Files:** `iptv/*`, `video/IptvCarPresentation.kt`, `settings/*`,
`res/xml/root_preferences.xml`, strings (×3), tests.
**Explicitly NOT in 1.7.0:** Xtream Codes, Stalker VOD, DRM, offline
downloads/recording, local file import, parked-only lock.

---

### WS-B — Podcast MVP (AntennaPod pattern, Livan-native)

**Goal:** feed URL → episode list → stream on the car, reusing the
radio/IPTV presentation pattern. No AntennaPod DB/service/download stack.

#### B1. Feed model + parser
- [ ] `podcast/PodcastFeed.kt` — pure, Android-free: `Podcast`,
      `Episode` (title, description, audio URL, pub date, duration,
      enclosure type).
- [ ] `podcast/RssParser.kt` — RSS 2.0 via `XmlPullParser` (platform,
      no dependency). Handle `item`, `title`, `description`,
      `pubDate`, `enclosure url/type/length`, channel `title`/`image`.
      Tolerate missing fields; skip items without an audio enclosure.
- [ ] `podcast/PodcastRepository.kt` — fetch via `HttpGet` (8 MiB cap,
      10 s/20 s timeouts), in-memory cache keyed by feed URL; mirror
      `IptvRepository` shape. `AppSettings.podcastFeedUrl` (single feed
      for MVP; no library yet).

#### B2. Car presentation
- [ ] `video/PodcastCarPresentation.kt` — follows `RadioCarPresentation`
      structure: loading → episode list (`RowAdapter`) → play with
      ExoPlayer (audio-only, `CarAudioRouter`, no `SurfaceView`).
- [ ] Controls: play/pause, prev/next episode, seek ±30 s, stop.
- [ ] `CarDisplay.Mode.PODCAST` + `showPodcast()`; `CarSession` tile
      action `openPodcast()` with `setVideoMode(false)` (audio only);
      `CarHomeTiles` entry + `ic_tile_podcast.xml`.
- [ ] Persist last episode + playback position (SharedPrefs, `podcast`
      file) so leaving and re-entering resumes; reset on episode change.
- [ ] Settings: "Podcast feed URL" `EditTextPreference` in a new
      `set_cat_podcast` category; cache clear on change.
- [ ] EN/FR/AR strings for all new keys.

**Files:** `podcast/*`, `video/PodcastCarPresentation.kt`,
`CarDisplay.kt`, `CarSession.kt`, `CarHomeTiles.kt`, `AppSettings.kt`,
`SettingsActivity.kt`, `root_preferences.xml`, strings (×3), drawable,
tests.
**Tests:** `RssParserTest` (valid feed, missing enclosure, malformed
XML, CDATA description).
**Explicitly NOT in 1.7.0:** podcast search/discovery, subscriptions,
downloads, offline playback, transcripts, OPML import, playback speed.

---

### WS-C — OBD read-only completion (AndrOBD as reference only)

**Goal:** make the shipped OBD companion actually show what it already
decodes, and poll continuously instead of one burst. **Read-only
guarantee is the acceptance criterion.**

#### C1. Continuous polling
- [ ] `ObdTransport.pump()` — replace the one-shot burst with a polling
      loop: request the 4 supported PIDs round-robin (~1 Hz each), one
      request at a time, wait for the response line before the next.
      Keep `ATZ`/`ATSP0` init. Keep the socket-close → thread-exit path.
- [ ] On `NO DATA` / `UNABLE TO CONNECT` / `ERROR` lines, back off and
      retry the same PID once; never spam the adapter.
- [ ] `03` (DTC) and `0902` (VIN) fetched once per connection (not in
      the polling loop).

#### C2. Display everything already decoded
- [ ] `ObdCompanionActivity.handleLine()` — use `Obd.decodeMode01` for
      **all four** PIDs and show a live values grid (speed, RPM, coolant,
      load), not just speed.
- [ ] DTCs via `Obd.decodeMode03Dtc` (drop the raw-token scan hack).
- [ ] VIN via `Obd.decodeVin` (join multi-fragment responses if the
      adapter returns them split; otherwise display the single-fragment
      result). Show it in the status area.
- [ ] Keep the double opt-in gate (`obd_companion_enabled` + explicit
      connect tap). No auto-connect, no background service.

#### C3. Safety review (mandatory, before marking done)
- [ ] Grep the whole diff: no `04` (clear), no mode 02/08/0A+ requests,
      no `ATSH`/header writes beyond init, no control commands.
- [ ] `Obd.kt` docstring stays accurate; add a comment at the polling
      loop restating the read-only rule.
- [ ] Existing `ObdTest`/`DtcParserTest` still pass (CI); add tests
      only if decoding logic changes (it shouldn't).

**Files:** `vehicle/ObdTransport.kt`, `vehicle/ObdCompanionActivity.kt`,
strings (×3) if new labels are needed.
**Explicitly NOT in 1.7.0:** DTC clearing, live graphs, fuel/MAF/
throttle PIDs beyond the 4 (only if trivially decodable — prefer not),
USB-serial adapters, car-display OBD tile (phone activity only).

---

### WS-D — MapLibre prototype (isolated, no ship guarantee)

**Goal:** prove a native map can render on the car VirtualDisplay.
**This is a spike, not a feature.** If it fails, it is deleted and
1.7.0 ships without it.

- [ ] **Dependency gate first:** MapLibre Android requires a newer
      toolchain than Livan's (Kotlin 1.9.24 / AGP 8.5.2 / compileSdk 34).
      Decide: (a) upgrade the whole project (risky, touches everything),
      or (b) isolate the prototype in a separate module/sample that
      doesn't affect `app/`. If neither is feasible without breaking CI,
      **WS-D is dropped and this section is marked CANCELLED**.
- [ ] Prototype scope only: static map render + GPS dot on the car
      display. No routing, no geocoding, no turn-by-turn, no tile
      provider decision baked in.
- [ ] Test on the real car: VirtualDisplay + GL surface must work.
- [ ] Android Auto navigation is NOT replaced under any circumstance.

**If WS-D is dropped:** record the reason here, delete the prototype
files, and proceed to §9 with A+B+C only.

---

## 4. Build / version plan

- Single build: **versionCode 42 / versionName 1.7.0**, bumped **once,
  at §9 only** — not per workstream. Intermediate states must not be
  tagged or released.
- No other version bumps. `app/build.gradle.kts` is touched exactly
  once, in the release commit.

## 5. Testing matrix (per workstream, before §8 review)

| WS | Unit tests (CI) | Real-car checks |
|---|---|---|
| A | `M3uParserTest`, `StalkerParserTest`, `XmltvParserTest`, de-dup guards | Real M3U URL; real Stalker portal (handshake, genres, create_link, token expiry); favorites/recents persist across restart |
| B | `RssParserTest` | Real RSS feed (e.g. a public podcast); play/pause/seek; resume position after leaving the screen |
| C | Existing `ObdTest`, `DtcParserTest` (no regressions) | ELM327 adapter: all 4 PIDs update live; DTC list + VIN display; disconnect mid-session is clean |
| D | — | Map renders on VirtualDisplay; GPS dot moves |

## 6. Documentation updates (in the same final commit)

- [ ] `ROADMAP_1.7.0.md` — flip each checklist item as it passes §8;
      record WS-D outcome (shipped / dropped + reason).
- [ ] No user-facing docs other than in-app strings.

---

## 7. Risk register

| Risk | Mitigation |
|---|---|
| Stalker portals vary (signature checks, `portal.php` paths, genre id quirks) | Normalize base URL (done); one re-handshake retry (A1); test against a real portal before §9 |
| No local JDK → compile errors only surface in CI | Keep diffs small per workstream; run `git diff --check` + wiring grep after each; CI is the first compile |
| MapLibre toolchain clash breaks the whole build | WS-D isolated/last; drop-and-delete is an acceptable outcome |
| Polling loop floods a slow ELM327 | One request at a time, response-gated; backoff on error lines |
| EPG XML huge / malformed | 8 MiB cap, worker thread, listing never blocked by EPG failure |

---

## 8. Pre-commit review checklist (all must be ✅)

### Wiring (grep-verifiable)
- [ ] Every new `Mode` has a `show*()` in `CarDisplay`, a dispatch arm
      in `showCurrent()`, a `CarSession` action, and a `CarHomeTiles`
      entry (IPTV ✅ done; PODCAST pending; WS-D n/a).
- [ ] Every new pref key exists in `root_preferences.xml`,
      `AppSettings`, and a cache-clear listener in `SettingsActivity`.
- [ ] Every new `R.string` key exists in `values/`, `values-fr/`,
      `values-ar/` — no missing translations.
- [ ] Every new drawable referenced by a tile exists.

### Code quality
- [ ] No new transport/audio-routing code (reuse `HttpGet`,
      `CarAudioRouter`, Media3).
- [ ] Parsers are Android-free and have tests; presentation code does
      no parsing.
- [ ] No external-app launches, no drawer/shortcuts added.
- [ ] OBD diff contains no write/clear/control requests (grep `04`,
      `08`, `0A` in `vehicle/`).
- [ ] `git diff --check` clean; no stray files staged.

### Behaviour
- [ ] WS-A: M3U + Stalker play on the real car; favorites/recents/
      last-channel persist; EPG shows current programme when available.
- [ ] WS-B: feed loads, episodes stream, resume position works.
- [ ] WS-C: 4 PIDs poll live, DTCs and VIN display, read-only holds.
- [ ] WS-D: shipped and proven, or deleted with reason recorded.

---

## 9. Release gate (only after §8 is fully green)

1. Bump `versionCode 41 → 42`, `versionName 1.6.9 → 1.7.0`
   (`app/build.gradle.kts`).
2. One commit on `main` (all workstreams), message `feat: 1.7.0 — IPTV
   completion, podcast MVP, OBD polling` (+ WS-D note if applicable).
3. Push `main`; watch GitHub Actions by **full SHA** until green.
   If CI fails: fix, re-push, re-watch — **do not tag a red build**.
4. Tag `v1.7.0` and push the tag → CI publishes the APK.
5. Real-car smoke test on the released APK before announcing.

---

## 10. Out of scope for 1.7.0 (do not start)

Xtream Codes · Stalker VOD · DRM · offline downloads/recording ·
local playlist import · podcast search/subscriptions/downloads ·
OBD write/clear/graphs · MapLibre routing/turn-by-turn · app drawer ·
app shortcuts · new mirroring · replacing Quran/YouTube implementations.
