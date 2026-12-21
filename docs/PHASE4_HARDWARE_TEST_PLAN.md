# Phase 4 hardware test plan

All Phase 4 items are **HARDWARE TEST REQUIRED**. They are intentionally limited to architecture notes, counters, and manual validation steps until a Livan X3Pro head unit is connected.

## 4.1 USB ↔ Wi-Fi session switch — HARDWARE TEST REQUIRED

Architecture shipped/kept:
- USB accessory mode remains the default and untouched path.
- Wireless launch still uses `WirelessLink` + `SocketTransport`; no ADB/PXC/mirror framing refactor.
- Existing reconnect-profile knobs (`maxReconnectAttempts`, `reconnectBaseDelayMs`) remain the only policy input.

Manual test:
1. Start on USB and wait for car home video to stream.
2. Open wireless connect, pick the same remembered car, and confirm the UI reaches `STREAMING`.
3. Unplug/replug USB during a wireless session; verify the app does not run two active sessions.
4. Kill Wi-Fi or leave range; verify the reconnect window expires cleanly and USB attach still works afterwards.
5. Save diagnostic bundle and confirm it has session state only, not notification/contact content.

Pass criteria:
- No crash, no duplicate foreground notification, no stuck `RECONNECTING` after timeout.
- Video/touch work after returning to USB.

## 4.2 Unified connection watchdog — HARDWARE TEST REQUIRED

Architecture shipped/kept:
- Android Auto watchdog stays scoped to AA video staleness in `CarSession`.
- Wireless timeout/reconnect watchdog stays in `UsbLinkForegroundService`.
- No transport framing was changed.

Manual test:
1. Start USB mirror and Android Auto; leave idle for 10 minutes.
2. Start wireless; turn the head unit off mid-session.
3. Restore the head unit and verify exactly one reconnect path runs.
4. Confirm Diagnostics shows final phase, reconnect attempts, and AA reconnect count.

Pass criteria:
- Watchdog logs explain each restart reason.
- No repeated restarts once video frames resume.
- User can disconnect/reconnect without force-stopping the app.

## 4.3 Touch latency instrumentation — HARDWARE TEST REQUIRED

Instrumentation shipped:
- `PerfStats.recordTouchDispatch()` tracks last/max time spent dispatching car touch events through the app.
- The existing debug HUD shows `touch last=…ms max=…ms` when Settings > Debug > on-screen overlay is enabled.
- This measures app dispatch cost only; it does **not** claim panel-to-phone or phone-to-panel latency.

Manual test:
1. Enable Settings > Debug > on-screen overlay.
2. On car home, tap tiles and quick controls; record last/max touch dispatch values.
3. In Android Auto direct video, tap map controls and record last/max values.
4. In mirror mode, drag/scroll a phone app and record last/max values.
5. Compare with a 240 fps camera capture if available; keep camera-derived end-to-end numbers separate from HUD app-dispatch numbers.

Pass criteria:
- App dispatch max stays low and does not grow over a 10-minute drive simulation.
- Any user-visible touch lag is correlated with video-frame staleness before changing transport code.
