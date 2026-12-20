# X3Pro — Feature Roadmap

Research date: 2026-12-20 · Based on `FEATURE_RESEARCH.md` + `REUSE_ANALYSIS.md`.
**Nothing here is approved for implementation yet — this roadmap awaits review.**

Sequencing principle: cheapest user-visible value first, everything that touches the
transport stack (`AdbTransport`/`PxcChannel`/`MirrorChannels`/`CarHello`) or live touch path
last and behind explicit hardware test plans. The repo's standing rule applies throughout:
no fabricated protocol details; unconfirmed = `UNKNOWN`, capture first.

## Phase 0 — Quick wins (no transport changes) · target: next 1–2 releases

| Item | Feature | Ref pattern | Effort | Touches |
|---|---|---|---|---|
| 0.1 | Intent-URI connect (`x3pro://connect?car=…`) for Tasker/ADB automation | open-headunit `headunit://` | S | manifest intent-filter + service start |
| 0.2 | Wi-Fi-scan pause while wireless session active | open-headunit (Shizuku option skipped; simple internal guard) | S | `WirelessLink` scan scheduling |
| 0.3 | Per-profile reconnect policy (window/attempts stored in `CarProfiles`) | F-Auto 5× retry | S | `CarProfiles` + `UsbLinkForegroundService` retry params |
| 0.4 | Media transport controls for own media3 players (radio/Quran play/pause/skip on car home) | F-Auto media3 pattern | M | `CarHomePresentation` + existing ExoPlayer instances |
| 0.5 | Compatibility database: JSON asset (unit model → quirks → suggested settings) + lookup shown as suggestion chip; "report my car" pre-fills diagnostics bundle | F-Auto/open-headunit issue templates | M | new asset + settings read-only surface |

Exit criteria: CI green, no transport file modified, strings in `strings_car/ui/settings.xml`
+ fr/ar, one device smoke test for 0.4.

## Phase 1 — Theme & day/night foundation · target: release after Phase 0

| Item | Feature | Ref pattern | Effort | Depends on |
|---|---|---|---|---|
| 1.1 | Curated palettes (day/dusk/night/high-contrast) applied to car + phone UI | F-Auto 6 themes | M | — |
| 1.2 | Auto day/night: car UI theme follows existing `NightMode` sun-position signal | F-Auto night theme | S | 1.1 |
| 1.3 | Theme picker in settings (manual override respected) | F-Auto | S | 1.1 |

Exit criteria: contrast check on 1920×720-class panel per theme; RTL/ar sanity; no AA-session
behavior change (`NightMode` sensor push untouched).

## Phase 2 — Car UX expansion · target: 2–3 releases

| Item | Feature | Ref pattern | Effort | Depends on |
|---|---|---|---|---|
| 2.1 | Tile editor: enable/reorder/remove home tiles, persisted | OpenDashboard editor (patterns only — no license) | M | canvas scaling rule (`FitHeightCanvas`) |
| 2.2 | Floating quick-control strip (back/home/mic/volume), collapsible edge handle | F-Auto glass rail | M | — |
| 2.3 | Configurable home widgets (clock, gauge, now-playing; +AA-sourced only after data confirmed) | OpenDashboard cards | M–L | 2.1; AA NAV data verification |
| 2.4 | Split-screen nav+media home layout — **prototype behind a pref** | F-Auto Map+Music | L | 2.1; encoder fps budget study |

Exit criteria: hardware test per layout on the real panel; encoder fps never regresses below
current pull-mode floor (75) in any new layout.

## Phase 3 — Phone integration (privacy-gated) · target: later releases

| Item | Feature | Ref pattern | Effort | Depends on |
|---|---|---|---|---|
| 3.1 | Notification center on car (opt-in; parked-only reading; never logged/bundled without consent) | F-Auto messaging | M | explicit setting + driving-restriction gate |
| 3.2 | WhatsApp/messaging read-aloud via platform TTS; no auto-reply | F-Auto | M | 3.1; Arabic TTS voice check |
| 3.3 | Favorite contacts tile (dial intents; call audio via existing BT path) | F-Auto phone panel | M | `READ_CONTACTS` opt-in at first use |
| 3.4 | Third-party media-session control (play/pause/skip via `MediaSessionManager`) | F-Auto/BetterAuto | M–L | 3.1 permission pattern; audio-focus study vs AA media |

Exit criteria: privacy review (what is read, where it goes); hardware test of audio focus
interleaving with an active AA media session.

## Phase 4 — Transport-adjacent (highest risk; hardware-gated) · target: only with test plan

| Item | Feature | Why gated | Required before merge |
|---|---|---|---|
| 4.1 | Seamless USB↔Wi-Fi mid-session switch (H1) | Session teardown/rebuild ordering; `AA_WATCHDOG_STALL_MS` interaction | Written test plan + on-device scenarios: cable-plug while wireless streaming, unplug while wireless, rapid toggle |
| 4.2 | Unified connection watchdog / health-recovery state machine (H2) | Recovery loops must not fight existing reconnect logic | Additive design doc; fault-injection scenarios (Wi-Fi off, BT off, cable pull) |
| 4.3 | Touch-latency instrumentation → any optimization (H5) | OEM `permitSendHIDTouchEvent` noise is not app-fixable; no blind changes | PerfStats latency counters measured on-device first |

## Research track (parallel, no code until conclusions)

| Item | Question | Method | Deliverable |
|---|---|---|---|
| R1 | CarPlay feasibility on CarbitLink units (A1/H6) | Desk research: open-headunit/LIVI architecture vs CarbitLink framing | `docs/CarPlay-Feasibility.md` — expected outcome: not feasible, documented |
| R2 | Steering-wheel button codes (A2/H3) | ProtocolSniffer capture of `EPBtnCode` events while pressing wheel buttons | Confirmed wire codes or `UNKNOWN` in roadmap.md |
| R3 | Mirror-mode multi-touch (`slot` semantics, A3/H4) | Sniffer capture of `EPTouchEventData` during two-finger gestures on car | Confirmed encoding or `UNKNOWN`; live touch path stays untouched otherwise |
| R4 | AA NAV data availability for widgets (2.3) | Inspect what the receiver actually receives on the NAV channel | Yes/no per data point, cited |

## Explicitly not on the roadmap

- **Offline navigation stack** — duplicates AA's own nav through the receiver; GPS passthrough
  already exists. Revisit only if the AA receiver path is retired.
- **SW (x264/ffmpeg) video encoder** — HW MediaCodec path works; handoff's round-9 encoder never
  landed and nothing indicates demand. Reopen only with measured evidence.
- **AA bitrate tricks** — triple-confirmed not receiver-settable; do not chase ACK-pacing.
- **Copying OpenDashboard code** — no license file; design patterns only.

## Cross-cutting rules for every phase

1. New user-facing strings: `strings_car.xml` (car), `strings_ui.xml` (phone/service),
   `strings_settings.xml`, each with `values-fr/` and `values-ar/`.
2. UI follows `ai-design-check` rules (sentence case, one type/radius scale, locale-aware
   formatting, focus names) — car screens included.
3. Every non-trivial logic branch ships with a small JVM unit test (CI-only builds; no local
   JDK — `testDebugUnitTest` + `assembleDebug` must stay green).
4. Transport files (`AdbTransport`, `PxcChannel`, `MirrorChannels`, `CarHello`, `CarSession`
   framing) are off-limits to refactoring; new code adapts *around* them.
5. No new always-on permissions; anything sensitive (contacts, notification content) is
   opt-in at first use with a clear car-side explanation.
6. Hardware-required items get a written test plan **before** merge, not after.

## Effort & risk summary

- **Phases 0–1**: low risk, phone-side + cosmetic; shippable in normal release cadence.
- **Phase 2**: medium — car-screen layout work; hardware test per layout.
- **Phase 3**: medium — privacy design is the real cost, not code.
- **Phase 4**: high — any merge without its test plan is a regression risk to the working
  CarbitLink stack, which is the product's core value.
- **Research track**: cheap, unblocks 4.x decisions; R2/R3 outputs feed Phase 4 only.