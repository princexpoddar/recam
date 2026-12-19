package com.rehearsecam.director

import com.rehearsecam.contracts.*
import java.util.Locale

enum class PlanQuestion(val prompt: String, vararg val choices: String) {
    MEDIUM("Would you like a photo or a video?", "Photo", "Video"),
    FRAME("What should stay in frame?", "Full body", "Waist up", "Close-up", "Hands only", "Footwork", "Product"),
    PRODUCT("What should stay in the product shot?", "Whole item", "Detail", "Flat lay", "In my hand"),
    SHUTTER("When should I take the photo?", "On tap", "When steady", "3 seconds", "10 seconds"),
    START("When should recording start?", "On tap", "When framed", "Thumbs up", "After a delay"),
    DELAY("How long should I wait before starting?", "3 seconds", "5 seconds", "10 seconds"),
    STOP("When should recording stop?", "Button only", "After a duration", "Hold palm 3s"),
    LENGTH("How long should I record?", "15 seconds", "30 seconds", "1 minute", "2 minutes");

    companion object {
        fun framing(s: ShotSpec) = if (s.tracksObject) PRODUCT else FRAME
        fun timing(s: ShotSpec) = if (s.isPhoto) listOf(SHUTTER) else listOf(START, STOP)
    }
}

/** All capture triggers must come from the creator. A model can only suggest visual edits. */
object CapturePlanner {
    data class Turn(val shot: ShotSpec, val region: String?, val questions: List<PlanQuestion>, val note: String = "")
    private val numbers = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "fifteen" to 15, "twenty" to 20, "thirty" to 30,
        "forty five" to 45, "sixty" to 60, "एक" to 1, "दो" to 2, "तीन" to 3, "पांच" to 5,
        "पाँच" to 5, "दस" to 10, "पंद्रह" to 15, "तीस" to 30
    )
    private val tens = mapOf("twenty" to 20,"thirty" to 30,"forty" to 40,"fifty" to 50)
    private val compound = Regex("""\b(twenty|thirty|forty|fifty) (one|two|three|four|five|six|seven|eight|nine)\b""")
    private val numberPattern = numbers.keys.joinToString("|")
    private val time = Regex("""(?<![\p{L}\d.])(\d+|$numberPattern|(?:a|an)(?=\s))\s*(seconds?|secs?|s|minutes?|mins?|m|सेकंड|मिनट)\b""")
    private val endWord = Regex("""\b(?:stop|ends?|finish(?:es)?|cut|until)\b|रोक|बंद कर""")
    private val startWord = Regex("""\b(?:starts?|begins?|delay|countdown)\b|शुरू""")
    private val negative = Regex("""\b(?:never|no|not|don't|dont|without|disable|cancel|remove)\b|नहीं""")
    private val byButton = Regex("""\b(?:tap|press|button|manual|manually|myself|on demand)\b""")
    private val framed = Regex("""\b(?:when framed|in (?:the )?frame|in view|centred|centered|fully visible|when steady|when ready|once framed|in position|automatically)\b|अपने आप""")
    private val thumb = Regex("""\b(?:thumbs? up|(?:show|raise|hold) (?:my |a )?thumb|thumb is (?:shown|raised))\b""")
    private val palm = Regex("""\b(?:open (?:my )?hand|palm)\b|हथेली""")
    private val scene = Regex("""\b(?:practice|dance|dancing|jump|audition|workout|travel|trip|vlog|talk|interview|recipe|cooking|sign language|product|selfie|bottle|watch|headshot|outfit|portrait|footwork|full body|close up|waist up|hands only|feet only)\b""")

    private fun seconds(match: MatchResult): Int? {
        val (amount, unit) = match.destructured
        val n = amount.toIntOrNull() ?: numbers[amount] ?: if (amount in listOf("a","an")) 1 else return null
        return if (n !in 1..3600) null else n * if (unit.startsWith("m") || unit == "मिनट") 60 else 1
    }

    /** Outside chat, leave other requests (e.g. lens changes) to the optional camera director. */
    fun recognizes(current: ShotSpec, input: String): Boolean {
        val result = plan(current,input)
        return result.shot != current || result.region != null ||
            result.questions != listOf(PlanQuestion.framing(current))
    }

    fun plan(current: ShotSpec, input: String, pending: List<PlanQuestion> = emptyList(),
             suggestion: ShotPlanner.Edit? = null, firstTurn: Boolean = false): Turn {
        val text = input.lowercase(Locale.ROOT).replace('’','\'').replace('-', ' ').trim().replace(Regex("""\s+""")," ")
            .replace(compound) { (tens.getValue(it.groupValues[1]) + numbers.getValue(it.groupValues[2])).toString() }
        val question = pending.firstOrNull()
        when (text) {
            "help me", "guide me", "help me plan" ->
                return Turn(current,null,listOf(PlanQuestion.framing(current)) + PlanQuestion.timing(current))
            "skip", "not sure", "i don't know", "you decide" -> return Turn(current,null,pending.drop(1))
            "use defaults", "skip all", "keep these settings" -> return Turn(current,null,emptyList())
        }
        val answer = when (question) {
            PlanQuestion.FRAME -> when (text.removePrefix("just ").removePrefix("my ")) {
                "face", "head", "face and shoulders" -> "face only"
                "hands", "both hands" -> "hands only"
                "feet", "legs", "shoes" -> "feet only"
                "all of me", "whole body", "entire body", "head to toe" -> "full body"
                "upper half", "torso", "head and shoulders" -> "waist up"
                "item", "object", "the product" -> "product"
                else -> text
            }
            else -> text
        }
        val visual = ShotPlanner.parse(current, answer) ?: suggestion
        val base = visual?.shot ?: current
        // A timer mentioned while planning video must never leak into the next photo.
        var shot = base.copy(trigger = current.trigger, videoStart = current.videoStart, videoStop = current.videoStop,
            afterThumbSeconds = current.afterThumbSeconds, delaySeconds = current.delaySeconds, stopAfterSeconds = current.stopAfterSeconds)
        val ask = linkedSetOf<PlanQuestion>()
        val notes = mutableListOf<String>()
        var startAnswered = false
        var stopAnswered = false
        fun start(mode: VideoStart, delay: Int = shot.delaySeconds, afterThumb: Int = 0) {
            startAnswered = true
            shot = if (!shot.isPhoto) shot.copy(videoStart = mode, delaySeconds = delay, afterThumbSeconds = afterThumb)
                else shot.copy(trigger = when (mode) {
                    VideoStart.TIMER -> Trigger.TIMER
                    VideoStart.FRAMED -> Trigger.WHEN_READY
                    else -> Trigger.MANUAL
                }, delaySeconds = delay)
        }
        fun stop(mode: VideoStop, duration: Int? = null) {
            stopAnswered = true
            shot = shot.copy(videoStop = mode, stopAfterSeconds = duration)
        }
        val mediumUnclear = Regex("""\b(?:photo|picture|video)\s+(?:or|and)\s+(?:a )?(?:photo|picture|video)\b""").containsMatchIn(text) ||
            text.matches(Regex("""(?:i want to |let's |help me )?(?:shoot|capture)(?: something| this| me| a shot)?[.!?]?"""))
        if (mediumUnclear) ask += PlanQuestion.MEDIUM
        val startQ = if (shot.isPhoto) PlanQuestion.SHUTTER else PlanQuestion.START
        val stopReply = question == PlanQuestion.STOP || question == PlanQuestion.LENGTH
        val startReply = question in listOf(PlanQuestion.START,PlanQuestion.DELAY,PlanQuestion.SHUTTER)
        val startAt = startWord.find(text)?.range?.first
        val stopAt = endWord.find(text)?.range?.first
        fun clause(from: Int?, other: Int?): String {
            if (from == null) return ""
            val end = other?.takeIf { it > from } ?: text.length
            return text.substring(0,from).takeLast(16).substringAfterLast(",").takeIf {
                it.endsWith("not ") || it.endsWith("don't ") || it.endsWith("never ") || it.endsWith("dont ")
            }.orEmpty() + text.substring(from,end)
        }
        val startText = if (startAt != null) clause(startAt,stopAt) else text.substring(0,stopAt ?: text.length)
        val stopText = if (stopAt != null) clause(stopAt,startAt) else if (stopReply && startAt == null) text else ""
        val recording = Regex("""\b(?:record|film|video|reel|clip|recording|shoot)\b|वीडियो|रिकॉर्ड""").containsMatchIn(text)
        val timingRequest = startReply || stopReply || startAt != null || stopAt != null || shot.isPhoto ||
            "timer" in text || recording || time.matches(text) || text.startsWith("after ") || text.startsWith("for ")
        val sceneAction = Regex("""\b(?:hold|pose|pause|jump|wave|smile|raise|open)\b[^,.]*\bfor\b""")
        val times = if (!timingRequest) emptyList() else time.findAll(text).filterNot {
            val before = text.take(it.range.first).substringAfterLast(",").substringAfterLast(".")
            sceneAction.containsMatchIn(before) && !endWord.containsMatchIn(before)
        }.toList()
        val (lengths, delays) = times.partition { match ->
            val prefix = text.take(match.range.first)
            val lastStart = startWord.findAll(prefix).lastOrNull()?.range?.first ?: -1
            val lastStop = endWord.findAll(prefix).lastOrNull()?.range?.first ?: -1
            !shot.isPhoto && when {
                lastStop > lastStart -> true
                prefix.endsWith("for ") || text.substring(match.range.last+1).trimStart().startsWith("long") -> true
                lastStart >= 0 || startReply || "timer" in text || "बाद" in text -> false
                stopReply -> true
                else -> !prefix.endsWith("after ") && !prefix.endsWith("in ")
            }
        }
        val singleNumber = text.toIntOrNull() ?: numbers[text]
        val range = Regex("""\b(?:\d+|$numberPattern)(?: seconds?| minutes?)? (?:or|to) (?:\d+|$numberPattern)\b""").containsMatchIn(text)
        val delay = if (range) null else delays.singleOrNull()?.let(::seconds) ?: singleNumber?.takeIf { startReply }
        val length = if (range) null else lengths.singleOrNull()?.let(::seconds) ?: singleNumber?.takeIf { stopReply }
        // A condition can precede its verb: "when I show my thumb, start ... and when my palm is shown, stop".
        val clauses = text.split(Regex("""\band\b|[.;]"""))
        val thumbStart = thumb.containsMatchIn(startText) || clauses.any {
            startWord.containsMatchIn(it) && thumb.containsMatchIn(it) && !endWord.containsMatchIn(it)
        }
        val palmEnding = clauses.any {
            endWord.containsMatchIn(it) && palm.containsMatchIn(it) && !negative.containsMatchIn(it)
        }
        val wantsStart = startAt != null || startReply || "timer" in startText || "टाइमर" in startText ||
            thumb.containsMatchIn(startText) || framed.containsMatchIn(startText) && ("when" in startText || "once" in startText || "automatically" in startText || "अपने आप" in startText)
        val cue = framed.containsMatchIn(if ("when " in startText && "when ready" !in startText &&
                "when framed" !in startText && "when steady" !in startText) startText.substringAfterLast("when ") else startText) &&
            !Regex("""\b(?:keep|stay|remain)\b""").containsMatchIn(startText)
        val negatesStart = negative.containsMatchIn(startText.substringAfterLast(",").substringAfterLast(". "))
        when {
            negatesStart && (startAt != null || "timer" in startText || thumb.containsMatchIn(startText)) -> start(VideoStart.MANUAL)
            delays.isNotEmpty() || delay != null -> {
                if (delay != null && delay in 1..60 && delays.size <= 1) start(if (thumbStart && !shot.isPhoto) VideoStart.THUMB else VideoStart.TIMER, delay, if (thumbStart) delay else 0)
                else { start(VideoStart.MANUAL); ask += PlanQuestion.DELAY; notes += "Choose a delay of 1 to 60 seconds." }
            }
            thumbStart && !shot.isPhoto -> start(VideoStart.THUMB)
            wantsStart && cue -> start(VideoStart.FRAMED)
            (wantsStart || text == "on tap" || text == "manual") && byButton.containsMatchIn(startText) -> start(VideoStart.MANUAL)
            "timer" in startText || "टाइमर" in startText -> start(VideoStart.TIMER,3)
            "delay" in startText || "countdown" in startText -> { start(VideoStart.MANUAL); ask += PlanQuestion.DELAY }
            (startAt != null && text != "start") ||
                (shot.isPhoto && Regex("""\b(?:when|once|as soon as)\b""").containsMatchIn(startText)) -> {
                start(VideoStart.MANUAL)
                ask += startQ
                notes += "I can’t detect that start cue."
            }
        }

        val palmStop = palmEnding || palm.containsMatchIn(stopText) || text == "hold palm 3s"
        val noStop = negative.containsMatchIn(stopText) || text.contains("keep recording") ||
            text.contains("no time limit") || (palm.containsMatchIn(text) && negative.containsMatchIn(text)) ||
            Regex("""\b(?:don't|do not|never) (?:record|film|shoot) for\b""").containsMatchIn(text)
        if (!shot.isPhoto && text != "stop") when {
            noStop || text == "button only" || byButton.containsMatchIn(stopText) -> stop(VideoStop.MANUAL)
            palmStop && ("hold" in text || "show" in text || "open palm" in text || "हथेली" in text ||
                stopReply && text in listOf("palm","my palm")) -> stop(VideoStop.PALM)
            "after a duration" in text || "after a timer" in stopText -> {
                stop(VideoStop.MANUAL)
                ask += PlanQuestion.LENGTH
            }
            lengths.isNotEmpty() || length != null -> {
                if (length != null && length in 1..3600 && lengths.size <= 1) stop(VideoStop.TIMED,length)
                else { stop(VideoStop.MANUAL); ask += PlanQuestion.LENGTH; notes += "Choose 1 second to 60 minutes." }
            }
            recording && !sceneAction.containsMatchIn(text) && Regex("""\bfor (?:\d+(?:\.\d+)?|zero|a few|a couple of) (?:seconds?|minutes?)\b""").containsMatchIn(text) -> {
                stop(VideoStop.MANUAL)
                ask += PlanQuestion.LENGTH
            }
            stopAt != null || "when i'm done" in text || "when i am done" in text -> {
                stop(VideoStop.MANUAL)
                ask += PlanQuestion.STOP
                notes += "I can’t detect that ending. The button will still work."
            }
        }
        val hasScene = scene.containsMatchIn(text) || base.profile != current.profile ||
            base.mustVisible.isNotEmpty() || base.tracksObject || visual?.region != null
        val bareMedium = text.matches(Regex("""(?:a |take a |record a |shoot a )?(?:photo|picture|video|reel|clip)[.!?]?"""))
        val genericBrief = Regex("""\b(?:reel|video|picture|photo|record|film|shoot|clip)\b""").containsMatchIn(text) &&
            !startAnswered && !stopAnswered && question == null
        if (!hasScene && (mediumUnclear || bareMedium && question == PlanQuestion.MEDIUM || firstTurn && genericBrief)) {
            ask += PlanQuestion.FRAME
        }

        val answered = when (question) {
            PlanQuestion.MEDIUM -> bareMedium || Regex("""\b(?:photo|video|film|record|picture|selfie|reel)\b""").containsMatchIn(text)
            PlanQuestion.FRAME, PlanQuestion.PRODUCT -> visual != null && (hasScene || text in listOf("whole item","flat lay","detail","in my hand"))
            PlanQuestion.START, PlanQuestion.DELAY, PlanQuestion.SHUTTER -> startAnswered
            PlanQuestion.STOP, PlanQuestion.LENGTH -> stopAnswered
            null -> true
        }
        if (!answered && !startAnswered && !stopAnswered && visual == null && question != null) {
            // Keep the choices available without repeating the same question in chat history.
            return Turn(current,null,pending)
        }
        if (question == null && visual == null && !startAnswered && !stopAnswered && ask.isEmpty()) {
            ask += PlanQuestion.framing(shot)
        }
        for (q in pending) {
            if (answered && q == question) continue
            when (q) {
                PlanQuestion.FRAME, PlanQuestion.PRODUCT -> if (!hasScene) ask += PlanQuestion.framing(shot)
                PlanQuestion.START, PlanQuestion.SHUTTER, PlanQuestion.DELAY -> if (!startAnswered) ask += if (q == PlanQuestion.DELAY) q else startQ
                PlanQuestion.STOP, PlanQuestion.LENGTH -> if (!shot.isPhoto && !stopAnswered) ask += q
                PlanQuestion.MEDIUM -> if (!answered) ask += q
            }
        }
        return Turn(shot,visual?.region,ask.toList(),notes.joinToString(" "))
    }
}
