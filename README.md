<div align="center">

<img src="docs/screenshots/00-icon-light.png" width="72" alt="" />

# Solake

**An offline Android camera that watches you rehearse before you record.**

iQOO Builders Cup · India Edition · **Productivity**

[Project write-up](docs/Solake-Writeup.pdf) · [Pitch PDF](docs/Solake-Pitch.pdf) · [Latest APK release](https://github.com/princexpoddar/solake/releases/latest)

</div>

## Will the jump fit?

https://github.com/user-attachments/assets/03209c80-1165-4941-a58c-63e009111c58


You prop up your phone to film an audition. You can see your feet and the space above your head. Halfway through the routine, your hands clear the top of the frame. You find out three minutes later, on playback.

Solake checks the **widest move** while there’s still time to change the shot. It adjusts zoom, tells you where to stand, and checks the move again before you record.

![Synthetic jump at rest, at the peak with hands above the frame, and at the same instant after rehearsal](docs/screenshots/jump-replay.png)

*Synthetic jump replay. The original shot lost the hands in 32 of 120 frames. With the rehearsal plan, they stayed in view for all 120.* [See the test results](#what-we-tested)

## Try it on a phone

1. Open the camera and choose **Photo** or **Video**. Tap the shutter once the preview is ready.
2. Open **Describe your shot**. Try “Film my footwork. Start in five seconds and record for thirty seconds.” Or tap **Guide me** to choose framing, start and stop one at a time. Tap **Skip** to keep a setting.
3. For a tabletop photo, try “Three photos of my watch with no filter.” Tap the watch in the preview to track it. Pick a timer or **When ready** under **Shot options** for hands-free capture.
4. For a moving shot, **Rehearse** checks your widest move before recording. You can also record immediately. Use **Guidance** to choose visual, spoken or quiet directions before filming. During recording, directions stay on screen and voice commands stay available.
5. Review clips in **Moments to check**. Photos appear in **Photo studio**. **Touch up** applies the light and colour changes Solake suggests for that photo, and **Adjust** opens sliders for brightness, contrast, highlights, shadows, white and black point, warmth, tint, saturation and sharpness. Edits save as a copy alongside the original.

### Make several cuts from one take

- Open **Studio tools** and turn on **Preview both formats**. Hold the phone the way you want the original to look. **Check my widest move** gives you five seconds to see whether the tracked subject fits both crops.
- Choose a reference photo or video to overlay its composition. Video guides loop up to eight frames from the first 12 seconds. Match a person by position and size, or mark the same object in both shots. **Match reference zoom** adjusts the lens once.
- After recording, **Make creator pack** saves a landscape version, a vertical version, a short promo and a cover. Crops fill the screen and follow you. When your whole body cannot fit, the crop keeps your head in view. Pick a **Filter** first to apply it to every version.
- **Footwork close-up** follows visible feet. **Studio edit** switches between a face, moving hands and a marked table detail. In Tabletop video mode, use **Mark ingredient or dish** before recording. Both edits return to the wide view where tracking drops.

<details open>
<summary><strong>See the Android screens</strong></summary>

![Solake profile picker, rehearsal, recording and review](docs/screenshots/banner.png)

The Compose screenshot tests use a simulated camera preview and sample review data.

</details>

### What changes with the shot?

| Profile | What Solake checks |
|---|---|
| Dance | Full body and feet through the move. The competition preset checks a continuous landscape take. |
| Sign | Face, hands and upper body, with extra room for signing and visual cues. |
| Talk | Face, shoulders and microphone levels. Paste a script into the teleprompter. |
| Travel | Keep a landmark visible. Mark its opposite corners in the preview when prompted. |
| Cooking | Keep working hands in view above the counter. |
| Product | Tap a tabletop or handheld item to track its position, focus and judge sharpness. Compare burst photos by detail and exposure. |

Planning never starts the camera recording. If you ask for an ending Solake can’t detect, like the end of a song, it keeps your framing and offers stop options.

- **Start** by tapping, after a countdown, once the subject stays in frame, or with a held thumbs-up. Arm the last two from the preview. You can record immediately or go back.
- For a delayed gesture start, type “When I show my thumb, start after three seconds and when my palm is shown, stop.” Tap **Apply**, check the plan, then tap **Arm thumbs-up start**. Hold a thumbs-up until the countdown begins.
- **Stop** by tapping, pressing a volume button or saying “stop recording” with hands-free voice enabled. A timed stop counts recorded video, excluding the start delay. Palm stop is off by default. If enabled, hold the same open palm for three seconds. Lower it during the countdown to keep filming.
- With **Preview both formats** enabled for video, Review saves the landscape and vertical files automatically. Open the studio beside the shutter to play recent exports.

The shot planner understands common English and Hindi requests offline. With the optional local director model installed, it can also interpret broader descriptions.

English and Hindi speech recognition runs locally on Android 10 and newer using bundled Vosk models. Grant microphone access and wait for “Listening for commands” on first use. Commands also work as text or gestures.

## How Solake plans the shot

**Measure the movement.** CameraX supplies frames to MediaPipe. The [planner](engine/rehearsal/src/main/kotlin/com/rehearsecam/rehearsal) tracks 33 pose landmarks. If a wrist disappears near the edge, it can estimate the missing reach from the shoulder, elbow and forearm length.

**Fit and verify.** The planner uses the 1st and 99th percentiles of the movement bounds and adds 5 cm of padding. It fits those bounds inside the [profile margins](engine/THRESHOLDS.md). If the widest zoom still clips the move, it estimates how far to step back. A fresh rehearsal checks the adjustment.

**Watch and review.** The [Kotlin engine](engine/api) combines pose, light, motion and sound observations. [Review](engine/review) links issues to timestamps. [Media3](export) uses the recorded positions to reframe a copy in 16:9 or 9:16. If the camera cannot analyse during video, Solake flags that limitation and falls back to a centre crop.

The [app](app/src/main/AndroidManifest.xml) requests no internet permission. Camera guidance runs locally. The optional [Gemma director](director) handles open-ended requests and summaries through LiteRT-LM. Solake checks proposed actions against the current session and camera capabilities before applying them.

## What we tested

Four scripted movements deliberately stress the frame edges. The simulator repeats each movement with a different noise seed and assumes the performer follows the plan. A take passes here only if **every required landmark stays inside every frame**. The percentage averages the four individual in-frame rates.

| Framing method | Takes passing | Mean frames in view | Median subject height |
|---|---:|---:|---:|
| Original camera placement | 0/4 | 61.0% | 78.6% |
| Plan from the first 8 frames | 3/4 | 90.4% | 79.9% |
| Rehearsal without missing-limb estimates | 3/4 | 94.6% | 82.4% |
| Rehearsal using the outermost points | 4/4 | 100% | 79.1% |
| **Solake with verification** | **4/4** | **100%** | **79.4%** |

The first eight frames missed the side step. The planner without limb estimates missed the jump. Both versions that estimated missing limbs from a full rehearsal passed these four simulations. [See the benchmark](engine/harness/src/main/kotlin/com/rehearsecam/harness/eval/Ablation.kt).

**First users.** We’d pilot Solake with a dance class and count how many clips the teacher returns for framing. Solo recording would be free. A paid studio plan could let teachers share a checklist that students run before submitting.

**Pilot plan.** Compare time to a usable take, retakes and missed framing errors against the stock camera across 40 sessions. Include rehearsal time and track battery, heat and sustained pose rate.

## Build and run

Use JDK 17, Android SDK 35 and an Android 10+ device with USB debugging. The first build downloads the [MediaPipe and YAMNet assets](perception/build.gradle.kts) and checks their hashes.

```powershell
git clone https://github.com/princexpoddar/solake.git
cd solake
.\gradlew.bat :app:installDebug
```

On macOS or Linux, use `./gradlew :app:installDebug`. Grant camera access and enable the microphone for audio. To omit the optional language runtime, add `-PdirectorLlm=false`. The [offline kit guide](app/kit/README.md) covers installation, Gemma 4 E2B weights and profiling.

<details>
<summary><strong>Reproduce the results and run tests</strong></summary>

```powershell
.\gradlew.bat :engine:harness:run --args="ablate"
.\gradlew.bat :contracts:test :engine:api:test :engine:compose:test :engine:core:test :engine:framing:test :engine:grammar:test :engine:harness:test :engine:reframe:test :engine:rehearsal:test :engine:review:test testDebugUnitTest
```

The JVM and Android debug unit suites cover camera, speech and framing behavior, including Compose screenshots. The [harness](engine/harness) provides 19 scripted scenarios. For a connected phone or emulator, use `.\gradlew.bat :app:connectedDebugAndroidTest`. The [capture test](app/src/androidTest/java/com/rehearsecam/app/DeviceCaptureTest.kt) rehearses with the live camera, records through the skip path in an empty scene, then verifies playback and exports. A separate regression test repeats a centred pose through the framing engine and verifies that recording arms. The [studio media test](app/src/androidTest/java/com/rehearsecam/app/StudioMediaTest.kt) checks reference loading, covers and video crops. To run its footwork and studio-edit case, place a short, full-body dance clip at `Android/data/com.rehearsecam.app/files/solake-studio-source.mp4` on the test device.

</details>

<details>
<summary><strong>Code map and model credits</strong></summary>

| Code | Responsibility |
|---|---|
| [app](app) · [camera](camera) | Jetpack Compose, Hilt, CameraX and device capabilities |
| [perception](perception) · [voice](voice) | MediaPipe Tasks, YAMNet, motion sensors, gesture holds and Android speech |
| [contracts](contracts) · [engine](engine) | Observations and decisions, geometry, framing, rehearsal, photo selection, grammar, review and crop paths |
| [director](director) | Optional Google Gemma 4 E2B via LiteRT-LM and validated camera commands |
| [data](data) · [export](export) | Local session archive, take logs and Media3 video export |

The [model list](perception/build.gradle.kts) pins Google’s MediaPipe vision models and YAMNet. The [optional Gemma weights](app/kit/README.md) have separate terms.

</details>

**Prabal Poddar** built the framing engine, review, replay tools and interface redesign. **Mithul Nama** built the Android camera, perception, voice and export. [MIT licence](LICENSE)
