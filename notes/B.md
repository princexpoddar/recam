# Track B notes (Person B)

Status and contract-change requests. Only Person B edits this file.

## Status

| Task | State | Notes |
|---|---|---|
| B1 | Done | `:engine:harness`: stick-figure FrameObs generator (10 scenarios), JSONL I/O via ContractJson, replay CLI. `DefaultEngine` skeleton in `:engine:api` (neutral decisions, other methods `TODO("Bn")`). |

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

_None yet._
