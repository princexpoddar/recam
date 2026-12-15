# Track B notes (Person B)

Status and contract-change requests. Only Person B edits this file.

## Status

| Task | State | Notes |
|---|---|---|
| B1 | Done | `:engine:harness`: stick-figure FrameObs generator (10 scenarios), JSONL I/O via ContractJson, replay CLI. `DefaultEngine` skeleton in `:engine:api` (neutral decisions, other methods `TODO("Bn")`). |
| B2 | Done | `:engine:core`: rect geometry, `Margins`/safe region (Eq. 1), zoom transform, aspect-correct distance, `quantile`, `OneEuroFilter` + `LandmarkSmoother`, `VisibilityHysteresis` (out < 0.4 ×3, in > 0.6), `Persistence` timer, `Units.spokenDistance`, `UserFrame` (all left/right mapping). Mirroring tested over all 16 camera/mirror/facing combinations. |

### Harness quick reference

```
./gradlew :engine:harness:generateFixtures                          # writes engine/harness/fixtures/*.jsonl (git-ignored)
./gradlew :engine:harness:run --args="fixtures/dance_armsweep.jsonl" # replay, one decision per frame
./gradlew :engine:harness:run --args="fixtures/backlit.jsonl --state SETUP --lang HI"
```

Scenarios: clean, tpose, dance_armsweep, side_step, jump, hand_out, subject_lost, phone_bump, dark_scene, backlit.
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
