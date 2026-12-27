package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Alexandria: your car by the sea wall, anglers with long rods, a man grilling corn, Qaitbay across
 * the bay, black and yellow taxis and the old blue tram. When the wind gets up, or in the winter
 * storms, the waves come right over the wall.
 */
class CornicheWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.505f).toInt(), (h * 0.515f).toInt()) {

    override val moves get() = false
    override val bySea get() = true
    private val sea = horizon
    private val wall = (h * 0.612f).toInt()     // top of the sea wall
    private val kerb = wall + 25                // where the pavement meets the road
    override val carLeft get() = (w * 0.45f).toInt()
    override val carFloor get() = kerb + 29
    override fun isRoad(y: Float) = false

    /** 0 on a still summer day, 1 in a storm. Winter seas are never quite calm. */
    private val rough: Float get() = (windKmh / 45f + weather.rain * 0.5f + (if (weather == Weather.STORM) 0.5f else 0f) + (if (month in 11..12 || month in 1..3) 0.18f else 0f)).coerceIn(0.08f, 1f)

    override fun drawWorld() {
        drawSky()
        drawBay()
        drawSea()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, wall, 0.65f)
        drawWall()
        drawAnglers()
        drawCrash()
        drawPavement()
        drawRoad()
        drawCar()
        drawTramStreet()
        drawGulls()
        drawWeather()
        drawLightning()
    }

    // ---------- Across the bay ----------

    private fun drawBay() {
        // The city bends away to the left, block after block, smaller and paler.
        for (layer in 0..1) {
            val haze = if (layer == 0) 0.6f else 0.42f; val end = if (layer == 0) 235 else 150
            for (x in 0 until end) {
                val cell = 13 + layer * 4; val c = x / cell; val f = 1 - x / end.toDouble()
                val hh = ((12 + rnd(c, 1500 + layer) * 26) * (0.25 + f * 0.95) * (0.8 + layer * 0.4)).toInt(); val top = sea + 3 - hh
                val wl = shade(intArrayOf(0xE8DCC4, 0xD4C0A0, 0xC8D0D4, 0xE4CDB0)[Math.floorMod(c * 5 + layer, 4)], haze)
                for (y in top..sea + 3) {
                    val win = x % cell in 1..cell - 2 && x % 3 == 1 && (y - top) % 4 == 2
                    put(x, y, if (win) (if (night > 0.3f && rnd(x * 19 + y * 7, 1502) < 0.55f) mix(wl, 0xFFD890, 0.85f * night) else mix(wl, 0x405068, 0.35f)) else if (x % cell == 0) mix(wl, 0x000000, 0.12f) else wl)
                }
                put(x, sea + 4, if (night > 0.3f && x % 7 == 0) 0xFFC870 else shade(0xB8A888, haze))
            }
        }
        // Stanley bridge, with its four little towers.
        val by = sea + 6; val st = shade(0xF0E2C4, 0.3f); val dk = shade(0xB49C78, 0.32f)
        for (x in 36..150) { put(x, by - 6, st); put(x, by - 5, st); put(x, by - 4, dk); val a = Math.floorMod(x, 19) - 9; val arch = 7 - a * a / 11; for (y in by - 3..by + 2) if (by + 2 - y > arch) put(x, y, st) }
        for (x in intArrayOf(54, 73, 111, 130)) { rect(x - 2, by - 17, x + 2, by - 6, st); rect(x + 1, by - 17, x + 2, by - 6, dk); rect(x - 3, by - 18, x + 3, by - 18, dk); rect(x - 1, by - 21, x + 1, by - 19, st); put(x, by - 22, dk); put(x, by - 13, if (night > 0.3f) 0xFFD070 else dk) }
        if (night > 0.3f) for (x in 38..148 step 9) { put(x, by - 7, 0xFFE0A0); blend(x, by - 8, 0xFFC870, 0.4f * night) }
        // Qaitbay on its rock, at the end of the breakwater.
        val qx = (w * 0.80f).toInt(); val qy = sea + 5; val a = shade(0xEAD2A2, 0.28f); val b = shade(0xC4A676, 0.3f)
        fun lit(c: Int, y: Int) = if (night > 0.3f) mix(c, 0xFFB860, 0.55f * night * (1 - (qy - y) / 40f)) else c
        fun block(x0: Int, y0: Int, x1: Int, y1: Int) { for (y in y0..y1) for (x in x0..x1) put(x, y, lit(if (x > x1 - (x1 - x0) / 4) b else a, y)); for (x in x0..x1 step 3) rect(x, y0 - 2, x + 1, y0 - 1, lit(a, y0)) }
        for (x in qx - 60..w) { val n = (rnd(x / 3, 1505) * 3).toInt(); rect(x, qy - n, x, qy + 2, shade(0x8E7C66, 0.3f)) }
        block(qx - 34, qy - 12, qx + 36, qy - 1); block(qx - 20, qy - 25, qx + 22, qy - 11); block(qx - 24, qy - 27, qx - 17, qy - 9); block(qx + 18, qy - 27, qx + 25, qy - 9); block(qx - 6, qy - 32, qx + 8, qy - 25)
        for (x in qx - 12..qx + 14 step 6) rect(x, qy - 19, x + 1, qy - 16, if (night > 0.3f) 0xFFD890 else shade(0x5A4A3A, 0.3f)); rect(qx - 1, qy - 8, qx + 3, qy - 1, shade(0x4A3A30, 0.25f))
        rect(qx + 1, qy - 42, qx + 1, qy - 33, b); for (k in 0..6) { val wv = (sin(k * 0.7 - t * 5) * 0.8).roundToInt(); put(qx + 2 + k, qy - 42 + wv, shade(0xCE2B37, 0.1f)); put(qx + 2 + k, qy - 41 + wv, shade(0xF8F8F4, 0.1f)); put(qx + 2 + k, qy - 40 + wv, shade(0x202024, 0.1f)) }
        hit(FX_FORT, qx - 34, qy - 34, qx + 36, qy); val f = latestFx(FX_FORT); if (f != null && t - f.start < 2.6) { bubble(qx, qy - 54, "BUILT IN 1477"); spot("qaitbay") }
    }

    private fun drawSea() {
        val deep = mix(shade(0x2A6E9A, 0f), skyHor, 0.22f); val near = mix(shade(0x2E8A9E, 0f), 0x203040, weather.rain * 0.3f)
        val r = rough; val glintX = if (night < 0.5f) sunX else moonX; val glint = (1f - cover) * (if (night < 0.5f) 1f - night else night * 0.8f)
        for (y in sea + 5 until wall + 2) {
            val u = (y - sea - 5) / (wall - sea - 5f); val base = mix(deep, near, u)
            val roll = 14 * kotlin.math.ln(u + 0.25)
            for (x in 0 until w) {
                // Swells that roll in: each a dark face, a lit crest and, when it's rough, a white cap.
                val ph = (roll - t * (0.9 + r * 0.7) + fsin(x * 0.021 + u * 5) * 0.9 + fsin(x * 0.05 - t * 0.3) * 0.35)
                val s2 = fsin(ph); var c = if (s2 > 0.6f) mix(base, skyHor, (s2 - 0.6f) * 0.9f) else if (s2 < -0.4f) mix(base, 0x0E2A40, (-s2 - 0.4f) * 0.4f) else base
                if (s2 > 0.93f - r * 0.12f && rnd((x + (t * 6).toInt()) / 5 + y * 31, 1510) < r * 1.1f) c = mix(c, 0xFFFFFF, 0.45f + 0.4f * u)
                if (glint > 0.05f && abs(x - glintX) < 6 + u * 26 && rnd(x / 3 + y * 57, 1511 + (t * 2).toInt() % 6) < 0.35f * glint) c = mix(c, if (night < 0.5f) 0xFFF0C8 else 0xE8ECFF, 0.7f)
                pixels[y * w + x] = c or OPAQUE
            }
        }
        // Boats that belong here: painted fishing boats at anchor, and a liner on the horizon.
        for (k in 0..2) { val x = (w * (0.50f + k * 0.13f)).toInt(); val y = sea + 24 + k * 7; val b = (sin(t * (1.0 + r) + k * 2) * (1 + r * 2.4)).roundToInt(); val col = shade(intArrayOf(0x3E86C8, 0xD8584A, 0x3E9A6A)[k], 0.08f); for (q in 0..4) rect(x - 9 + q, y + b + q, x + 11 - q * 2, y + b + q, if (q == 0) shade(0xF4F0E4, 0.05f) else col); rect(x + 1, y + b - 9, x + 1, y + b, shade(0x5A4636, 0.05f)); put(x + 11, y + b - 1, col); if (night > 0.3f) { put(x + 1, y + b - 10, 0xFFF0B0); disc(x + 1, y + b - 10, 4f, 0xFFD080, 0.2f * night) } }
        val lx = Math.floorMod((t * 0.7).toInt(), w + 120) - 60; rect(lx - 13, sea + 1, lx + 13, sea + 4, shade(0x2E4A6A, 0.4f)); rect(lx - 9, sea - 2, lx + 9, sea, shade(0xF8F8F4, 0.3f)); rect(lx - 3, sea - 5, lx, sea - 3, shade(0xD8584A, 0.3f)); if (night > 0.3f) for (q in -8..8 step 2) put(lx + q, sea - 1, 0xFFE0A0)
    }

    // ---------- The wall and the waves ----------

    private fun drawWall() {
        // Concrete blocks at its foot, then the wall itself, worn and pale.
        for (k in 0..22) { val x = k * 17 - 5 + (rnd(k, 1520) * 6).toInt(); val y = wall - 5 + (rnd(k, 1521) * 4).toInt(); for (d in 0..5) { rect(x + d, y + d, x + 11 - d / 2, y + d, shade(if (d < 2) 0xA8A498 else 0x86847C, 0.05f)) } }
        val a = shade(0xE6DCC4, 0f); val b = shade(0xCFC3A8, 0f)
        for (y in wall..wall + 11) for (x in 0 until w) put(x, y, if (y == wall) mix(a, 0xFFFFFF, 0.3f) else if (y == wall + 3 || (x + (y / 6) * 11) % 34 == 0) b else if (rnd(x / 2 + y * 71, 1522) < 0.07f) b else a)
    }

    private fun drawAnglers() {
        for (k in 0..2) {
            val x = intArrayOf(38, 118, 306)[k]; val y = wall; val skin = shade(0x9A6A48, 0f); val top = shade(intArrayOf(0x3A6EA8, 0xB8483C, 0xE8B848)[k], 0f)
            // Sitting on the wall, back to us, the rod bending now and then.
            rect(x - 3, y - 9, x + 3, y, top); rect(x - 2, y - 14, x + 2, y - 10, skin); rect(x - 3, y - 15, x + 3, y - 13, shade(if (k == 1) 0xF4F0E4 else 0x302828, 0f)); rect(x - 4, y + 1, x + 4, y + 3, shade(0x3A4050, 0f))
            val slot = floor((t + k * 9) / 27).toInt(); val e = (t + k * 9) - slot * 27.0; val bite = e < 3.4
            val tug = if (bite) sin(t * 14) * 2 + 6 else sin(t * 0.8 + k) * 1.0
            val tipX = x + 26 - tug * 0.7; val tipY = y - 34 + tug
            for (q in 0..20) { val u = q / 20.0; put((x + 3 + (tipX - x - 3) * u).roundToInt(), (y - 7 + (tipY - y + 7) * (u + sin(u * PI) * 0.12)).roundToInt(), shade(0x4A3828, 0f)) }
            val fy = y - 14; for (q in 0..(fy - tipY).toInt()) if (q % 2 == 0) blend(tipX.roundToInt(), (tipY + q).roundToInt(), 0xFFFFFF, 0.35f)
            if (bite && e > 1.4) { val up = min(1.0, (e - 1.4) / 1.4); sprite(Sprites.FISH, (tipX - 3).roundToInt(), (fy - up * 14 + sin(t * 20)).roundToInt(), { ch -> if (ch == 'E') 0x101010 else shade(0xC8D4DC, 0f) }); if (k == 1 && e > 2.6) spot("catch") }
        }
        // The cat who knows what the bucket is for.
        val cxx = 134; val y = wall; val c = shade(0xF0A050, 0f); rect(cxx, y - 6, cxx + 5, y - 1, c); rect(cxx + 3, y - 10, cxx + 8, y - 6, c); put(cxx + 3, y - 11, c); put(cxx + 8, y - 11, c); put(cxx + 5, y - 8, 0x201818); put(cxx + 7, y - 8, 0x201818); val tail = if (sin(t * 1.7) > 0) 1 else 0; rect(cxx - 2, y - 3 - tail * 2, cxx - 1, y - 1 - tail, c)
        rect(cxx + 13, y - 5, cxx + 19, y - 1, shade(0x4A90C0, 0f)); rect(cxx + 13, y - 6, cxx + 19, y - 6, shade(0xE8E8E8, 0f))
        hit(FX_CAT, cxx - 3, y - 12, cxx + 20, y); val f = latestFx(FX_CAT); if (f != null && t - f.start < 2) { bubble(cxx + 8, y - 26, "FISH?"); spot("corniche") }
    }

    /** A wave meets the wall: up, over, and down on the pavement. */
    private fun drawCrash() {
        val r = rough; val every = 13.0 - r * 8.5
        for (lane in 0..1) {
            val q = t / every + lane * 0.5; val n = floor(q).toInt(); val e = (q - n) * every; if (e > 2.6) continue
            val own = latestFx(FX_WAVE); val x0 = rnd(n * 2 + lane, 1530) * w; val big = (10 + r * 62) * (0.6 + 0.5 * rnd(n, 1531))
            if (own == null || t - own.start > 2.6) plume(x0.toDouble(), big, e, n * 2 + lane)
        }
        val f = latestFx(FX_WAVE); if (f != null && t - f.start < 2.6) { plume(f.x, 74.0, t - f.start, f.seed); if (t - f.start < 0.3) spot("bigwave") }
    }

    private fun plume(x0: Double, big: Double, e: Double, seed: Int) {
        val foam = mix(shade(0xFFFFFF, 0f), 0xFFFFFF, 0.4f); val body = mix(shade(0xBFE0E6, 0f), 0xFFFFFF, 0.15f)
        // First a solid curtain of white water, then drops that fall apart.
        if (e < 1.3) { val up = sin(min(1.0, e / 1.1) * PI) * big * 0.8; val hw = (big * 0.55 + 7).toInt(); for (dx in -hw..hw) { val s2 = 1 - (dx / (hw + 1.0)) * (dx / (hw + 1.0)); val hh = (up * s2 * (0.7 + 0.5 * rnd(dx / 2 + seed * 31, 1535))).toInt(); for (k in 0..hh) { val a = (1 - k / (hh + 1.0)) * 0.75 + 0.2; if (dith((x0 + dx).toInt(), wall - k, a.toFloat())) put((x0 + dx).roundToInt(), wall - k, if (rnd(dx * 7 + k + (t * 10).toInt(), 1536) < 0.4f) foam else body) } } }
        val n = (big * 2.2).toInt()
        for (k in 0 until n) { val a = -PI / 2 + (rnd(k + seed * 97, 1537) - 0.5) * 1.5; val v = big * (0.9 + 1.5 * rnd(k + seed * 97, 1538)); val x = x0 + cos(a) * v * e * 0.9; val y = wall + sin(a) * v * e * 1.5 + 78 * e * e; if (y < kerb + 2) { blend(x.roundToInt(), y.roundToInt(), foam, (1.0 - e / 2.6).toFloat() * 0.9f); if (k % 4 == 0) blend(x.roundToInt() + 1, y.roundToInt(), foam, (1.0 - e / 2.6).toFloat() * 0.6f) } }
    }

    // ---------- The pavement and the street ----------

    private fun drawPavement() {
        // The black and white wave pattern in the paving, darker where the sea has been.
        val wet = max(if (weather.wet) 0.5f else 0f, (rough - 0.3f).coerceIn(0f, 0.6f)); val a = shade(0xD8CBB0, 0f); val b = shade(0xA8977C, 0f)
        for (y in wall + 12 until kerb) for (x in 0 until w) { val q = (y - wall - 12) * 3 + 4 * sin(x * 0.18); var c = if (Math.floorMod(q.toInt(), 14) < 5) b else a; if (wet > 0) c = mix(c, if (rnd(x / 6 + y * 5, 1540) < 0.4f) skyHor else 0x304050, wet * 0.4f); put(x, y, c) }
        rect(0, kerb, w - 1, kerb + 1, shade(0xEDE6D4, 0f))
        for (x in 0 until w) if ((x / 9) % 2 == 0) put(x, kerb + 1, shade(0x3A3A40, 0f))
        // Lamps with three globes.
        for (x in intArrayOf(12, 92, 172, 252, 332)) { val y = wall + 14; val iron = shade(0x2E4A48, 0f); rect(x, y - 46, x + 1, y, iron); rect(x - 2, y - 2, x + 3, y, iron); rect(x - 7, y - 42, x + 8, y - 42, iron); for (d in intArrayOf(-7, 0, 8)) { val gy = y - (if (d == 0) 49 else 45); disc(x + d, gy, 2.6f, if (night > 0.25f) 0xFFF0C0 else shade(0xF8F4E8, 0f)); if (night > 0.25f) disc(x + d, gy, 10f, 0xFFD080, 0.11f * night) } }
        drawCornMan(212, kerb - 1)
        drawCouple()
        // Somebody out for a walk, whatever the weather; under an umbrella if they must.
        val slot = floor(t / 41).toInt(); val e = t - slot * 41.0; if (rnd(slot, 1541) < 0.8f && e < 40) { val dir = if (rnd(slot, 1542) < 0.5f) 1 else -1; val x = (if (dir > 0) -10 + e * 9.6 else w + 10 - e * 9.6).roundToInt(); person(x, kerb - 2, slot, (t * 5).toInt() % 2, weather.wet) }
    }

    private fun person(x: Int, y: Int, seed: Int, step: Int, umbrella: Boolean) {
        val top = shade(intArrayOf(0x3E7AB0, 0xC85A6A, 0x5A9A6A, 0xE0A040)[Math.floorMod(seed, 4)], 0f); val leg = shade(0x30364A, 0f)
        rect(x - 1 - step, y - 4, x - step, y, leg); rect(x + 1 + step, y - 4, x + 2 + step, y, leg); rect(x - 2, y - 11, x + 3, y - 5, top); rect(x - 1, y - 16, x + 2, y - 12, shade(0xA87850, 0f)); rect(x - 1, y - 17, x + 2, y - 15, shade(if (seed % 2 == 0) 0x302828 else 0xE8B8C8, 0f))
        if (umbrella) { rect(x + 3, y - 22, x + 3, y - 9, shade(0x404040, 0f)); for (k in 0..4) rect(x - 6 + k * 1, y - 22 - k, x + 12 - k, y - 22 - k, shade(if (k % 2 == 0) 0xD8485A else 0xF4F0E4, 0f)) }
    }

    /** Corn over charcoal: the smell of the corniche. */
    private fun drawCornMan(x: Int, y: Int) {
        rect(x, y - 9, x + 22, y - 4, shade(0x2E7A9A, 0f)); rect(x, y - 10, x + 22, y - 10, shade(0xF0D060, 0f)); rect(x + 3, y - 4, x + 4, y, shade(0x30303A, 0f)); rect(x + 18, y - 4, x + 19, y, shade(0x30303A, 0f))
        val glow = 0.6f + 0.4f * sin(t * 6).toFloat(); rect(x + 9, y - 12, x + 20, y - 11, mix(0xC03818, 0xFFB040, glow)); disc(x + 15, y - 11, 11f, 0xFF8030, 0.06f + 0.12f * night)
        for (k in 0..3) { rect(x + 9 + k * 3, y - 14, x + 10 + k * 3, y - 12, shade(0xF8D050, 0f)); put(x + 9 + k * 3, y - 15, shade(0x7AA850, 0f)) }
        val fan = if ((t * 5).toInt() % 2 == 0) 0 else 2; rect(x + 2, y - 23, x + 7, y - 10, shade(0xE8E0CC, 0f)); rect(x + 3, y - 28, x + 6, y - 24, shade(0x8E6042, 0f)); rect(x + 2, y - 29, x + 7, y - 28, shade(0xC84838, 0f)); rect(x + 8, y - 19 + fan, x + 12, y - 16 + fan, shade(0xC8A060, 0f))
        for (k in 0..5) { val p = (t * 0.35 + k / 6.0) % 1.0; disc((x + 15 + p * (8 + windKmh * 0.5) + sin(p * 7 + k) * 2).roundToInt(), (y - 17 - p * 34).roundToInt(), (1 + p * 5).toFloat(), 0xE8E8EC, (0.30 * (1 - p)).toFloat()) }
        hit(FX_CORN, x, y - 30, x + 23, y); val f = latestFx(FX_CORN); if (f != null && t - f.start < 2.2) { bubble(x + 10, y - 44, "DORA! HOT DORA!"); spot("corn") }
    }

    private fun drawCouple() {
        val x = 262; val y = wall; if (weather.rain > 0.5f) return
        for (k in 0..1) { val px = x + k * 8; val lean = if (k == 0) 1 else -1; rect(px - 2, y - 8, px + 3, y, shade(if (k == 0) 0x485A8A else 0xD06A8A, 0f)); rect(px - 1 + lean, y - 13, px + 2 + lean, y - 9, shade(if (k == 0) 0x302828 else 0xB85A7A, 0f)) }
        if (t % 14 < 3) { val p = (t % 14) / 3; sprite(Sprites.HEART, x + 1, (y - 20 - p * 10).roundToInt(), { 0xFF6A88 }, alpha = (1 - p).toFloat()) }
    }

    private fun drawRoad() {
        val a = shade(0x474852, 0f); val b = shade(0x3E3F49, 0f); val end = (h * 0.80f).toInt()
        for (y in kerb + 2..end) for (x in 0 until w) put(x, y, if (rnd(x + y * 401, 1550) < 0.12f) b else if (weather.wet && rnd((x + (y % 3) * 4) / 11 + y * 53, 1551) < 0.3f) mix(a, skyHor, 0.28f) else a)
        for (x in 0 until w) if (Math.floorMod(x, 34) < 18) rect(x, kerb + 48, x, kerb + 49, shade(0xE8E2D0, 0f))
        // Alexandria's taxis are black and yellow. They pass on the far side of ours, behind it.
        for (k in 0..1) { val span = 17.0 + k * 6; val q = t / span + k * 0.37; val n = floor(q).toInt(); if (rnd(n + k * 77, 1551) < 0.3f) continue; val x = ((q - n) * (w + 160) - 80).roundToInt(); val taxi = rnd(n + k * 77, 1552) < 0.6f; val y = kerb + 5
            val body = if (taxi) 0x26262C else intArrayOf(0xE8E8E4, 0xB83A34, 0x3E6AA8)[Math.floorMod(n, 3)]; val low = if (taxi) 0xF0C030 else Px.mix(body, 0, 0.2f); val gl = mix(0x203044, skyHor, 0.3f)
            sprite(Sprites.SEDAN, x, y, { ch -> when (ch) { 'K' -> 0x1A1A22; 'B' -> shade(if (taxi) 0xF0C030 else body, 0f); 'b' -> shade(if (taxi) 0x26262C else low, 0f); 'G' -> gl; 'O' -> 0x16161C; 'T' -> 0xE03030; 'L' -> 0xFFF0C0; else -> 0 } })
            if (taxi) rect(x + 13, y - 2, x + 18, y - 1, shade(0xF8F4E8, 0f)); if (night > 0.35f) for (d in 1..34) for (yy in -d / 9..d / 7) blend(x + 32 + d, y + 6 + yy, 0xFFE8B0, 0.25f * (1 - d / 35f))
            hit(FX_TAXI, x, y - 3, x + 34, y + 11); val f = latestFx(FX_TAXI); if (f != null && t - f.start < 1.5 && abs(f.x - x) < 80) { bubble(x + 16, y - 14, "TAXI?"); spot("alextaxi") } }
    }

    private fun drawTramStreet() {
        // Below the road: a strip of garden, then the tram line.
        val g0 = (h * 0.80f).toInt() + 1; val rail = h - 22
        for (y in g0 until h) for (x in 0 until w) put(x, y, if (y < g0 + 2) shade(0xE0D8C4, 0f) else if (y < g0 + 26) shade(if (rnd(x / 2 + y * 91, 1560) < 0.3f) 0x5E9A48 else 0x4C863E, 0f) else if (y < g0 + 28) shade(0xCFC6B0, 0f) else shade(if (rnd(x * 3 + y * 57, 1561) < 0.35f) 0x8A8478 else 0x9C9588, 0f))
        for (k in 0..5) { val x = 20 + k * 66; drawPalm(x, g0 + 21, 40, 0f, k + 3, 1.15) }
        for (x in 0 until w step 7) rect(x, rail, x + 3, rail + 5, shade(0x6A5440, 0f)); rect(0, rail, w - 1, rail, shade(0xC8CCD4, 0f)); rect(0, rail + 4, w - 1, rail + 4, shade(0xC8CCD4, 0f))
        // The stop, and whoever is waiting for the next one.
        val sx = w - 84; val sy = rail - 5
        rect(sx, sy - 42, sx + 1, sy, shade(0x2E4A48, 0f)); rect(sx + 58, sy - 42, sx + 59, sy, shade(0x2E4A48, 0f)); for (k in 0..3) rect(sx - 5 + k, sy - 46 + k, sx + 64 - k, sy - 46 + k, shade(if (k == 0) 0x5A8AC8 else 0x2E62A8, 0f))
        rect(sx + 8, sy - 38, sx + 51, sy - 30, shade(0xF2E8D0, 0f)); TinyFont.draw(this, "SIDI GABER", sx + 30 - TinyFont.width("SIDI GABER") / 2, sy - 36, shade(0x2E4A78, 0f)); rect(sx + 10, sy - 8, sx + 48, sy - 7, shade(0x9A6A40, 0f)); rect(sx + 13, sy - 7, sx + 14, sy, shade(0x6A4A30, 0f)); rect(sx + 44, sy - 7, sx + 45, sy, shade(0x6A4A30, 0f))
        for (k in 0..1) if ((t % 58) > 34 - k * 4 || (t % 58) < 9) person(sx + 20 + k * 17, sy, floor(t / 58).toInt() + k, 0, false)
        if (night > 0.3f) for (q in 1..4) disc(sx + 30, sy - 28, q * 8f, 0xFFD890, 0.04f * night)
        val f = latestFx(FX_TRAM); val e = (t % 58) / 30; if (e > 1) return
        val x = (-260 + e * (w + 520)).roundToInt(); val blue = shade(0x2E62A8, 0f); val cream = shade(0xF2E8D0, 0f); val glass = if (night > 0.3f) mix(0xFFD890, 0x203040, 0.15f) else mix(shade(0x4A6478, 0f), skyHor, 0.35f)
        for (car in 0..1) { val x0 = x + car * 124; val y1 = rail - 1; rect(x0, y1 - 46, x0 + 118, y1 - 4, blue); rect(x0 + 1, y1 - 47, x0 + 117, y1 - 47, cream); rect(x0 + 3, y1 - 49, x0 + 115, y1 - 48, shade(0xB8BCC4, 0f)); rect(x0, y1 - 21, x0 + 118, y1 - 19, cream); rect(x0, y1 - 41, x0 + 118, y1 - 39, cream)
            for (k in 0..6) { val wx = x0 + 6 + k * 16; if (k == 1 || k == 5) { rect(wx, y1 - 38, wx + 11, y1 - 6, cream); rect(wx + 1, y1 - 36, wx + 5, y1 - 14, glass); rect(wx + 7, y1 - 36, wx + 10, y1 - 14, glass) } else { rect(wx, y1 - 37, wx + 12, y1 - 23, glass); if (rnd(k + car * 9 + floor(t / 58).toInt() * 31, 1562) < 0.6f) { rect(wx + 4, y1 - 28, wx + 9, y1 - 23, shade(intArrayOf(0x7A4A5A, 0x3A5A48, 0x8A6A3A)[k % 3], 0f)); rect(wx + 5, y1 - 32, wx + 8, y1 - 29, shade(0x9A6E4C, 0f)) } } }
            for (wx in intArrayOf(x0 + 20, x0 + 34, x0 + 84, x0 + 98)) { disc(wx, y1 - 2, 4.5f, 0x20202A); put(wx, y1 - 2, 0x9098A4) }; rect(x0 + 118, y1 - 9, x0 + 124, y1 - 7, 0x30303A)
            line(x0 + 58, y1 - 49, x0 + 70, y1 - 60, shade(0x40444E, 0f)); line(x0 + 70, y1 - 60, x0 + 62, y1 - 66, shade(0x40444E, 0f)) }
        rect(x + 239, rail - 16, x + 242, rail - 13, 0xFFF0C0); hit(FX_TRAM, x, rail - 50, x + 242, rail); if (x in -100..w - 60) spot("tram")
        if (f != null && t - f.start < 1.6) bubble((x + 120).coerceIn(40, w - 40), rail - 74, "DING DING")
    }

    private fun drawGulls() {
        if (night > 0.6f) return
        for (k in 0..4) { val a = t * (0.16 + k * 0.03) + k * 1.9; val x = (w * 0.5 + cos(a) * (w * 0.55)).roundToInt(); val y = (sea - 34 + k * 9 + sin(a * 1.7) * 16).roundToInt(); val f = sin(t * 5 + k * 2) * (if (sin(t * 0.7 + k) > 0) 1 else 0); val c = shade(0xFCFCFC, 0f); for (q in 1..5) { val yy = (y - f * q * 0.6 - (if (q < 3) q else 3) * 0.4).roundToInt(); put(x - q, yy, if (q == 5) shade(0x505860, 0f) else c); put(x + q, yy, if (q == 5) shade(0x505860, 0f) else c) }; rect(x - 1, y, x + 2, y + 1, c); put(x + 3, y + 1, shade(0xF0B040, 0f)) }
    }

    override fun tap(x: Float, y: Float) {
        if (y > sea + 4 && y < wall && hits.none { x >= it.x0 && x <= it.x1 && y >= it.y0 && y <= it.y1 }) { addFx(FX_WAVE, x.toDouble(), y.toDouble()); return }
        tapShared(x, y)
    }

    private companion object {
        const val FX_WAVE = FX_OWN
        const val FX_FORT = FX_OWN + 1
        const val FX_CAT = FX_OWN + 2
        const val FX_CORN = FX_OWN + 3
        const val FX_TAXI = FX_OWN + 4
        const val FX_TRAM = FX_OWN + 5
    }
}
