# Solake: two-person parallel task split

Section numbers below refer to the [original development plan](notes/original-design.pdf) (v2.0). See the [Solake brief](docs/Solake-Brief.pdf) for the current hackathon submission.

The work is split into two **tracks** that never edit the same files:

| Track | Owner | What it is | Needs a phone? |
|---|---|---|---|
| **A: Device** | Person A + their agent | Everything that touches Android: UI, CameraX, MediaPipe, audio, speech, LLM runtime, storage, video export | Yes |
| **B: Engine** | Person B + their agent | Everything that is pure logic: geometry, rules, rehearsal planner, composition, review, reframe solver, grammar, replay harness | No (laptop only, JVM tests) |

The two tracks talk only through one frozen **contract** module (Step 0). Track A runs on a fake engine until the end; Track B runs on synthetic `FrameObs` fixtures it generates itself. Neither person waits for the other at any point until the final integration step.

---

## Tools each person needs

| | Track A: Device | Track B: Engine |
|---|---|---|
| IDE | Android Studio | Any: IntelliJ IDEA Community, VS Code, or just a terminal |
| SDKs | JDK 17+, Android SDK | JDK 17+ only |
| Hardware | An Android phone (USB debugging on) | Laptop only |
| Build | `./gradlew :app:installDebug` | `./gradlew :engine:<module>:test` |

## 0. Step 0: shared skeleton ✅ done

**Status:** built and pushed to `main`. `./gradlew :contracts:test` passes. Both people now branch from `main`:

```
git checkout main && git pull
git checkout -b track-a-device    # Person A
git checkout -b track-b-engine    # Person B
```

What Step 0 contains (for reference). It was done once, pushed to `main`, and then both branch off. After Step 0, **nobody edits these files again** (see the rules in §4).

1. Gradle root: `settings.gradle.kts`, `build.gradle.kts`, `gradle/`, `gradlew*`, `gradle.properties`, `.gitignore`.
2. Register **every** module of both tracks in `settings.gradle.kts` now, each with an empty `build.gradle.kts`, so no one has to touch root settings later:
   ```
   :contracts                      (pure Kotlin, kotlinx.serialization)
   :engine:core  :engine:framing  :engine:rehearsal  :engine:compose
   :engine:review  :engine:reframe  :engine:grammar  :engine:api  :engine:harness
   :app  :camera  :perception  :voice  :director  :data  :export
   ```
3. Write `contracts/` exactly as in §1 below. Pure Kotlin, no Android imports.
4. Create empty `notes/A.md` and `notes/B.md`, one per person, for contract-change requests and status.

**Dependency versions:** each module declares its own dependencies with explicit versions inside its own `build.gradle.kts`. Do not use a shared version catalog, so the two tracks never conflict on it.

**Pinned by the root build (Gradle 9.3.1):** Kotlin 2.1.20 (`org.jetbrains.kotlin.jvm`, `.android`, `.plugin.serialization`, `.plugin.compose`) and AGP 8.13.0 (`com.android.application`, `com.android.library`). Modules apply these by id with no version. Any other plugin (Hilt, KSP) is declared with a version in the module that uses it, and must match Kotlin 2.1.20 (for example KSP `2.1.20-x.y.z`).

---

## 1. The frozen contract (`contracts/`, package `com.rehearsecam.contracts`)

All coordinates are normalised to [0, 1] in the current camera view unless the name says metres. Every type is `@Serializable`, because `FrameObs` JSON Lines is also the replay/log format (§6.2).

The code lives in `contracts/src/main/kotlin/com/rehearsecam/contracts/` (`Observations.kt`, `Config.kt`, `Decisions.kt`, `Engine.kt`). Both tracks must read and write JSON only through **`ContractJson`** (`ContractJson.encodeLines` / `decodeLines` for session logs), so phone logs replay unchanged in the harness.

```kotlin
// ---------- observations (produced by Track A, consumed by Track B) ----------
@Serializable data class Lm(val x: Float, val y: Float, val z: Float = 0f, val visibility: Float = 1f)
@Serializable data class NormRect(val x0: Float, val y0: Float, val x1: Float, val y1: Float)
@Serializable enum class Gesture { NONE, THUMB_UP, OPEN_PALM, VICTORY, CLOSED_FIST, POINTING_UP }
@Serializable data class HandObs(val landmarks: List<Lm> /*21*/, val isLeft: Boolean, val gesture: Gesture, val gestureScore: Float)
@Serializable data class FaceObs(val box: NormRect, val leftEyeOpen: Float? = null, val rightEyeOpen: Float? = null)
@Serializable data class LumaStats(val global: Float, val face: Float?, val background: Float,
    val faceLeftHalf: Float?, val faceRightHalf: Float?, val clippedHigh: Float, val clippedLow: Float)
@Serializable data class ChromaStats(val faceCb: Float?, val faceCr: Float?)
@Serializable data class ImuObs(val rollDeg: Float, val pitchDeg: Float, val gyroMag: Float, val shock: Boolean)
@Serializable data class AudioObs(val rmsDb: Float, val clippedFraction: Float, val labels: Map<String, Float>)

@Serializable data class FrameObs(
    val tNanos: Long,
    val zoomRatio: Float,
    val frontCamera: Boolean,
    val pose: List<Lm>?,          // 33 BlazePose landmarks, image coords
    val poseWorld: List<Lm>?,     // 33, metres, hip-centred
    val hands: List<HandObs>,     // 0..2
    val face: FaceObs?,
    val luma: LumaStats,
    val chroma: ChromaStats,
    val sharpness: Float,         // Laplacian variance, subject ROI
    val imu: ImuObs,
    val audio: AudioObs?,         // null when audio analysis is off
    val subjectMask: NormRect? = null, // segmenter bbox (Travel keep-clear)
)

// ---------- configuration ----------
@Serializable enum class Profile { DANCE, SIGN, TALK, TRAVEL, COOKING, PRODUCT }
@Serializable enum class CaptureMode { AUTO, NIGHT, HDR, BOKEH, NONE }
@Serializable enum class Lang { EN, HI }
@Serializable enum class Aspect { LANDSCAPE_16_9, VERTICAL_9_16 }
@Serializable enum class SessionState { IDLE, PREFLIGHT, SETUP, REHEARSAL, ARMED, CAPTURE, REVIEW }

@Serializable data class DeviceProfile(
    val zoomMin: Float, val zoomMax: Float,
    val focalLengthMm: Float, val sensorWidthMm: Float, val analysisWidthPx: Int,
    val evStepSize: Float, val evMin: Int, val evMax: Int,
    val modes: Set<CaptureMode>, val supports60fps: Boolean,
)
@Serializable data class ShotSpec(
    val profile: Profile, val mustVisible: List<String>, val keepClear: Map<String, NormRect>,
    val landscape: Boolean, val style: String? = null, val durationS: Int? = null,
    val preset: String? = null, val silentDuringTake: Boolean = false,
)

// ---------- decisions (produced by Track B, executed by Track A) ----------
@Serializable sealed interface CameraCommand {
    @Serializable data class SetZoom(val ratio: Float) : CameraCommand
    @Serializable data class SetExposureSteps(val steps: Int) : CameraCommand
    @Serializable data class MeterOn(val box: NormRect) : CameraCommand
    @Serializable data class SetMode(val mode: CaptureMode) : CameraCommand
    @Serializable data class LowLightBoost(val on: Boolean) : CameraCommand
    @Serializable data class SetFps(val fps: Int) : CameraCommand
}
@Serializable enum class Priority { CRITICAL, GUIDANCE, INFO }
@Serializable data class Finding(val code: String, val severity: Priority, val params: Map<String, String> = emptyMap())
@Serializable data class Utterance(val text: String, val priority: Priority, val findingCode: String)
@Serializable data class FrameDecision(
    val findings: List<Finding>,
    val utterances: List<Utterance>,     // already rate-limited, already rendered in the chosen Lang
    val camera: List<CameraCommand>,
    val fireShutter: Boolean,
    val envelope: NormRect?,             // for HUD overlay
    val safeRegion: NormRect,            // for HUD overlay
)
@Serializable data class BodyCalibration(val segmentsM: Map<String, Float>, val heightM: Float)
@Serializable data class FramingPlan(val zoom: Float, val stepBackM: Float, val shiftRightM: Float,
    val utterances: List<Utterance>, val camera: List<CameraCommand>)
@Serializable data class VerifyResult(val ok: Boolean, val retryPlan: FramingPlan?)
@Serializable data class BurstFrame(val index: Int, val obs: FrameObs)
@Serializable data class RankedPhoto(val index: Int, val score: Float, val reason: String)
@Serializable data class Issue(val startMs: Long, val endMs: Long, val code: String, val part: String?, val severity: Priority)
@Serializable data class TakeReport(val scores: Map<String, Float>, val issues: List<Issue>,
    val presetPassed: Boolean?, val recommendation: String, val inMs: Long, val outMs: Long, val takeScore: Float)
@Serializable data class CropKey(val tNanos: Long, val cx: Float, val cy: Float, val w: Float, val h: Float, val rollDeg: Float)
@Serializable sealed interface Command {           // fixed voice grammar, §5.8
    @Serializable data object Start : Command;  @Serializable data object Stop : Command
    @Serializable data object Again : Command;  @Serializable data object Rehearse : Command
    @Serializable data object Check : Command;  @Serializable data object Closer : Command
    @Serializable data object Wider : Command;  @Serializable data class Photos(val n: Int) : Command
}

// ---------- the one interface between the tracks ----------
interface Engine {
    fun configure(spec: ShotSpec, device: DeviceProfile, lang: Lang)
    fun onFrame(obs: FrameObs, state: SessionState): FrameDecision          // fast loop, must be < 2 ms
    fun calibrate(frames: List<FrameObs>): BodyCalibration
    fun planFraming(rehearsal: List<FrameObs>, cal: BodyCalibration?): FramingPlan
    fun verify(frames: List<FrameObs>): VerifyResult
    fun rankBurst(frames: List<BurstFrame>): List<RankedPhoto>               // top 3
    fun review(takeLog: List<FrameObs>): TakeReport
    fun rankTakes(reports: List<TakeReport>): List<Int>
    fun solveReframe(takeLog: List<FrameObs>, aspect: Aspect, srcW: Int, srcH: Int): List<CropKey>
    fun parseCommand(text: String): Command?                                  // null → send to LLM intent parser
    fun render(finding: Finding): Utterance                                   // template text, EN or HI
}
```

---

## 2. Track A: Device (Person A)

**Owns (only edits):** `app/`, `camera/`, `perception/`, `voice/`, `director/`, `data/`, `export/`, `notes/A.md`.
**Branch:** `track-a-device`.
**Never imports** any `:engine:*` module until the integration step. Uses its own `FakeEngine` in `app/` instead.

> **Prompt to give your agent:** "You are building Track A of Solake (read TASKS.md and the technical report PDF). Only create or edit files under app/, camera/, perception/, voice/, director/, data/, export/ and notes/A.md. Treat contracts/ as read-only. Do not depend on any :engine module; code against the `Engine` interface using the FakeEngine in app/. Work through tasks A1 onward in order, committing after each one to branch track-a-device."

| ID | Pri | Task | Report § | Done when |
|---|---|---|---|---|
| A1 | P0 | App shell: Compose UI, navigation, Hilt DI, `SessionState` machine (IDLE→…→REVIEW, "another take" loop). Write `FakeEngine : Engine` returning canned `FrameDecision`s so the whole UI runs. | 4.3, 6.1 | App runs on a phone; every state is reachable with buttons. |
| A2 | P0 | CameraX binding: Preview + ImageAnalysis (640×480, keep-only-latest) + ImageCapture + VideoCapture. `CameraActions` implementation executing every `CameraCommand`. | 6.3, 5.6 | Zoom, EV, metering, recording and a 6-frame burst all work from a debug screen. |
| A3 | P0 | Capability probe → `DeviceProfile`: zoom range, ultra-wide reachability, intrinsics, EV range, extensions available (`isExtensionAvailable`), 60 fps, extension rebinding latency. Rebind to extension session only at capture. | 4.2, 5.5, 8.5 | Probe screen prints a full `DeviceProfile` JSON and timings. |
| A4 | P0 | Perception: MediaPipe pose (image + world), hands + gestures, face detector/landmarks (eye openness); luma/chroma/sharpness from YUV; IMU; produce `Flow<FrameObs>`. Per-state model scheduler (Table 5). | 5.1, 6.5 | Overlay shows skeleton/hands/face live; FrameObs at ≥15 Hz on a mid-range phone. |
| A5 | P0 | Session logger: write every `FrameObs` as JSON Lines (kotlinx.serialization, contract format); Room DB per Appendix B; one-tap delete session. | 6.2, 6.4, App. B | A recorded session exports a `.jsonl` file that parses back into `List<FrameObs>`. |
| A6 | P0 | Voice output: TTS priority queue (critical > guidance > info, barge-in, ≤1 guidance per 2.5 s), earcons, haptic patterns, torch blinks. Speaks the `Utterance`s it is given; never composes direction text itself. | 5.8 | Queue unit tests pass; earcons/haptics audible on device. |
| A7 | P0 | Input: push-to-talk (volume key / earbud), on-device ASR, gesture events held 0.7 s to confirm (Thumb_Up start, Open_Palm stop, Victory photo, Closed_Fist cancel). Text goes to `Engine.parseCommand`, else to the director. | 5.8 | Each gesture and the 8 grammar words trigger the right state change with FakeEngine. |
| A8 | P0 | Pre-flight checks: storage ≥ 1.5× estimate, battery ≥ 20% or charging, DND access, phone stable/level, orientation, lens smudge flag. | 5.9 | Pre-flight screen passes/fails each check correctly. |
| A9 | P0 | HUD: envelope + safe-region overlay, large visual prompts, Sign-mode visuals (high contrast, arrows, countdown), review screen with issue list and tap-to-seek (Media3 ExoPlayer). | 5.10, 5.11, 5.14 | Review screen shows a `TakeReport` from FakeEngine and seeks on tap. |
| A10 | P0 | Thermal governor (none/light/moderate/severe/critical steps), battery/thermal profiler screen, live supervision alerts from `FrameDecision`. | 6.5, 5.10 | Forcing each thermal level changes the schedule as in §6.5. |
| A11 | P1 | Director agent: LiteRT-LM + Gemma E2B wrapper, Appendix A tool registry, schema validation, range clamping, state-machine checks, ≤4 calls/turn, 1 turn/3 s, 8 s timeout → fall back to grammar; LLM review summary. Must work with LLM disabled. | 5.15, App. A | "Cinematic photo, keep the waterfall clear" produces the tool calls in §5.15; LLM-off build still works. |
| A12 | P1 | Export: Media3 Transformer applying a `List<CropKey>` (crop + horizon roll) for 16:9 and 9:16; trim by `inMs/outMs`. Test with a hand-written crop path. | 5.13, 5.12 | A test video exports both aspects following a fake moving crop. |
| A13 | P1 | Scene modes, fill light (screen as warm light on front camera), audio classifier (YAMNet) + RMS/clipping into `AudioObs`, segmenter bbox for Travel. | 5.5, 5.6, 5.10 | Fields populated in FrameObs; mode switch visible on device. |
| A14 | P2 | Hindi voice (hi-IN TTS), teleprompter, iQOO readiness kit (APK, models, install script, LLM-off build, backup video). | 8.4, F20, F23 | Kit installs on a clean phone in under 10 minutes. |

---

## 3. Track B: Engine (Person B)

**Owns (only edits):** `engine/**`, `notes/B.md`.
**Branch:** `track-b-engine`.
**Pure Kotlin/JVM only:** no Android imports anywhere in `engine/`. Every task is proven with JVM unit tests on a laptop.

> **Prompt to give your agent:** "You are building Track B of Solake (read TASKS.md and the technical report PDF). Only create or edit files under engine/ and notes/B.md. Treat contracts/ as read-only. Pure Kotlin/JVM: no Android dependencies. Implement `DefaultEngine : Engine` in :engine:api. Test everything with JUnit using synthetic FrameObs fixtures you generate in :engine:harness. Work through tasks B1 onward in order, committing after each one to branch track-b-engine."

| ID | Pri | Task | Report § | Done when |
|---|---|---|---|---|
| B1 | P0 | Harness first: synthetic `FrameObs` generator (stick figure with scripted motion: arm sweep, side step, jump, hand leaving frame, subject lost, phone bump, dark scene); JSONL read/write; replay CLI `replay <session.jsonl>` printing decisions. | 6.2 | `./gradlew :engine:harness:run --args="fixtures/dance_armsweep.jsonl"` prints a decision per frame. |
| B2 | P0 | Core: geometry, 1€ filter, visibility hysteresis (out < 0.4 ×3 frames, in > 0.6), zoom transform `p ↦ (p−½)k+½`, units rounding ("half a step"), **user-frame mapping** (image-left ↔ "your right", front vs rear camera). | 5.1, 5.3 | Exhaustive unit tests for mirroring on both cameras. |
| B3 | P0 | Framing: profiles table (required sets, margins, alert policy) and safe region; `FrameModel`; rule engine → `Finding`s (out-of-frame ≥300 ms log / ≥1 s alert, subject lost, phone displaced, lighting drift, audio silence/clipping, wind, keep-clear blocked). | 3, Table 4, 5.10 | Each detector fires on its fixture and stays quiet on a clean one. |
| B4 | P0 | Guidance templates EN + HI (Appendix C) and rate limiting; `render(finding)`. | 5.8, App. C | Every Finding code renders in both languages. |
| B5 | P0 | Rehearsal: calibration (T-pose segment lengths), accumulation, kinematic extrapolation (Eq. 4, ankles, head top), percentile envelope (Eq. 5), framing optimiser (Eq. 6–8: zoom, step back, lateral shift), verification with ≤2 retries then "step back two steps". | 5.2, 5.3 | Arm-sweep fixture: extrapolated wrist recovered; plan puts the whole envelope inside S_π. |
| B6 | P0 | Exposure law (Eq. 10, every 300 ms, clamped) + face metering command when face moves > 10%; lighting advisor (backlight, side shadow, colour cast). | 5.6 | Controller converges on fixtures without oscillation. |
| B7 | P0 | Review: per-check scores, issue merging into timestamped intervals, requirement presets (dance competition per Table C2, sign video, lesson, reel), recommendation text. `DefaultEngine` in `:engine:api` wiring B2–B7. | 5.11, App. C | Dance fixture with a 2 s hand-out produces the right issue, interval and "full retake". |
| B8 | P0 | Evaluation tooling: metrics of Table 11 from labelled JSONL (compliant-take rate, detector precision/recall, subject scale), ablations B0/B1/A1/A2/Full runnable on the harness. | 7 | One command prints the Table 11 metrics for a folder of sessions. |
| B9 | P1 | Mode policy (Table 6) → `SetMode`/`LowLightBoost`/`SetFps` commands with fallbacks based on `DeviceProfile.modes`. | 5.5 | Each Table 6 row is a passing test. |
| B10 | P1 | Composition: smart zoom search (Eq. 9, all 7 features), burst ranking (Eq. 12), smart shutter (300 ms all-conditions + eye openness + sharpness + motion). | 5.4, 5.7 | Burst fixture returns top 3 with reasons. |
| B11 | P1 | Pose coach: template library, Procrustes similarity (Eq. 11), largest-residual correction, ≤1 per 2.5 s. | 5.7 | Shoulder-turned fixture gives "turn your shoulders" correction. |
| B12 | P1 | Multi-take ranking and auto-trim (walk-in / walk-to-phone). Reframe path solver (Eq. 13: dead zone, α, β, banded least squares, crop inside frame, envelope inside crop, ≤2× digital crop). | 5.12, 5.13 | Solver handles 5 min @15 Hz in < 1 s on a laptop; path is smooth on plots. |
| B13 | P1 | Grammar parser (`parseCommand`) for the 8 commands, EN + common Hindi equivalents. | 5.8 | Table-driven tests pass. |
| B14 | P2 | Two-person union envelope, shot-list templates (F21), threshold tuning report (Appendix E). | F21, F22, App. E | Thresholds file + tuning notes committed. |

---

## 4. Rules that keep the tracks independent

1. **Folder ownership is absolute.** A edits only Track A folders; B edits only `engine/`. Root build files and `contracts/` are frozen after Step 0.
2. **Contract change needed?** Do not edit `contracts/`. Write the request in your own `notes/A.md` or `notes/B.md` and work around it locally (for example a private extension type inside your own module). Requests are applied together at integration.
3. **No cross-track imports before integration.** A codes against `Engine` via `FakeEngine`; B never references Android or Track A code.
4. **Test data:** B makes its own synthetic fixtures (B1). Real recordings from A's logger (A5) are a bonus, dropped into `engine/harness/fixtures/real/` only at integration.
5. **Each person merges only their own branch.** Two branches touching disjoint folders merge into `main` with no conflicts.
6. **Agents** get the prompt in their track section and are told to stop and write to their notes file rather than edit outside their folders.

## 5. Integration (joint, after both tracks finish P0)

1. Merge `track-b-engine`, then `track-a-device`, into `main` (no conflicts by construction).
2. Apply any agreed contract requests from `notes/`.
3. A changes one DI binding: `FakeEngine` → `DefaultEngine`, and adds `implementation(project(":engine:api"))` to `app/`.
4. Together: record the 40-session evaluation set (§7.2) with A's logger, run B's metrics (B8), fill Table 11, rehearse the Appendix D demo.

## 6. Timeline (prototype round, 16–20 Dec)

| Day | Track A | Track B |
|---|---|---|
| 16 | A1–A3 (Step 0 already done) | B1–B2 |
| 17 | A4–A6 | B3–B4 |
| 18 | A7–A9 | B5–B6 |
| 19 | A10, start A11 | B7–B8 |
| 20 | Integration (§5), bug bash on two phones, record eval set, submit | ← same |

P1 tasks (A11–A13, B9–B13) are for the 21–25 Dec hardening window, in the order of demo value from §8.4.
