# Solake offline kit

Connect an unlocked Android 10 or newer phone with USB debugging enabled. Install Android platform-tools on the PC and run from the kit folder.

```powershell
.\install.ps1 -Apk .\Solake-offline.apk
```

For open-ended direction and review summaries, install the model-enabled APK and the Gemma weights together.

```powershell
.\install.ps1 -Apk .\Solake.apk -Model .\director.litertlm
```

Use `-Serial SERIAL` when adb lists several devices. Use `-Adb PATH` to point to adb.exe. Grant camera and microphone access in the app. Both APKs include English and Hindi input models from [Vosk](https://alphacephei.com/vosk/models) (Apache 2.0). Solake unpacks the selected language on first use. For spoken Hindi guidance, choose an offline Hindi voice in Android's text-to-speech settings.

The APKs embed pose, hand, face, selfie segmentation and YAMNet models. Build the smaller APK with `./gradlew -PdirectorLlm=false :app:assembleDebug`. The regular build accepts the [pinned Gemma 4 E2B LiteRT-LM model](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/ee5aff3ceb300961612fa38b314dd4ff8dfabea0/gemma-4-E2B-it.litertlm). The native runtime supports arm64 Android. Its x86_64 build also needs AVX, which some Android emulators omit. On those emulators the app keeps camera guidance and fixed commands available. Its SHA-256 is `3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415`. The installer checks the weights before copying them. The app reads the file locally and needs no network permission.

Choose **Relaxed** for an everyday setup (±8°) or **Strict** for precise leveling (±2°). The setting survives restarts. A steady out-of-range tilt gives one spoken cue. Returning inside the tolerance rearms it. A phone bump remains a separate warning.

Prepare the shot and rehearse the widest movement. Repeat it in view for at least three seconds, then verify. In **Plan my shot**, tap **Guide me** to choose framing and timing. To start with a thumbs-up, choose **Thumbs up**, then tap **Wait for thumbs-up**. The default stop uses the screen or a volume button. **Hold palm 3s** enables an optional hands-free stop. Lower your palm to cancel. Another take returns to setup with your shot settings. Review the saved take, seek to issue timestamps and export at 1920×1080 or 1080×1920. Exports appear under Movies/Solake/Exports. A camera that cannot record and analyse frames together shows a supervision warning and uses a centre crop.

Under **Saved sessions**, play and compare takes and export the individual take log for labelling. Each capture log contains observations from that video with timestamps in nanoseconds relative to its start. An unsupervised capture may have an empty log. Older sessions retain their original session export. The six-photo action ranks the saved images and displays up to three with reasons.

Enable **Camera controls** to see measured observation frequency. For a field run, capture `adb logcat -s SolakeMetrics:I` to record setup time, observation frequency, battery, thermal status, speech dispatch latency and local director activity.

For the Travel director demo, enter setup, point the camera at the scene and open **Voice and text commands**. Ask “Take a cinematic portrait. Keep my full body visible and leave the waterfall clear.” The director receives one preview frame. The app validates its proposed actions against the current state and camera limits. If the model misses the object or exceeds eight seconds, tap two opposite corners of the object in the preview. The outline shows the region used by the framing engine. This also works with the model-free APK.

The acceptance test covers rehearsal verification with a centred pose fixture, CameraX recording, encoded audio and two Media3 exports. The evaluation plan covers lens behaviour, sustained inference, Hindi speech quality and 40 sessions with performers.
