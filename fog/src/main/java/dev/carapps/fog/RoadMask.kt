package dev.carapps.fog

/**
 * Turns the square cells of one bucket into a picture of a smooth road: enlarged, blurred and
 * cut off at a threshold, so staircases become curves with a soft edge. It looks a few cells
 * into the neighbouring buckets, so a road crosses the border without a seam.
 * Plain Kotlin, so it can be unit tested on a desktop JVM.
 */
object RoadMask {
    /** How finely to draw, and where the blur is cut: the higher [low] and [high], the thinner the road. */
    enum class Style(val scale: Int, val low: Float, val high: Float) {
        /** The cleared ground. It is wide and soft, so it needs less detail. */
        GROUND(2, 0.22f, 0.78f),
        /** A line along the middle of the driven band, about as wide as a street. */
        STREET(4, 0.55f, 0.75f);

        val side get() = FogStore.SIZE * scale
    }

    private const val MARGIN = 4
    private const val PASSES = 3

    /** [Style.side] x [Style.side] alpha values, 0 for nothing and 255 for cleared. */
    fun build(store: FogStore, b: FogStore.Bucket, style: Style): ByteArray {
        val scale = style.scale
        val side = style.side
        val cells = FogStore.SIZE + 2 * MARGIN
        val w = cells * scale
        var a = FloatArray(w * w)
        val x0 = (b.bx shl FogStore.SHIFT) - MARGIN
        val y0 = (b.by shl FogStore.SHIFT) - MARGIN
        for (cy in 0 until cells) for (cx in 0 until cells) {
            val inside = cx in MARGIN until cells - MARGIN && cy in MARGIN until cells - MARGIN
            val set = if (inside) b.isSet(cx - MARGIN, cy - MARGIN) else store.isRevealed(x0 + cx, y0 + cy)
            if (set) for (y in cy * scale until (cy + 1) * scale) a.fill(1f, y * w + cx * scale, y * w + (cx + 1) * scale)
        }
        var t = FloatArray(w * w)
        repeat(PASSES) {
            blur(a, t, w, 1, w, scale)
            blur(t, a, w, w, 1, scale)
        }
        val out = ByteArray(side * side)
        val m = MARGIN * scale
        for (y in 0 until side) for (x in 0 until side) {
            val v = ((a[(y + m) * w + x + m] - style.low) / (style.high - style.low)).coerceIn(0f, 1f)
            out[y * side + x] = (v * v * (3 - 2 * v) * 255f).toInt().toByte()
        }
        return out
    }

    /** One box blur along a line of [n] values [step] apart, for each of the [n] lines [line] apart. */
    private fun blur(src: FloatArray, dst: FloatArray, n: Int, step: Int, line: Int, radius: Int) {
        val size = 2 * radius + 1
        for (l in 0 until n) {
            val base = l * line
            var sum = 0f
            for (i in 0 until radius) sum += src[base + i * step]
            for (i in 0 until n) {
                if (i + radius < n) sum += src[base + (i + radius) * step]
                if (i - radius - 1 >= 0) sum -= src[base + (i - radius - 1) * step]
                dst[base + i * step] = sum / size
            }
        }
    }
}
