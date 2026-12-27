package dev.carapps.ambient.scene

/**
 * Colour looks: the finished frame is repainted through a palette, so every world gets every
 * look for free. [text] is the clock colour that suits it.
 */
enum class Look(val label: String, val text: Int, private val ramp: IntArray?, private val steps: Int = 0, private val scan: Boolean = false, private val keep: Float = 0f) {
    NORMAL("True colours", 0xF7F3EA, null),
    CRT("Old television", 0xF7F3EA, null, scan = true),
    HANDHELD("Pocket console green", 0xE4F0C0, intArrayOf(0x0F2A1C, 0x2F5A3A, 0x86A844, 0xD4E49A), steps = 4),
    AMBER("Amber terminal", 0xFFC45A, intArrayOf(0x120900, 0x4A2600, 0xB86A0A, 0xFFD27A), scan = true),
    NEON("Neon night", 0xFFE6FB, intArrayOf(0x0D0524, 0x3A0F6B, 0xC2329A, 0xFF8A6A, 0x8DF3FF), scan = true, keep = 0.12f),
    SEPIA("Old postcard", 0xFFF4DC, intArrayOf(0x1E140C, 0x5E452E, 0xB08E62, 0xF2E0BC), keep = 0.1f),
    BLUEPRINT("Blueprint", 0xEAF4FF, intArrayOf(0x071B3E, 0x123A74, 0x3F78BE, 0xDCEBFF), steps = 6),
    PASTEL("Pastel", 0xFFFFFF, null, keep = 1f),
    NIGHT_RED("Night vision red", 0xFF9A84, intArrayOf(0x080000, 0x3A0806, 0x8E1E14, 0xF0664A)),
    ;

    private val lut: IntArray? = ramp?.let { r ->
        IntArray(256) { i ->
            val f = i / 255f * (r.size - 1)
            val k = f.toInt().coerceAtMost(r.size - 2)
            Px.mix(r[k], r[k + 1], f - k)
        }
    }

    fun apply(px: Px) {
        val p = px.pixels
        val w = px.w
        val table = lut
        when {
            this == NORMAL -> return
            this == PASTEL -> {
                for (i in p.indices) {
                    // Lift the shadows and soften the colours.
                    val c = p[i]
                    val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
                    val l = (r * 77 + g * 151 + b * 28) shr 8
                    p[i] = Px.OPAQUE or
                        (((r * 5 + l * 2) / 7 * 190 / 255 + 62) shl 16) or
                        (((g * 5 + l * 2) / 7 * 190 / 255 + 56) shl 8) or
                        ((b * 5 + l * 2) / 7 * 185 / 255 + 66)
                }
            }
            table != null -> {
                val ramp = ramp!!
                for (y in 0 until px.h) {
                    val row = y * w
                    for (x in 0 until w) {
                        val c = p[row + x]
                        var l = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 151 + (c and 0xFF) * 28) shr 8
                        // Stretch the mid tones a little: the scenes are gentle, the palettes few.
                        l = (l * 9 / 8 + 6).coerceAtMost(255)
                        p[row + x] = if (steps in 1..4) {
                            val f = l / 256f * (ramp.size - 1)
                            val k = f.toInt()
                            Px.OPAQUE or if (Px.dith(x, y, f - k)) ramp[(k + 1).coerceAtMost(ramp.size - 1)] else ramp[k]
                        } else if (steps > 0) table[(l * steps / 256) * 255 / (steps - 1)]
                        else if (keep > 0f) Px.mix(table[l], c, keep) else table[l]
                    }
                }
            }
        }
        if (scan) for (y in 1 until px.h step 3) {
            val row = y * w
            for (x in 0 until w) {
                val c = p[row + x]
                p[row + x] = Px.OPAQUE or ((c shr 16 and 0xFF) * 13 / 16 shl 16) or ((c shr 8 and 0xFF) * 13 / 16 shl 8) or ((c and 0xFF) * 13 / 16)
            }
        }
    }
}
