package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Khan el-Khalili: your car squeezed into the old bazaar, between striped Mamluk walls. Spices,
 * hammered copper, tarbooshes and a shop that is nothing but lanterns; the coffee house in front.
 * The shops are open from nine in the morning until three at night, as they should be.
 */
class BazaarWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.50f).toInt(), (h * 0.56f).toInt()) {

    override val moves get() = false
    private val g = (h * 0.628f).toInt()          // the foot of the shops
    private val left = (w * 0.33f).toInt()        // where the left-hand houses end
    private val right = (w * 0.67f).toInt()       // where the right-hand ones begin
    override val carLeft get() = (w * 0.41f).toInt()
    override val carFloor get() = g + 32
    override fun isRoad(y: Float) = false

    private val open get() = hour < 3.0 || hour >= 9.0
    /** Shop lamps matter in the evening; the alleys are dim enough for a little by day. */
    private val lamps get() = (if (open) 1f else 0.25f) * (night * 1.7f).coerceAtMost(1f)
    private val dye = intArrayOf(0xE8483E, 0xFFB030, 0x3AA87A, 0x3A88D0, 0xB05AC8, 0xF07AA0)

    /** A colour under the shop lights: warm at night, plain by day. */
    private fun warm(c: Int, k: Float) = mix(shade(c, 0f), mul(c, 0xFFD298), (k * lamps).coerceIn(0f, 1f))

    /** Stone doesn't move: the walls and the paving are kept until the light on them changes. */
    private class Kept(val pixels: IntArray, var light: Long)
    private val kept = arrayOfNulls<Kept>(5)
    private val light get() = ((tint * 1_000_003L + hazeCol) * 1_000_003L + skyHor) * 1_000_003L + (lamps * 255).toInt() * 64 + weather.ordinal

    private inline fun keep(slot: Int, x0: Int, x1: Int, y0: Int, y1: Int, draw: () -> Unit) {
        val wide = x1 - x0 + 1; val now = light; val k = kept[slot]
        if (k != null && k.light == now) { for (y in y0..y1) System.arraycopy(k.pixels, (y - y0) * wide, pixels, y * w + x0, wide); return }
        draw()
        val to = k ?: Kept(IntArray(wide * (y1 - y0 + 1)), 0L).also { kept[slot] = it }
        for (y in y0..y1) System.arraycopy(pixels, y * w + x0, to.pixels, (y - y0) * wide, wide)
        to.light = now
    }

    override fun drawWorld() {
        drawSky()
        drawOldCity()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, g, 0.5f)
        drawGate()
        drawHouse(0, left, h * 0.425f, 0)
        drawHouse(right, w - 1, h * 0.413f, 1)
        drawSpices(6); drawCopper(left - 54)
        drawLanternShop(right + 5); drawTarboosh(w - 58)
        drawStreet()
        drawStrings()
        drawPeople()
        drawCar()
        drawCat()
        drawCoffeeHouse()
        festival?.let { val s2 = if (it == Festival.PERSONAL) personalSign ?: it.sign else if (it == Festival.NEW_YEAR && month == 1) "HELLO $year" else it.sign; drawBanner(w / 2 - TinyFont.width(s2) / 2 - 3, (h * 0.49f).toInt() + 26, s2, 0x7A3A30, 0xFFE8B0) }
        drawWeather()
        drawLightning()
    }

    // ---------- Behind the bazaar ----------

    private fun drawOldCity() {
        // Roofs, domes and minarets of the old city, paler the further they are.
        for (x in 0 until w) { val c = x / 23; val top = horizon - 4 - (rnd(c, 2000) * 16).toInt(); val col = shade(if (c % 2 == 0) 0xC8AE88 else 0xB89C78, 0.5f); for (y in top..skyBottom + 10) put(x, y, if (x % 23 == 0) mix(col, 0, 0.1f) else if (y > top + 3 && x % 6 == 2 && y % 9 in 3..5) (if (night > 0.3f && rnd(x + y * 7, 2001) < 0.4f) 0xFFC870 else mix(col, 0x403030, 0.35f)) else col) }
        minaret((w * 0.415f).toInt(), horizon + 24, 104, 0.22f, 0); minaret((w * 0.60f).toInt(), horizon + 20, 82, 0.36f, 1)
        // A ribbed stone dome between them.
        val dx0 = (w * 0.505f).toInt(); val dy0 = horizon - 6; for (dy in 0..22) { val hw = (13 * kotlin.math.sqrt(1 - (dy / 23.0) * (dy / 23.0))).toInt(); for (dx in -hw..hw) put(dx0 + dx, dy0 - dy, shade(if (Math.floorMod(dx * 14 / (hw + 1) + dy / 4, 3) == 0) 0xB09470 else if (dx > hw / 2) 0xB89C76 else 0xD4BA90, 0.42f)) }
        rect(dx0, dy0 - 28, dx0, dy0 - 23, shade(0xC8A050, 0.3f)); rect(dx0 - 14, dy0, dx0 + 14, dy0 + 20, shade(0xC4AA82, 0.42f))
    }

    private fun minaret(x: Int, base: Int, tall: Int, haze: Float, kind: Int) {
        val a = shade(0xDCC49C, haze); val b = shade(0xB4986E, haze); val lit = night > 0.3f
        fun c(dx: Int, y: Int): Int { val m = if (dx > 1) b else a; return if (lit) mix(m, 0xFFC880, 0.45f * night * (0.5f + 0.5f * ((y * 5) % 17) / 17f)) else m }
        fun part(y0: Int, y1: Int, hw: Int) { for (y in y0..y1) for (dx in -hw..hw) put(x + dx, y, if (y % 7 == 0) b else c(dx, y)) }
        fun gallery(y: Int, hw: Int) { for (q in 0..2) rect(x - hw + q, y + q, x + hw - q, y + q, if (q == 0) a else b); for (dx in -hw..hw step 2) put(x + dx, y - 1, a); if (lit) for (dx in -hw..hw step 3) put(x + dx, y + 1, if (prayerAge < 900) 0x80FFB0 else 0xFFE0A0) }
        val top = base - tall
        part(top + tall / 2, base, 5); gallery(top + tall / 2 - 1, 8); part(top + tall / 4, top + tall / 2 - 2, 4); gallery(top + tall / 4 - 1, 6)
        for (dx in intArrayOf(-3, 0, 3)) rect(x + dx, top + 9, x + dx, top + tall / 4 - 2, a)
        if (kind == 0) disc(x, top + 5, 4.2f, a) else rect(x - 3, top + 3, x + 3, top + 9, a)
        rect(x, top - 4, x, top + 2, shade(0xD0A850, haze * 0.6f)); put(x - 1, top - 6, shade(0xD0A850, haze * 0.6f)); put(x + 1, top - 7, shade(0xD0A850, haze * 0.6f)); put(x, top - 5, shade(0xD0A850, haze * 0.6f))
        if (lit) disc(x, top + tall / 4, 13f, if (prayerAge < 900) 0x70FFB0 else 0xFFD090, 0.10f * night)
    }

    /** Red and cream courses, as the Mamluks built them. */
    private fun stone(x0: Int, x1: Int, y0: Int, y1: Int, a: Int, b: Int, seed: Int) = keep(seed, x0, x1, y0, y1) {
        val ca = IntArray(4) { shade(mix(a, 0x000000, it * 0.045f), 0.05f) }; val cb = IntArray(4) { shade(mix(b, 0x000000, it * 0.045f), 0.05f) }
        for (y in y0..y1) {
            val course = (y - y0) / 7; val near = (lamps * 0.75f * (1f - (g - y) / 120f)).coerceIn(0f, 0.75f)
            for (x in x0..x1) {
                val block = (x + course % 2 * 8) / 16; var c = (if (course % 2 == 0) ca else cb)[(rnd(block + course * 53, 2010 + seed) * 4).toInt()]
                if ((y - y0) % 7 == 0 || (x + course % 2 * 8) % 16 == 0) c = mix(c, 0x201814, 0.16f) else if (rnd(x + y * 397, 2012) < 0.05f) c = mix(c, 0x201814, 0.1f)
                if (near > 0) c = mix(c, 0xFFB868, near * 0.45f)
                put(x, y, c)
            }
        }
    }

    private fun drawGate() {
        val top = (h * 0.438f).toInt(); val cx = (left + right) / 2; val hw = 27; val spring = g - 48
        // Through the arch the alley goes on, under its own lanterns.
        for (y in top + 20..g) for (x in cx - hw..cx + hw) { val d = abs(x - cx) / hw.toFloat(); val deep = shade(if (d > 0.45f) (if ((y / 6) % 2 == 0) 0x8A6A50 else 0x7A5C46) else 0xC8AC84, 0.12f + (1 - d) * 0.2f); put(x, y, if (lamps > 0.1f) mix(deep, 0xE89A48, 0.38f * lamps * (1 - d * 0.6f)) else mix(deep, 0x2A1E1C, 0.25f + d * 0.2f)) }
        for (k in 0..4) { val lx = cx - 16 + k * 8; val ly = spring + 4 + (k % 2) * 6; put(lx, ly - 1, 0x3A2A20); rect(lx, ly, lx + 1, ly + 2, if (lamps > 0.1f) mix(dye[k], 0xFFF0B0, 0.45f) else shade(dye[k], 0.2f)); if (lamps > 0.1f) disc(lx, ly + 1, 6f, dye[k], 0.16f * lamps) }
        for (k in 0..2) { val px = cx + (sin(t * 0.13 + k * 2.3) * 17).roundToInt(); if (open) { rect(px, g - 11 + k, px + 2, g - 2, shade(intArrayOf(0x3E5A7A, 0x7A3A4A, 0xD8CCB0)[k], 0.15f)); rect(px, g - 14 + k, px + 2, g - 12 + k, shade(0x8A6040, 0.1f)) } }
        // The gate itself, pointed arch and all.
        val a = 0xE2C89C; val b = 0xB0705A; stoneAround(cx, hw, spring, top + 8)
        for (y in top + 8..g) for (s2 in intArrayOf(-1, 1)) { val e = cx + s2 * archHalf(y, hw, spring); for (q in 0..2) put(e + s2 * q, y, shade(if ((y / 4) % 2 == 0) b else a, 0.02f)) }
        // Crenellations like lilies, a carved band and a stone rosette either side.
        for (x in left..right) { val q = Math.floorMod(x - left, 10); for (k in 0..8) if (abs(q - 5) <= intArrayOf(4, 4, 3, 2, 3, 4, 3, 2, 1)[k]) put(x, top + 7 - k, shade(if (q > 6) 0xC4A878 else a, 0.05f)) }
        for (x in left..right) { val q = (x + (if ((x / 4) % 2 == 0) 0 else 2)) % 8; rect(x, top + 11, x, top + 15, shade(if (q < 4) 0x3A6A8A else 0xD8B060, 0.05f)); put(x, top + 10, shade(0xF0DCB4, 0.05f)); put(x, top + 16, shade(0x8A6A48, 0.05f)) }
        for (s2 in intArrayOf(-1, 1)) { val rx = cx + s2 * 42; val ry = spring - 6; disc(rx, ry, 7f, shade(0x9A5C48, 0.05f)); disc(rx, ry, 5.4f, shade(a, 0.05f)); for (k in 0..7) { val q = k * PI / 4; put(rx + (cos(q) * 3.4).roundToInt(), ry + (sin(q) * 3.4).roundToInt(), shade(0x3A6A8A, 0.05f)) }; disc(rx, ry, 1.4f, shade(0xD8B060, 0.05f)) }
        drawFanous(cx, spring - 6, 13)
        hit(FX_GATE, cx - hw, top, cx + hw, g - 16); val f = latestFx(FX_GATE); if (f != null && t - f.start < 2.8) { bubble(cx, top + 24, "OPEN SINCE 1382"); spot("khangate") }
    }

    /** Half the width of the arch at [y]: straight below the spring line, pointed above it. */
    private fun archHalf(y: Int, hw: Int, spring: Int): Int { if (y >= spring) return hw; val u = (spring - y) / 38.0; return if (u >= 1) -1 else (hw * Math.pow(1 - u, 0.55)).roundToInt() }

    private fun stoneAround(cx: Int, hw: Int, spring: Int, top: Int) {
        val keep = IntArray((hw * 2 + 1) * (g - top + 1)); var i = 0
        for (y in top..g) for (x in cx - hw..cx + hw) keep[i++] = get(x, y)
        stone(left, right, top, g, 0xE2C89C, 0xC48A6C, 3); i = 0
        for (y in top..g) { val e = archHalf(y, hw, spring); for (x in cx - hw..cx + hw) { val c = keep[i++]; if (abs(x - cx) <= e) put(x, y, c) } }
    }

    // ---------- The houses ----------

    private fun drawHouse(x0: Int, x1: Int, topAt: Float, seed: Int) {
        val top = topAt.toInt(); val a = if (seed == 0) 0xDCC094 else 0xE6CEA4; val b = if (seed == 0) 0xB87A5C else 0xC09468
        stone(x0, x1, top, g, a, b, seed)
        for (x in x0..x1) { put(x, top - 1, shade(0xF0DCB4, 0.05f)); put(x, top - 2, shade(0xD8BC8C, 0.05f)); if ((x - x0) % 8 < 5) rect(x, top - 6, x, top - 3, shade(0xD8BC8C, 0.05f)); put(x, top + 1, shade(0x8A6448, 0.05f)) }
        // A dish and a water tank on every roof, as everywhere.
        val rx = if (seed == 0) x0 + 22 else x1 - 34; disc(rx, top - 12, 5f, shade(0xB8BCC0, 0.12f)); put(rx + 1, top - 13, shade(0x60646C, 0.12f)); rect(rx, top - 8, rx, top - 3, shade(0x60646C, 0.12f)); if (seed == 1) { rect(rx + 14, top - 16, rx + 24, top - 4, shade(0x4A78A8, 0.12f)); rect(rx + 14, top - 16, rx + 24, top - 15, shade(0x7AA0C8, 0.12f)) }
        // Mashrabiya: carved wooden bays that let you see without being seen.
        val n = 2; val bw = 38; val gap = (x1 - x0 + 1 - n * bw) / (n + 1)
        for (k in 0 until n) mashrabiya(x0 + gap + k * (bw + gap), top + 10, bw, 41, seed * 4 + k)
        val fl = g - 73; for (x in x0..x1) { rect(x, fl, x, fl + 1, shade(0x7A5238, 0.03f)); if (x % 5 < 2) rect(x, fl + 2, x, fl + 3, shade(0x5E3E2A, 0.03f)) }
    }

    private fun mashrabiya(x: Int, y: Int, bw: Int, bh: Int, seed: Int) {
        val wood = shade(0x7A4E30, 0.03f); val dark = shade(0x4E301E, 0.03f); val lit = shade(0x9A6840, 0.03f)
        val home = night > 0.3f && rnd(seed + dayOfMonth * 7, 2020) < 0.75f; val hole = if (home) mix(dark, 0xFFC060, 0.8f * night) else dark
        for (q in 0..3) rect(x - 2 + q, y - 4 + q, x + bw + 1 - q, y - 4 + q, if (q == 0) lit else wood)
        for (yy in y..y + bh) for (xx in x until x + bw) {
            val px = xx - x; val py = yy - y; val frame = px % 12 == 0 || px == bw - 1 || py % 15 == 0 || py == bh
            put(xx, yy, if (frame) (if (px % 12 == 0 && py % 15 != 0) wood else lit) else if ((px + py) % 4 == 0 || Math.floorMod(px - py, 4) == 0) wood else hole)
        }
        for (q in 0..4) rect(x + q * 2, y + bh + 1 + q, x + bw - 1 - q * 2, y + bh + 1 + q, if (q == 0) lit else dark)
        // One shutter is ajar, and now and then somebody looks out.
        val slot = floor(t / 23).toInt(); if (rnd(slot * 5 + seed, 2021) < 0.22f && t - slot * 23.0 < 9) { rect(x + 13, y + 16, x + 23, y + 29, if (home) 0xE8A850 else shade(0x2E201A, 0f)); rect(x + 15, y + 23, x + 21, y + 29, shade(dye[Math.floorMod(slot + seed, 6)], 0f)); rect(x + 16, y + 18, x + 20, y + 22, shade(0xB07E58, 0f)); rect(x + 15, y + 17, x + 21, y + 18, shade(dye[Math.floorMod(slot + seed, 6)], 0f)) }
    }

    /** An open shop front: a lit room, or a roller shutter in the small hours. Returns whether it is open. */
    private fun shop(x: Int, bw: Int, sign: String, awA: Int, awB: Int): Boolean {
        val y0 = g - 56
        rect(x - 1, y0 - 12, x + bw, y0 - 3, shade(0x4A2E22, 0.02f)); rect(x, y0 - 11, x + bw - 1, y0 - 4, warm(0x6A2A28, 0.4f))
        TinyFont.draw(this, sign, x + bw / 2 - TinyFont.width(sign) / 2, y0 - 10, if (lamps > 0.3f) 0xFFE0A0 else shade(0xF0D890, 0f))
        if (!open) { for (y in y0..g) rect(x, y, x + bw - 1, y, shade(if ((y - y0) % 4 == 0) 0x5A6A70 else if ((y - y0) % 4 == 1) 0x9AA8AC else 0x7E8E94, 0.03f)); rect(x + bw / 2 - 2, g - 4, x + bw / 2 + 1, g - 3, shade(0x30383C, 0f)); return false }
        for (y in y0..g) for (xx in x until x + bw) { val d = abs(xx - x - bw / 2) / (bw / 2f); put(xx, y, mix(shade(mix(0x6A4A34, 0x2E1E18, d * 0.6f + (y - y0) / 160f), 0f), 0xF0A850, lamps * (0.62f - d * 0.3f))) }
        // The awning, striped, with a scalloped edge.
        for (k in 0..9) { val out = k / 3; for (xx in x - 1 - out..x + bw + out) { val stripe = Math.floorMod(xx - x, 10) < 5; if (k == 9 && Math.floorMod(xx - x, 5) == 0) continue; put(xx, y0 - 2 + k, warm(if (stripe) awA else awB, 0.25f + k * 0.03f).let { if (k < 2) mix(it, 0xFFFFFF, 0.12f) else it }) } }
        return true
    }

    private fun closedSays(kind: Int, x: Int, bw: Int) { val f = latestFx(kind); if (f != null && t - f.start < 2) bubble(x + bw / 2, g - 40, "OPEN AT 9") }

    private fun drawSpices(x: Int) {
        val bw = 50; hit(FX_SPICE, x, g - 58, x + bw, g)
        if (!shop(x, bw, "SPICES", 0x3E8A5A, 0xF4E8CC)) { closedSays(FX_SPICE, x, bw); return }
        for (row in 0..1) { rect(x + 3, g - 40 + row * 12, x + bw - 4, g - 40 + row * 12, warm(0x8A5A38, 0.8f)); for (k in 0..6) { val jx = x + 4 + k * 6; val jy = g - 41 + row * 12; rect(jx, jy - 5, jx + 3, jy, warm(intArrayOf(0xC83A28, 0xE8A020, 0x6A8A3A, 0x8A4A28, 0xE8D8A0, 0x5A2A3A, 0xD86A28)[(k * 3 + row) % 7], 0.8f)); rect(jx, jy - 6, jx + 3, jy - 6, warm(0xD8DCD8, 0.8f)) } }
        man(x + 36, g - 6, 0xE8E0CC, 0xF4F0E4)
        val f = latestFx(FX_SPICE); val e = if (f == null) 99.0 else t - f.start
        val cols = intArrayOf(0xC8322A, 0xF0A81E, 0xE0C43A, 0x7A3048, 0x7E9A44)
        for (k in 0..4) { val sx = x - 2 + k * 10; rect(sx, g - 5, sx + 8, g + 3, warm(0xC8A878, 0.7f)); rect(sx, g - 6, sx + 8, g - 5, warm(0xE4CCA0, 0.7f)); for (q in 0..6) rect(sx + 1 + q / 2, g - 7 - q, sx + 7 - q / 2, g - 7 - q, warm(cols[k].let { if (q % 2 == 0) it else mix(it, 0xFFFFFF, 0.12f) }, 0.7f)); if (e < 3) for (q in 0..9) { val a = rnd(q + k * 11, 2030) * PI; val r = e * (8 + rnd(q + k * 11, 2031) * 14); blend((sx + 4 + cos(a) * r).roundToInt(), (g - 13 - sin(a) * r).roundToInt(), cols[k], ((1 - e / 3) * 0.9).toFloat()) } }
        if (e < 2.6) { bubble(x + 32, g - 78, "CUMIN? SAFFRON?"); spot("spices") }
    }

    private fun drawCopper(x: Int) {
        val bw = 48; hit(FX_COPPER, x, g - 58, x + bw, g)
        if (!shop(x, bw, "COPPER", 0xB8483C, 0xF4E8CC)) { closedSays(FX_COPPER, x, bw); return }
        for (k in 0..6) { val px = x + 7 + (k % 4) * 11 + (k / 4) * 5; val py = g - 37 + (k / 4) * 13; val r = if (k % 2 == 0) 4.6f else 3.6f; disc(px, py, r, warm(0xC87838, 0.9f)); disc(px, py, r - 1.6f, warm(0xE8A050, 0.9f)); disc(px, py, 1f, warm(0xB86830, 0.9f)); if (((t * 1.3 + k * 1.7) % 6) < 0.35) { put(px - 1, py - 2, 0xFFFFFF); blend(px - 2, py - 2, 0xFFFFFF, 0.6f); blend(px, py - 2, 0xFFFFFF, 0.6f); blend(px - 1, py - 3, 0xFFFFFF, 0.6f); blend(px - 1, py - 1, 0xFFFFFF, 0.6f) } }
        // The smith: three taps, a pause, three taps.
        val beat = t % 2.4; val down = beat < 1.35 && beat % 0.45 < 0.16; val f = latestFx(FX_COPPER); val busy = f != null && t - f.start < 2.4
        val sx = x + 16; rect(sx, g - 11, sx + 6, g - 2, warm(0x3E5A7A, 0.8f)); rect(sx + 1, g - 16, sx + 5, g - 12, warm(0xA87850, 0.8f)); rect(sx + 1, g - 17, sx + 5, g - 16, warm(0xF0ECE0, 0.8f))
        val hy = if (down) g - 7 else g - 16; line(sx + 6, g - 9, sx + 11, hy, warm(0xA87850, 0.8f)); rect(sx + 10, hy - 2, sx + 13, hy, warm(0x50545C, 0.6f))
        rect(sx + 9, g - 5, sx + 19, g - 4, warm(0xF0AC58, 0.9f)); rect(sx + 11, g - 3, sx + 17, g, warm(0x6A4A30, 0.6f)); if (down) for (q in 0..(if (busy) 5 else 1)) blend(sx + 13 + (rnd(q + (t * 9).toInt(), 2040) * 9 - 3).toInt(), g - 7 - (rnd(q + (t * 9).toInt(), 2041) * 6).toInt(), 0xFFF0A0, 0.9f)
        rect(x + 38, g - 12, x + 43, g - 2, warm(0xD88840, 0.9f)); rect(x + 39, g - 16, x + 42, g - 13, warm(0xE8A050, 0.9f)); rect(x + 36, g - 10, x + 37, g - 7, warm(0xC87838, 0.9f)); line(x + 43, g - 9, x + 46, g - 13, warm(0xC87838, 0.9f))
        if (busy) { bubble(x + bw / 2, g - 78, "TINK TINK TINK"); spot("copper") }
    }

    private fun drawLanternShop(x: Int) {
        val bw = 52; hit(FX_LAMPS, x, g - 58, x + bw, g)
        if (!shop(x, bw, "LANTERNS", 0x3A6AA8, 0xF4E8CC)) { closedSays(FX_LAMPS, x, bw); return }
        val f = latestFx(FX_LAMPS); val e = if (f == null) 99.0 else t - f.start
        for (k in 0..13) {
            val lx = x + 4 + (k % 7) * 7 + (k / 7) * 3; val ly = g - 42 + (k / 7) * 15 + (rnd(k, 2050) * 5).toInt(); val col = dye[Math.floorMod(k * 5 + (if (e < 5) (t * 5 + lx * 0.12).toInt() else 0), 6)]
            val on = lamps > 0.15f || e < 5; val fl = (0.85 + 0.15 * sin(t * 5 + k * 2)).toFloat(); val glass = if (on) mix(col, 0xFFF4C0, 0.35f * fl) else shade(col, 0f); val tin = warm(0xC89A48, 0.7f)
            rect(lx + 1, g - 47, lx + 1, ly - 3, shade(0x3A2A20, 0f)); put(lx + 1, ly - 2, tin); rect(lx, ly - 1, lx + 2, ly - 1, tin); rect(lx - 1, ly, lx + 3, ly + 3, glass); put(lx + 1, ly + 1, if (on) 0xFFFFE0 else glass); rect(lx, ly + 4, lx + 2, ly + 4, tin); put(lx + 1, ly + 5, tin)
            if (on) disc(lx + 1, ly + 2, 8f, col, (if (e < 5) 0.16f else 0.13f * lamps) * fl)
        }
        // The big ones stand on the ground.
        for (k in 0..2) drawFanous(x + 7 + k * 18, g + 2, 13 + k % 2 * 3)
        if (e < 2.6) { bubble(x + bw / 2, g - 78, "PICK A COLOUR"); spot("lamps") }
    }

    private fun drawTarboosh(x: Int) {
        val bw = 52; hit(FX_TARBOOSH, x, g - 58, x + bw, g)
        if (!shop(x, bw, "TARBOOSH", 0x8A3A6A, 0xF4E8CC)) { closedSays(FX_TARBOOSH, x, bw); return }
        val f = latestFx(FX_TARBOOSH); val e = if (f == null) 99.0 else t - f.start
        fun hat(hx: Int, hy: Int) { rect(hx, hy - 4, hx + 5, hy, warm(0xB82A2A, 0.8f)); rect(hx + 1, hy - 5, hx + 4, hy - 5, warm(0xD84840, 0.8f)); put(hx + 5, hy - 3, shade(0x18141C, 0f)); put(hx + 6, hy - 2, shade(0x18141C, 0f)); put(hx + 6, hy - 1, shade(0x18141C, 0f)) }
        for (row in 0..1) { rect(x + 3, g - 33 + row * 11, x + 30, g - 33 + row * 11, warm(0x8A5A38, 0.8f)); for (k in 0..2) hat(x + 5 + k * 9, g - 34 + row * 11 - (if (e < 2) (abs(sin(e * 6 + k)) * 6 * (1 - e / 2)).roundToInt() else 0)) }
        // Scarves by the door, moving a little.
        for (k in 0..4) { val sx = x + 33 + k * 4; for (y in g - 45..g - 12) { val wv = (sin(t * 1.3 + k + y * 0.12) * 0.8).roundToInt(); val c = dye[(k * 2 + 1) % 6]; rect(sx + wv, y, sx + 2 + wv, y, warm(if ((y / 3) % 4 == 0) mix(c, 0xFFFFFF, 0.4f) else c, 0.7f)) } }
        man(x + 14, g - 1, 0x4A5A6A, 0); hat(x + 12, g - 17)
        // The brass press that has shaped them for a hundred years.
        rect(x + 23, g - 9, x + 29, g - 1, warm(0xC89038, 0.8f)); rect(x + 25, g - 15, x + 27, g - 9, warm(0xE0B058, 0.8f)); rect(x + 21, g - 16 + (if (sin(t * 1.4) > 0) 1 else 0), x + 31, g - 15 + (if (sin(t * 1.4) > 0) 1 else 0), warm(0x8A6430, 0.8f))
        if (e < 2.4) { bubble((x + bw / 2).coerceAtMost(w - 32), g - 78, "TRY ONE ON"); spot("tarboosh") }
    }

    /** Somebody standing, drawn from the feet up. [cap] 0 leaves the head bare. */
    private fun man(x: Int, y: Int, robe: Int, cap: Int, step: Int = 0, k: Float = 0.6f) {
        rect(x - 3, y - 12, x + 3, y - 1, warm(robe, k)); rect(x + 2, y - 11, x + 3, y - 1, mix(warm(robe, k), 0, 0.15f)); rect(x - 2 - step, y, x - 1 - step, y, shade(0x3A2A20, 0f)); rect(x + 1 + step, y, x + 2 + step, y, shade(0x3A2A20, 0f))
        rect(x - 2, y - 17, x + 2, y - 13, warm(0xA87850, k)); rect(x - 2, y - 18, x + 2, y - 17, warm(if (cap == 0) 0x302420 else cap, k))
    }

    // ---------- The street ----------

    private fun drawStreet() = keep(4, 0, w - 1, g + 1, h - 1) {
        // Worn flagstones, bigger towards us; the shops' light lies on them.
        var y = g + 1; var row = 0
        while (y < h) {
            val hgt = 4 + row; val wide = 16 + row * 4
            for (yy in y until minOf(h, y + hgt)) for (x in 0 until w) {
                val q = x + (row % 2) * wide / 2; val c0 = if (rnd(q / wide + row * 41, 2060) < 0.5f) 0xA8947A else 0x9A866E
                var c = shade(if (yy == y || q % wide == 0) 0x6E5E4E else if (rnd(x + yy * 331, 2061) < 0.06f) 0x8A7862 else c0, 0f)
                val dl = 1f - abs(x - w * 0.18f) / (w * 0.30f); val dr = 1f - abs(x - w * 0.83f) / (w * 0.30f)
                val far = (maxOf(dl, dr, 0.12f) * (1f - (yy - g) / 90f)).coerceIn(0f, 1f); val near = ((yy - h * 0.80f) / (h * 0.20f)).coerceIn(0f, 1f) * 0.6f
                val pool = maxOf(far, near) * lamps
                if (pool > 0.02f) c = mix(c, 0xF0A858, pool * 0.42f)
                if (weather.wet && rnd(x / 7 + yy * 13, 2062) < 0.35f) c = mix(c, mix(skyHor, 0xFFC878, (pool * 1.6f).coerceAtMost(1f)), 0.26f)
                put(x, yy, c)
            }
            y += hgt; row++
        }
    }

    /** Lantern strings from house to house over the street. */
    private fun drawStrings() {
        val f = latestFx(FX_LAMPS); val party = f != null && t - f.start < 5
        for (n in 0..1) {
            val y0 = (h * (0.452f + n * 0.034f)).toInt(); val x0 = left - 26 + n * 12; val x1 = right + 24 - n * 8; val sag = 17 - n * 5
            for (x in x0..x1) { val u = (x - x0) / (x1 - x0).toDouble(); val y = y0 + (sin(u * PI) * sag + sin(t * 0.9 + n) * 0.7 * sin(u * PI)).roundToInt(); put(x, y, shade(0x3A2C28, 0.05f))
                if ((x - x0) % 17 == 8) { val k = (x - x0) / 17; val c = dye[Math.floorMod(k * 2 + n + (if (party) (t * 6).toInt() else 0), 6)]; val on = night > 0.2f || party; val sw = (sin(t * 1.4 + k) * 0.7).roundToInt(); val glass = if (on) mix(c, 0xFFF0B0, 0.4f) else shade(c, 0.05f)
                    put(x + sw, y + 1, shade(0xC89A48, 0f)); rect(x - 1 + sw, y + 2, x + 1 + sw, y + 2, shade(0xC89A48, 0f)); rect(x - 2 + sw, y + 3, x + 2 + sw, y + 6, glass); rect(x - 1 + sw, y + 7, x + 1 + sw, y + 7, shade(0xC89A48, 0f)); if (on) { put(x + sw, y + 4, 0xFFFFF0); disc(x + sw, y + 5, 11f, c, 0.15f * (if (party) 1f else night)) } } }
        }
    }

    private fun drawPeople() {
        if (!open) { val e = t % 70; if (e < 45) { val x = (-10 + e * 8.6).roundToInt(); man(x, g + 11, 0x6A7A5A, 0xF0ECE0, (t * 3).toInt() % 2); line(x + 5, g + 11, x + 8, g - 3, shade(0x8A6A48, 0f)); rect(x + 4, g + 9, x + 9, g + 11, shade(0xD8B860, 0f)) }; return } // the sweeper, before opening
        val crowd = if (weather.rain > 0.5f) 2 else if (hour in 17.0..24.0) 6 else 4
        for (k in 0 until crowd) {
            val span = 34.0 + k * 9; val q = t / span + k * 0.39; val n = floor(q).toInt(); val dir = if (rnd(n * 7 + k, 2070) < 0.5f) 1 else -1; val u = q - n
            val x = ((if (dir > 0) u else 1 - u) * (w + 60) - 30).roundToInt(); val y = g + 7 + k % 3 * 3; val step = (t * 4 + k).toInt() % 2; val r = rnd(n * 7 + k, 2071)
            when {
                r < 0.2f -> { man(x, y, 0xF0ECE0, 0xF4F0E4, step); rect(x - 13, y - 21, x + 13, y - 20, warm(0xB8905A, 0.5f)); for (q2 in -5..5) { rect(x + q2 * 2, y - 23 - (q2 and 1), x + q2 * 2 + 1, y - 22, warm(if (q2 % 2 == 0) 0xE8B870 else 0xD09A50, 0.5f)) } } // bread, on his head
                r < 0.5f -> { man(x, y, dye[Math.floorMod(n + k, 6)], dye[Math.floorMod(n + k + 2, 6)], step); rect(x + 4 * dir, y - 8, x + 4 * dir + 2, y - 4, warm(0xD8B060, 0.5f)) }
                r < 0.7f -> { man(x, y, 0x3E5A8A, 0, step); rect(x + 5 * dir - 3, y - 13, x + 5 * dir + 3, y - 13, warm(0xD8DCE0, 0.6f)); rect(x + 5 * dir - 2, y - 16, x + 5 * dir - 1, y - 14, warm(0xC8602A, 0.7f)); rect(x + 5 * dir + 1, y - 16, x + 5 * dir + 2, y - 14, warm(0xC8602A, 0.7f)) } // the tea boy
                else -> { man(x, y, 0x5A6A5A, 0, step); man(x + 9, y, 0xC87A8A, 0xE8D8E0, 1 - step) }
            }
        }
    }

    private fun drawCat() {
        // It owns the street: asleep by the wheel, or strolling through.
        val e = t % 95; val c = shade(0x3A3438, 0f); val pal = { ch: Char -> if (ch == 'E') 0xF0E060 else c }
        val x = if (e < 40) carLeft - 26 else if (e < 62) (carLeft - 26 - (e - 40) * 7).roundToInt() else (-20 + (e - 62) * (carLeft - 6) / 33.0).roundToInt(); val y = carFloor - 1
        if (e < 40) { rect(x, y - 4, x + 10, y, c); rect(x + 9, y - 7, x + 13, y - 3, c); put(x + 9, y - 8, c); put(x + 13, y - 8, c); line(x, y, x + 6, y + 1, c); val br = if (sin(t * 1.5) > 0) 1 else 0; rect(x + 2, y - 4 - br, x + 7, y - 4, c) } else sprite(Sprites.CAT, x, y - 8, pal, flip = e < 62)
        hit(FX_CAT, x - 2, y - 10, x + 14, y + 1); val f = latestFx(FX_CAT); if (f != null && t - f.start < 2) { bubble((x + 8).coerceAtLeast(22), y - 22, if (e < 40) "ZZZ" else "MY STREET"); spot("khancat") }
    }

    // ---------- The coffee house, right in front of us ----------

    private fun drawCoffeeHouse() {
        val y = h - 14
        table(74, y, 0); table(w - 78, y + 3, 1)
        patron(30, y, 0x3E6A8A, 0x302420, false); patron(118, y + 2, 0xB85A6A, 0xE8C8D0, false); patron(w - 34, y + 2, 0xE8E0CC, 0xF4F0E4, true)
        // The water pipe, bubbling.
        val sx = w - 116; val brass = warm(0xD8A048, 0.5f); disc(sx, y - 5, 7f, warm(0x3A7AA8, 0.5f)); disc(sx - 2, y - 7, 2f, warm(0x8AC0E0, 0.5f)); rect(sx - 1, y - 34, sx + 1, y - 11, brass); rect(sx - 3, y - 24, sx + 3, y - 23, brass); rect(sx - 4, y - 38, sx + 4, y - 35, warm(0xB06A40, 0.5f)); rect(sx - 2, y - 40, sx + 2, y - 39, mix(0x802010, 0xFFA040, (0.5 + 0.5 * sin(t * 2.1)).toFloat()))
        var px = sx + 2; for (k in 0..40) { val qx = sx + 2 + k; val qy = y - 14 - (sin(k / 40.0 * PI) * -7).roundToInt() - k / 5; line(px, qy, qx, qy, warm(0x9A3A3A, 0.5f)); px = qx }
        for (k in 0..5) { val p = (t * 0.22 + k / 6.0) % 1.0; disc((sx + 46 + sin(p * 6 + k) * 5 + p * 12).roundToInt(), (y - 34 - p * 46).roundToInt(), (1.5 + p * 5).toFloat(), 0xE8E8F0, (0.22 * (1 - p)).toFloat()) }
    }

    private fun table(x: Int, y: Int, n: Int) {
        val brass = warm(0xD8A048, 0.5f); rect(x - 1, y - 16, x + 1, y, warm(0x6A4630, 0.5f)); line(x - 10, y + 2, x, y - 10, warm(0x6A4630, 0.5f)); line(x + 10, y + 2, x, y - 10, warm(0x6A4630, 0.5f))
        for (q in 0..3) rect(x - 21 + q * 2, y - 20 + q, x + 21 - q * 2, y - 20 + q, if (q == 0) warm(0xF4CC78, 0.5f) else brass)
        // A blue enamel pot and little glasses with mint.
        rect(x - 5, y - 28, x + 3, y - 21, warm(0x3A6AB0, 0.5f)); rect(x - 3, y - 30, x + 1, y - 29, warm(0x3A6AB0, 0.5f)); put(x - 1, y - 31, warm(0xF4F0E4, 0.5f)); line(x + 4, y - 24, x + 7, y - 28, warm(0x3A6AB0, 0.5f))
        for (d in intArrayOf(-14, 12)) { rect(x + d, y - 26, x + d + 3, y - 21, warm(0xB8501E, 0.6f)); rect(x + d, y - 27, x + d + 3, y - 27, warm(0xE8E8E0, 0.5f)); put(x + d + 1, y - 28, warm(0x5AA848, 0.4f)); put(x + d + 2, y - 29, warm(0x5AA848, 0.4f)); for (k in 0..3) { val p = (t * 0.4 + k / 4.0 + d) % 1.0; blend((x + d + 1 + sin(p * 6 + k) * 1.5).roundToInt(), (y - 30 - p * 13).roundToInt(), 0xFFFFFF, (0.4 * (1 - p)).toFloat()) } }
        hit(FX_MINT, x - 22, y - 32, x + 22, y - 12); val f = latestFx(FX_MINT); if (f != null && t - f.start < 2.4 && (f.x < w / 2) == (n == 0)) { bubble(x, y - 46, if (n == 0) "TEA WITH MINT" else "SUGAR? THREE"); spot("mint") }
    }

    /** Somebody on a wicker chair, back to us, watching the street go by. */
    private fun patron(x: Int, y: Int, coat: Int, head: Int, cap: Boolean) {
        val c = warm(coat, 0.45f); val nod = if (musicPlaying && sin(t * PI * 1.9) > 0) 1 else 0
        rect(x - 9, y - 30, x + 9, y - 6, c); rect(x - 7, y - 32, x + 7, y - 31, c); rect(x + 6, y - 30, x + 9, y - 6, mix(c, 0, 0.14f)); rect(x - 5, y - 45 + nod, x + 5, y - 33, warm(if (cap) 0xA87850 else head, 0.45f)); rect(x - 4, y - 47 + nod, x + 4, y - 45 + nod, warm(head, 0.45f)); if (cap) rect(x - 5, y - 46 + nod, x + 5, y - 42 + nod, warm(head, 0.45f)); if (!cap) rect(x - 3, y - 35, x + 3, y - 33, warm(if (coat == 0xB85A6A) head else 0xA87850, 0.45f))
        val wick = warm(0xC89A5A, 0.45f); val dk = warm(0x8A6234, 0.45f); for (yy in y - 22..y - 2) for (xx in x - 11..x + 11) if (yy == y - 22 || abs(xx - x) >= 10 || (xx + yy) % 3 == 0 || Math.floorMod(xx - yy, 3) == 0) put(xx, yy, if ((xx + yy) % 2 == 0) wick else dk)
        rect(x - 10, y - 2, x - 9, y + 8, dk); rect(x + 9, y - 2, x + 10, y + 8, dk)
    }

    private companion object {
        const val FX_GATE = FX_OWN
        const val FX_SPICE = FX_OWN + 1
        const val FX_COPPER = FX_OWN + 2
        const val FX_LAMPS = FX_OWN + 3
        const val FX_TARBOOSH = FX_OWN + 4
        const val FX_CAT = FX_OWN + 5
        const val FX_MINT = FX_OWN + 6
    }
}
