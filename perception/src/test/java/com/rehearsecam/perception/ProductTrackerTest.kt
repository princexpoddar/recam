package com.rehearsecam.perception

import com.rehearsecam.contracts.NormRect
import org.junit.Assert.*
import org.junit.Test

class ProductTrackerTest {
    @Test fun followsTheSelectedPatchThroughMotionAndReportsOcclusion() {
        val tracker = ProductTracker()
        val width = 100
        val initial = NormRect(.2f,.2f,.7f,.7f)
        fun picture(left: Int) = IntArray(width*width) { i ->
            val x = i%width-left
            val y = i/width-20
            if (x in 0..49 && y in 0..49) {
                val v = 80+(x*13+y*5)%165
                v*0x010101
            } else 0
        }
        assertEquals(initial, tracker.update(picture(20),width,width,initial))
        val moved = tracker.update(picture(24),width,width,initial)
        assertNotNull(moved)
        assertEquals(.24f,moved!!.x0,.015f)
        assertNull(tracker.update(IntArray(width*width),width,width,initial))
        assertNotNull(tracker.update(picture(24),width,width,initial))
        assertNull(tracker.update(picture(24),width,width,null))
    }
}
