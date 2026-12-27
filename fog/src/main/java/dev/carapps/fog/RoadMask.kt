package dev.carapps.fog

/**
 * Turns the square cells of one bucket into a picture of a smooth road: enlarged, blurred and
 * cut off at a threshold, so staircases become curves with a soft edge. It looks a few cells
 * into the neighbouring buckets, so a road crosses the border without a seam.
 * Plain Kotlin, so it can be unit tested on a desktop JVM.
 */
object RoadMask {
    const val SCALE = 4
    const val SIDE = FogStore.SIZE * SCALE
    private const val MARGIN = 4
    private const val RADIUS = 4
    private const val PASSES = 3
    private const val LOW = 0.22f
    private const val HIGH = 0.50f

    /** [SIDE] x [SIDE] alpha values, 0 for fog and 255 for cleared. */
    fun build(store: FogStore, b: FogStore.Bucket): ByteArray {
        val cells = FogStore.SIZE + 2 * MARGIN
        val w = cells * SCALE
        var a = FloatArray(w * w)
        val x0 = (b.bx shl FogStore.SHIFT) - MARGIN
        val y0 = (b.by shl FogStore.SHIFT) - MARGIN
        for (cy in 0 until cells) for (cx in 0 until cells) {
            val inside = cx in MARGIN until cells - MARGIN && cy in MARGIN until cells - MARGIN
            val set = if (inside) b.isSet(cx - MARGIN, cy - MARGIN) else store.isRevealed(x0 + cx, y0 + cy)
            if (set) for (y in cy * SCALE until (cy + 1) * SCALE) a.fill(1f, y * w + cx * SCALE, y * w + (cx + 1) * SCALE)
        }
        var t = FloatArray(w * w)
        repeat(PASSES) {
            blur(a, t, w, 1, w)
            blur(t, a, w, w, 1)
        }
        val out = ByteArray(SIDE * SIDE)
        val m = MARGIN * SCALE
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
            val v = ((a[(y + m) * w + x + m] - LOW) / (HIGH - LOW)).coerceIn(0f, 1f)
            out[y * SIDE + x] = (v * v * (3 - 2 * v) * 255f).toInt().toByte()
        }
        return out
    }

    /** One box blur along a line of [n] values [step] apart, for each of the [n] lines [line] apart. */
    private fun blur(src: FloatArray, dst: FloatArray, n: Int, step: Int, line: Int) {
        val size = 2 * RADIUS + 1
        for (l in 0 until n) {
            val base = l * line
            var sum = 0f
            for (i in 0 until RADIUS) sum += src[base + i * step]
            for (i in 0 until n) {
                if (i + RADIUS < n) sum += src[base + (i + RADIUS) * step]
                if (i - RADIUS - 1 >= 0) sum -= src[base + (i - RADIUS - 1) * step]
                dst[base + i * step] = sum / size
            }
        }
    }
}
