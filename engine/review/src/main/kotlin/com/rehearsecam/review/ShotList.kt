package com.rehearsecam.review

import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.contracts.TakeReport

/** How much of the scene a shot shows; the zoom hint is relative to the widest lens. */
enum class ShotSize(val zoomHint: Float) { WIDE(0.6f), MEDIUM(1.0f), DETAIL(2.0f) }

/** One step of a guided sequence. */
data class ShotStep(
    val id: String,
    val size: ShotSize,
    val profile: Profile,
    val seconds: Int,
    val promptEn: String,
    val promptHi: String,
    /** Optional pose template for the pose coach (B11). */
    val style: String? = null,
) {
    fun prompt(lang: Lang) = if (lang == Lang.EN) promptEn else promptHi

    /** The ShotSpec to configure the engine with for this step. */
    fun spec(landscape: Boolean, keepClear: Map<String, NormRect> = emptyMap()) =
        ShotSpec(profile, emptyList(), if (profile == Profile.TRAVEL) keepClear else emptyMap(), landscape, style = style, durationS = seconds)
}

/** A guided sequence for reels and vlogs (report F21). */
data class ShotListTemplate(val name: String, val landscape: Boolean, val steps: List<ShotStep>)

object ShotLists {
    /** Vertical reel: intro to camera, the move in full, a detail, a sign-off. */
    val REEL = ShotListTemplate(
        "reel", landscape = false,
        listOf(
            ShotStep("intro", ShotSize.MEDIUM, Profile.TALK, 3, "Intro: say hello to the camera.", "शुरुआत: कैमरे को नमस्ते कहिए।"),
            ShotStep("wide", ShotSize.WIDE, Profile.DANCE, 8, "Wide: show the whole move.", "चौड़ा शॉट: पूरा मूव दिखाइए।"),
            ShotStep("detail", ShotSize.DETAIL, Profile.PRODUCT, 3, "Detail: a close-up of your hands or feet.", "क्लोज़-अप: हाथ या पैर पास से दिखाइए।"),
            ShotStep("outro", ShotSize.MEDIUM, Profile.TALK, 3, "Outro: sign off with a smile.", "अंत: मुस्कुराकर विदा लीजिए।"),
        ),
    )

    /** Travel vlog: establishing shot with the landmark, you in the place, a detail, a closing line. */
    val VLOG = ShotListTemplate(
        "vlog", landscape = true,
        listOf(
            ShotStep("intro", ShotSize.MEDIUM, Profile.TALK, 5, "Intro: tell us where you are.", "शुरुआत: बताइए आप कहाँ हैं।"),
            ShotStep("wide", ShotSize.WIDE, Profile.TRAVEL, 5, "Wide: you and the landmark.", "चौड़ा शॉट: आप और पीछे की जगह।", style = "three_quarter"),
            ShotStep("detail", ShotSize.DETAIL, Profile.PRODUCT, 4, "Detail: something you found here.", "क्लोज़-अप: यहाँ की कोई ख़ास चीज़।"),
            ShotStep("outro", ShotSize.MEDIUM, Profile.TALK, 5, "Outro: one line to close.", "अंत: एक लाइन में बात ख़त्म कीजिए।"),
        ),
    )

    val ALL = listOf(REEL, VLOG).associateBy { it.name }
}

/**
 * Runs a shot list: the user records any number of takes per step; the best take per step is chosen by
 * [TakeRanking] (report F21, "best take per shot").
 */
class ShotListSession(val template: ShotListTemplate) {
    private val takes = template.steps.map { ArrayList<TakeReport>() }

    /** Index of the first step without a take, or null when every step has one. */
    val current: Int? get() = takes.indexOfFirst { it.isEmpty() }.takeIf { it >= 0 }
    val complete: Boolean get() = current == null

    fun addTake(step: Int, report: TakeReport): Int {
        takes[step] += report
        return takes[step].lastIndex
    }

    fun takes(step: Int): List<TakeReport> = takes[step]

    /** The best take of a step (index into [takes]), or null with none recorded. */
    fun best(step: Int): Int? = takes[step].takeIf { it.isNotEmpty() }?.let { TakeRanking.rank(it).first() }

    /** For export: each step with its chosen take. */
    fun edit(): List<Pair<ShotStep, Int?>> = template.steps.mapIndexed { i, s -> s to best(i) }
}
