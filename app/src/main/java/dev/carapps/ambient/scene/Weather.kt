package dev.carapps.ambient.scene

/**
 * The weather the scene can show. [cover] is cloud cover, [rain] 0..1 how hard it rains,
 * [grey] how much the sky turns grey, [fog] and [dust] the haze over the far landscape.
 */
enum class Weather(
    val label: String,
    val cover: Float,
    val rain: Float = 0f,
    val grey: Float = 0f,
    val fog: Float = 0f,
    val dust: Float = 0f,
    val snow: Boolean = false,
    val lightning: Boolean = false,
) {
    CLEAR("Clear", 0f),
    PARTLY_CLOUDY("Partly cloudy", 0.35f),
    CLOUDY("Cloudy", 0.7f, grey = 0.12f),
    OVERCAST("Overcast", 1f, grey = 0.45f),
    FOG("Fog", 0.3f, grey = 0.3f, fog = 1f),
    DRIZZLE("Drizzle", 0.9f, rain = 0.35f, grey = 0.35f),
    RAIN("Rain", 1f, rain = 0.75f, grey = 0.5f),
    STORM("Thunderstorm", 1f, rain = 1f, grey = 0.68f, lightning = true),
    SNOW("Snow", 1f, grey = 0.35f, snow = true),
    DUST("Dust storm", 0.2f, grey = 0.2f, dust = 1f),
    ;

    val wet: Boolean get() = rain > 0f

    companion object {
        /**
         * Maps a WMO weather code (as Open-Meteo reports it) to a scene weather.
         * https://open-meteo.com/en/docs (WMO Weather interpretation codes)
         */
        fun fromWmo(code: Int, cloudCoverPct: Int = -1): Weather = when (code) {
            0 -> if (cloudCoverPct in 25..100) PARTLY_CLOUDY else CLEAR
            1 -> PARTLY_CLOUDY
            2 -> CLOUDY
            3 -> OVERCAST
            45, 48 -> FOG
            51, 53, 55, 56, 57 -> DRIZZLE
            61, 63, 66, 80, 81 -> RAIN
            65, 67, 82 -> RAIN
            71, 73, 75, 77, 85, 86 -> SNOW
            95, 96, 99 -> STORM
            else -> CLOUDY
        }
    }
}
