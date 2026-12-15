# Track A notes (Person A)

Status and contract-change requests. Only Person A edits this file.

## Device branch

The device modules implement the Compose session flow, camera and capability controls, local perception, session storage, speech and gesture input, preflight, review playback, and thermal scheduling. The branch uses `FakeEngine` until integration. Scores, rehearsal results, and sample issues from this engine are demonstration data.

Build with JDK 17 or later and Android SDK 35. The first build resolves the pinned Android dependencies and downloads three SHA-256-checked MediaPipe assets. Camera use and frame analysis run offline after installation.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :voice:testDebugUnitTest :perception:testDebugUnitTest :contracts:test
./gradlew :app:installDebug
```

### Integration agreements

- R1 accepted. Analysis rotates and crops to the recorded view. Both lenses deliver unmirrored coordinates. Only the front preview overlay mirrors them. Handedness is converted to anatomical left/right.
- The lighting advisor expects chroma relative to neutral grey. Device samples use `(sample - 128) / 255`. Luminance is in the range 0 to 1.
- Apply the framing plan, collect a new rehearsal, then verify. Capture and review use CameraX recording callbacks. Photo extensions bind on demand.
- Microphone permission is optional for video. Devices without an offline recognition service have typed commands and gestures. Device-specific acceptance still requires testing extension timing, real poses, 15 Hz inference and sustained heat on target hardware.

## Contract-change requests

R2 (stabilisation) can be added jointly at integration. The device currently leaves stabilisation at the CameraX default. Both tracks can continue using the frozen command types.
