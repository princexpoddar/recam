package com.rehearsecam.director

import com.rehearsecam.contracts.*
import java.util.Locale

/** Both director conversation and the quick controls edit the same shot. No capture actions here. */
object ShotPlanner {
    val crops = linkedMapOf("Full body" to "full_body", "Waist up" to "torso", "Close-up" to "face", "Hands" to "hands", "Footwork" to "feet")
    val poses = linkedMapOf("Relaxed" to "front_relaxed", "Three-quarter" to "three_quarter", "Arms up" to "arms_up", "Hand on hip" to "hand_on_hip")
    val looks = listOf("Original", "Warm", "Cool", "Vivid", "Bright", "Mono", "Matte")

    fun scene(current: ShotSpec, profile: Profile): ShotSpec = current.copy(profile = profile, mustVisible = emptyList(),
        allowedCrop = emptyList(), preset = null, keepClear = emptyMap(), style = null, objectRegion = null,
        subject = if (profile == Profile.PRODUCT) Subject.OBJECT else Subject.PERSON,
        silentDuringTake = profile == Profile.DANCE, customReview = true)

    fun describe(s: ShotSpec): String = listOfNotNull(if (s.isPhoto) "Photo" else "Video",
        if (s.tracksObject) (if (s.subject == Subject.HELD_OBJECT) "Handheld product" else "Product") else
            s.mustVisible.joinToString(" + ") { part -> crops.entries.find { it.value == part }?.key ?: part }.ifEmpty { s.profile.name.lowercase() },
        if (!s.fixedOrientation) "Phone orientation" else if (s.landscape) "Landscape" else "Portrait",
        s.allowedCrop.takeIf { it.isNotEmpty() }?.joinToString(postfix = " may leave the frame"),
        if (s.tracksObject) s.productView else null, if (s.lockZoom) "Zoom locked" else null, poses.entries.find { it.value == s.style }?.key,
        if (s.isPhoto) s.look else null, if (s.isPhoto && s.count > 1) "${s.count} photos" else null,
        if (s.isPhoto) when (s.trigger) {
            Trigger.MANUAL -> null
            Trigger.TIMER -> "${s.delaySeconds}s timer"
            Trigger.WHEN_READY -> "When steady"
        } else when (s.videoStart) {
            VideoStart.MANUAL -> null
            VideoStart.TIMER -> "Start in ${s.delaySeconds}s"
            VideoStart.FRAMED -> "Start when framed"
            VideoStart.THUMB -> if (s.afterThumbSeconds > 0) "Start ${s.afterThumbSeconds}s after thumbs-up" else "Start on thumbs-up"
        },
        if (s.isPhoto) null else when (s.videoStop) {
            VideoStop.MANUAL -> "Stop with button"
            VideoStop.TIMED -> "Stop after ${s.stopAfterSeconds}s"
            VideoStop.PALM -> "Hold palm 3s to stop"
        },
        s.keepClear.keys.takeIf { it.isNotEmpty() }?.joinToString(prefix="Keep clear: ")).joinToString(" · ")

    data class Edit(val shot: ShotSpec, val region: String? = null)
    fun parse(original: ShotSpec, input: String): Edit? {
        val text = input.lowercase(Locale.ROOT).replace('’','\'').replace('-', ' ').trim()
        fun has(vararg words: String) = words.any { Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(it) + "(?![\\p{L}\\p{N}])").containsMatchIn(text) }
        val profile = when {
            has("product","watch","bottle","catalog","catalogue","वस्तु","उत्पाद","घड़ी") -> Profile.PRODUCT
            has("travel","landmark","waterfall","trip","यात्रा","झरना") -> Profile.TRAVEL
            has("dance","dancing","audition","jump","footwork","practice","workout","डांस","नृत्य") -> Profile.DANCE
            has("talk","interview","vlog","talking head","selfie","headshot","portraits","selfies","इंटरव्यू") -> Profile.TALK
            has("cooking","recipe","खाना") -> Profile.COOKING
            has("sign language","सांकेतिक") -> Profile.SIGN
            original.tracksObject && has("full body","waist up","hands only","face only","feet only") -> Profile.TALK
            else -> original.profile
        }
        var s = if (profile != original.profile) scene(original, profile) else original
        val request = SetupRequest.parse(text)
        val affirmative = text.replace(Regex("""(?:not (?:a |an )?|no |don't (?:take |shoot )?)(?:photos?|videos?|pictures?)\b"""), "")
        val photo = Regex("""\b(?:photos?|pictures?|selfies?|headshots?|portraits)\b|फोटो|फ़ोटो|तस्वीर""").containsMatchIn(affirmative)
        val video = affirmative.contains(Regex("""\b(?:videos?|film|filming|record|reel|clip)\b|वीडियो""")) ||
            (!photo && has("recording"))
        s = s.copy(medium = when { video && !photo -> Medium.VIDEO; photo && !video -> Medium.PHOTO; else -> s.medium },
            fixedOrientation = s.fixedOrientation || has("portrait","vertical","landscape","horizontal","वर्टिकल","लैंडस्केप"),
            landscape = when { has("vertical","portrait","वर्टिकल") -> false; has("horizontal","landscape","लैंडस्केप") -> true; else -> s.landscape })
        val allowHands = Regex("""(?:hands?|wrists?).{0,26}(?:can|may|okay to|ok to|allowed to).{0,15}(?:leave|disappear|crop|go out)|(?:ignore|except|crop out|without|don't need|do not need) (?:my |the )?hands|हाथ.{0,15}बाहर.{0,12}(?:चले|रह|जा)""").containsMatchIn(text)
        val protectHands = Regex("""(?:keep|show|include) (?:both |my |the )*hands|hands (?:must|should) (?:stay|be visible)|हाथ दिख""").containsMatchIn(text)
        val scope = when {
            has("waist up","upper body","कमर तक") -> "torso"
            has("full body","entire body","head to toe","पूरा शरीर") -> "full_body"
            has("close up","face only","headshot","चेहरा") -> "face"
            has("hands only","सिर्फ हाथ") -> "hands"
            has("footwork","feet only","पैरों का") -> "feet"
            else -> null
        }
        var required = scope?.let(::listOf) ?: s.mustVisible
        if (protectHands && !allowHands && "hands" !in required && "full_body" !in required)
            required = required + "hands"
        if (has("keep my feet","keep feet","show my feet") && "feet" !in required) required = required + "feet"
        val feetMayLeave = Regex("""(?:feet|legs).{0,24}(?:can|may).{0,14}(?:leave|go out|disappear)|(?:ignore|crop out) (?:my |the )?(?:feet|legs)""").containsMatchIn(text)
        if (protectHands && !allowHands && original.mustVisible.isEmpty() && scope == null && profile in setOf(Profile.DANCE,Profile.TRAVEL)) required = listOf("full_body")
        val crop = when { allowHands -> (s.allowedCrop+"hands").distinct(); protectHands || scope=="full_body" -> s.allowedCrop-"hands"; else -> s.allowedCrop }
        val look = when {
            has("no filter","natural","true colour","true color","बिना फिल्टर") -> "Original"
            has("warmer","warm tones","गर्म रोशनी") -> "Warm"
            has("cooler","cool tones","ठंडा") -> "Cool"
            has("black and white","monochrome","ब्लैक एंड व्हाइट") -> "Mono"
            has("गर्म") -> "Warm"
            else -> looks.firstOrNull { has(it.lowercase()) }
        }
        val pose = poses.entries.firstOrNull { has(it.key.lowercase().replace('-',' ')) }?.value
        val count = Regex("""\b([1-8]|one|two|three|four|five|six|seven|eight)\s+(?:(?:warm|bright|cool|vivid|product|travel|portrait|natural|original|landscape|vertical|horizontal|matte|mono)\s+){0,4}(?:photos|pictures|shots|portraits|selfies)\b""").find(text)?.groupValues?.get(1)
        val n = count?.toIntOrNull() ?: listOf("one","two","three","four","five","six","seven","eight").indexOf(count)+1
        s = s.copy(mustVisible = required, allowedCrop = when { feetMayLeave -> (crop+"feet").distinct(); scope=="full_body" || has("keep my feet","show my feet") -> crop-"feet"; else -> crop }, look = look ?: s.look,
            style = pose ?: if (request.cinematic) "cinematic" else s.style,
            productView = when { has("close up","detail","macro","बारीकी") -> "detail"; has("flat lay","overhead","ऊपर से") -> "flat lay"
                has("whole item","catalog","catalogue","entire product") -> "whole item"; else -> s.productView },
            subject = when { has("in my hand","held product","handheld product","हाथ में") && profile == Profile.PRODUCT -> Subject.HELD_OBJECT
                else -> s.subject },
            lockZoom = when { has("unlock zoom","auto zoom") -> false; has("lock zoom","lock the zoom","fixed framing","keep this framing","fixed zoom","don't zoom","no zoom","ज़ूम लॉक") -> true; else -> s.lockZoom },
            count = when { n > 0 -> n; has("छह","छः") -> 6; has("तीन") -> 3; has("दो") -> 2; else -> s.count },
            preset = when { has("competition rules","dance competition") -> "dance_competition"; scope != null || allowHands || feetMayLeave -> null; else -> s.preset },
            trigger = if (!s.isPhoto) s.trigger else when { has("timer","after three seconds","टाइमर") -> Trigger.TIMER; has("when ready","automatically","अपने आप") -> Trigger.WHEN_READY; has("manual","manually") -> Trigger.MANUAL; else -> s.trigger },
            guidance = when { has("quiet","silent","चुप") -> Guidance.QUIET; has("visual","on screen") -> Guidance.VISUAL; has("spoken","voice guidance","बोलकर") -> Guidance.SPOKEN; else -> s.guidance })
        val recognized = s != original || has("whole item","detail","product","flat lay","practice","dance","workout","talk","travel","cooking","vlog") || scope != null || allowHands || protectHands || look != null || pose != null || photo || video || request.label != null
        return if (recognized) Edit(s.copy(customReview=true), request.label) else null
    }
}
