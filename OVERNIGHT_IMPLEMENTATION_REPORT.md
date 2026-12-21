# Overnight implementation report

## Features by phase

- Phase 0: Intent URI connect, wireless scan pause during active sessions, per-profile reconnect policy, radio now-playing controls, compatibility database suggestions.
- Phase 1: Curated car/phone palettes, auto day/night theme selection, settings theme picker.
- Phase 2: Car home tile editor, floating quick-control strip, configurable home widgets, pref-gated split home layout.
- Phase 3: Opt-in parked notification feed, opt-in parked WhatsApp TTS read-aloud, favorite contacts dial tile with first-use contacts permission, third-party media-session controls on the car home card.
- Phase 4: Hardware-gated USB/Wi-Fi switching plan, watchdog plan, and touch app-dispatch latency HUD counter.
- Research: CarPlay feasibility note, steering-wheel capture plan, mirror multi-touch capture plan, AA NAV data availability note.

## Partial/blocked

- No implementation blockers remain.
- Steering-wheel button codes and mirror multi-touch slot semantics remain UNKNOWN until hardware capture.
- AA next-turn/navigation widget data is not available in the current receiver.
- CarPlay is not feasible as an implementation item without new CarbitLink/CarPlay evidence.

## Hardware tests required

- Phase 2 quick-control strip and split home layout on the real 1920×720-class panel.
- Phase 3 notification privacy/parked behavior, TTS audio ducking/routing, contacts call audio/mic routing, and third-party media focus behavior with an active AA session.
- Phase 4 USB↔Wi-Fi switching, unified watchdog behavior, and end-to-end touch latency.
- Research captures for steering-wheel buttons and mirror multi-touch slot encoding.

## Final commit

- Final release commit: version bump to `1.0.8` / versionCode `10`, README/repo polish, then tag `v1.0.8`.

## Actions build status + workflow URL

- Release workflow builds on tag `v1.0.8`.
- Latest verified CI before release: https://github.com/chekamarue/Livan-X3Pro-Car-Launcher/actions/runs/50712954011

## Known issues

- Hardware-dependent behavior above is not verified without the real head unit.
- Existing live issues remain: `permitSendHIDTouchEvent` OEM noise, swipe-direction symptom, 10 s AA stall watchdog sensitivity, home Exit no-op.
