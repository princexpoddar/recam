package com.rehearsecam.app

import com.rehearsecam.contracts.FrameObs

/** Check the latest continuous observation window before handing the entire movement to the planner. */
internal fun hasVerificationWindow(frames: List<FrameObs>): Boolean {
    val end = frames.lastOrNull()?.tNanos ?: return false
    var next = end
    for (frame in frames.asReversed()) {
        if (next - frame.tNanos !in 0..400_000_000L || frame.pose.orEmpty().none { it.visibility >= .6f }) return false
        if (end - frame.tNanos >= 3_000_000_000L) return true
        next = frame.tNanos
    }
    return false
}
