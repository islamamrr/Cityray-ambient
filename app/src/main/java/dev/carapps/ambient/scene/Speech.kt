package dev.carapps.ambient.scene

/**
 * What people, animals and things say in the scenes is Egyptian Arabic, in Arabic letters
 * (Islam's call, 1 January 2027). The pixel font only has Latin capitals, so the app hands in
 * [render], which turns a line into on/off pixels with the system's Arabic font; the scenes
 * stay free of Android. Without it (desktop previews) an Arabic line shows as "...".
 */
object Speech {
    class Mask(val w: Int, val h: Int, val on: BooleanArray)

    /** Pixel height the app renders Arabic at: the smallest size where the dots stay clear. */
    const val SIZE = 12f

    @Volatile var render: ((String) -> Mask?)? = null

    private val cache = HashMap<String, Mask?>()

    fun isArabic(text: String) = text.any { it in '\u0600'..'\u06FF' || it in '\u0660'..'\u0669' }

    fun mask(text: String): Mask? {
        val r = render ?: return null
        synchronized(cache) { if (cache.containsKey(text)) return cache[text] }
        val m = runCatching { r(text) }.getOrNull()
        synchronized(cache) { cache[text] = m }
        return m
    }
}
