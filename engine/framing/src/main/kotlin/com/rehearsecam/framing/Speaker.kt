package com.rehearsecam.framing

import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.Utterance

/**
 * Chooses what to say from the active findings (report §5.8): INFO is never spoken; at most one utterance per
 * frame; at most one GUIDANCE utterance per [guidanceGapMs]; CRITICAL bypasses that gap. The same message is not
 * repeated while it stays active, unless [repeatMs] has passed. A message that was held back by the gap is
 * spoken later if it is still active, so a missed onset is not lost.
 *
 * Alert policy: [AlertPolicy.SPOKEN_BEFORE_CAPTURE] keeps only CRITICAL messages during CAPTURE.
 * (Dance's silent policy already arrives as INFO from the rule engine.)
 */
class Speaker(
    private val lang: Lang,
    private val policy: AlertPolicy,
    val guidanceGapMs: Long = 2500,
    val repeatMs: Long = 10_000,
) {
    private var lastGuidanceAt: Long? = null
    private val lastSaid = HashMap<String, Long>()

    fun select(findings: List<Finding>, tNanos: Long, state: SessionState): List<Utterance> {
        val activeKeys = findings.map { key(it) }.toSet()
        // A message that is no longer active may be said again as soon as it comes back.
        lastSaid.keys.retainAll(activeKeys)

        val candidates = findings
            .filter { it.severity != Priority.INFO }
            .filter { !(policy == AlertPolicy.SPOKEN_BEFORE_CAPTURE && state == SessionState.CAPTURE && it.severity != Priority.CRITICAL) }
            .filter { f -> lastSaid[key(f)]?.let { tNanos - it >= repeatMs * MS } ?: true }
            .sortedBy { if (it.severity == Priority.CRITICAL) 0 else 1 } // stable: keeps rule order within a priority

        for (f in candidates) {
            if (f.severity == Priority.GUIDANCE) {
                if (f.code == FindingCodes.TILT && key(f) in lastSaid) continue
                val last = lastGuidanceAt
                if (last != null && tNanos - last < guidanceGapMs * MS) continue
                lastGuidanceAt = tNanos
            }
            lastSaid[key(f)] = tNanos
            return listOf(Utterance(Templates.render(f, lang), f.severity, f.code))
        }
        return emptyList()
    }

    /** Identity of a message: the code plus the params that change its wording. */
    private fun key(f: Finding): String = f.code + "|" + (f.params["part"] ?: "") + "|" + (f.params["label"] ?: "") +
        "|" + (f.params["direction"] ?: "")

    private companion object {
        const val MS = 1_000_000L
    }
}
