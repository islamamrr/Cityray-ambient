package dev.carapps.fog

/**
 * One position sent by the phone app, one per line:
 * "lat,lon,accuracy_m,epoch_ms[,speed_mps,bearing_deg]". Speed and bearing are empty when the
 * phone doesn't know them. Plain Kotlin, so it can be unit tested on a desktop JVM.
 */
data class PhoneFix(
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val timeMs: Long,
    val speedMps: Float?,
    val bearing: Float?,
) {
    companion object {
        /** Null for anything that isn't a usable position. */
        fun parse(line: String): PhoneFix? {
            val p = line.trim().split(',')
            val lat = p.getOrNull(0)?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
            val lon = p.getOrNull(1)?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
            val acc = p.getOrNull(2)?.toFloatOrNull()?.takeIf { it >= 0f } ?: return null
            val time = p.getOrNull(3)?.toLongOrNull() ?: return null
            return PhoneFix(
                lat, lon, acc, time,
                p.getOrNull(4)?.toFloatOrNull()?.takeIf { it >= 0f },
                p.getOrNull(5)?.toFloatOrNull()?.takeIf { it in 0f..360f },
            )
        }
    }
}
