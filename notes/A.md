# Track A notes (Person A)

Status and contract-change requests. Only Person A edits this file.

## Device branch

The device modules implement the Compose session flow, camera and capability controls, local perception, session storage, speech and gesture input, preflight, review playback, and thermal scheduling. The app binds `DefaultEngine` to the session. The fake engine lives in the JVM test sources.

Build with JDK 17 or later and Android SDK 35. The first build resolves the pinned Android dependencies and downloads five SHA-256-checked models. Camera use and frame analysis run offline after installation.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :voice:testDebugUnitTest :perception:testDebugUnitTest :contracts:test
./gradlew :app:installDebug
```

### Verified on an Android 14 emulator

The device tests exercise CameraX, MediaStore, MediaMetadataRetriever and Room. The empty emulator scene receives a centred landmark fixture during rehearsal verification. They exercise a complete rehearsal and recording, decode a video frame, round-trip the private JSONL log, start another take, capture six photos, and verify media and log deletion. Run them on a disposable emulator with `./gradlew :app:connectedDebugAndroidTest`.

A separate manual take lasted 9.029 seconds at 1280×720. This emulator uses the limited-stream fallback. It analyzes rehearsal frames, records the take, then flags the entire unsupervised interval in review. A physical phone is still needed to measure simultaneous capture and inference, vendor camera extensions, sustained thermal behavior, and acoustic and haptic feedback.

### Director, export and finale kit

The default build supports locally installed Gemma E2B. The director receives a setup keyframe and validates up to four actions. State, capability, numeric bounds and turn timing constrain execution. Grammar commands remain available during warm-up and after a timeout. Generated review summaries select facts from the measured report.

A Travel request such as “Take a cinematic portrait and keep the waterfall clear” also works through the offline fallback. When a turn has no usable coordinates, the user marks two corners in the preview. The app converts front-camera taps to the unmirrored observation coordinates and draws the protected region. Explicit portrait or landscape instructions take precedence over a suggested model orientation.

Media3 exports the review trim with interpolated crop and roll keys. A take without camera observations uses a centre crop. Setup and rehearsal use YAMNet with the microphone. During recording CameraX owns the microphone. Review decodes the saved audio track and aligns YAMNet labels and measured levels to the captured observations. Travel uses selfie segmentation at one-second intervals before capture and two-second intervals during capture. Thermal pressure suspends segmentation.

The Talk profile offers a paced script. The language selector configures the engine templates, on-device recognizer and TTS voice. Build and install both variants using the [offline kit instructions](../app/kit/README.md).

The team still needs real, independently labelled takes for Table 11. The recording and label pairs feed `:engine:harness:run --args="metrics <directory>"`. Device timing, vendor extensions and the target-phone demo need physical measurements.

The Android 14 emulator completed a CameraX recording with audio, two reframed exports, a six-photo Travel burst and session deletion in airplane mode. A separate red/blue test clip verifies that each exported aspect moves across the image. The default x86 emulator omits AVX. Installing the Gemma file on that CPU exercises the offline fallback. A Windows CPU run using the same Gemma weights located the television in a frame from the emulator camera. The director converts Gemma's top/left/bottom/right thousandths to the shared normalized rectangle.

### Integration agreements

- R1 accepted. Analysis rotates and crops to the recorded view. Both lenses deliver unmirrored coordinates. Only the front preview overlay mirrors them. Handedness is converted to anatomical left/right.
- The lighting advisor expects chroma relative to neutral grey. Device samples use `(sample - 128) / 255`. Luminance is in the range 0 to 1.
- Apply the framing plan, collect a new rehearsal, then verify. Capture and review use CameraX recording callbacks. Photo extensions bind on demand.
- Microphone permission is optional for video. Devices without an offline recognition service have typed commands and gestures. Device-specific acceptance still requires testing extension timing, real poses, 15 Hz inference and sustained heat on target hardware.

## Contract-change requests

R2 is wired from mode policy to CameraX. Recording applies the latest requested stabilization if the camera advertises support. For R3, Camera controls can opt into recording a second person's image and world landmarks in `otherPoses` and `otherPosesWorld`. Both are empty by default. Track B can feed these to subject lock and union verification without changing the Android logger.

### Track A handoff

Use the individual video log exported under Saved sessions for the evaluation. `FrameObs.tNanos` in that file measures elapsed video time. Logs can begin after time zero or contain gaps. Preserve those offsets when replaying or grading. Existing session-level exports keep the camera clock and may include several takes. `recordedLandscape` is populated from the saved file when postprocessing completes.

CameraX owns the microphone while filming. Live peak amplitude drives quiet/clipping indications and Talk script pacing. Wind classification uses the recorded audio. The profiler and install instructions are in `app/kit/README.md`. Physical checks still include lens switching, acoustic feedback, 15 Hz tracking, local Gemma latency and ten-minute thermal/battery measurements.
