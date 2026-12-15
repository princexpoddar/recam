# RehearseCam offline kit

Connect an unlocked Android 10 or newer phone with USB debugging enabled. Install Android platform-tools on the PC and run from the kit folder.

```powershell
.\install.ps1 -Apk .\RehearseCam-offline.apk
```

For open-ended direction and review summaries, install the model-enabled APK and the Gemma weights together.

```powershell
.\install.ps1 -Apk .\RehearseCam.apk -Model .\director.litertlm
```

Use `-Serial SERIAL` when adb lists several devices. Use `-Adb PATH` to point to adb.exe. Grant camera and microphone access in the app. Install an offline Hindi voice and recognizer on the phone for Hindi speech. Typed Hindi and English commands work without a recognizer.

The APKs embed pose, hand, face, selfie segmentation and YAMNet models. Build the smaller APK with `./gradlew -PdirectorLlm=false :app:assembleDebug`. The regular build accepts the [pinned Gemma 4 E2B LiteRT-LM model](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/ee5aff3ceb300961612fa38b314dd4ff8dfabea0/gemma-4-E2B-it.litertlm). Its SHA-256 is `3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415`. The installer checks the weights before copying them. The app reads the file locally and needs no network permission.

Choose a profile, prepare the shot, rehearse the widest movement, then repeat it for verification. A successful verification arms the countdown. Review the saved take, play the issue timestamps and export either aspect ratio. Exports appear under Movies/RehearseCam/Exports. A camera that cannot record and analyse frames together shows a supervision warning and uses a centre crop for export.

For the Travel director demo, enter setup, point the camera at the scene and open **Voice and text commands**. Ask “Take a cinematic portrait. Keep my full body visible and leave the waterfall clear.” The director receives one preview frame. The app validates its proposed actions against the current state and camera limits. A failed or timed-out model turn leaves the grammar commands available.

The emulator acceptance test uses a centred pose fixture for rehearsal verification, a CameraX recording, real encoded audio and two Media3 exports. Physical lens behaviour, sustained inference, Hindi speech quality and the 40-session human evaluation require field testing.
