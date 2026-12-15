# Solake demo video

The demo video for the iQOO Builders Cup, made with [Remotion](https://www.remotion.dev/): 1920×1080, 30 fps, about 87 seconds.

| Scene | What it shows |
| --- | --- |
| Hook | The problem: the preview looks fine, then a hand leaves the frame and nobody notices until playback. |
| Title | Solake: on-device, offline, English and Hindi. |
| App flow | The real app, start to finish: profile, pre-flight, setup, rehearsal, plan, self-check, countdown, recording, review. |
| Rehearsal idea | How the rehearsal works: the reach envelope and extrapolating limbs that leave the frame. |
| Results | Framing on the replay harness's synthetic takes. |
| Under the hood | The fast deterministic loop and the slow on-device language model. |
| Gestures | Hands-free control. |
| Outro | Link and credits. |

## The app footage

`public/app-flow.mp4` is the app's own Compose UI, recorded frame by frame on the JVM by
[`DemoRecording`](../app/src/test/java/com/rehearsecam/app/DemoRecording.kt).

- A real `SessionController` and the production engine drive it, and every button is pressed through the UI.
- Every plan, prompt, warning and score on screen is the engine's own output.
- Only the camera is stood in for: an empty room, and a synthetic performer from the replay harness (`engine/harness`).

To record it again:

```console
./gradlew :app:testDebugUnitTest --tests "*DemoRecording*" -PdemoRecord=<outDir>
npx remotion ffmpeg -framerate 30 -i <outDir>/frames/%05d.jpg -c:v libx264 -crf 14 -pix_fmt yuv420p public/app-flow.mp4
cp <outDir>/events.json src/app-flow-events.json
```

## Music and sound

- `public/music.wav` is original, synthesised in Python with numpy and scipy. It is timed to the scene cuts.
- The sound effects come from [remotion.media](https://remotion.media).

## Commands

```console
npm i
npm run dev                                                  # Remotion Studio
npx remotion render SolakeDemo out/solake-demo.mp4 --crf=16  # final video
```

Remotion is free for individuals and teams of up to three; see [its license](https://remotion.dev/license).
