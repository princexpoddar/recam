package com.rehearsecam.voice

import com.rehearsecam.contracts.*
import org.junit.Assert.*
import org.junit.Test

class SpeechQueueTest {
    @Test fun clearingSpeechAtRecordStartDropsCurrentAndPendingWarnings() {
        val queue = SpeechQueue()
        val first = Utterance("Step back", Priority.GUIDANCE, "FRAME")
        val second = Utterance("I've lost you", Priority.CRITICAL, "SUBJECT_LOST")
        queue.offer(first, 0)
        assertEquals(first, queue.next(0))
        queue.offer(second, 1)
        queue.clear()
        assertNull(queue.next(2))
        queue.done()
        assertNull(queue.next(3))
        queue.offer(first, 4000)
        assertEquals(first, queue.next(4000))
    }

    @Test fun criticalInterruptsAndGuidanceRespectsCooldown() {
        val queue = SpeechQueue()
        fun line(p: Priority, code: String) = Utterance(code,p,code)
        val info = line(Priority.INFO,"info")
        val guide = line(Priority.GUIDANCE,"guide")
        val critical = line(Priority.CRITICAL,"critical")
        queue.offer(info,0); assertEquals(info,queue.next(0))
        assertTrue(queue.offer(guide,1)); assertEquals(guide,queue.next(1))
        assertTrue(queue.offer(critical,2)); assertEquals(critical,queue.next(2))
        queue.done(); queue.offer(guide,2500); assertNull(queue.next(2500))
        queue.offer(guide,2501); assertEquals(guide,queue.next(2501))
    }
}
