package com.rehearsecam.app

import com.rehearsecam.contracts.*
import javax.inject.Inject

/** Deterministic fixtures for exercising the device flow until Track B integration. */
class FakeEngine @Inject constructor() : Engine {
    private var lang = Lang.EN
    private var lastPrompt: SessionState? = null
    private val safe = NormRect(.08f, .08f, .92f, .92f)
    override fun configure(spec: ShotSpec, device: DeviceProfile, lang: Lang) { this.lang = lang }
    override fun onFrame(obs: FrameObs, state: SessionState): FrameDecision {
        val prompt = Finding("READY", Priority.INFO)
        val speech = if (lastPrompt != state) listOf(render(prompt)) else emptyList()
        lastPrompt = state
        return FrameDecision(listOf(prompt), speech, emptyList(), false,
            NormRect(.25f, .15f, .75f, .85f), safe)
    }
    override fun calibrate(frames: List<FrameObs>) = BodyCalibration(emptyMap(), 1.7f)
    override fun planFraming(rehearsal: List<FrameObs>, cal: BodyCalibration?) =
        FramingPlan(1f, 0f, 0f, listOf(render(Finding("READY", Priority.INFO))), emptyList())
    /** Set false to make every rehearsal check fail. */
    var verifies = true
    override fun verify(frames: List<FrameObs>) = VerifyResult(verifies, null)
    override fun rankBurst(frames: List<BurstFrame>) = frames.take(3).map { RankedPhoto(it.index, 1f, "Demo frame") }
    override fun review(takeLog: List<FrameObs>): TakeReport {
        val end = if (takeLog.size < 2) 0L else (takeLog.last().tNanos - takeLog.first().tNanos) / 1_000_000
        val issues = if (end >= 1000) listOf(Issue(end/2, end/2+300, "DEMO_FRAMING", "wrist", Priority.INFO)) else emptyList()
        return TakeReport(mapOf("framing" to .9f), issues, null, "Demo review", 0, end, .9f)
    }
    override fun rankTakes(reports: List<TakeReport>) = reports.indices.sortedByDescending { reports[it].takeScore }
    override fun solveReframe(takeLog: List<FrameObs>, aspect: Aspect, srcW: Int, srcH: Int) =
        takeLog.take(1).map { CropKey(it.tNanos, .5f, .5f, 1f, 1f, 0f) }
    override fun parseCommand(text: String): Command? = when (text.trim().lowercase()) {
        "start" -> Command.Start
        "stop" -> Command.Stop
        "again" -> Command.Again
        "rehearse" -> Command.Rehearse
        "check" -> Command.Check
        "closer" -> Command.Closer
        "wider" -> Command.Wider
        "photos", "six photos" -> Command.Photos(6)
        "five photos" -> Command.Photos(5)
        else -> null
    }
    override fun render(finding: Finding) = Utterance(
        if (lang == Lang.HI) "तैयार" else "Ready", finding.severity, finding.code)
}
