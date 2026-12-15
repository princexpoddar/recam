# Track A notes (Person A)

Status and contract-change requests. Only Person A edits this file.

## Device branch

The device modules implement the Compose session flow, camera and capability controls, local perception, session storage, speech and gesture input, preflight, review playback, and thermal scheduling. The branch uses `FakeEngine` until integration. Scores, rehearsal results, and sample issues from this engine are demonstration data.

Build with JDK 17 or later and Android SDK 35. The first build resolves the pinned Android dependencies and downloads three SHA-256-checked MediaPipe assets. Camera use and frame analysis run offline after installation.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :voice:testDebugUnitTest :perception:testDebugUnitTest :contracts:test
./gradlew :app:installDebug
```

### Verified on an Android 14 emulator

Seven JVM tests and two Android instrumentation tests pass. The device tests use the real camera, MediaStore, MediaMetadataRetriever and Room. They exercise a complete rehearsal and recording, decode a video frame, round-trip the private JSONL log, start another take, capture six photos, and verify media and log deletion. Run them on a disposable emulator with `./gradlew :app:connectedDebugAndroidTest`.

A separate manual take lasted 9.029 seconds at 1280×720. This emulator uses the limited-stream fallback. It analyzes rehearsal frames, records the take, then flags the entire unsupervised interval in review. A physical phone is still needed to measure simultaneous capture and inference, vendor camera extensions, sustained thermal behavior, and acoustic and haptic feedback.

### Remaining scope

A11 has a camera-tool validator in `:director`. It checks model argument types, active session state, lens limits, available modes, low-light support and metering regions before producing frozen camera commands. Run `./gradlew :director:testDebugUnitTest` to test this component. Connecting the local model and routing its calls into the running app are still open.

A11–A14 cover the optional local language-model director, reframed export, additional scene and audio models, and finale kit. The pushed device build uses the local pose, gesture and face models. Open-ended speech currently reports an unknown command. Voice input needs an installed on-device recognizer.

### Integration agreements

- R1 accepted. Analysis rotates and crops to the recorded view. Both lenses deliver unmirrored coordinates. Only the front preview overlay mirrors them. Handedness is converted to anatomical left/right.
- The lighting advisor expects chroma relative to neutral grey. Device samples use `(sample - 128) / 255`. Luminance is in the range 0 to 1.
- Apply the framing plan, collect a new rehearsal, then verify. Capture and review use CameraX recording callbacks. Photo extensions bind on demand.
- Microphone permission is optional for video. Devices without an offline recognition service have typed commands and gestures. Device-specific acceptance still requires testing extension timing, real poses, 15 Hz inference and sustained heat on target hardware.

## Contract-change requests

R2 (stabilisation) can be added jointly at integration. The device currently leaves stabilisation at the CameraX default. Both tracks can continue using the frozen command types.
