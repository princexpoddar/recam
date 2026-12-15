<div align="center">

<img src="docs/screenshots/00-icon-light.png" width="96" alt="RehearseCam icon" />

# RehearseCam

**An offline AI camera crew for people who film themselves.**

RehearseCam watches a short dry run, works out how much space your whole performance needs, then frames the shot,
guides you by voice while you record and reviews the take when you stop. Everything runs on the phone.

[![Android](https://img.shields.io/badge/Android-10%2B-EA580C?logo=android&logoColor=white)](#build-and-run)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-EA580C?logo=kotlin&logoColor=white)](#tech-stack)
[![On-device](https://img.shields.io/badge/AI-100%25%20on--device-18181B)](#privacy-by-design)
[![Tests](https://img.shields.io/badge/tests-219%20passing-16A34A)](#testing)
[![License: MIT](https://img.shields.io/badge/license-MIT-71717A)](LICENSE)

**[Website](https://princexpoddar.github.io/recam/)** ·
**[Download APK](https://github.com/princexpoddar/recam/releases/latest)** ·
**[How it works](#how-it-works)** ·
**[Results](#results)**

<sub>iQOO Builders Cup, India Edition · Open Innovation track</sub>

<img src="docs/screenshots/banner.png" alt="RehearseCam screens: choosing a shot, rehearsal, recording and review" />

</div>

---

## The problem

A phone propped on a shelf is the most common camera crew in India. When the person in the shot is also the person
running the camera, three things go wrong:

1. **The preview lies.** You check framing standing still, then the performance moves. Arms sweep out, you step
   sideways, a jump lifts your head out of frame.
2. **You can't see the screen.** From where you stand, zoom, exposure and composition are guesswork.
3. **You find out too late.** The cut-off hand shows up at playback, after the light, the venue or your energy are
   gone.

For many people this is costly. Dance competitions want the full body and feet in frame for the whole video.
Sign-language videos need room on every side so signs don't leave the frame. Audition tapes, online lessons and
product videos for small shops all have rules. The person filming usually has no operator and no second chance.

Today's AI camera features coach the **photographer** holding the phone. RehearseCam is built for the **subject**:
standing in front of the lens, unable to see the screen, needing the whole take right rather than one moment.

## What it does

| | |
|---|---|
| 🎯 **Rehearsal-based framing** | Do a 5–10 second dry run. RehearseCam tracks every body part, estimates where limbs went even when they left the frame, and solves for the zoom, distance and start position that keep the whole performance inside the frame. Then it checks the plan with a second rehearsal. |
| 🗣️ **Eyes-free guidance** | Spoken directions in English or Hindi, given in *your* left and right ("step back about half a metre"). Control it with hand gestures, voice or a headset button, without touching the phone. |
| 🎬 **Live supervision** | While recording it watches for a hand leaving the frame, losing the subject, light drift, a quiet or clipping mic, and a bumped phone, and tells you right away. |
| ✅ **Compliance review** | When you stop, you get a verdict against the shot's rules, scores for framing, exposure, audio, steadiness and quality, and a list of timestamped moments to check. Tap one to jump the video there. |
| ✂️ **Virtual camera operator** | Reframes the finished take automatically from the logged body positions, including a vertical 9:16 export for Reels and Shorts. |
| 📸 **Smart photos** | Pose coaching against templates, a smart shutter that waits for steady pose, open eyes and sharpness, and best-of-burst ranking. |

Six shot profiles each have their own framing rules: **Dance**, **Sign**, **Talk**, **Travel**, **Cooking** and
**Product**.

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-home-light.png" width="200" /><br /><sub><b>1. Choose a shot</b></sub></td>
    <td align="center"><img src="docs/screenshots/02-preflight-light.png" width="200" /><br /><sub><b>2. Pre-flight checks</b></sub></td>
    <td align="center"><img src="docs/screenshots/03-rehearsal-light.png" width="200" /><br /><sub><b>3. Rehearsal and framing</b></sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/05-countdown-light.png" width="200" /><br /><sub><b>4. Hands-free countdown</b></sub></td>
    <td align="center"><img src="docs/screenshots/04-capture-dark.png" width="200" /><br /><sub><b>5. Live supervision</b></sub></td>
    <td align="center"><img src="docs/screenshots/06-review-light.png" width="200" /><br /><sub><b>6. Take review</b></sub></td>
  </tr>
</table>

<details>
<summary><b>Dark theme</b> (follows the phone's setting)</summary>
<br />
<p align="center">
  <img src="docs/screenshots/01-home-dark.png" width="200" />
  <img src="docs/screenshots/03-rehearsal-dark.png" width="200" />
  <img src="docs/screenshots/06-review-dark.png" width="200" />
</p>
</details>

> The camera feed in these screenshots is a stand-in drawn by the screenshot test, because the camera can't run on a
> build machine. On a phone it is the live camera with the tracked skeleton on top.

## How it works

### A session, step by step

```mermaid
flowchart LR
    A[Choose a shot<br/>profile] --> B[Pre-flight<br/>checks]
    B --> C[Setup<br/>orientation, level, script]
    C --> D[Rehearsal<br/>dry run]
    D -->|plan zoom, distance,<br/>start mark| E{Verify with a<br/>second rehearsal}
    E -->|still clipping| D
    E -->|fits| F[Countdown]
    F --> G[Record with<br/>live supervision]
    G --> H[Review and<br/>export]
    H -->|another take| F
```

1. **Pre-flight.** Battery, storage for the take length, Do Not Disturb, orientation, phone stability, level and a
   dirty-lens check.
2. **Setup.** Pick portrait or landscape, how level the phone must be (±8° or ±2°), shot options and, for Talk, a
   teleprompter script. You can mark a background region that must stay visible (the Taj Mahal behind you, say).
3. **Rehearsal.** Perform once. The engine plans the framing and tells you what to change.
4. **Verify.** A second, shorter rehearsal confirms the plan. It retries up to twice.
5. **Record.** Start with a thumbs-up, a voice command or the button. Guidance is spoken only when it matters.
6. **Review.** Verdict, scores, moments to fix, best take, and 16:9 or 9:16 export.

### Rehearsal mode: the core idea

During the dry run the pose model returns 33 body landmarks per frame. When a hand or foot leaves the frame, its
position is **extrapolated from the body's own geometry** (segment lengths measured in a calibration pose) rather
than dropped. The engine collects every point the performance reached and takes a robust **percentile envelope**,
so one glitchy frame can't blow up the frame size.

It then searches for the camera zoom *z*, distance change Δ*D* and sideways move Δ*x* that keep the envelope inside
the profile's **safe region** *S*<sub>π</sub> (the frame minus margins: more headroom for jumps, more side room for
signing):

&nbsp;&nbsp;&nbsp;&nbsp;∀ *t*, ∀ *i* ∈ *R*(π) : *p*<sub>*t,i*</sub>(*z*, Δ*D*, Δ*x*) ∈ *S*<sub>π</sub>

while keeping the subject as large as possible. Zoom is applied directly. Distance and position become spoken
instructions in the user's own frame of reference, rounded to what people can act on ("about half a metre").

### Two-speed architecture

```mermaid
flowchart TB
    subgraph Fast["Fast loop · 15–30 Hz · deterministic"]
        CAM[CameraX frames] --> PER[Perception<br/>MediaPipe pose, hands, face,<br/>segmentation, image metrics]
        MIC[Microphone] --> AUD[Audio<br/>levels, YAMNet sound events]
        IMU[Motion sensors] --> PER
        PER --> OBS[FrameObs]
        AUD --> OBS
        OBS --> ENG[Engine<br/>rules · rehearsal planner ·<br/>composition · supervision]
        ENG --> DEC[FrameDecision]
        DEC --> ACT[Camera commands ·<br/>speech · haptics · overlay]
    end
    subgraph Slow["Slow loop · event-driven"]
        USER[Voice or typed request] --> GR[Fixed command grammar<br/>EN + HI]
        GR -->|not a command| LLM[On-device LLM director<br/>LiteRT-LM]
        LLM -->|validated tool calls| ENG
        GR -->|command| ENG
    end
```

Everything time-critical (framing, warnings, the smart shutter) runs in a fast, **deterministic** loop of plain
Kotlin rules with no model in the decision path. That keeps latency predictable and the phone cool. The optional
on-device language model only wakes for free-form requests such as *"I'm doing a Bharatanatyam piece, keep my feet
in and the lamp visible"*. It answers with **tool calls** that are schema-checked before anything happens, so a bad
model output can't take over the camera.

### Hands-free controls

| Gesture (hold briefly) | Action |
|---|---|
| 👍 Thumb up | Continue from setup, or start the take |
| ✋ Open palm | Stop |
| ✌️ Victory | Take a photo |
| ✊ Closed fist | End the session |

Voice works the same way in English and Hindi, in Devanagari or romanised: *"start"*, *"stop"*, *"again"*, *"take
five photos"*, *"rehearse"*, *"closer"*, *"wider"*. Hold a volume or headset button to speak. Only short, whole
phrases count as commands, so *"don't stop the music"* never stops the take.

## Results

We evaluated rehearsal framing on synthetic movement takes (arm sweep, side step, jump, a hand leaving the frame)
generated by the replay harness, and compared it with baselines and ablations:

| Condition | Compliant takes | Time in frame | Subject scale |
|---|:-:|:-:|:-:|
| **B0** Plain camera: framed from a static preview | 0 / 4 | 61.0 % | 0.786 |
| **B1** Live guidance only, no rehearsal | 3 / 4 | 90.4 % | 0.799 |
| **A1** Rehearsal without limb extrapolation | 3 / 4 | 94.6 % | 0.824 |
| **A2** Rehearsal with max bounds instead of percentiles | 4 / 4 | 100.0 % | 0.791 |
| **Full RehearseCam** | **4 / 4** | **100.0 %** | **0.794** |

A static preview kept the performer in frame only 61 % of the time and produced no usable takes. Full rehearsal
framing kept every required body part in frame for the whole take in all four, while keeping the subject about as
large as the baselines.

> These are synthetic scenarios from the harness, not field trials with people. Reproduce them with
> `./gradlew :engine:harness:run --args="ablate"`. A user study on real phones is next on the roadmap.

## Privacy by design

- **No internet permission.** The app can't send anything anywhere. Video, audio and body landmarks stay on the
  phone.
- All models (pose, hands, face, segmentation, sound classification and the language model) run locally.
- Saved sessions live in app storage, and each can be deleted from the archive.

## Tech stack

| Layer | Technology |
|---|---|
| UI | Kotlin, Jetpack Compose, Material 3, light and dark themes |
| Camera | CameraX (zoom, focus, metering, exposure, low-light boost, OEM extensions for Night, HDR and Portrait) |
| Vision | MediaPipe Tasks: Pose Landmarker, Gesture Recognizer, Face Landmarker, Selfie Segmenter |
| Audio | YAMNet sound classification, live level metering |
| Language | LiteRT-LM on-device language model, Android speech recognition and text-to-speech |
| Playback and export | Media3 ExoPlayer and Transformer |
| Engine | Pure Kotlin/JVM modules, fully unit-tested without a phone |
| DI and build | Hilt, Gradle Kotlin DSL, AGP 8.13 |

## Project structure

```
recam/
├── app/                 Android app: Compose UI, session flow, review and archive screens
├── camera/              CameraX control and a per-device capability probe
├── perception/          On-device perception: MediaPipe models, image metrics, sensors, audio
├── voice/               Speech in and out, gesture hold detection, speech queue
├── director/            Optional on-device LLM director (LiteRT-LM) and tool-call validation
├── data/                Session archive (takes, scores, landmark logs)
├── export/              Reframed 16:9 and 9:16 export with Media3 Transformer
├── contracts/           The frozen interface between the app and the engine (FrameObs → FrameDecision)
└── engine/              Pure Kotlin, no Android
    ├── core/            Geometry, 1€ filter, units, the user's own left and right
    ├── framing/         Profiles, safe regions, rule engine, exposure and mode policy, spoken templates
    ├── rehearsal/       Calibration, limb extrapolation, percentile envelope, framing optimiser
    ├── compose/         Smart zoom, pose coach, smart shutter, burst ranking
    ├── review/          Take scoring, requirement presets, multi-take ranking, auto-trim
    ├── reframe/         Virtual camera operator: smooth crop paths, 9:16 export
    ├── grammar/         Bilingual voice command grammar
    ├── api/             DefaultEngine that wires the above together
    └── harness/         Synthetic scenarios, replay CLI, metrics and ablations
```

The app and the engine meet only through `contracts/`. The engine was built and tested entirely on synthetic
sessions, and the app on a fake engine, then the two were joined. That kept two developers fully parallel.

## Build and run

**You need:** Android Studio (or JDK 17 and the Android SDK) and an Android 10+ phone with USB debugging on. The
first build downloads the MediaPipe and YAMNet models (about 22 MB) and checks their hashes.

**Windows (PowerShell):**

```powershell
git clone https://github.com/princexpoddar/recam.git
```

```powershell
cd recam
```

```powershell
.\gradlew.bat :app:installDebug
```

On macOS or Linux, use `./gradlew :app:installDebug`.

Or open the folder in Android Studio and press **Run**.

### Optional: the on-device LLM director

The fixed voice commands work without it. For free-form requests, copy a LiteRT-LM model (for example a small
Gemma `.litertlm`) to the phone as `director.litertlm`:

```powershell
adb push director.litertlm /sdcard/Android/data/com.rehearsecam.app/files/director.litertlm
```

To build without the LLM runtime at all, add `-PdirectorLlm=false`.

## Testing

```powershell
.\gradlew.bat test :app:testDebugUnitTest :app:lintDebug
```

- **219 automated tests** across the engine, contracts, perception, voice, director and app.
- **Screenshot test.** `ScreenshotTest` renders every screen in light and dark on the JVM (Robolectric) into
  `app/build/screenshots`. Those images are the ones in this README.
- **Device acceptance test.** `DeviceCaptureTest` drives a full session on a phone or emulator:
  `.\gradlew.bat :app:connectedDebugAndroidTest`.
- **Replay harness.** Run any recorded or synthetic session through the engine without a phone:

  ```powershell
  .\gradlew.bat :engine:harness:run --args="replay fixtures/hand_out.jsonl"
  ```

  There are 19 built-in scenarios, covering arm sweeps, jumps, lost subjects, backlight, colour casts, wind, a
  clipping mic and more.

## Roadmap

- Field study with dancers, signers and teachers on mid-range phones, measuring compliant-take rate against the
  phone's own camera app
- Multi-person rehearsal for duets and group dances
- Tuning for vivo and iQOO camera extensions and the MediaTek NPU
- More requirement presets (specific competitions, exam proctoring, KYC videos)

## Team

Built for the iQOO Builders Cup, India Edition.

- **Prabal Poddar**: engine, rehearsal framing, review and reframing
- **[Teammate]**: Android app, camera, perception and voice

## License

[MIT](LICENSE)
