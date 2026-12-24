package com.droiddeck.launcher.wallpaper

/** Drift's frame cap: deadlines stay on the original clock, so 90 or 120 on a 144 Hz panel hold their rate and missed slots are skipped. */
class FramePacer {
    private var deadline = -1L

    fun reset() {
        deadline = -1L
    }

    fun due(now: Long, fps: Int): Boolean {
        if (fps == WallPrefs.MATCH_SCREEN) return true
        val period = 1_000_000_000L / fps
        if (deadline < 0L) deadline = now
        if (now + TOLERANCE_NANOS < deadline) return false
        deadline += period * (1 + (now + TOLERANCE_NANOS - deadline) / period)
        return true
    }

    private companion object {
        const val TOLERANCE_NANOS = 250_000L
    }
}
