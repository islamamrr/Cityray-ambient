package dev.carapps.fog

import kotlin.math.abs
import kotlin.math.roundToInt

/** Says in words what is wrong with the head unit's clock. Plain Kotlin, for unit tests. */
object ScreenClock {
    private const val FINE_MS = 10 * 60_000L

    /** [realMs] is the time a server gave, or null. Null when nothing seems wrong. */
    fun problem(realMs: Long?, screenMs: Long, zoneHours: Double, longitude: Double?): String? {
        val behind = if (realMs == null) 0L else realMs - screenMs
        if (abs(behind) > FINE_MS)
            return "The screen's clock is ${length(abs(behind))} ${if (behind > 0) "behind" else "ahead of"} the real time. " +
                "In the car's settings, pick your time zone first, then correct the time."
        // Countries stray from the sun's own time by an hour or two, hardly ever by more than three.
        if (longitude != null && abs(zoneHours - longitude / 15) > 3.5)
            return "The screen's time zone looks wrong for here. Pick yours in the car's settings."
        return null
    }

    private fun length(ms: Long): String {
        val min = (ms / 60_000.0).roundToInt()
        return when {
            min < 90 -> "$min minutes"
            min < 36 * 60 -> "about ${(min / 60.0).roundToInt()} hours"
            else -> "about ${(min / 1440.0).roundToInt()} days"
        }
    }
}
