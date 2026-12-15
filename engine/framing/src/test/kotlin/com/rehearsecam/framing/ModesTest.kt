package com.rehearsecam.framing

import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.CaptureMode
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.harness.Defaults
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** One test per row of Table 6, each with its fallback. */
class ModesTest {
    private val gen = SyntheticGenerator()
    private val full = Defaults.device
    private fun frames(name: String) = gen.generate(Scenarios.byName(name)!!).frames
    private fun DeviceProfile.without(vararg m: CaptureMode) = copy(modes = modes - m.toSet())

    private class Run(val cmds: List<Pair<Double, CameraCommand>>, val findings: List<Pair<Double, String>>, val policy: ModePolicy)

    private fun run(
        profile: Profile, frames: List<FrameObs>, device: DeviceProfile = full,
        state: SessionState = SessionState.SETUP, keepClear: Boolean = false,
    ): Run {
        val p = ModePolicy(profile, device, hasKeepClear = keepClear)
        val cmds = ArrayList<Pair<Double, CameraCommand>>()
        val findings = ArrayList<Pair<Double, String>>()
        for (f in frames) {
            val r = p.update(f, state)
            r.camera.forEach { cmds += f.tNanos / 1e9 to it }
            r.findings.forEach { findings += f.tNanos / 1e9 to it.code }
        }
        return Run(cmds, findings, p)
    }

    private fun Run.modes() = cmds.mapNotNull { (t, c) -> (c as? CameraCommand.SetMode)?.let { t to it.mode } }

    private fun dark(f: FrameObs) = f.copy(luma = f.luma.copy(global = 0.07f, face = 0.09f, background = 0.06f))

    // ---------------------------------------------------------------- row 1: low light, subject still

    @Test
    fun row1LowLightPhotoUsesNightAfterOneSecond() {
        val r = run(Profile.TRAVEL, frames("dark_scene"), keepClear = true)
        assertEquals(CaptureMode.AUTO, r.modes().first().second, "starts in AUTO")
        val night = r.modes().single { it.second == CaptureMode.NIGHT }
        assertEquals(1.0, night.first, 0.07)
        assertEquals(CaptureMode.NIGHT, r.policy.mode)
    }

    @Test
    fun row1LowLightVideoBoostsAndCapsAt30Fps() {
        val r = run(Profile.DANCE, frames("dark_scene"))
        val boost = r.cmds.filter { it.second is CameraCommand.LowLightBoost }
        assertEquals(listOf(false, true), boost.map { (it.second as CameraCommand.LowLightBoost).on })
        assertEquals(1.0, boost.last().first, 0.07)
        val fps = r.cmds.mapNotNull { (it.second as? CameraCommand.SetFps)?.fps }
        assertEquals(listOf(60, 30), fps, "dance starts at 60, low light caps at 30")
    }

    @Test
    fun row1NeedsAStillSubject() {
        // side_step: still 0–1 s, walks 1–3 s, still 3–6 s, walks back 6–8 s.
        val p = ModePolicy(Profile.TRAVEL, full, hasKeepClear = true)
        val mode = frames("side_step").map(::dark).associate { f -> p.update(f, SessionState.SETUP); Math.round(f.tNanos / 1e8) / 10.0 to p.mode }
        assertEquals(CaptureMode.NIGHT, mode[1.0], "still for the first second")
        assertEquals(CaptureMode.AUTO, mode[2.6], "left once walking for a second")
        assertEquals(CaptureMode.NIGHT, mode[5.0], "back after a still second")
        assertEquals(CaptureMode.AUTO, mode[7.6])
    }

    @Test
    fun row1FallbackIsExposureAndLightAdvice() {
        val shot = ShotSpec(Profile.TRAVEL, emptyList(), mapOf("x" to NormRect(0f, 0f, 0.1f, 0.1f)), landscape = false)
        val framing = Framing(shot, device = full.without(CaptureMode.NIGHT))
        val results = frames("dark_scene").map { framing.update(it, SessionState.SETUP) }
        val cmds = results.flatMap { it.camera }
        assertTrue(cmds.none { it == CameraCommand.SetMode(CaptureMode.NIGHT) })
        assertTrue(cmds.filterIsInstance<CameraCommand.SetExposureSteps>().last().steps > 0, "exposure +")
        assertTrue(results.any { r -> r.findings.any { it.code == FindingCodes.LOW_LIGHT } }, "advise light source")
    }

    @Test
    fun lowLightEndsWhenTheSceneBrightens() {
        val frames = frames("dark_scene").take(45) + frames("clean").map { it.copy(tNanos = it.tNanos + 3_000_000_000L) }
        val r = run(Profile.TRAVEL, frames, keepClear = true)
        assertEquals(listOf(CaptureMode.AUTO, CaptureMode.NIGHT, CaptureMode.AUTO), r.modes().map { it.second })
        assertEquals(4.0, r.modes().last().first, 0.07, "one second after the light came back")
    }

    // ---------------------------------------------------------------- row 2: high dynamic range

    @Test
    fun row2HighContrastPhotoUsesHdr() {
        val r = run(Profile.TRAVEL, frames("backlit"), keepClear = true)
        assertEquals(1.0, r.modes().single { it.second == CaptureMode.HDR }.first, 0.07)
    }

    @Test
    fun row2HighContrastVideoUsesHdrIfSupported() {
        val r = run(Profile.TALK, frames("backlit"))
        assertTrue(r.modes().any { it.second == CaptureMode.HDR })
        assertTrue(r.findings.isEmpty())
    }

    @Test
    fun row2FallbackMetersOnTheFaceAndAdvisesTurning() {
        for (profile in listOf(Profile.TRAVEL, Profile.TALK)) {
            val r = run(profile, frames("backlit"), device = full.without(CaptureMode.HDR), keepClear = true)
            assertTrue(r.modes().none { it.second == CaptureMode.HDR }, "$profile")
            assertEquals(1, r.cmds.count { it.second is CameraCommand.MeterOn }, "$profile meters once")
            assertTrue(r.findings.isNotEmpty() && r.findings.all { it.second == FindingCodes.BACKLIT }, "$profile advice")
            assertEquals(1.0, r.findings.first().first, 0.07)
        }
    }

    // ---------------------------------------------------------------- row 3: one large subject

    @Test
    fun row3LargeSubjectPortraitOrProductUsesBokeh() {
        val portrait = run(Profile.TRAVEL, frames("clean")) // full body ≈ 0.79 of the frame
        assertEquals(CaptureMode.BOKEH, portrait.policy.mode)
        val product = run(Profile.PRODUCT, frames("clean").map { it.copy(subjectMask = NormRect(0.3f, 0.2f, 0.7f, 0.8f)) })
        assertEquals(CaptureMode.BOKEH, product.policy.mode)
        val small = run(Profile.PRODUCT, frames("clean").map { it.copy(subjectMask = NormRect(0.4f, 0.4f, 0.6f, 0.7f)) })
        assertEquals(CaptureMode.AUTO, small.policy.mode)
    }

    @Test
    fun row3NoBokehWhenALandmarkMustStayVisibleOrWithoutSupport() {
        assertEquals(CaptureMode.AUTO, run(Profile.TRAVEL, frames("clean"), keepClear = true).policy.mode)
        assertEquals(CaptureMode.AUTO, run(Profile.TRAVEL, frames("clean"), device = full.without(CaptureMode.BOKEH)).policy.mode)
    }

    // ---------------------------------------------------------------- row 4: uncertain / mixed

    @Test
    fun row4UncertainScenesUseAutoOrNone() {
        val r = run(Profile.TRAVEL, frames("travel_keep_clear"), keepClear = true)
        assertEquals(listOf(CaptureMode.AUTO), r.modes().map { it.second })
        val none = run(Profile.TRAVEL, frames("travel_keep_clear"), device = full.copy(modes = emptySet()), keepClear = true)
        assertEquals(listOf(CaptureMode.NONE), none.modes().map { it.second })
    }

    // ---------------------------------------------------------------- row 5: phone static

    @Test
    fun row5StaticPhoneTurnsStabilisationOff() {
        val p = ModePolicy(Profile.DANCE, full)
        val states = frames("phone_bump").map { f -> p.update(f, SessionState.SETUP); f.tNanos / 1e9 to p.stabilisation }
        assertTrue(states.first().second, "on until the phone has been still for 1 s")
        assertFalse(states.first { it.first > 1.1 }.second)
        assertTrue(states.single { it.first in 3.99..4.01 }.second, "the bump at 4 s turns it back on")
    }

    // ---------------------------------------------------------------- row 6: dance frame rate

    @Test
    fun row6DanceRecordsAt60FpsElse30() {
        fun fps(d: DeviceProfile, p: Profile) = run(p, frames("clean"), device = d).cmds.mapNotNull { (it.second as? CameraCommand.SetFps)?.fps }
        assertEquals(listOf(60), fps(full, Profile.DANCE))
        assertEquals(listOf(30), fps(full.copy(supports60fps = false), Profile.DANCE))
        assertEquals(listOf(30), fps(full, Profile.TALK))
    }

    // ---------------------------------------------------------------- row 7: face retouch

    @Test
    fun row7FaceRetouchIsOff() {
        assertFalse(ModePolicy(Profile.TRAVEL, full).faceRetouch)
    }

    // ---------------------------------------------------------------- session rules

    @Test
    fun nothingChangesDuringATake() {
        val p = ModePolicy(Profile.TRAVEL, full, hasKeepClear = true)
        val clean = frames("clean")
        clean.take(5).forEach { p.update(it, SessionState.SETUP) }
        val during = frames("dark_scene").map { p.update(it.copy(tNanos = it.tNanos + 1_000_000_000L), SessionState.CAPTURE) }
        assertTrue(during.all { it.camera.isEmpty() })
        assertTrue(during.flatMap { it.findings }.all { it.severity == Priority.INFO })
        assertEquals(CaptureMode.AUTO, p.mode)
    }

    @Test
    fun theEngineFramingCarriesModeCommands() {
        val framing = Framing(ShotSpec(Profile.DANCE, emptyList(), emptyMap(), true), device = full)
        val cmds = frames("clean").flatMap { framing.update(it, SessionState.SETUP).camera }
        assertTrue(CameraCommand.SetFps(60) in cmds)
    }
}
