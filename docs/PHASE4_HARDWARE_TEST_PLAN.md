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

## 4.4 Read-only OBD-II companion — HARDWARE TEST REQUIRED

Architecture shipped/kept:
- `DtcParser` + `Obd` are pure JVM logic (J2012 code explanation, mode-01 PID decode), unit tested, no Android imports.
- `ObdTransport` is the only code that touches Bluetooth: an opt-in gate (`AppSettings.obdCompanionEnabled`, default off), one user-tapped connect, read-only ELM327 init (`ATZ`, `ATSP0`) plus a single mode-01 speed request (`010D`), a daemon pump thread, no reconnect loop, no background scanning, no service.
- The companion screen (`ObdCompanionActivity`, unexported) can only start the transport and display results; it has no path to any command other than the fixed read-only set.

Manual test (needs an ELM327-class adapter + a car with OBD-II):
1. With the companion off, open Developer tools > OBD-II companion and tap connect: confirm it refuses and asks for opt-in, and that no permission prompt appears.
2. Enable the companion, tap connect with no paired adapter: confirm the "no devices" toast, not a crash.
3. Pair an ELM327 adapter, enable the companion, tap connect: confirm `BLUETOOTH_CONNECT` is requested at that moment only, then the screen reaches "Connected. Reading…" and shows a speed once the ignition is on.
4. Ignition off/on, adapter out of range, adapter powered mid-session: confirm the screen reports "Connection closed" or "Read failed: …" and the connect button re-enables — no ANR, no stuck state.
5. With the car's check-engine light on, confirm a mode-03 DTC reply is explained (generic description, or "manufacturer-specific" for P1.. codes); confirm nothing in the UI ever offers to clear a code.
6. Revoke `BLUETOOTH_CONNECT` from system settings, reopen the screen, tap connect: confirm the permission flow runs instead of a crash.

Pass criteria:
- Every failure mode shows a readable message and an enabled connect button; no crash, no ANR.
- No Bluetooth permission is requested when the companion is off.
- No code path exists that writes to the adapter beyond `ATZ`/`ATSP0`/`010D` (verified by code review, not just UI).
- The car's own AA/mirror/audio behavior is unaffected while the companion is off.
