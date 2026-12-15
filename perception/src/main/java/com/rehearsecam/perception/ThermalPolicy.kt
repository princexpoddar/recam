package com.rehearsecam.perception

enum class ThermalPolicy(val maxHz: Int, val poseOnly: Boolean) {
    FULL(30,false), MODERATE(10,false), SEVERE(6,true), PAUSED(0,true);

    companion object {
        fun fromStatus(level: Int) = when {
            level >= 4 -> PAUSED
            level == 3 -> SEVERE
            level == 2 -> MODERATE
            else -> FULL
        }
    }
}
