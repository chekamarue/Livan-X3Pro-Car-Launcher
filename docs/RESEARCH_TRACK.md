# Research track results

## R1 — CarPlay feasibility

Result: **not feasible as an implementation item now**.

Deliverable: `docs/CarPlay-Feasibility.md`.

Summary: X3Pro bridges Android phone content into a CarbitLink/EasyConnection mirror protocol. Public CarPlay host stacks are a different protocol class and require identity material X3Pro does not have. Reopen only with a real CarbitLink capture or decompile proving a CarPlay bridge.

## R2 — Steering-wheel button codes

Result: **UNKNOWN on wire — HARDWARE CAPTURE REQUIRED**.

Known:
- Decompile notes confirm Java-level SDK names around `EPBtnCode` / `EPBtnEventType`.
- Current live code logs mirror key values in `CarSession.onKey()`, but the full steering-wheel wire encoding is not confirmed.
- `ProtocolSniffer.hexPreview()` exists for gated verbose protocol dumps; it is a formatter, not a protocol decoder.

Capture plan:
1. Enable verbose protocol logging.
2. Connect to the real head unit with no other feature changes.
3. Press each steering-wheel button once: voice, next, previous, volume up/down, phone, back/home if present.
4. Save the diagnostic bundle.
5. Update this doc with confirmed key code, event type, channel, and raw hex preview.

Do not map steering-wheel buttons until this table is filled from hardware.

| Button | Confirmed code | Event type | Channel/message | Raw preview | Status |
|---|---:|---|---|---|---|
| Voice | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |
| Next | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |
| Previous | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |
| Volume up | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |
| Volume down | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |
| Phone | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |

## R3 — Mirror multi-touch `slot` semantics

Result: **UNKNOWN on wire — HARDWARE CAPTURE REQUIRED**.

Known:
- Decompile notes confirm `EPTouchEventData { type, pointX, pointY, slot }` at Java level.
- Android Auto touch already supports multi-pointer through `AaCarPresentation`.
- Mirror touch path remains gesture/single-pointer oriented and must not be changed until the CarbitLink encoding is captured.

Capture plan:
1. Enable verbose protocol logging.
2. In mirror mode, perform: one-finger tap, one-finger drag, two-finger pinch, two-finger rotate/drag.
3. Save the diagnostic bundle.
4. Fill the table with raw event order and slot behavior.

| Gesture | Confirmed event order | Slot behavior | Raw preview | Status |
|---|---|---|---|---|
| One-finger tap | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |
| One-finger drag | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |
| Two-finger pinch | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |
| Two-finger drag | UNKNOWN | UNKNOWN | UNKNOWN | HARDWARE TEST REQUIRED |

## R4 — Android Auto NAV data availability

Result: **not available to widgets in the current receiver**.

Known:
- `AaFraming` defines `NAV_FOCUS_REQUEST` / `NAV_FOCUS_NOTIFICATION`, and `AaSessionProbe` grants projected nav focus so Maps keeps the trip.
- `AaServiceDiscovery` intentionally skips the `navigation_status` service because required fields (`interval`, `cluster type`) were not evidence-sourced.
- No current code receives next-turn text, distance, lane, ETA, or maneuver icon data.

Decision:
- Do not promise next-turn widgets in Phase 2/3 home cards.
- Keep clock/gauge/now-playing widgets only until a verified AA navigation-status service configuration and payload decoder exist.

Data points:

| Data point | Available now? | Evidence |
|---|---|---|
| Nav focus ownership | Yes | `AaFraming.MSG_NAV_FOCUS_REQUEST`; `AaSessionProbe` responds projected |
| Next-turn text | No | No navigation-status service/payload decoder |
| Distance to next turn | No | No navigation-status service/payload decoder |
| Maneuver icon | No | No navigation-status service/payload decoder |
| ETA | No | No navigation-status service/payload decoder |
