# X3Pro feature compatibility matrix

Date: 2026-12-21 · Baseline: X3Pro v1.0.8 (`versionCode = 10`, commit `224610a`)

This matrix compares candidate features from the seven audited Android automotive repositories against X3Pro’s current implementation. It is intentionally conservative: anything touching the protected CarbitLink/Android Auto transport stack is marked research/test-plan only unless a narrow, hardware-verified issue exists.

Status key:

- `ALREADY IMPLEMENTED`: X3Pro already has this or an equivalent user-facing behavior.
- `IMPROVEMENT POSSIBLE`: useful enhancement that can be added without changing protected transport behavior.
- `NEW FEATURE`: absent in X3Pro and would require a new user-facing surface or data source.
- `HARDWARE DEPENDENT`: cannot be trusted without real Livan X3 Pro / CarbitLink head-unit tests.
- `RESEARCH ONLY`: useful for study but no implementation commitment; may include undocumented protocol behavior.
- `BLOCKED`: not safe to implement now because of license, privacy, hardware or architecture constraints.
- `NOT WORTH IMPLEMENTING`: low value for X3Pro’s current product direction or duplicated by Android Auto itself.

## Matrix

| Candidate feature | Source inspiration | X3Pro v1.0.8 status | Classification | Compatibility with protected transport stack | Notes / required work |
|---|---|---|---|---|---|
| Tile order and visibility editor | BetterAuto widget editor, Dashline customization, car-launcher pinned apps | Existing tile catalog/order/visibility preferences and settings editor | `ALREADY IMPLEMENTED` | Safe; no transport impact | Do not re-present as new. Future work can improve layout model only. |
| Home widget toggles (clock/date/gauge/middle card) | BetterAuto/Dashline dashboard cards | Existing `HomeWidgets` toggles and split-layout prototype | `ALREADY IMPLEMENTED` | Safe; no transport impact | Avoid duplicating existing behavior in new docs. |
| Custom background image | Dashline customization, launcher themes | Existing phone-picked car background with rebuild listener | `ALREADY IMPLEMENTED` | Safe; no transport impact | Potential future polish only. |
| Day/dusk/night/high-contrast theme support | BetterAuto/F-Auto-style theming | Existing theme palette for car and phone UI | `ALREADY IMPLEMENTED` | Safe; no transport impact | Any new themes should reuse current palette plumbing. |
| Arabic RTL / fr/en localization | Launcher repos | Existing locale-aware car UI and translations | `ALREADY IMPLEMENTED` | Safe; no transport impact | New strings must continue to include en/fr/ar. |
| Now-playing title/artist/play state | Dashline/BetterAuto/AutoOS media monitors | Existing notification-listener-backed media session holder | `ALREADY IMPLEMENTED` | Safe; uses existing permission pattern | No need to add a competing listener. |
| Media transport controls (previous/toggle/next) | BetterAuto/car-launcher/Dashline media UI | Existing car-home controls via active `MediaController` | `ALREADY IMPLEMENTED` | Safe; no transport impact | Future work should improve metadata, not replace control path. |
| Album art in now-playing card | AutoOSLauncher artwork repository, Dashline/BetterAuto media monitors | Missing: holder only stores title/artist/isPlaying | `IMPROVEMENT POSSIBLE` | Safe if added around existing `MediaListenerService` | Best next small improvement; add pure metadata/artwork extraction and display. |
| Media source/app label in now-playing card | Dashline/BetterAuto/car-launcher session selection | Missing: active package is logged but not shown | `IMPROVEMENT POSSIBLE` | Safe | Low-risk UI text addition if privacy remains local-only. |
| Playback duration/progress estimate | Dashline media monitor, BetterAuto media UI | Missing: no position/duration in holder | `IMPROVEMENT POSSIBLE` | Safe with caution | Media session position can be stale; show only when state supports it. |
| Sticky multi-media-session selection | car-launcher `ActiveMediaSelection`, Dashline active session picker | Missing: X3Pro auto-picks playing or first metadata session | `IMPROVEMENT POSSIBLE` | Safe but medium UI scope | Useful later; not needed for v1.0.9 unless media card becomes richer. |
| Session-scoped software EQ | AutoOSLauncher `EqManager.kt` (MIT) | Missing | `IMPROVEMENT POSSIBLE` | Safe if limited to X3Pro-owned players | Do not apply globally to AA/mirror audio; hardware/audio-focus test required. |
| Weather card / current conditions | Dashline Open-Meteo, BetterAuto weather widget host | Missing | `NEW FEATURE` | Safe if isolated from transport | Off by default; explicit location permission; cache and error states needed. |
| Third-party Android app-widget hosting | Dashline `WidgetHost.kt`, BetterAuto hosted widgets | Missing | `NEW FEATURE` / `IMPROVEMENT POSSIBLE` | Safe but large UI scope | Experimental only; AppWidget lifecycle can be fragile on car screens. |
| Offline launcher voice command parser | BetterAuto `CommandParser.kt` | Missing: existing voice is AA mic path and parked WhatsApp TTS | `NEW FEATURE` | Safe if no microphone/protocol change | Start as pure text-command tests before adding speech capture. |
| General voice assistant UI/mic capture | BetterAuto voice, open-headunit vendor paths | Partial: AA apps already receive X3Pro mic input; no launcher-wide assistant | `HARDWARE DEPENDENT` | Risky if it touches audio/AA paths | Do not add competing mic/audio behavior without hardware tests. |
| Steering-wheel button mapping | open-headunit FYT/vendor car-key receivers, F-Auto pattern | Missing/unconfirmed wire behavior | `RESEARCH ONLY` / `HARDWARE DEPENDENT` | High risk if near transport/input path | Requires ProtocolSniffer capture or vendor documentation first. |
| Mirror multi-touch semantics beyond current support | AARE/BetterAuto touch calibration, open-headunit input paths | Partial: AA multi-pointer exists; mirror semantics not confirmed | `RESEARCH ONLY` / `HARDWARE DEPENDENT` | High risk; protected live touch path | Capture first; no speculative encoding changes. |
| Touch calibration tool | AARE affine calibration, BetterAuto overlay | Missing | `IMPROVEMENT POSSIBLE` / `HARDWARE DEPENDENT` | Safe as diagnostic if not changing live input automatically | Pure math can be tested; applying calibration needs real panel tests. |
| Trip distance/duration/average/max speed | AutoOS trip timer, car-launcher trip recorder | Existing GPS-backed trip summary | `ALREADY IMPLEMENTED` | Safe | Persistent history/GPX would be new, not replacement. |
| Persistent trip history / GPX export | car-launcher trip repository/GPX | Missing: current trip summary is session-oriented | `NEW FEATURE` | Safe but privacy-sensitive | Store only after explicit opt-in; include delete/export controls. |
| OBD-II read-only gauges | AARE ELM327, Dashwheel gauges, car-launcher OBD repo | Missing | `NEW FEATURE` / `HARDWARE DEPENDENT` | Safe if isolated from transport | Requires Bluetooth/ELM327 adapter tests; read-only first. |
| DTC fault-code explanation | BetterAuto `FaultCodes.kt`, Dashwheel AI mechanic | Missing | `IMPROVEMENT POSSIBLE` after OBD data exists | Safe as pure parser/catalog | Can implement/test parser before any adapter hardware. |
| AI vehicle mechanic / cloud diagnostics | Dashwheel AI client/mechanic, BetterAuto DTC UX | Missing | `NEW FEATURE` / `BLOCKED` until privacy decision | Safe if isolated but privacy-sensitive | Do not send OBD/notification/location data without explicit consent. |
| Smart-home scenes / geofence arrival actions | BetterAuto smart home, Dashwheel automation | Missing | `NEW FEATURE` | Safe if opt-in and external API based | Needs clear permission/privacy model; avoid always-on background complexity initially. |
| Tasker/MacroDroid/Automate broadcast API | open-headunit intent contract, Dashwheel automation | Missing | `IMPROVEMENT POSSIBLE` | Safe if limited to explicit commands | Keep narrow: connect/status only at first; no broad control surface. |
| Compatibility database / car quirks table | F-Auto/open-headunit issue patterns | Missing beyond profile identity mapping | `NEW FEATURE` | Safe data-only feature | Suggest settings, never force them; community reports needed. |
| Android Auto navigation status widget/strip | open-headunit/BetterAuto nav handling | Missing in launcher UI; AA receiver exists | `RESEARCH ONLY` / `HARDWARE DEPENDENT` | High risk if inside protected AA stack | Only pursue after confirming data availability without changing transport files. |
| Android Auto media playback status display | open-headunit `AapMediaPlayback`, BetterAuto media package | Missing in launcher UI; native media sessions already shown | `RESEARCH ONLY` / `IMPROVEMENT POSSIBLE` | High risk if protocol-side; safe if using existing receiver output only | Prefer existing Android media session path first. |
| Native wireless AA vendor transports (FYT/ZJ/BT module) | open-headunit nativeaa paths | Missing and not applicable to current CarbitLink transport | `RESEARCH ONLY` / `BLOCKED` | Very high risk; protected stack | Do not add competing USB/GPS/Bluetooth listeners or protocol changes. |
| H.265/video decoder fallback policy | open-headunit video decoder notes | Existing HW MediaCodec path; no evidence of need | `RESEARCH ONLY` | High risk if touching AA decode path | Only revisit with measured X3Pro hardware failure. |
| FFmpeg/software video fallback | open-headunit native decoder | Missing | `BLOCKED` / `NOT WORTH IMPLEMENTING` for now | High risk and licensing/size cost | HW path works; no demand or measured need. |
| Apple CarPlay support | open-headunit experimental CarPlay | Missing | `RESEARCH ONLY` / `BLOCKED` | Very high risk/unproven on CarbitLink units | MFi/vendor constraints; no implementation commitment. |
| Offline navigation stack | BetterAuto map, car-launcher nav patterns | Not present by design because AA supplies navigation through receiver | `NOT WORTH IMPLEMENTING` for current scope | Safe but duplicative | Revisit only if X3Pro stops using AA as primary navigation path. |
| App drawer/search/hiding | Dashline app repository/drawer | Missing or partially covered by tiles | `IMPROVEMENT POSSIBLE` | Safe | Better after tile/widget model stabilizes. |
| Design token system for car UI | car-launcher `CarTokens.kt`, Dashline/BetterAuto design systems | Partial: theme colors and fixed 540dp canvas exist | `IMPROVEMENT POSSIBLE` | Safe if cosmetic only | Useful before larger dashboard rewrite; avoid broad refactor now. |
| Performance/diagnostics counters | X3Pro internal, car-launcher diagnostics patterns | Existing PerfStats and connection diagnostics | `ALREADY IMPLEMENTED` | Safe | Extend only with non-sensitive data. |

## Recommended classification summary

### Safe to implement after v1.0.8 without touching protected transport

1. Album art/source label/progress metadata in the existing now-playing card.
2. Pure offline command parser tests before any voice UI.
3. Weather card behind explicit opt-in and location permission.
4. Compatibility database as read-only suggestions.
5. DTC parser/explainer as pure logic before OBD hardware integration.
6. Persistent trip history only after an explicit privacy decision.

### Hardware-gated but worth researching

1. Touch calibration diagnostics.
2. Steering-wheel button mapping.
3. Mirror multi-touch semantics.
4. Android Auto navigation/media status display through existing receiver output.
5. OBD-II adapter behavior on the actual car/head unit.
6. Audio-focus and EQ interactions with Android Auto, Bluetooth A2DP and mirror audio.

### Blocked or not recommended now

1. Copying Dashwheel code/assets under its current restrictive license.
2. Directly reusing AGPL open-headunit or car-launcher code in GPL-only X3Pro without a deliberate license decision.
3. Native wireless AA vendor transports or competing USB/Bluetooth/GPS listeners.
4. FFmpeg/software video fallback without measured need.
5. Cloud AI/OBD explanations before privacy and data-sharing rules are settled.