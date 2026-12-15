package com.rehearsecam.contracts

/**
 * The one interface between the tracks.
 * Track B implements it (DefaultEngine in :engine:api). Track A calls it (FakeEngine until integration).
 */
interface Engine {
    fun configure(spec: ShotSpec, device: DeviceProfile, lang: Lang)

    /** Fast loop, must return in under 2 ms. */
    fun onFrame(obs: FrameObs, state: SessionState): FrameDecision

    fun calibrate(frames: List<FrameObs>): BodyCalibration
    fun planFraming(rehearsal: List<FrameObs>, cal: BodyCalibration?): FramingPlan
    fun verify(frames: List<FrameObs>): VerifyResult

    /** Returns the top 3. */
    fun rankBurst(frames: List<BurstFrame>): List<RankedPhoto>

    fun review(takeLog: List<FrameObs>): TakeReport
    fun rankTakes(reports: List<TakeReport>): List<Int>
    fun solveReframe(takeLog: List<FrameObs>, aspect: Aspect, srcW: Int, srcH: Int): List<CropKey>

    /** Null means "not a grammar command": send the text to the LLM intent parser. */
    fun parseCommand(text: String): Command?

    /** Template text in the configured Lang. */
    fun render(finding: Finding): Utterance
}
