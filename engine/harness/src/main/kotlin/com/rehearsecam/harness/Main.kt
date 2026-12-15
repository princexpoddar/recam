package com.rehearsecam.harness

import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.Engine
import com.rehearsecam.contracts.FrameDecision
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.engine.DefaultEngine
import com.rehearsecam.harness.eval.Ablation
import com.rehearsecam.harness.eval.Metrics
import com.rehearsecam.harness.eval.SessionLabels
import com.rehearsecam.harness.synthetic.PoseTemplates
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import java.io.File
import java.io.PrintStream
import kotlin.system.exitProcess

private const val USAGE = """RehearseCam replay harness

  generate [outDir]                 Write every synthetic scenario to <outDir>/<name>.jsonl (default: fixtures),
                                    with ground-truth labels in <name>.labels.json
  replay <session.jsonl> [options]  Run a session through the engine and print one decision per frame
  <session.jsonl> [options]         Same as replay
  metrics <dir>                     Print the Table 11 metrics for the labelled sessions in <dir>
  ablate [outDir]                   Run the B0/B1/A1/A2/Full ablation on synthetic movement takes;
                                    with outDir, also write each take and its labels there
  templates                         Regenerate the pose template resource of :engine:compose
  thresholds                        Regenerate engine/THRESHOLDS.md from the code defaults
  reframe <session.jsonl> [vertical|landscape] [--profile P]
                                    Print the auto-reframe crop path as CSV (t, subject x, crop cx, cy, w, h, roll)

Options:
  --profile DANCE|SIGN|TALK|TRAVEL|COOKING|PRODUCT   (default: the scenario's profile, else DANCE)
  --state   SETUP|REHEARSAL|ARMED|CAPTURE|...        (default: CAPTURE)
  --lang    EN|HI                                    (default: EN)
"""

fun main(args: Array<String>) {
    val code = runCli(args.toList(), System.out)
    if (code != 0) exitProcess(code)
}

/** Entry point that returns an exit code instead of exiting, so tests can call it. */
fun runCli(args: List<String>, out: PrintStream): Int = when {
    args.isEmpty() -> { out.print(USAGE); 2 }
    args[0] == "generate" -> { generate(File(args.getOrElse(1) { "fixtures" }), out); 0 }
    args[0] == "replay" -> replayCommand(args.drop(1), out)
    args[0] == "metrics" -> metricsCommand(args.getOrNull(1), out)
    args[0] == "reframe" -> reframeCommand(args.drop(1), out)
    args[0] == "thresholds" -> { val f = com.rehearsecam.harness.eval.Thresholds.write(File("..")); out.println("Wrote ${f.path}"); 0 }
    args[0] == "templates" -> { val f = PoseTemplates.write(File("..")); out.println("Wrote ${f.path}"); 0 }
    args[0] == "ablate" -> { ablate(args.getOrNull(1)?.let(::File), out); 0 }
    args[0].endsWith(".jsonl") -> replayCommand(args, out)
    else -> { out.print(USAGE); 2 }
}

fun generate(outDir: File, out: PrintStream) {
    val gen = SyntheticGenerator()
    for (s in Scenarios.all) {
        val take = gen.generate(s)
        val file = File(outDir, "${s.name}.jsonl")
        SessionIo.write(file, take.frames)
        SessionLabels.write(SessionLabels.fileFor(file), SessionLabels.fromTruth(take, s.profile, condition = "B0"))
        out.println("%-18s %4d frames  %-7s %s".format(s.name, take.frames.size, s.profile, file.path))
    }
}

private fun metricsCommand(dir: String?, out: PrintStream): Int {
    val d = File(dir ?: run { out.print(USAGE); return 2 })
    if (!d.isDirectory) { out.println("Not a folder: ${d.absolutePath}"); return 1 }
    val sessions = Metrics.load(d)
    if (sessions.isEmpty()) { out.println("No labelled sessions (<name>.jsonl + <name>.labels.json) in ${d.absolutePath}"); return 1 }
    Metrics.print(Metrics.compute(sessions), out)
    return 0
}

fun ablate(outDir: File?, out: PrintStream) {
    val ab = Ablation()
    Ablation.print(ab.run(), out)
    if (outDir != null) {
        for (cond in ab.conditions) for (name in listOf("dance_armsweep", "jump", "side_step", "hand_out")) {
            val sc = Scenarios.byName(name)!!
            val take = ab.takeFor(cond, sc)
            val file = File(outDir, "${take.name}.jsonl")
            SessionIo.write(file, take.frames)
            SessionLabels.write(SessionLabels.fileFor(file), SessionLabels.fromTruth(take, sc.profile, cond))
        }
        out.println("Wrote ${ab.conditions.size * 4} labelled takes to ${outDir.path}")
    }
}

private fun replayCommand(args: List<String>, out: PrintStream): Int {
    val path = args.firstOrNull() ?: run { out.print(USAGE); return 2 }
    val file = File(path)
    if (!file.isFile) {
        out.println("No such session file: ${file.absolutePath}")
        out.println("Hint: ./gradlew :engine:harness:generateFixtures writes the synthetic ones.")
        return 1
    }
    val opts = parseOptions(args.drop(1)) ?: run { out.print(USAGE); return 2 }
    val scenario = Scenarios.byName(file.nameWithoutExtension)
    val profile = opts["profile"]?.let { enumOrNull<Profile>(it) ?: return badOption(out, "profile", it) }
        ?: scenario?.profile
        ?: Profile.DANCE
    val state = opts["state"]?.let { enumOrNull<SessionState>(it) ?: return badOption(out, "state", it) } ?: SessionState.CAPTURE
    val lang = opts["lang"]?.let { enumOrNull<Lang>(it) ?: return badOption(out, "lang", it) } ?: Lang.EN

    val frames = SessionIo.read(file)
    out.println("Replaying ${file.name}: ${frames.size} frames, profile=$profile, state=$state, lang=$lang")
    val engine: Engine = DefaultEngine()
    engine.configure(Defaults.shotSpec(profile, scenario?.keepClear ?: emptyMap()), Defaults.device, lang)
    replay(engine, frames, state, out)
    return 0
}

/** Runs [frames] through [engine] and prints one line per frame plus a summary. */
fun replay(engine: Engine, frames: List<FrameObs>, state: SessionState, out: PrintStream): List<FrameDecision> {
    val t0 = frames.firstOrNull()?.tNanos ?: 0L
    var findings = 0
    var utterances = 0
    var shutters = 0
    val decisions = frames.mapIndexed { i, obs ->
        val d = engine.onFrame(obs, state)
        findings += d.findings.size
        utterances += d.utterances.size
        if (d.fireShutter) shutters++
        out.println(formatLine(i, (obs.tNanos - t0) / 1e9, obs, d))
        d
    }
    out.println("Summary: ${frames.size} frames, $findings findings, $utterances utterances, $shutters shutter triggers")
    return decisions
}

private fun formatLine(i: Int, t: Double, obs: FrameObs, d: FrameDecision): String {
    val pose = obs.pose?.let { p -> "${p.count { it.visibility >= 0.5f }}/${p.size}" } ?: "none"
    val findings = d.findings.joinToString(",") { f ->
        if (f.params.isEmpty()) f.code else f.code + f.params.entries.joinToString(";", "(", ")") { "${it.key}=${it.value}" }
    }.ifEmpty { "-" }
    val say = d.utterances.joinToString(" | ") { "\"${it.text}\"" }.ifEmpty { "-" }
    val cam = d.camera.joinToString(",") { describe(it) }.ifEmpty { "-" }
    return "#%04d t=%6.3fs pose=%-6s findings=%s say=%s cam=%s shutter=%s".format(
        i, t, pose, findings, say, cam, if (d.fireShutter) "FIRE" else "no",
    )
}

private fun describe(c: CameraCommand): String = when (c) {
    is CameraCommand.SetZoom -> "zoom=%.2f".format(c.ratio)
    is CameraCommand.SetExposureSteps -> "ev=${c.steps}"
    is CameraCommand.MeterOn -> "meter=(%.2f,%.2f,%.2f,%.2f)".format(c.box.x0, c.box.y0, c.box.x1, c.box.y1)
    is CameraCommand.SetMode -> "mode=${c.mode}"
    is CameraCommand.LowLightBoost -> "lowlight=${c.on}"
    is CameraCommand.SetFps -> "fps=${c.fps}"
    is CameraCommand.SetStabilisation -> "stabilisation=${c.on}"
}

private fun parseOptions(rest: List<String>): Map<String, String>? {
    if (rest.size % 2 != 0) return null
    val m = HashMap<String, String>()
    for (k in rest.indices step 2) {
        val key = rest[k]
        if (!key.startsWith("--")) return null
        m[key.removePrefix("--")] = rest[k + 1]
    }
    return m
}

private inline fun <reified E : Enum<E>> enumOrNull(s: String): E? =
    enumValues<E>().firstOrNull { it.name.equals(s, ignoreCase = true) }

private fun badOption(out: PrintStream, name: String, value: String): Int {
    out.println("Unknown --$name value: $value")
    return 2
}

private fun reframeCommand(args: List<String>, out: PrintStream): Int {
    val file = args.firstOrNull()?.let(::File) ?: run { out.print(USAGE); return 2 }
    if (!file.isFile) { out.println("No such session: ${file.path}"); return 1 }
    val aspect = if (args.getOrNull(1) == "landscape") com.rehearsecam.contracts.Aspect.LANDSCAPE_16_9 else com.rehearsecam.contracts.Aspect.VERTICAL_9_16
    val profile = args.indexOf("--profile").takeIf { it >= 0 }?.let { com.rehearsecam.contracts.Profile.valueOf(args[it + 1].uppercase()) }
        ?: Scenarios.byName(file.nameWithoutExtension)?.profile ?: com.rehearsecam.contracts.Profile.DANCE
    val frames = SessionIo.read(file)
    val spec = com.rehearsecam.framing.Profiles.forShot(Defaults.shotSpec(profile))
    val keys = com.rehearsecam.reframe.Reframer(spec).solve(frames, aspect, 1920, 1080)
    out.println("t_s,subject_x,crop_cx,crop_cy,crop_w,crop_h,roll_deg")
    for ((f, k) in frames.zip(keys)) {
        val sx = f.pose?.let { (it[23].x + it[24].x) / 2 }?.toString() ?: ""
        out.println(String.format(java.util.Locale.ROOT, "%.3f,%s,%.4f,%.4f,%.4f,%.4f,%.3f", f.tNanos / 1e9, sx, k.cx, k.cy, k.w, k.h, k.rollDeg))
    }
    return 0
}
