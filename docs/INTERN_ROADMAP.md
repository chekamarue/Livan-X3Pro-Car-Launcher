# Internal Implementation Roadmap — Live tracking

Status legend: ⏳ planned ▶ in-progress ✅ done 🚫 skipped ❗ blocked

## Phase 0 — Quick wins (no transport changes)

| Item | Feature | Status | Commits |
|---|---|---|---|
| 0.1 | Intent-URI connect (`x3pro://connect?car=…`) | ✅ done | `55e47b8` + CI fixes `f724762` `e1006c6` |
| 0.2 | Wi-Fi scan pause while wireless session active | ✅ done | `1c06095` |
| 0.3 | Per-profile reconnect policy (window/attempts) | ✅ done | `6deec40` |
| 0.4 | Radio play/pause/prev/next on now-playing bar (Quran already had full controls) | ✅ done | `95db922` + order fixes `4dbe23f` `3db6d4a` |
| 0.5 | Compatibility database (JSON asset, suggest-only) | ✅ done | `20a4741` |

## Phase 1 — Theme & day/night

| Item | Feature | Status | Commits |
|---|---|---|---|
| 1.1 | Curated palettes (day/dusk/night/hc) | ✅ done | `8a29bdb` |
| 1.2 | Auto day/night from NightMode | ✅ done | `8a29bdb` |
| 1.3 | Theme picker in settings | ✅ done | `8a29bdb` |

## Phase 2 — Car UX

| Item | Feature | Status | Commits |
|---|---|---|---|
| 2.1 | Tile editor (enable/reorder/remove) | ✅ done | `6a0b101` + CI fix `c0826fc` |
| 2.2 | Floating quick-control strip | ✅ done (HARDWARE TEST REQUIRED) | `5bf6a58` |
| 2.3 | Configurable home widgets (date/gauge/middle card) | ✅ done | `6c3aa14` (HARDWARE TEST REQUIRED: strip keys on real panel) |
| 2.3 | Configurable home widgets | ⏳ planned |
| 2.4 | Split-screen nav+media (pref-gated) | ⏳ planned |

## Phase 3 — Phone integration

| Item | Feature | Status |
|---|---|---|
| 3.1 | Notification center (opt-in, parked-only) | ⏳ planned |
| 3.2 | WhatsApp read-aloud (TTS) | ⏳ planned |
| 3.3 | Favorite contacts (dial) | ⏳ planned |
| 3.4 | Third-party media session controls | ⏳ planned |

## Phase 4 — Connectivity & performance

| Item | Feature | Status |
|---|---|---|
| 4.1 | USB↔Wi-Fi session switch | ⏳ planned (needs test plan) |
| 4.2 | Unified connection watchdog | ⏳ planned (needs test plan) |
| 4.3 | Touch latency instrumentation | ⏳ planned (needs hardware capture) |

## Research track

| Item | Status |
|---|---|
| R1 | CarPlay feasibility note (desk research) |
| R2 | Steering-wheel button codes (sniffer capture) |
| R3 | Mirror multi-touch `slot` semantics (sniffer) |
| R4 | AA NAV data availability (inspect protocol) |

Last updated: Phase 2.2 + 2.3 committed (`5bf6a58`, `6c3aa14`); Phase 2.1 CI fix `c0826fc` green; Phase 0.1-0.5 + Phase 1 complete