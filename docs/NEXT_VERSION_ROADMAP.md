# X3Pro next-version roadmap after v1.0.8

Date: 2026-12-21 · Baseline: X3Pro v1.0.8 (`versionCode = 10`, commit `224610a`)

This roadmap turns the source-backed findings in `NEXT_VERSION_RESEARCH.md` and `FEATURE_COMPATIBILITY_MATRIX.md` into a practical post-1.0.8 plan. It does not authorize a release, version bump or transport-stack change.

## Product direction

X3Pro should become a more polished car companion around what already works: Android Auto receiver behavior, CarbitLink/EasyConnection bridge, media controls, home tiles and phone-side setup. The next versions should improve the launcher/media/dashboard experience first, then add optional vehicle/companion features behind clear privacy and hardware gates.

Hard constraints:

- Do not modify or refactor `AdbTransport`, `PxcChannel`, `MirrorChannels`, `CarHello` or `CarSession` framing/protocol behavior.
- Do not add competing USB, Bluetooth, GPS or notification listeners.
- Keep minSdk 29 and GPL-3.0 compatibility.
- Preserve English/French/Arabic strings and Arabic RTL support.
- Keep sensitive permissions optional and user-visible at first use.
- Do not log notification content or bundle it into diagnostics without explicit consent.
- Hardware-dependent work remains a test plan until verified on the real Livan X3 Pro head unit.

## Release sequencing

### v1.0.9 candidate — media card polish

Goal: make the existing now-playing card feel premium without changing transport behavior.

Scope:

1. Add album art to `NowPlayingInfo` from the active media session.
2. Show source app label or package-derived name when available.
3. Show playback duration/position only when the active media session provides reliable values.
4. Keep current previous/toggle/next controls unchanged.
5. Add pure JVM tests for metadata extraction and fallback behavior where possible.

Why first:

- Highest visible value for the least risk.
- Uses the existing notification-listener permission pattern already required for active media sessions.
- Does not touch protected transport files.
- Improves the “advanced media center” focus area from the research.

Risks:

- Some apps provide poor or missing artwork/progress. UI must degrade cleanly to title/artist only.
- Large bitmaps can waste memory; downscale before storing/displaying.
- Media session position can be stale while paused or buffered; do not pretend it is exact if the session does not report state.

Exit criteria:

- `./gradlew testDebugUnitTest assembleDebug` passes in CI.
- No protected transport files changed.
- Car home still renders correctly in LTR and Arabic RTL.
- Manual hardware check: Spotify/YouTube Music/radio apps show art or fallback cleanly while parked and during Android Auto audio use.

### v1.1.0 candidate — optional weather card

Goal: add a useful dashboard element without adding paid API keys or heavy dependencies.

Scope:

1. Off-by-default weather widget in home widgets.
2. Keyless Open-Meteo-style current conditions, using existing `HttpURLConnection` style unless project dependencies change later.
3. Explicit location permission at first use; no background location.
4. Cache last successful result and show stale/error states without blocking the car UI.
5. en/fr/ar strings and locale-aware temperature/distance units where available.

Why second:

- Clear user-visible dashboard improvement.
- Isolated from transport and projection paths.
- Dashline/BetterAuto references show both direct weather API and hosted-widget approaches; direct API is simpler for X3Pro’s current architecture.

Risks:

- Location permission and privacy wording must be clear.
- Offline/poor-signal states are common in cars; UI must not flicker or block.
- Weather providers can change terms; keep provider abstraction small and replaceable.

Exit criteria:

- Unit tests for cache/staleness/unit formatting if logic is extracted.
- CI green.
- Hardware check on car panel for readability at night and in Arabic RTL.

### v1.2.0 candidate — offline command parser prototype

Goal: prepare voice/launcher automation without adding microphone capture or protocol risk.

Scope:

1. Pure text command parser for narrow actions: open app, toggle media if already supported, show trip summary, set destination through existing dial/intent flows where safe.
2. Unit tests first; no microphone UI in this phase.
3. Optional debug screen to test parsed commands.
4. Later phase may connect to Android speech recognition only after privacy review.

Why third:

- BetterAuto shows a useful pattern, but voice capture raises permissions and audio-focus questions.
- A pure parser can be reviewed and tested safely before touching microphone behavior.

Risks:

- Voice capture can compete with Android Auto mic/audio paths.
- Command ambiguity can cause accidental actions while driving.
- Localization for en/fr/ar command phrases is real work.

Exit criteria:

- Parser tests cover positive/negative/ambiguous commands.
- No new permissions until a later UI phase.
- If speech capture is added, hardware test for AA mic and Bluetooth A2DP/HFP behavior.

### v1.3.0 candidate — read-only vehicle companion experiment

Goal: explore OBD-II/DTC features without committing to hardware support.

Scope:

1. Pure DTC parser/explainer with tests first.
2. Read-only ELM327 mode 01 PID model behind explicit opt-in.
3. No fault clearing, no write commands, no safety-critical alerts.
4. Hardware test plan for adapter connection, disconnect, ignition off/on and poor Bluetooth behavior.

Why later:

- Valuable “vehicle companion” direction, but depends on real adapters and car support.
- OBD data can be misleading if displayed without context.
- Users may expect fault clearing; X3Pro should not do that.

Risks:

- Bluetooth adapter quality varies widely.
- Some cars expose limited PIDs or delay responses.
- Wrong speed/RPM interpretation could be unsafe if presented as authoritative.

Exit criteria:

- Pure parser tests pass.
- No protected transport files changed.
- Hardware test plan completed before any merge that claims OBD support.

### Later / research only

| Item | Status | Reason |
|---|---|---|
| Android Auto navigation status strip/widget | Research/test-plan only | Potentially useful, but X3Pro must not change protected AA transport behavior to obtain it. Confirm existing receiver output first. |
| Touch calibration tool | Hardware-gated improvement | Pure affine math can be tested, but applying calibration needs real panel captures and user confirmation. |
| Steering-wheel button mapping | Research only | Wire codes are unconfirmed; capture before implementation. |
| Mirror multi-touch semantics | Research only | Live touch path is high risk; no speculative encoding changes. |
| Smart-home/geofence scenes | Later opt-in feature | Useful but adds background behavior and privacy surface. |
| Tasker/MacroDroid/Automate API | Later narrow integration | Good automation value if limited to safe commands/status. |
| Cloud AI mechanic/OBD explanation | Blocked until privacy decision | Do not send vehicle/location/notification data without explicit user consent. |
| Third-party app-widget hosting | Experimental later | Dashline/BetterAuto prove feasibility, but lifecycle and touch targets are risky on car screens. |
| Native wireless AA vendor transports | Blocked/research only | Out of scope for current CarbitLink transport and high regression risk. |
| Apple CarPlay | Research only | MFi/vendor constraints; no implementation commitment. |

## Cross-cutting implementation rules

1. Every new user-facing string goes into the existing car/ui/settings string sets with `values-fr` and `values-ar`.
2. New car UI must fit the 540dp design canvas and be checked for Arabic RTL.
3. New non-trivial logic gets a small JVM test under `app/src/test`.
4. Any feature that reads sensitive data is off by default and explains why it needs permission.
5. Do not add dependencies unless they remove real work or risk.
6. Hardware-gated features need a written test plan before claiming support.
7. Protected transport files remain untouched unless a separate, explicitly authorized protocol investigation produces evidence and a hardware test plan.

## Suggested first implementation slice

The smallest useful next code change is the media-card metadata improvement:

- Extend `NowPlayingInfo` with optional artwork/source/progress fields while keeping existing title/artist/isPlaying behavior.
- Extract artwork from the active `MediaController` metadata in `MediaListenerService`.
- Downscale large bitmaps before storing them.
- Update `CarHomePresentation` to show art or fall back to the current layout.
- Add JVM tests for pure fallback/formatting helpers if extracted.

This is the best first step because it improves the premium dashboard/media-center goal while staying far away from the protected transport stack.