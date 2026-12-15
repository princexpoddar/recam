# Track B notes (Person B)

Status and contract-change requests. Only Person B edits this file.

## Status

| Task | State | Notes |
|---|---|---|
| B1 | Done | `:engine:harness`: stick-figure FrameObs generator (10 scenarios), JSONL I/O via ContractJson, replay CLI. `DefaultEngine` skeleton in `:engine:api` (neutral decisions, other methods `TODO("Bn")`). |
| B2 | Done | `:engine:core`: rect geometry, `Margins`/safe region (Eq. 1), zoom transform, aspect-correct distance, `quantile`, `OneEuroFilter` + `LandmarkSmoother`, `VisibilityHysteresis` (out < 0.4 ×3, in > 0.6), `Persistence` timer, `Units.spokenDistance`, `UserFrame` (all left/right mapping). Mirroring tested over all 16 camera/mirror/facing combinations. |
| B3 | Done | `:engine:framing`: Table 4 profiles (`Profiles`, `BodyParts`), `FrameModeler` → `FrameModel` (smoothed pose, per-point in-frame with hysteresis, required-out with exit edge, envelope, safe region, keep-clear overlap, 1 s face-luma average), `RuleEngine` with the Table 7 detectors, `Framing` facade. `DefaultEngine.onFrame` now returns findings, envelope and safe region. Each detector is tested on its own fixture; the clean take is quiet for all 6 profiles × 7 states. |
| B4 | Done | `framing/Templates.kt`: every finding/guidance code in `FindingCodes.ALL` rendered in English and Hindi (Appendix C wording; Hindi adjectives/verbs agree with the part's gender; distances as steps then half-metres). `Speaker`: INFO never spoken, ≤1 per frame, ≤1 GUIDANCE per 2.5 s, CRITICAL bypasses, no repeat within 10 s while active, travel quiet in CAPTURE except CRITICAL. `DefaultEngine.onFrame` now fills `utterances`; `render()` implemented. |
| B5 | Done | `:engine:rehearsal`: `Calibrator` (median world segment lengths, height), `Extrapolator` (σ_t from visible segments; Eq. 4 wrist/ankle chains when the parent is within 10 % of an edge; hand/foot tips; head top), `EnvelopeAccumulator` (Eq. 5 percentiles over per-frame extremes + padding; ablation switches), `FramingOptimiser` (Eq. 6–8 zoom / step back / distance estimate, lateral shift in the user frame, raise/lower-phone advice), `RehearsalPlanner` (plan, verify, ≤2 retries at +10 %/+21 %, then "step back two steps"). Wired into `DefaultEngine`. Tested by re-shooting fixtures with the plan applied. Known limit: one-level chains, so a wrist whose elbow is also out (jump peak) is caught by verification, not the first plan. |
| B6 | Done | `framing/Exposure.kt`: `ExposureController` (Eq. 10: every 300 ms outside the 0.45–0.55 band, one device step at most, clamped to evMin..evMax; tracks the commanded steps), `MeteringTracker` (MeterOn face / hands / object per profile, re-sent when it moves > 10 %), `LightingAdvisor` (backlight, side shadow, colour cast with tint, low light; 1 s persistence; GUIDANCE before the take, INFO during it). Wired into `Framing`; `DefaultEngine.onFrame` now returns camera commands. New fixtures: side_shadow, colour_cast. Closed-loop tests: dark / bright / backlit converge monotonically. |
| B7 | Done | `:engine:review`: `Presets` (dance_competition per Table C2, sign_video, lesson, reel; resolved from ShotSpec.preset or the profile), `Reviewer` (re-runs the frame model and rules over the take; per-check scores in `Checks`; issues merged per code/part with starts back-dated by heldMs; preset pass/fail incl. orientation and duration; full retake for single-take presets, replacement segments for editable ones; EN/HI recommendation; takeScore = 0.5 compliance + 0.2 exposure + 0.15 audio + 0.15 steady). `DefaultEngine` now wires B2–B7; end-to-end test in `:engine:api`. Every rule finding now carries heldMs. inMs/outMs cover the whole take until B12 auto-trim. |
| B8 | Done | `harness/eval`: `SessionLabels` (`<name>.labels.json`: condition, duration, out-of-frame seconds; `fromTruth` labels synthetic takes; `generate` now writes labels), `Metrics` (compliant-take rate overall and per condition, out-of-frame precision / recall at event level with detector events > 500 ms, subject scale; `metrics <dir>`), `Ablation` (B0 / B1 / A1 / A2 / Full on dance_armsweep, jump, side_step, hand_out; rehearsal seed 42, take seed 7; `PlanSimulator` re-shoots with the plan; `ablate [outDir]` writes labelled takes). Current synthetic result: B0 0/4 61 % in frame, B1 3/4 90 %, A1 3/4 95 %, A2 4/4 100 %, Full 4/4 100 %. On the B0 fixtures, recall is 5/6: the jump hands leave through the top for ~0.33 s at each of six peaks, so every detector event is under the 500 ms threshold, while the per-second labels merge into one 0–8 s interval. Per-second labels over-count short repeated excursions; worth knowing when labelling real dance takes. Setup time, latency, preference, SUS and thermal need Track A telemetry. |
| B9 | Done | `framing/Modes.kt`: `ModePolicy` implements every Table 6 row with 1 s hold and hysteresis. Rows: NIGHT / LowLightBoost + 30 fps cap when dark and still; HDR when highlights > 3 % and shadows > 10 % clip; BOKEH for one subject > 0.5 of the frame in product, or travel without a keep-clear landmark; AUTO / NONE otherwise; 60 fps for dance if supported; retouch off. Fallbacks by `DeviceProfile.modes`: no NIGHT → exposure + LOW_LIGHT advice; no HDR → meter on face + BACKLIT advice. No changes during CAPTURE. `ShotKind.isPhoto` = travel, product. Wired into `Framing` (which now takes extra findings from other engine parts). Stabilisation is decided but not sent; see R2. |
| B10 | Done | `:engine:compose`. `CompositionScorer`: the seven Eq. 9 features in [0, 1] (safe region, height vs target 0.7 portrait / 0.45 with landmark / 0.6 otherwise, thirds, headroom 5–12 %, ±3 % joint crop, leading room from gaze or motion, keep-clear covered or zoomed out); normalised score feeds φcomp. `SmartZoom`: zooms {0.6, 0.8, 1, 1.25, 1.5, 2, 3} within device limits × shifts ±0.2; spoken SHIFT_X in metres via UserFrame. `BurstRanker`: Eq. 12; top 3 with EN/HI reasons; superlatives only for a unique best. `SmartShutter`: 300 ms of pose / framing / eyes / motion (smoothed pose) / sharpness, or Victory for 0.7 s; 3 s refractory. `PhotoDirector`: travel and product shots only; zoom search every 1 s in SETUP (gain > 0.05, settles 1.5 s); auto shutter only when ARMED, gesture also in SETUP. `Bursts.portrait()` fixture in the harness (expected top 3: 2, 5, 3). Engine: `rankBurst` and `fireShutter` wired. Weights are untuned defaults until the labelled photo set exists. |
| B11 | Done | `compose/PoseCoach.kt`. `PoseLibrary`: front_relaxed, three_quarter, arms_up, hand_on_hip as world landmarks, generated from the skeleton into a resource by `harness run --args=templates`, with a drift test. Active template = `ShotSpec.style`. `Procrustes`: weighted similarity fit (Eq. 11) by Horn quaternions + Jacobi; both sets unit-RMS, so d is dimensionless. sim = exp(−d/0.008); in pose at ≥ 0.8. Weights: hips 4, legs 2, shoulders 3, face 0.5, arms 0.6, fingers 0.1, feet 0.3. The correction group uses *hierarchical* residuals (legs and shoulders vs the hip centre, arms vs their shoulder, head vs the neck, each with the parent line yaw removed): the plain global residual blamed a 45° shoulder twist on the legs. Corrections are direction-aware: shoulders / shoulders_away, chin / chin_down, arms / arms_up, weight; new EN/HI templates. One at a time, changed at most every 2.5 s. Feeds the smart shutter pose condition. Skeleton gained shoulderYawDeg / headPitchDeg with world depth (existing fixtures unchanged); fixtures shoulder_turned, chin_down. Note: Procrustes removes whole-body rotation, so a three-quarter stance of the *whole* body cannot be coached, only an upper-body twist. |
| B12 | Done | `review/Takes.kt`: `AutoTrim`: in-point = first 0.5 s still within 10 % of the start mark (median hip position); out-point = start of the walk to the phone (torso image length > 1.15× typical, dated back to ≤ 1.03×) or leaving for good. `Reviewer` now reviews the trimmed span (`autoTrim = false` for eval) on the recording clock, and adds a `quality` check (sharp, eyes open). takeScore = 0.45 compliance + 0.2 exposure + 0.15 audio + 0.1 steady + 0.1 quality. `TakeRanking`: score, then fewer critical issues, then earlier take. `:engine:reframe`: `PathSolver` (Eq. 13): dead-zone ρ (central 20 % of the crop), α = 20, β = 400, active-set iteration over a banded Cholesky. The crop-inside-source bound is hard; the envelope-inside-crop bound is soft (weight 100), so the crop eases into the source edge. `Reframer`: fixed crop of the output aspect, sized for the p98 envelope, ≤ 2× digital crop, gaps held, roll smoothed for horizon correction. 5 min at 15 Hz solves in ~25 ms. CLI `reframe <session> [vertical|landscape]` prints the path as CSV for plots. Fixture `walk_in_out`; `FrameSpec.approachM`. |
| B13 | Done | `:engine:grammar`: `Grammar.parse` for the eight §5.8 commands in English, Hindi (Devanagari) and romanised Hindi. Input is normalised (lower case, NFC, nukta and chandrabindu folded, punctuation and danda removed), fillers dropped (please, ok, कृपया, zara, …) and polite verb endings dropped (karo, कीजिए, …). Matching is whole-utterance against a phrase table (≤ 4 tokens). Photos(n) accepts numbers as digits or words in EN, HI and romanised HI ("teen photo khincho", "पाँच फ़ोटो"); a plural without a number defaults to 5, a singular to 1; n is 1–20. Anything else returns null and goes to the LLM, so "don't stop the music" is not Stop. 95 table cases. `DefaultEngine` now has no TODOs. |
| B14 | Done | Two-person (F22, `rehearsal/TwoPerson.kt`): `SubjectLock` keeps identities across frames (constant-velocity prediction, cheapest assignment; survives two people crossing with shuffled detections); `UnionEnvelope` takes Eq. 5 percentiles over per-frame extremes of both people; `RehearsalPlanner.planUnion`. Needs contract field R3 before Track A can feed it. Shot lists (F21, `review/ShotList.kt`): reel and vlog templates (intro, wide, detail, outro) with EN/HI prompts, a per-step ShotSpec and zoom hint; `ShotListSession` keeps the best take per step via `TakeRanking`. Thresholds (App. E): `engine/THRESHOLDS.md`, generated from the code defaults by `harness run --args=thresholds`, with a drift test and tuning notes (why τ = 0.008, unequal Eq. 9 weights, α/β scaling with log rate, the soft envelope bound, what the synthetic data cannot tune). |

### Harness quick reference

```
./gradlew :engine:harness:generateFixtures                          # writes engine/harness/fixtures/*.jsonl (git-ignored)
./gradlew :engine:harness:run --args="fixtures/dance_armsweep.jsonl" # replay, one decision per frame
./gradlew :engine:harness:run --args="fixtures/backlit.jsonl --state SETUP --lang HI"
```

Scenarios: clean, tpose, dance_armsweep, side_step, jump, hand_out, subject_lost, phone_bump, dark_scene, backlit,
audio_silence, audio_clipping, wind, travel_keep_clear (with keep-clear region "landmark").

### Findings reference (for Track A's HUD and for B4 templates)

`FrameDecision.findings` is level-triggered: every active finding on every frame. `params["onset"] == "true"` marks the
first frame a finding reaches a severity (log → INFO, alert → GUIDANCE/CRITICAL), so speech and haptics can fire once.
During CAPTURE, dance (or `ShotSpec.silentDuringTake`) downgrades all alerts to INFO.

| Code | Params | Log / alert after | Active in states |
|---|---|---|---|
| LIMB_OUT | part (`left_hand`, `right_foot`, `head`, ...: the user's anatomical side), side (`left`/`right` in the user's frame, `top`, `bottom`, `hidden`), heldMs | 300 ms / 1 s | SETUP, ARMED, CAPTURE |
| SUBJECT_LOST (CRITICAL) | heldMs | 300 ms / 1 s | SETUP, ARMED, CAPTURE |
| PHONE_MOVED (CRITICAL) | deg, shock | immediately, stays until re-armed | ARMED, CAPTURE |
| TILT | deg (whole) | 500 ms | PREFLIGHT, SETUP, ARMED |
| LIGHT_DRIFT | direction (`dark`/`bright`), luma | 2 s outside 0.30–0.70 | SETUP, ARMED, CAPTURE |
| AUDIO_SILENCE | db | 3 s below −50 dBFS, speech profiles only | CAPTURE |
| AUDIO_CLIPPING | fraction | 300 ms above 1 % | CAPTURE |
| WIND | score | 2 s above 0.5 | CAPTURE |
| KEEP_CLEAR_BLOCKED | label, overlap | 1 s above 30 % | SETUP, ARMED, CAPTURE |

Thermal pressure (Table 7) is not here: it is Track A's thermal governor.
`SyntheticGenerator.generate(...)` also returns the noise-free true landmarks (`SyntheticTake.truth`) for checking estimators such as B5's extrapolation.
Real phone sessions go in `engine/harness/fixtures/real/` (kept in git).

## Contract-change requests

### R1 (clarification, no code change): image orientation and handedness in FrameObs

`UserFrame` (B2) assumes, and Track A should guarantee:

1. FrameObs image coordinates are **upright** (already rotated for device orientation) and **not mirrored**,
   for both cameras: exactly as CameraX `ImageAnalysis` delivers them. Do not flip front-camera frames before
   MediaPipe. (If you must, tell me and I will set `UserFrame.analysisMirrored`.)
2. `HandObs.isLeft` means the subject's **anatomical** left hand. MediaPipe's hand handedness assumes a mirrored
   input image, so on unmirrored frames its "Left" label is the subject's right hand: invert it.
3. The front-camera preview shown to the user is mirrored (CameraX `PreviewView` default), the rear one is not.
   Arrows from `UserFrame.screenArrow` depend on this.

Proposed wording for the contract KDoc at integration: "Coordinates are upright and unmirrored (sensor view);
HandObs.isLeft is the subject's anatomical left hand."

### R2 (request, additive): a stabilisation command

Table 6 row 5 turns video stabilisation **off** while the phone is static, to avoid its crop. `CameraCommand` has no
command for it. Proposed additive variant: `@Serializable data class SetStabilisation(val on: Boolean) : CameraCommand`.
Until it is agreed, `ModePolicy.stabilisation` (`:engine:framing`) holds the decision and nothing is sent; Track A can
leave stabilisation at its default.

### R3 (request, additive): a second person in FrameObs (two-person mode, F22)

`FrameObs` carries one pose. Two-person mode needs every detected person. Proposed additive fields, defaulting
to empty so nothing changes for one person:
`val otherPoses: List<List<Lm>> = emptyList()` and `val otherPosesWorld: List<List<Lm>> = emptyList()` (same order;
MediaPipe Pose with `numPoses = 2`). Until then the engine side is ready but internal: `SubjectLock.split(frames,
poses, worlds)` turns a two-person stream into two one-person streams with stable identities, and
`RehearsalPlanner.planUnion(a, b)` frames both with the union envelope (`:engine:rehearsal`, `TwoPerson.kt`).
