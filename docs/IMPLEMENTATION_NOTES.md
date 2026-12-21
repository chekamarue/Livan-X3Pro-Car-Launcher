# Implementation notes for the next-version research work

Date: 2026-12-21 · Baseline: X3Pro v1.0.8 (`versionCode = 10`, commit `224610a`)

## What was done in this pass

This pass completed the post-1.0.8 research deliverables:

- `docs/NEXT_VERSION_RESEARCH.md`
- `docs/NEXT_VERSION_ROADMAP.md`
- `docs/FEATURE_COMPATIBILITY_MATRIX.md`
- `docs/IMPLEMENTATION_NOTES.md`

The research audited seven public Android automotive repositories from source and mapped their ideas against X3Pro v1.0.8:

1. Dashline (`metehankaygsz/dashline`)
2. AARE (`prototux/AARE`)
3. AutoOSLauncher (`MertCicen/AutoOSLauncher`)
4. BetterAuto (`simoneluconi/BetterAuto`)
5. open-headunit (`andreknieriem/open-headunit`)
6. Dashwheel (`deviloufr-ai/Dashwheel`)
7. car-launcher (`wpfyorg/car-launcher`)

## Code change decision

No application code was changed in this pass.

Reason: the research produced a clear roadmap, but the first implementation slice should be made as its own focused change so it can be reviewed and tested independently. The best candidate is still the media-card metadata improvement (album art/source/progress), because it improves the premium dashboard/media-center goal while staying away from the protected CarbitLink transport stack.

## Protected files intentionally untouched

No changes were made to:

- `app/src/main/kotlin/app/x3pro/link/AdbTransport.kt`
- `app/src/main/kotlin/app/x3pro/link/PxcChannel.kt`
- `app/src/main/kotlin/app/x3pro/link/MirrorChannels.kt`
- `app/src/main/kotlin/app/x3pro/wireless/CarHello.kt`
- `app/src/main/kotlin/app/x3pro/link/CarSession.kt`

No speculative Android Auto, CarbitLink, USB, Bluetooth or GPS protocol behavior was added.

## Recommended next code slice

Implement the smallest media-card improvement first:

1. Extend `NowPlayingInfo` with optional artwork and source fields while preserving existing title/artist/isPlaying behavior.
2. Extract album art from the active `MediaController` metadata in `MediaListenerService`.
3. Downscale large bitmaps before storing them to avoid memory pressure on head units.
4. Show artwork/source in `CarHomePresentation` only when available; otherwise keep the current clean title/artist fallback.
5. Add JVM tests for any pure formatting/fallback helpers extracted from the UI code.

This slice is safe because it uses the existing active-media-session permission pattern and does not alter transport framing, USB handling, wireless discovery or Android Auto protocol behavior.

## Validation plan for the next code slice

Run CI-equivalent checks after the code change:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

If local Java/Android SDK setup is unavailable, rely on GitHub Actions as the build environment and do not require local Android Studio/JDK/SDK installs.

Manual hardware checks to perform before claiming full support:

- Confirm the media card still fits the 540dp design canvas.
- Confirm Arabic RTL layout remains correct.
- Confirm Spotify/YouTube Music/radio apps either show usable artwork or degrade cleanly.
- Confirm Android Auto audio/media behavior is unchanged.
- Confirm Bluetooth A2DP playback and transport controls still behave as before.

## License notes for future reuse

- Dashline, AARE and BetterAuto are GPL-compatible references for X3Pro if obligations are preserved.
- AutoOSLauncher is MIT and the safest direct adaptation source if attribution is kept.
- open-headunit and car-launcher are AGPL-3.0 in the inspected snapshots; avoid direct code reuse unless licensing is deliberately revisited.
- Dashwheel’s current license is restrictive/source-available and forbids copying code into other projects; use it only as product inspiration.

## Skipped / not checked

- No hardware testing was performed on a real Livan X3 Pro head unit in this documentation pass.
- No Gradle build/test run was needed because no application code changed; rerun `testDebugUnitTest` and `assembleDebug` before merging the first implementation slice.