package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** The real sky: where the planets are, which constellations are up, eclipses and meteor nights. */
object Sky {
    class Planet(val name: String, val a: Double, val e: Double, val l0: Double, val rate: Double, val peri: Double, val color: Int, val bright: Float)

    val planets = arrayOf(
        Planet("VENUS", 0.72333, 0.00677, 181.97973, 58517.81567, 131.533, 0xFFFBE8, 1f),
        Planet("JUPITER", 5.20260, 0.04849, 34.40438, 3034.74613, 14.754, 0xFFF0D0, 0.9f),
        Planet("MARS", 1.52368, 0.09340, 355.45332, 19140.30268, 336.041, 0xFF9A6A, 0.75f),
        Planet("SATURN", 9.55490, 0.05550, 49.94432, 1222.49362, 92.432, 0xF0DCA8, 0.65f),
    )
    private val earth = Planet("EARTH", 1.0, 0.01671, 100.46435, 35999.37245, 102.937, 0, 0f)

    /** Heliocentric x, y in the plane of the planets. Good to a degree or two. */
    private fun place(p: Planet, epochMs: Long): Pair<Double, Double> {
        val cent = (epochMs / 86_400_000.0 - 10_957.5) / 36525
        val l = p.l0 + p.rate * cent
        val m = (l - p.peri) * PI / 180
        val nu = m + 2 * p.e * sin(m) + 1.25 * p.e * p.e * sin(2 * m)
        val r = p.a * (1 - p.e * p.e) / (1 + p.e * cos(nu))
        val lon = nu + p.peri * PI / 180
        return r * cos(lon) to r * sin(lon)
    }

    /** How far east of the sun [p] stands, 0 until 360 degrees. */
    fun elongation(p: Planet, epochMs: Long): Double {
        val (ex, ey) = place(earth, epochMs)
        val (px, py) = place(p, epochMs)
        val d = (atan2(py - ey, px - ex) - atan2(-ey, -ex)) * 180 / PI
        return ((d % 360) + 360) % 360
    }

    /** Stars as x, y, brightness in tenths; lines join pairs of them. [ra] in hours. */
    class Constellation(val name: String, val ra: Double, val high: Double, val stars: IntArray, val lines: IntArray)

    val constellations = arrayOf(
        Constellation("ORION", 5.6, 0.62, intArrayOf(-9, -14, 10, 8, -12, 7, -2, -1, 7, 0, 0, 7, 2, 1, 7, -7, 14, 7, 9, 13, 10, 0, 6, 5),
            intArrayOf(0, 2, 1, 4, 2, 5, 4, 6, 0, 1, 2, 3, 3, 4, 5, 6)),
        Constellation("SCORPIUS", 16.9, 0.36, intArrayOf(-14, -12, 7, -16, -6, 7, -15, 0, 6, -7, -3, 10, -3, 3, 6, 0, 10, 6, 6, 14, 6, 13, 13, 6, 15, 8, 8),
            intArrayOf(0, 1, 1, 2, 1, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8)),
        Constellation("THE PLOUGH", 12.4, 0.8, intArrayOf(-22, 2, 8, -14, -3, 8, -7, -1, 8, 0, 1, 6, 2, 9, 8, 13, 8, 8, 14, -2, 9),
            intArrayOf(0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 3)),
        Constellation("CASSIOPEIA", 1.0, 0.76, intArrayOf(-14, -3, 8, -7, 5, 8, 0, -1, 9, 7, 6, 8, 13, -4, 8), intArrayOf(0, 1, 1, 2, 2, 3, 3, 4)),
        Constellation("THE SUMMER TRIANGLE", 19.8, 0.7, intArrayOf(-14, -10, 10, 14, -6, 9, 2, 15, 9), intArrayOf(0, 1, 1, 2, 2, 0)),
    )

    /** Peak nights of the best meteor showers: month, day, day. */
    private val showers = arrayOf(
        intArrayOf(1, 3, 4) to "QUADRANTIDS", intArrayOf(4, 21, 23) to "LYRIDS", intArrayOf(5, 4, 6) to "ETA AQUARIIDS",
        intArrayOf(8, 11, 13) to "PERSEIDS", intArrayOf(10, 20, 22) to "ORIONIDS", intArrayOf(11, 16, 18) to "LEONIDS", intArrayOf(12, 12, 14) to "GEMINIDS",
    )

    fun shower(month: Int, day: Int): String? = showers.firstOrNull { it.first[0] == month && day in it.first[1]..it.first[2] }?.second

    // The eclipses Egypt can see in the next years, by their middle (UTC, epoch seconds).
    private const val SUN_2027 = 1_817_200_920L // 2 Aug 2027, 10:02, total over Luxor
    private val moons = arrayOf(
        doubleArrayOf(1_846_520_400.0, 0.39, 70.0),  // 6 Jul 2028, 18:20
        doubleArrayOf(1_861_894_320.0, 1.25, 104.0), // 31 Dec 2028, 16:52
        doubleArrayOf(1_877_138_520.0, 1.84, 110.0), // 26 Jun 2029, 03:22
        doubleArrayOf(1_892_500_920.0, 1.12, 107.0), // 20 Dec 2029, 22:42
    )

    /** Where the moon stands on the sun's face, in sun radii (x, y), or null when there is no eclipse. */
    fun sunEclipse(epochMs: Long, latitude: Double): DoubleArray? {
        val e = (epochMs / 1000.0 - SUN_2027) / 4800.0
        if (abs(e) >= 1) return null
        val miss = max(0.0, abs(latitude - 25.7) - 1.1) * 0.055
        return doubleArrayOf(-e * 2.05, -miss)
    }

    /** How deep the moon is in the earth's shadow: 0 none, 1 or more all of it. */
    fun moonEclipse(epochMs: Long): Double {
        for (m in moons) {
            val e = abs(epochMs / 1000.0 - m[0]) / 60.0
            if (e < m[2]) return m[1] * min(1.0, (1 - e / m[2]) * 1.6)
        }
        return 0.0
    }
}

/** Fireworks, display jets and rainbows, drawn into any [Px]. */
internal object SkyShow {
    private val sparks = intArrayOf(0xFF6A6A, 0xFFD060, 0x7AE0FF, 0x9AF0A0, 0xF09AF0, 0xFFF2D8)

    /** Shells rise from the horizon and open. [every] seconds between shells. */
    fun fireworks(px: Px, t: Double, horizon: Int, every: Double, alpha: Float) {
        val now = kotlin.math.floor(t / every).toInt()
        for (k in 0..(4.2 / every).toInt()) {
            val i = now - k
            val e = t - i * every - Px.rnd(i, 501) * every * 0.5
            if (e < 0 || e > 4) continue
            val x = (px.w * (0.12 + 0.78 * Px.rnd(i, 502))).toInt()
            val yTop = (horizon * (0.2 + 0.45 * Px.rnd(i, 503))).toInt()
            val c = sparks[(Px.rnd(i, 504) * 6).toInt() % 6]
            val c2 = sparks[(Px.rnd(i, 505) * 6).toInt() % 6]
            if (e < 1.1) {
                val f = 1 - (1 - e / 1.1) * (1 - e / 1.1)
                val y = (horizon - (horizon - yTop) * f).roundToInt()
                for (j in 0..4) px.blend(x, y + j, 0xFFE8B0, alpha * (0.8f - j * 0.16f))
                continue
            }
            val b = e - 1.1
            val kind = (Px.rnd(i, 506) * 4).toInt()
            val rMax = 20 + Px.rnd(i, 507) * 16
            val r = rMax * (1 - kotlin.math.exp(-b * 2.6))
            val fade = (alpha * (1 - b / 2.9)).toFloat()
            if (b < 0.18) px.disc(x, yTop, 3f, 0xFFFFFF, alpha)
            val n = if (kind == 1) 44 else 30
            for (j in 0 until n) {
                val a = j * 2 * PI / n
                val rr = when (kind) { 1 -> r * (if (j % 2 == 0) 1.0 else 0.55); 2 -> r * (0.75 + 0.25 * abs(cos(a * 2.5))); else -> r }
                val sag = b * b * (if (kind == 3) 4.5 else 1.8)
                val twinkle = if (b > 1.4 && Px.rnd(j * 7 + (t * 8).toInt(), i) < 0.4f) 0.25f else 1f
                for (tr in 0..5) {
                    val r3 = rr * (1 - tr * 0.06)
                    px.blend((x + cos(a) * r3).roundToInt(), (yTop + sin(a) * r3 * 0.92 + sag).roundToInt(), if (kind == 1 && j % 2 == 1) c2 else c, fade * twinkle * (1f - tr * 0.17f))
                }
            }
            // The sky answers softly.
            if (b < 0.5) for (dy in -20..20 step 2) for (dx in -20..20 step 2) if (dx * dx + dy * dy < 400) px.blend(x + dx, yTop + dy, c, alpha * 0.10f)
        }
    }

    /** Five jets trailing the flag's colours, crossing in [p] 0..1. */
    fun jets(px: Px, p: Double, y0: Int, t: Double, light: Int) {
        val lead = (-30 + (px.w + 230) * p)
        val smoke = intArrayOf(0xE04848, 0xE04848, 0xF4F4F4, 0x303038, 0x303038)
        for (i in 0 until 5) {
            val back = abs(i - 2) * 9
            val x = (lead - back).roundToInt()
            val y = y0 + (i - 2) * 6 - (sin(p * PI) * 14).toInt()
            for (k in 3..150) {
                val a = 0.55f * (1f - k / 150f)
                val spread = k / 45
                for (d in -spread..spread) px.blend(x - k, y + d + (sin(k * 0.09 + i) * k / 90).roundToInt(), Px.mul(smoke[i], light), a / (1 + spread * 0.4f))
            }
            val body = Px.mul(0x5A6270, light)
            for (k in -3..3) px.put(x + k, y, body)
            px.put(x - 1, y - 1, body); px.put(x - 1, y + 1, body); px.put(x - 2, y - 2, body); px.put(x - 2, y + 2, body); px.put(x + 4, y, 0xF0F0F0)
        }
    }

    fun rainbow(px: Px, cx: Int, cy: Int, r: Int, yMax: Int, alpha: Float) {
        val bands = intArrayOf(0xE05858, 0xF0A050, 0xF0E070, 0x70D080, 0x60A8E8, 0x8A70D0)
        for (y in max(0, cy - r - 12) until yMax) for (x in max(0, cx - r - 12)..min(px.w - 1, cx + r + 12)) {
            val d = sqrt(((x - cx) * (x - cx) + (y - cy) * (y - cy)).toDouble()) - r
            if (d < 0 || d >= 12) { if (d < 0 && d > -26) px.blend(x, y, 0xFFFFFF, alpha * 0.10f); continue }
            px.blend(x, y, bands[5 - (d / 2).toInt()], alpha)
        }
    }
}
