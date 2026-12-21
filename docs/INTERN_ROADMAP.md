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
| 2.2 | Floating quick-control strip | ✅ done (HARDWARE TEST REQUIRED) | `5bf6a58` + CI fix `1e44bd7` |
| 2.3 | Configurable home widgets (date/gauge/middle card) | ✅ done | `6c3aa14` |
| 2.4 | Split-screen nav+media home layout (pref-gated prototype) | ✅ done | `96cc9af` |

## Phase 3 — Phone integration

| Item | Feature | Status | Commits |
|---|---|---|---|
| 3.1 | Notification center (opt-in, parked-only) | ✅ done | `1b6bb05` + CI fixes `c125161` `ea0db53` |
| 3.2 | WhatsApp read-aloud (TTS) | ✅ done | `4c52760` |
| 3.3 | Favorite contacts (dial) | ✅ done | `cb216ea` |
| 3.4 | Third-party media session controls | ✅ done | `25b10c4` |

## Phase 4 — Connectivity & performance

| Item | Feature | Status | Commits/docs |
|---|---|---|---|
| 4.1 | USB↔Wi-Fi session switch | ✅ architecture + test plan done (HARDWARE TEST REQUIRED) | `docs/PHASE4_HARDWARE_TEST_PLAN.md` |
| 4.2 | Unified connection watchdog | ✅ architecture + test plan done (HARDWARE TEST REQUIRED) | `docs/PHASE4_HARDWARE_TEST_PLAN.md` |
| 4.3 | Touch latency instrumentation | ✅ app-dispatch HUD counter done (HARDWARE TEST REQUIRED) | `docs/PHASE4_HARDWARE_TEST_PLAN.md` |

## Research track

| Item | Status | Deliverable |
|---|---|---|
| R1 | ✅ done — not feasible without new CarbitLink/CarPlay evidence | `docs/CarPlay-Feasibility.md` |
| R2 | ✅ capture plan done — codes still UNKNOWN (HARDWARE TEST REQUIRED) | `docs/RESEARCH_TRACK.md` |
| R3 | ✅ capture plan done — slot semantics still UNKNOWN (HARDWARE TEST REQUIRED) | `docs/RESEARCH_TRACK.md` |
| R4 | ✅ done — AA NAV widget data not available in current receiver | `docs/RESEARCH_TRACK.md` |

Last updated: CI green at `c0a6b17` — Phase 0–4 complete; research deliverables pending CI.