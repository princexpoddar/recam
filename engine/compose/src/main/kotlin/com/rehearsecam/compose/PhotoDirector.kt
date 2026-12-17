package com.rehearsecam.compose

import com.rehearsecam.contracts.BurstFrame
import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.RankedPhoto
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.framing.FrameModel
import com.rehearsecam.framing.Profiles

/**
 * Per-frame photo logic for photo shots (travel, product): smart zoom while setting up, the smart shutter once armed
 * (the Victory gesture works in both), and burst ranking afterwards.
 */
class PhotoDirector(
    shot: ShotSpec,
    device: DeviceProfile,
    lang: Lang = Lang.EN,
    /** Re-run the zoom search this often while setting up. */
    val searchEveryMs: Long = 1000,
    /** Leave the zoom alone this long after changing it, so the next search sees the new view. */
    val settleMs: Long = 1500,
    /** Change only for a clear improvement in normalised Eq. 9 score. */
    val minGain: Float = 0.05f,
    shutterThresholds: ShutterThresholds = ShutterThresholds(),
) {
    private val zoomLocked = shot.lockZoom
    private val spec = Profiles.forShot(shot)
    val scorer = CompositionScorer(spec, shot.keepClear)
    val smartZoom = SmartZoom(scorer, device, shot.landscape)
    private val shutter = SmartShutter(shutterThresholds)
    private val ranker = BurstRanker(spec, scorer, lang)
    /** Active when ShotSpec.style names a template of the library (B11). */
    val coach: PoseCoach? = PoseLibrary.byName(shot.style).takeUnless { spec.tracksObject }?.let { PoseCoach(it) }

    private var lastSearch: Long? = null
    private var lastZoom: Long? = null
    private var prev: FrameObs? = null
    private var shift: Finding? = null

    /** The last search result, for the HUD and tests. */
    var lastResult: SmartZoomResult? = null
        private set

    data class Out(val camera: List<CameraCommand>, val findings: List<Finding>, val fire: Boolean, val why: SmartShutter.Why?)

    fun onFrame(model: FrameModel, state: SessionState): Out {
        val obs = model.obs
        val t = obs.tNanos
        val camera = ArrayList<CameraCommand>(1)
        if (state == SessionState.SETUP && !spec.tracksObject && !zoomLocked) {
            val due = lastSearch?.let { t - it >= searchEveryMs * 1_000_000L } ?: true
            val settled = lastZoom?.let { t - it >= settleMs * 1_000_000L } ?: true
            if (due && settled) {
                lastSearch = t
                val r = smartZoom.search(obs, prev)
                lastResult = r
                if (r != null && r.gain > minGain) {
                    if (r.zoom != obs.zoomRatio) { camera += CameraCommand.SetZoom(r.zoom); lastZoom = t }
                    shift = r.shiftFinding
                } else {
                    shift = null
                }
            }
        } else {
            shift = null
        }
        prev = obs

        val shooting = state == SessionState.SETUP || state == SessionState.ARMED
        val pose = if (shooting) coach?.update(obs, state) else null
        val d = if (shooting) shutter.update(model, pose?.ok, auto = state == SessionState.ARMED) else null
        return Out(camera, listOfNotNull(shift, pose?.correction), d?.fire == true, d?.why)
    }

    fun rankBurst(frames: List<BurstFrame>): List<RankedPhoto> = ranker.rank(frames)
}
