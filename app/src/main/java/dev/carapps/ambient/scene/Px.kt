package dev.carapps.ambient.scene

/**
 * A small ARGB pixel buffer with the drawing helpers the scene needs.
 * No Android dependencies, so the scene also renders on a desktop JVM for previews.
 */
open class Px(val w: Int, val h: Int) {

    val pixels = IntArray(w * h)

    fun put(x: Int, y: Int, c: Int) {
        if (x < 0 || y < 0 || x >= w || y >= h) return
        pixels[y * w + x] = c or OPAQUE
    }

    fun blend(x: Int, y: Int, c: Int, a: Float) {
        if (x < 0 || y < 0 || x >= w || y >= h || a <= 0f) return
        val i = y * w + x
        pixels[i] = if (a >= 1f) c or OPAQUE else mix(pixels[i], c, a)
    }

    fun get(x: Int, y: Int): Int = if (x < 0 || y < 0 || x >= w || y >= h) 0 else pixels[y * w + x]

    fun rect(x0: Int, y0: Int, x1: Int, y1: Int, c: Int) {
        for (y in maxOf(0, y0)..minOf(h - 1, y1)) for (x in maxOf(0, x0)..minOf(w - 1, x1)) pixels[y * w + x] = c or OPAQUE
    }

    fun disc(cx: Int, cy: Int, r: Float, c: Int, a: Float = 1f) {
        val ri = r.toInt() + 1
        val r2 = r * r
        for (dy in -ri..ri) for (dx in -ri..ri) if (dx * dx + dy * dy <= r2) blend(cx + dx, cy + dy, c, a)
    }

    fun line(x0: Int, y0: Int, x1: Int, y1: Int, c: Int, a: Float = 1f) {
        var x = x0
        var y = y0
        val dx = kotlin.math.abs(x1 - x0)
        val dy = -kotlin.math.abs(y1 - y0)
        val sx = if (x0 < x1) 1 else -1
        val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        while (true) {
            blend(x, y, c, a)
            if (x == x1 && y == y1) break
            val e2 = 2 * err
            if (e2 >= dy) { err += dy; x += sx }
            if (e2 <= dx) { err += dx; y += sy }
        }
    }

    /**
     * Draws a string-art sprite. Each char is looked up in [palette] (a map from char to
     * colour); '.' and unknown chars are transparent. [flip] mirrors it horizontally.
     */
    fun sprite(rows: Array<String>, x: Int, y: Int, palette: (Char) -> Int, flip: Boolean = false, alpha: Float = 1f) {
        var n = 0
        for (row in rows) if (row.length > n) n = row.length
        for (r in rows.indices) {
            val line = rows[r]
            for (i in line.indices) {
                val ch = line[i]
                if (ch == '.') continue
                val c = palette(ch)
                if (c == 0) continue
                blend(if (flip) x + n - 1 - i else x + i, y + r, c, alpha)
            }
        }
    }

    companion object {
        const val OPAQUE = -0x1000000 // 0xFF000000

        private val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

        /** Ordered (Bayer 4x4) dithering: true for about [f] of the pixels. */
        fun dith(x: Int, y: Int, f: Float): Boolean = f * 16f > bayer[(y and 3) * 4 + (x and 3)] + 0.5f

        fun mix(a: Int, b: Int, f: Float): Int {
            val t = if (f < 0f) 0f else if (f > 1f) 1f else f
            val ar = a shr 16 and 0xFF; val ag = a shr 8 and 0xFF; val ab = a and 0xFF
            val br = b shr 16 and 0xFF; val bg = b shr 8 and 0xFF; val bb = b and 0xFF
            return OPAQUE or
                ((ar + (br - ar) * t).toInt() shl 16) or
                ((ag + (bg - ag) * t).toInt() shl 8) or
                (ab + (bb - ab) * t).toInt()
        }

        /** Multiplies a colour by a light colour, channel by channel. */
        fun mul(a: Int, light: Int): Int {
            val r = (a shr 16 and 0xFF) * (light shr 16 and 0xFF) / 255
            val g = (a shr 8 and 0xFF) * (light shr 8 and 0xFF) / 255
            val b = (a and 0xFF) * (light and 0xFF) / 255
            return OPAQUE or (r shl 16) or (g shl 8) or b
        }

        private val sines = FloatArray(4096) { kotlin.math.sin(it * 2 * Math.PI / 4096).toFloat() }

        /** A quick sine from a table, for effects that need one per pixel. */
        fun fsin(a: Double): Float = sines[(a * (4096 / (2 * Math.PI))).toInt() and 4095]

        fun hash(a: Int): Int {
            var x = a * -0x61c88647
            x = x xor (x ushr 15)
            x *= 0x2c1b3c6d
            x = x xor (x ushr 12)
            x *= 0x297a2d39
            x = x xor (x ushr 15)
            return x
        }

        /** A stable pseudo-random number in 0..1 for a (value, salt) pair. */
        fun rnd(a: Int, salt: Int): Float = (hash(a * 31 + hash(salt * 1013904223)) ushr 8) / 16777216f

        fun smooth(v: Double): Double {
            val x = v.coerceIn(0.0, 1.0)
            return x * x * (3 - 2 * x)
        }
    }
}
