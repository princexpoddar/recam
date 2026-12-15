package com.rehearsecam.voice

import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Utterance

internal class SpeechQueue {
    private val waiting = mutableListOf<Utterance>()
    private var current: Utterance? = null
    private var lastGuidance: Long? = null
    fun offer(item: Utterance, now: Long): Boolean {
        if (item == current || item in waiting) return false
        if (item.priority == Priority.GUIDANCE && lastGuidance?.let { now-it < 2500 } == true) return false
        waiting.removeAll { it.findingCode == item.findingCode }
        waiting.add(item)
        val interrupt = current?.let { item.priority.ordinal < it.priority.ordinal } ?: false
        if (interrupt) current = null
        return interrupt
    }
    fun next(now: Long): Utterance? {
        if (current != null) return null
        waiting.removeAll { it.priority == Priority.GUIDANCE && lastGuidance?.let { t -> now-t < 2500 } == true }
        val item = waiting.minByOrNull { it.priority.ordinal } ?: return null
        waiting.remove(item)
        if (item.priority == Priority.GUIDANCE) lastGuidance = now
        current = item
        return item
    }
    fun done() { current = null }
    fun clear() { waiting.clear(); current = null }
}
