package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Your car under a hot-air balloon over Luxor: fields, the Nile, the Theban hills and other
 * balloons, all drifting by. The balloon's colours change every day.
 * Tap the balloon to fire the burner, the others to say hello, or swipe the land for a gust.
 */
class BalloonWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.52f).toInt(), (h * 0.53f).toInt()) {

    override val moves get() = false
    override val castsShadow get() = false
    private val cx = w / 2
    private val hor = horizon
    private val gust get() = boost
    private var along = Double.NaN
    private var climb = 0.0
    private val sway get() = sin(t * 0.5) * 2.2

    private val floorY get() = (h * 0.672f - climb + sin(t * 0.37) * 3).roundToInt()
    override val carLeft get() = (cx - 33 + sway).roundToInt()
    override val carFloor get() = floorY
    override fun isRoad(y: Float) = y > hor + 30 && y < h * 0.70f

    override fun drawWorld() {
        if (along.isNaN()) along = t * SPEED
        along += dt * SPEED * (1 + min(20f, windKmh) / 25.0 + gust * 1.5)
        val burn = burning()
        climb += ((if (burn > 0) 13.0 else 0.0) - climb) * min(1.0, dt * (if (burn > 0) 0.5 else 0.25))
        drawSky()
        drawHills()
        drawLand()
        drawThings()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, h, 0.35f)
        drawOthers()
        drawStorks()
        drawOurs(burn)
        drawWeather()
        drawLightning()
    }

    /** Seconds of flame left: when tapped, and every so often by itself. */
    private fun burning(): Double {
        val f = latestFx(FX_BURN); if (f != null && t - f.start < 3.2) return 3.2 - (t - f.start)
        val e = t % 23; return if (e < 1.8) 1.8 - e else 0.0
    }

    // ---------- The land, far below ----------

    private fun drawHills() {
        // The Theban hills with El-Qurn, the pyramid-shaped peak.
        val shift = along * 0.02
        for (x in 0 until w) {
            val q = x + shift
            val peak = max(0.0, 26 - abs(Math.floorMod(q.toInt(), 420) - 210) * 0.45)
            val top = hor - (13 + 5 * sin(q * 0.021) + 3 * sin(q * 0.057 + 1) + peak).toInt()
            for (y in top..hor + 2) {
                val gully = rnd((q / 4).toInt() * 13 + (y - top) / 9, 1400) < 0.35f
                put(x, y, shade(if (y == top) 0xF0C8A0 else if (gully) 0xB88C6C else 0xD2A680, 0.42f))
            }
        }
        // Hatshepsut's terraces at the foot of the cliff.
        val tx = Math.floorMod((300 - shift).roundToInt(), 420) - 40
        for (k in 0..2) { val y = hor - 2 - k * 4; rect(tx - 20 + k * 3, y - 3, tx + 20 - k * 3, y, shade(0xF2DCB8, 0.28f)); for (q in -17 + k * 3..17 - k * 3 step 3) put(tx + q, y - 1, shade(0x8A6A50, 0.3f)) }
        rect(tx - 2, hor - 11, tx + 2, hor + 1, shade(0xFAE8C8, 0.25f))
        if (night > 0.3f) for (q in -18..18 step 6) disc(tx + q, hor - 1, 2.6f, 0xFFB860, 0.35f * night)
    }

    private fun depth(y: Int) = 90.0 / (y - hor + 1.0)
    private fun riverAt(u: Double) = 205 + 34 * sin(u / 420) + 16 * sin(u / 170 + 1)

    private val crops = intArrayOf(0x6AA84A, 0x7FB850, 0x4E8E40, 0xC8B858, 0x8FC060, 0x9A7A50, 0x5C9C48, 0xD8C468)
    private val rowCache = IntArray(crops.size)

    private fun drawLand() {
        for (k in crops.indices) rowCache[k] = shade(crops[k], 0f)
        val sand = shade(0xE4C08C, 0f); val sand2 = shade(0xD6AE78, 0f); val path = shade(0xCDA878, 0f); val canal = mix(shade(0x4A92A8, 0f), skyHor, 0.35f); val river = mix(shade(0x2F86A8, 0f), skyMid, 0.35f); val bank = shade(0x4A7E3C, 0f)
        val glintX = if (night < 0.5f) sunX else moonX; val glint = (1f - cover) * (if (night < 0.5f) 1f - night else night * 0.7f)
        for (y in hor + 1 until h) {
            val z = depth(y); val v = z * 100; val far = ((z - 1.2) / 9).coerceIn(0.0, 0.45).toFloat(); val fine = z < 1.1
            val lane = floor(v / 34).toInt(); val off = rnd(lane, 1403) * 90; val inV = v - lane * 34
            // Worked out once for each field in the row, not for each pixel.
            var cell = Int.MIN_VALUE; var id = 0; var base = 0; var along1 = false; val step = (t * 1.2).toInt() % 7 + 1401
            val edge = if (inV < 2.2) (if (lane % 3 == 0) canal else path) else 0
            var bend = 0.0
            for (x in 0 until w) {
                val u = (x - cx) * z + along; if (v < 330 && v > 140 && x and 3 == 0 || x == 0) bend = riverAt(u); val rv = bend; var c: Int
                if (v > rv && v < rv + 62) {
                    c = river
                    val q = rnd((u / 5).toInt() * 7 + y * 131, step)
                    if (q < 0.10f) c = mix(c, skyHor, 0.45f)
                    if (abs(x - glintX) < 16 && q < 0.4f * glint) c = mix(c, if (night < 0.5f) 0xFFF0C8 else 0xE8ECFF, 0.7f)
                } else if (v > rv - 5 && v <= rv || v >= rv + 62 && v < rv + 72) c = bank
                else if (v > 560) c = if (rnd((u / 14).toInt() + lane * 71, 1402) < 0.4f) sand2 else sand
                else {
                    // A quilt of fields, each with its own crop and its own direction of rows.
                    val fu = (u + off) / 84; val here = floor(fu).toInt(); val inU = (fu - here) * 84
                    if (here != cell) { cell = here; id = cell * 57 + lane * 911; base = rowCache[(rnd(id, 1404) * crops.size).toInt()]; along1 = rnd(id, 1405) < 0.5f }
                    c = if (edge != 0) edge else if (inU < 2.4) path else {
                        val row = if (along1) inU else inV * 1.6
                        if (fine && (row / 3.1).toInt() % 2 == 0) mix(base, 0x20301A, 0.13f) else if (rnd((inU / 4).toInt() * 31 + (inV / 3).toInt() * 17 + id, 1406) < 0.14f) mix(base, 0xFFFFFF, 0.09f) else base
                    }
                }
                pixels[y * w + x] = (if (far > 0.02f) mix(c, hazeCol, far) else c) or OPAQUE
            }
        }
        // Our own shadow slides over the fields, unless the sun is hidden or gone.
        if (night < 0.3f && cover < 0.6f) { val sy = (h * 0.83f).toInt(); val sx = cx + 54; for (dy in -9..9) { val hw = (sqrt(1 - dy * dy / 90.0) * 27).toInt(); for (dx in -hw..hw) blend(sx + dx, sy + dy, 0x102010, 0.26f) }; rect(0, 0, -1, -1, 0) }
    }

    private fun drawThings() {
        // Far to near, whatever stands in the fields.
        for (lane in 15 downTo 0) {
            val v = lane * 34 + 17.0; if (v < 26) continue
            val z = v / 100; val y = (hor - 1 + 90 / z).roundToInt(); val sc = 1 / z; if (y > h + 60) continue
            val far = ((z - 1.2) / 9).coerceIn(0.0, 0.45).toFloat(); val span = (w / 2 + 60) * z
            val first = floor((along - span) / 42).toInt(); val last = floor((along + span) / 42).toInt()
            for (c in first..last) {
                val u = c * 42.0 + rnd(c * 3 + lane * 77, 1410) * 30; val rv = riverAt(u)
                if (v > rv - 14 && v < rv + 80) { if (v > rv + 8 && v < rv + 52 && rnd(c * 11 + lane, 1411) < 0.10f) boat(((u - along) / z + cx).roundToInt(), y, sc, far); continue }
                if (v > 560) continue
                val x = ((u - along) / z + cx).roundToInt(); val r = rnd(c * 7 + lane * 131, 1412)
                when {
                    r < 0.30f -> palm(x, y, 20 * sc, far, c)
                    r < 0.36f -> house(x, y, sc, far, c + lane)
                    r < 0.375f && lane < 6 -> colossi(x, y, sc, far)
                    r < 0.40f -> haystack(x, y, sc, far)
                    r in 0.40f..0.43f && night < 0.6f -> farmer(x, y, sc, far, c)
                }
            }
            if (lane == 3) caneTrain(z, y, sc, far)
        }
    }

    private fun palm(x: Int, y: Int, hh: Double, far: Float, seed: Int) {
        if (hh < 3) { put(x, y, shade(0x3E7A3A, far)); return }
        val ww = max(0, (hh / 16).toInt()); rect(x, (y - hh).toInt(), x + ww, y, shade(0x7A5A40, far))
        val r = hh * 0.42; val g = shade(0x4A8A3E, far); val g2 = shade(0x79B355, far); val ty = y - hh
        for (f in 0..6) { val a = -PI * (0.02 + f * 0.16); val n = (r * 1.3).toInt() + 1; for (k in 0..n) { val q = k / n.toDouble(); val px = (x + cos(a) * r * q).roundToInt(); val py = (ty + sin(a) * r * 0.5 * q + q * q * r * 0.55 + sin(t + seed + f) * q * 0.7).roundToInt(); put(px, py, if (f % 2 == 0) g else g2); if (hh > 26) put(px, py + 1, g) } }
    }

    private fun house(x: Int, y: Int, sc: Double, far: Float, seed: Int) {
        val ww = (17 * sc).toInt(); val hh = (9 * sc).toInt(); val wall = shade(intArrayOf(0xD8B488, 0xC49A6C, 0x8AB8C8, 0xE8D8B8)[Math.floorMod(seed, 4)], far)
        rect(x, y - hh, x + ww, y, wall); rect(x + ww * 2 / 3, y - hh, x + ww, y, mix(wall, 0x000000, 0.12f)); rect(x, y - hh, x + ww, y - hh, mix(wall, 0xFFFFFF, 0.25f))
        if (sc > 0.8) { rect(x + ww / 3, y - hh / 2, x + ww / 3 + max(1, (3 * sc).toInt()), y, shade(0x5A4030, far)); val lit = night > 0.3f && rnd(seed, 1415) < 0.75f; val s2 = max(1, (2 * sc).toInt()); rect(x + ww / 8, y - hh * 3 / 4, x + ww / 8 + s2, y - hh * 3 / 4 + s2, if (lit) 0xFFD070 else mix(wall, 0x203040, 0.5f)); if (lit) disc(x + ww / 8, y - hh / 2, (7 * sc).toFloat(), 0xFFB850, 0.13f * night) }
        else if (night > 0.3f) put(x + 1, y - 1, 0xFFD070)
    }

    private fun haystack(x: Int, y: Int, sc: Double, far: Float) { val r = (5 * sc).toInt(); for (dy in 0..r) { val hw = (sqrt(1 - (dy / (r + 1.0)) * (dy / (r + 1.0))) * r).toInt(); rect(x - hw, y - dy, x + hw, y - dy, shade(if (dy > r * 0.6) 0xF0DC88 else 0xD8BC60, far)) } }

    private fun farmer(x: Int, y: Int, sc: Double, far: Float, seed: Int) {
        val hh = (7 * sc).toInt(); if (hh < 4) return
        val ww = max(1, hh / 4); rect(x, y - hh * 2 / 3, x + ww, y, shade(intArrayOf(0x5A84B8, 0xE8E4D8, 0x8A6A9A)[Math.floorMod(seed, 3)], far)); rect(x, y - hh, x + ww, y - hh * 2 / 3, shade(0x8E6042, far)); rect(x, y - hh - 1, x + ww, y - hh, shade(0xF4F0E4, far))
        // Everybody waves at a balloon.
        val up = (t * 4 + seed).toInt() % 2; line(x + ww, y - hh * 2 / 3, x + ww + 2 + up, y - hh - 1 - (1 - up), shade(0x8E6042, far))
    }

    private fun colossi(x: Int, y: Int, sc: Double, far: Float) {
        // The two seated giants.
        val u = 1.5 * sc; val a = shade(0xD8AE80, far); val b = shade(0xB08660, far)
        for (n in 0..1) { val bx = x + (n * 15 * sc).toInt()
            fun box(x0: Double, y0: Double, x1: Double, y1: Double, c: Int) { rect((bx + x0 * u).toInt(), (y - y1 * u).toInt(), (bx + x1 * u).toInt(), (y - y0 * u).toInt(), c) }
            box(0.0, 0.0, 6.0, 2.0, b); box(0.0, 2.0, 2.0, 9.0, b); box(1.0, 2.0, 5.0, 5.0, a); box(1.0, 5.0, 3.4, 9.0, a); box(1.2, 9.0, 3.4, 12.0, a); box(0.6, 9.4, 1.2, 11.6, b) }
        hit(FX_COLOSSI, x, (y - 18 * sc).toInt(), (x + 24 * sc).toInt(), y); if (x in 0..w - 30 && sc > 0.8) spot("colossi")
        val f = latestFx(FX_COLOSSI); if (f != null && t - f.start < 2.5) bubble((x + 12 * sc).toInt().coerceIn(30, w - 30), (y - 27 * sc).toInt(), "GOOD MORNING")
    }

    private fun boat(x: Int, y: Int, sc: Double, far: Float) { val s2 = (11 * sc).toInt(); val c = shade(0xFFFFFF, far * 0.6f); for (k in 0..s2) for (q in 0..(s2 - k) / 2) put(x + q, y - 1 - k, c); rect(x - s2 / 3, y, x + s2 / 2, y + s2 / 10, shade(0x6A4630, far)) }

    /** The little narrow-gauge train that carries the sugar cane. */
    private fun caneTrain(z: Double, y: Int, sc: Double, far: Float) {
        rect(0, y + 1, w, y + 1, shade(0x8A6E50, far)); for (x in Math.floorMod((-along / z).toInt(), 5)..w step 5) put(x, y + 2, shade(0x6A5038, far))
        val e = (t % 95) / 40; if (e > 1) return
        val x0 = (w + 40 - e * (w + 260)).roundToInt(); val u = 1.1 * sc
        fun box(x: Double, y0: Double, x1: Double, y1: Double, c: Int) = rect((x0 + x * u).toInt(), (y - y1 * u).toInt(), (x0 + x1 * u).toInt(), (y - y0 * u).toInt(), shade(c, far))
        box(0.0, 2.0, 16.0, 8.0, 0x2E6EA8); box(9.0, 8.0, 15.0, 13.0, 0x2E6EA8); box(10.0, 9.0, 14.0, 12.0, 0xB8D8E8); box(2.0, 8.0, 4.0, 11.0, 0x30303A); box(0.0, 0.0, 16.0, 2.0, 0x26262E)
        for (k in 0..5) { val o = 18.0 + k * 13; box(o, 1.0, o + 11, 3.0, 0x4A4038); box(o + 0.5, 3.0, o + 10.5, 9.0, if (k % 2 == 0) 0x8AA850 else 0x9CB85C); box(o + 0.5, 9.0, o + 10.5, 10.5, 0xB8CC70) }
        for (k in 0..4) { val p = (t * 0.5 + k / 5.0) % 1.0; disc((x0 + 3 * u + p * 22).toInt(), (y - 13 * u - p * 16).toInt(), (1.2 + p * 4).toFloat(), 0xE8E8E8, (0.4 * (1 - p)).toFloat()) }
        if (x0 in 0..w - 40) spot("canetrain")
    }

    // ---------- Balloons ----------

    private val liveries = arrayOf(
        intArrayOf(0xE04E3E, 0xF6C445, 0xF4EEDC, 0x2F7FB8), intArrayOf(0x2A8C9A, 0xF4EEDC, 0xF08A3C, 0xF4EEDC), intArrayOf(0x7A4AA0, 0xF0709A, 0xF8C860, 0xF0709A),
        intArrayOf(0x2E5FA8, 0xF8F4E8, 0xD8423A, 0xF8F4E8), intArrayOf(0x3E9A5A, 0xF6D860, 0xF4EEDC, 0xF6D860), intArrayOf(0xF08038, 0x30406A, 0xF6D8A0, 0x30406A), intArrayOf(0xD84A7A, 0xF8F0E4, 0x5AB8C8, 0xF8F0E4),
    )

    /** An envelope of [r] half width whose mouth is at ([x], [y]). */
    private fun envelope(x: Int, y: Int, r: Int, col: IntArray, haze: Float, glow: Float, pattern: Int) {
        val hh = (r * 2.25).toInt(); val c = IntArray(4) { shade(col[it], haze) }
        for (k in 0..hh) {
            val f = k / hh.toDouble() // 0 at the mouth, 1 at the crown
            val hw = if (f > 0.55) r * sqrt(max(0.0, 1 - ((f - 0.55) / 0.45) * ((f - 0.55) / 0.45))) else r * (0.16 + 0.84 * sin(f / 0.55 * PI / 2))
            val n = hw.toInt(); val yy = y - k
            for (dx in -n..n) {
                val a = asin((dx / (hw + 0.5)).coerceIn(-1.0, 1.0)) / PI + 0.5
                val gore = (a * 10).toInt()
                var p = when (pattern % 4) {
                    0 -> c[gore and 3]
                    1 -> if (f in 0.42..0.62) (if (((a * 20).toInt() + ((f - 0.42) * 30).toInt()) % 2 == 0) c[2] else c[1]) else c[gore and 1]
                    2 -> c[((f * 11 + abs(a * 10 % 2 - 1) * 1.3).toInt()) and 3]
                    else -> if (f in 0.35..0.75) c[((a * 10).toInt() + (f * 9).toInt()) and 3] else c[0]
                }
                // Round it off: lit from the left, dark at the right edge and below.
                val s2 = dx / (hw + 1); p = if (s2 < -0.25 && f > 0.4) mix(p, 0xFFFFFF, (0.16 * (-s2 - 0.25)).toFloat() * 2) else mix(p, 0x101830, (max(0.0, s2) * 0.32 + (if (f < 0.3) (0.3 - f) * 0.6 else 0.0)).toFloat())
                if (r > 18 && abs(a * 10 - gore) < 0.09) p = mix(p, 0x101830, 0.2f)
                if (glow > 0f) p = mix(p, if (f < 0.4) 0xFFE8A0 else 0xFFB050, glow * (1 - f * 0.65).toFloat() * (1 - abs(s2) * 0.5).toFloat())
                put(x + dx, yy, p)
            }
        }
    }

    private fun drawOthers() {
        val day = dayOfMonth + month * 31
        for (k in 0..5) {
            val z = 1.0 - k * 0.13 // small to bigger
            val r = (5 + (1 - z) * 22).toInt() + 3
            val x = Math.floorMod((k * 97 + rnd(k, 1420) * 60 - (along - t * SPEED * 0.75) * (0.35 - z * 0.2)).roundToInt(), w + 80) - 40
            val f = latestFx(FX_HELLO + k); val e = if (f != null) t - f.start else 99.0
            val y = (hor - 14 - rnd(k, 1421) * 34 + sin(t * 0.21 + k * 1.7) * 6 + (if (k > 3) 26 else 0) - (if (e < 6) sin(e / 6 * PI) * 9 else 0.0)).roundToInt()
            val fire = e < 2.5 || (t * 0.13 + rnd(k, 1422)) % 1.0 < 0.14
            envelope(x, y, r, liveries[(k + day + 1) % liveries.size], (0.42 * z).toFloat(), if (fire) 0.35f + 0.5f * night else 0.10f * night, k + day)
            val by = y + max(3, r / 3); if (r > 9) { line(x - r / 6, y, x - r / 8, by, shade(0x5A4A40, 0.3f)); line(x + r / 6, y, x + r / 8, by, shade(0x5A4A40, 0.3f)) }
            rect(x - max(1, r / 7), by, x + max(1, r / 7), by + max(1, r / 5), shade(0x7A5434, 0.25f)); if (fire) { put(x, y + 1, 0xFFF0A0); put(x, y + 2, 0xFFB040) }
            hit(FX_HELLO + k, x - r, y - (r * 2.2).toInt(), x + r, by + 3)
            if (e < 2.2) { bubble(x.coerceIn(20, w - 20), y - (r * 2.25).toInt() - 12, arrayOf("HELLO", "SABAH EL KHEIR", "YA HALA", "NICE CAR")[k % 4]); spot("balloons") }
        }
    }

    private fun drawStorks() {
        // Every autumn and spring half a million of them ride the same warm air.
        val slot = floor(t / 100).toInt(); val e = t - slot * 100.0; if (e > 26 || night > 0.4f || rnd(slot, 1430) < (if (month in 3..4 || month in 8..10) 0.15f else 0.65f)) return
        for (k in 0..6) {
            val x = (-60 + e * 19 + (if (k % 2 == 0) k else -k) * -7 - k * 6).roundToInt(); val y = (hor + 52 - e * 1.4 + (if (k % 2 == 0) k else -k) * 4.0 + sin(t + k) * 1.5).roundToInt()
            val wing = sin(t * 2.6 + k * 0.8); val white = shade(0xFFFFFF, 0f); val black = shade(0x202028, 0f)
            rect(x - 4, y, x + 3, y + 1, white); rect(x + 4, y, x + 6, y, white); rect(x + 7, y, x + 9, y, shade(0xE05030, 0f)); rect(x - 8, y + 1, x - 5, y + 1, shade(0xE05030, 0f))
            for (q in 0..7) { val yy = (y - wing * q * 0.7).roundToInt(); rect(x - 2 - q / 3, yy, x + 1 - q / 3, yy, if (q > 4) black else white) }
        }
        if (e in 6.0..7.0) spot("storkflight")
    }

    private fun drawOurs(burn: Double) {
        val x = (cx + sway * 0.3).roundToInt(); val deck = floorY + 1; val mouth = deck - 48; val r = 47
        val day = dayOfMonth + month * 31; val flick = if (burn > 0) 0.75f + 0.25f * sin(t * 31).toFloat() else 0f
        val lightWarm = flick * (0.16f + 0.74f * night)
        envelope(x, mouth, r, liveries[day % liveries.size], 0.02f, max(lightWarm, 0.10f * night), day)
        if (festival != null) { val fl = shade(0xF8F4E8, 0f); for (k in -14..14) put(x + k, mouth - 58 + abs(k) / 5, fl) }
        // Ropes to the cradle, the burner and its flame.
        val rope = mul(0x5A4636, mix(tint, 0xFFFFFF, 0.4f)); val cr = (cx + sway).roundToInt()
        for (sd in intArrayOf(-1, 1)) { line(x + sd * 7, mouth, cr + sd * 38, deck - 4, rope); line(x + sd * 6, mouth, cr + sd * 16, deck - 26, rope) }
        rect(x - 5, mouth + 9, x + 5, mouth + 10, mul(0xA8B0BC, tint)); rect(x - 2, mouth + 7, x + 2, mouth + 12, mul(0x70788A, tint))
        if (burn > 0) { val n = (12 + 5 * sin(t * 27)).toInt(); for (k in 0..n) { val hw = ((1 - k / (n + 1.0)) * 3.4).toInt(); rect(x - hw, mouth + 6 - k, x + hw, mouth + 6 - k, if (k < 4) 0x9CC8FF else if (k < n * 0.6) 0xFFF0B0 else 0xFFA840) }; for (q in 1..6) disc(x, mouth + 2, q * 5f, 0xFFC060, 0.03f + 0.05f * night) }
        // The cradle: a wide wicker tray with a red rim, and sandbags.
        val wick = mul(0xB07C48, mix(tint, 0xFFFFFF, 0.35f)); val wick2 = mul(0x8A5C34, mix(tint, 0xFFFFFF, 0.35f))
        drawCar()
        for (k in 0..8) { val hw = 41 - k / 3; for (dx in -hw..hw) put(cr + dx, deck - 2 + k, if (k == 0) mul(0xC8463A, mix(tint, 0xFFFFFF, 0.35f)) else if ((dx / 3 + k / 2) % 2 == 0) wick else wick2) }
        for (sd in intArrayOf(-1, 1)) { val bx = cr + sd * 33; rect(bx, deck + 5, bx, deck + 10, rope); disc(bx, deck + 13, 3.6f, mul(0xD8C49A, mix(tint, 0xFFFFFF, 0.3f))) }
        if (burn > 0 && night > 0.2f) for (dx in -34..34) blend(cr + dx, deck - 3, 0xFFC060, 0.25f * night * flick)
        // A hoopoe that hitched a ride.
        if ((dayOfMonth + (t / 300).toInt()) % 3 == 0) { val bx = cr + 37; val by = deck - 3; val c1 = mul(0xE8A870, mix(tint, 0xFFFFFF, 0.4f)); rect(bx - 3, by - 4, bx + 1, by - 1, c1); rect(bx - 7, by - 2, bx - 4, by - 1, mul(0x282830, tint)); rect(bx + 1, by - 7, bx + 3, by - 4, c1); line(bx + 4, by - 5, bx + 8, by - 4, mul(0x4A4038, tint)); for (q in 0..3) { put(bx - q, by - 8 - q / 2, c1); put(bx - q, by - 9 - q / 2, mul(0x282830, tint)) }; put(bx + 2, by - 6, 0x181818); spot("hoopoe") }
        hit(FX_BURN, x - r, mouth - (r * 2.2).toInt() + 40, x + r, mouth + 12)
        val f = latestFx(FX_BURN); if (f != null && t - f.start < 1.0) spot("burner")
    }

    override fun swipe(dx: Float) { boost = min(8.0, boost + abs(dx) / 30.0) }

    private companion object {
        const val SPEED = 9.0
        const val FX_BURN = FX_OWN
        const val FX_COLOSSI = FX_OWN + 1
        const val FX_HELLO = FX_OWN + 2 // one for each of the other balloons
    }
}
