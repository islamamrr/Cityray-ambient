package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Under the Red Sea. The Cityray has a periscope and a propeller and cruises over the coral;
 * the light from above follows the real sun, and at night the plankton glows.
 * Tap a creature to say hello, the sand for a bubble stream, the open water to scatter a shoal.
 */
class ReefWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.55f).toInt(), (h * 0.58f).toInt()) {

    override val carFloor get() = (h * 0.655f).toInt() - (sin(t * 0.9) * 2.4).roundToInt() - 4
    override fun isRoad(y: Float) = y > h * 0.56f && y < h * 0.68f
    override val castsShadow get() = false
    private val bed = (h * 0.655f).toInt()
    private val surface = (h * 0.055f).toInt()

    private var wTop = 0; private var wMid = 0; private var wLow = 0
    private fun sea(base: Int, far: Float): Int = mix(mul(base, light), wMid, far)
    private var light = 0xFFFFFF

    override fun drawWorld() {
        val day = 1f - night
        val storm = 1f - weather.grey * 0.4f
        wTop = mix(0x0A1E3C, mix(mul(0x3FB8D8, mix(tint, 0xFFFFFF, 0.5f)), 0x2C6E8E, 1f - storm), day)
        wMid = mix(0x07162F, mix(mul(0x1C7FB0, mix(tint, 0xFFFFFF, 0.6f)), 0x1E5878, 1f - storm), day)
        wLow = mix(0x050F24, 0x12527E, day)
        light = mix(0x3A5890, mix(0xBFE4F0, tint, 0.25f), day)
        drawWater()
        drawSurface()
        drawShafts()
        drawFar()
        drawBigVisitor()
        drawShoals()
        drawBed()
        drawReef(false)
        drawSandLife()
        drawTurtle()
        drawSub()
        drawReef(true)
        drawJellies()
        drawPlankton()
    }

    // ---------- Water ----------

    private val waterBuf = IntArray(w * h)
    private var waterKey = -1L

    private fun drawWater() {
        val key = (hour * 100).toLong() * 100 + weather.ordinal
        if (key != waterKey) { waterKey = key; paintWater() }
        System.arraycopy(waterBuf, 0, pixels, 0, waterBuf.size)
    }

    private fun paintWater() {
        val bands = 18
        for (y in 0 until h) {
            val f = (y / (h * 0.72f)).coerceIn(0f, 1f) * bands
            val i = f.toInt(); val fr = f - i
            fun band(k: Int): Int { val q = k / bands.toFloat(); return if (q < 0.5f) mix(wTop, wMid, q * 2) else mix(wMid, wLow, (q - 0.5f) * 2) }
            val a = band(i); val b = band(min(bands, i + 1))
            for (x in 0 until w) waterBuf[y * w + x] = (if (dith(x, y, fr)) b else a) or OPAQUE
        }
    }

    private fun drawSurface() {
        // Looking up at the waves from below, with the sun or the moon broken in them.
        val sky = mix(wTop, if (night > 0.5f) 0x6A86C0 else mix(skyHor, 0xFFFFFF, 0.5f), 0.55f)
        for (x in 0 until w) {
            val y0 = surface + (sin(x * 0.05 + t * 0.9) * 2 + sin(x * 0.13 - t * 1.3) * 1.3 + (if (weather.rain > 0) sin(x * 0.7 + t * 9) * weather.rain else 0.0)).roundToInt()
            for (y in 0..y0) put(x, y, mix(sky, wTop, (y0 - y) / 40f))
            put(x, y0, mix(sky, 0xFFFFFF, 0.5f)); if ((x + (t * 8).toInt()) % 11 < 5) put(x, y0 + 1, mix(sky, 0xFFFFFF, 0.25f))
        }
        val hr = if (night < 0.5f) (hour - sunrise) / (sunset - sunrise) else 0.5
        val sx = (w * (0.1 + 0.8 * hr.coerceIn(0.0, 1.0))).toInt()
        for (k in 0..70) { val yy = surface + 2 + (rnd(k, 800) * 12).toInt(); val spread = 26 + (yy - surface); val x = sx + ((rnd(k, 801) - 0.5f) * spread * 2 + sin(t * 1.7 + k) * 5).roundToInt(); blend(x, yy, if (night > 0.5f) 0xC8D8FF else 0xFFF8D8, 0.4f * (1 - rnd(k, 802) * 0.6f)); blend(x + 1, yy, 0xFFFFFF, 0.25f) }
        shaftX = sx
    }
    private var shaftX = 0

    private fun drawShafts() {
        val p = (if (night > 0.5f) 0.05f * night else 0.12f * (1 - night)) * (1f - cover * 0.6f)
        for (k in 0 until 6) {
            val a = (0.5 + 0.5 * sin(t * (0.21 + k * 0.05) + k * 1.9)).toFloat() * p
            if (a < 0.01f) continue
            val x0 = shaftX + (k - 2.5) * 20 + sin(t * 0.13 + k) * 8
            val lean = (k - 2.5) * 0.16 + 0.12
            for (y in surface + 3 until bed) {
                val f = (y - surface) / (bed - surface).toFloat()
                val hw = 4 + f * 13
                val cx = x0 + (y - surface) * lean
                for (x in (cx - hw).toInt()..(cx + hw).toInt()) if (dith(x, y, 0.75f)) blend(x, y, 0xE8FFF8, a * (1 - f * 0.7f))
            }
        }
    }

    // ---------- Far water: other divers, the wreck, a wall of coral ----------

    private fun drawFar() {
        val off = s * 1.1
        for (x in 0 until w) {
            val wx = x + off
            val y0 = (bed - 34 - sin(wx * 0.021) * 15 - sin(wx * 0.057 + 1) * 7 - (if ((wx / 9).toInt() % 3 == 0) 3 else 0)).toInt()
            val c = mix(wMid, wLow, 0.55f)
            for (y in y0 until bed) put(x, y, if (rnd((wx / 3).toInt() * 5 + (y / 3) * 131, 805) < 0.12f) mix(c, wTop, 0.12f) else c)
        }
        // The old cargo ship lying on the sand, once in a long while.
        val span = 2600.0
        val x = (w + 60 - (off * 1.0) % span).roundToInt()
        if (x > -190 && x < w + 20) {
            val c = mix(wMid, 0x0C2038, 0.55f); val l = mix(c, wTop, 0.25f)
            for (dx in 0..150) { val top = bed - 30 - dx / 7 + (if (dx < 16) (16 - dx) else 0); for (y in top until bed) put(x + dx, y, if (y == top) l else if (rnd(dx / 5 * 7 + y / 4, 806) < 0.10f) mix(c, 0x000000, 0.25f) else c) }
            rect(x + 104, bed - 66, x + 128, bed - 45, c); rect(x + 112, bed - 78, x + 118, bed - 66, c); for (k in 0..3) put(x + 107 + k * 5, bed - 59, mix(c, 0x000000, 0.5f))
            line(x + 44, bed - 36, x + 34, bed - 84, c); line(x + 34, bed - 84, x + 66, bed - 40, mix(c, wMid, 0.4f)); line(x + 45, bed - 36, x + 35, bed - 84, c)
            // The motorbike still on her deck.
            val bx = x + 70; val by = bed - 43
            disc(bx, by, 3f, l); disc(bx + 10, by - 1, 3f, l); disc(bx, by, 1.4f, c); disc(bx + 10, by - 1, 1.4f, c); line(bx, by, bx + 5, by - 5, l); line(bx + 5, by - 5, bx + 10, by - 1, l); line(bx + 8, by - 7, bx + 10, by - 1, l)
            spot("wreck")
        }
    }

    private fun fishBody(x: Int, y: Int, len: Int, tall: Int, col: Int, stripe: Int, tail: Int, flip: Boolean, seed: Int) {
        val dir = if (flip) -1 else 1
        for (k in 0..len) {
            val f = k / len.toDouble()
            val hh = (sin((f * 0.92 + 0.08) * PI) * tall / 2).roundToInt()
            for (dy in -hh..hh) put(x + dir * k, y + dy, if (stripe != 0 && (k == len / 3 || k == len * 2 / 3)) stripe else if (dy > 0) mix(col, 0x000000, 0.12f) else col)
        }
        val wag = if (sin(t * 9 + seed) > 0) 1 else 0
        for (k in 1..max(2, tall / 3)) for (dy in -k..k) put(x - dir * k, y + dy / 1 + (if (k > 1) wag else 0), tail)
        put(x + dir * (len - max(1, len / 5)), y - 1, 0x10141C)
    }

    private fun drawShoals() {
        for (n in 0..2) {
            val period = 46.0 + n * 13
            val slot = floor((t + n * 17) / period).toInt(); val e = (t + n * 17) - slot * period
            val left = rnd(slot, 810 + n) < 0.5f
            val y0 = surface + 60 + rnd(slot, 813 + n) * (bed - surface - 130)
            val kind = (rnd(slot, 816 + n) * 5).toInt()
            val scat = latestFx(FX_SCATTER)
            val count = intArrayOf(16, 7, 5, 9, 3)[kind]
            for (i in 0 until count) {
                val prog = (e * (8.5 + kind) + rnd(i, slot + 820) * 52)
                var x = if (left) w + 30 - prog else -30 + prog
                var y = y0 + (rnd(i, slot + 821) - 0.5f) * (if (kind == 0) 46 else 34) + sin(t * 1.3 + i) * 2
                if (scat != null && t - scat.start < 5) {
                    val dx = x - scat.x; val dy = y - scat.y; val d = sqrt(dx * dx + dy * dy).coerceAtLeast(1.0)
                    val push = 60 / (1 + d / 24) * sin(PI * ((t - scat.start) / 5).coerceIn(0.0, 1.0))
                    x += dx / d * push; y += dy / d * push
                }
                val px = x.roundToInt(); val py = y.roundToInt()
                if (px < -30 || px > w + 30) continue
                when (kind) {
                    0 -> { val c = sea(if (i % 5 == 0) 0xE060A8 else 0xFF9A4A, 0.12f); val dr = if (left) -1 else 1; rect(min(px, px + dr * 3), py, max(px, px + dr * 3), py + 1, c); put(px - dr, py + (if (sin(t * 9 + i) > 0) 1 else 0), c); put(px + dr * 3, py, 0x18202C) } // anthias
                    1 -> fishBody(px, py, 9, 9, sea(0xFFD640, 0.08f), sea(0xF0A020, 0.08f), sea(0xFFE890, 0.08f), left, i) // masked butterflyfish
                    2 -> fishBody(px, py, 12, 9, sea(0x3A78D8, 0.08f), sea(0x1A2A6A, 0.08f), sea(0xFFD640, 0.08f), left, i) // tang
                    3 -> { fishBody(px, py, 7, 6, sea(0xF0F0E8, 0.10f), sea(0x20242C, 0.1f), sea(0xF0F0E8, 0.10f), left, i) } // sergeant major
                    else -> fishBody(px, py, 17, 9, sea(0x38B8A0, 0.08f), sea(0xE070A0, 0.08f), sea(0x4AD0C0, 0.08f), left, i) // parrotfish
                }
            }
        }
    }

    /** Every few minutes something big and slow: a whale shark, a manta, dolphins or a dugong. */
    private fun drawBigVisitor() {
        val slot = floor(t / 150).toInt(); val e = t - slot * 150.0 - 20
        if (e < 0 || e > 60 || rnd(slot, 830) > 0.8f) return
        val left = rnd(slot, 831) < 0.5f; val dir = if (left) -1 else 1
        val x = (if (left) w + 90 - e * 9.5 else -90 + e * 9.5).roundToInt()
        val y = (surface + 80 + rnd(slot, 832) * 90 + sin(e * 0.4) * 8).roundToInt()
        when ((rnd(slot, 833) * 4).toInt()) {
            0 -> { // whale shark
                val c = sea(0x4A6A8A, 0.35f); val b = sea(0xC8DCE4, 0.35f)
                for (k in 0..84) { val f = k / 84.0; val hh = (10 * Math.pow(sin((0.10 + f * 0.86) * PI), 0.7)).roundToInt(); val yy = y + (sin(e * 1.4 - (1 - f) * 3) * 2.5 * (1 - f)).roundToInt(); for (dy in -hh..hh) put(x + dir * (k - 42), yy + dy, if (dy > hh / 2) b else if ((k + dy * 3) % 7 == 0 && (k % 5 == 0 || dy % 3 == 0)) b else c) }
                val ty = y + (sin(e * 1.4 - 3) * 2.5).roundToInt()
                for (k in 0..11) { put(x - dir * (43 + k), ty - k, c); put(x - dir * (42 + k), ty - k, c); if (k < 7) { put(x - dir * (43 + k), ty + k, c); put(x - dir * (42 + k), ty + k, c) } }
                for (k in 0..8) { rect(min(x - dir * (2 + k / 2), x + dir * 3), y - 9 - k, max(x - dir * (2 + k / 2), x + dir * 3 - dir * k), y - 9 - k, c); put(x + dir * (14 - k), y + 8 + k / 2, c); put(x + dir * (13 - k), y + 8 + k / 2, c) }
                put(x + dir * 36, y - 2, 0x101820); spot("whaleshark")
            }
            1 -> { // manta
                val c = sea(0x24344C, 0.3f); val b = sea(0x3A4C68, 0.3f); val flap = sin(e * 1.6)
                for (dx in -26..26) { val f = abs(dx) / 26.0; val yy = y + (flap * f * f * 13).roundToInt(); val th = ((1 - f) * 8).roundToInt(); for (dy in -th..th / 2) put(x + dx, yy + dy, if (dy == -th) b else c) }
                for (k in 0..20) put(x - dir * (3 + k), y + 5 + k / 5, c); put(x + dir * 5, y - 9, c); put(x + dir * 6, y - 10, c); put(x + dir * 9, y - 7, c); put(x + dir * 10, y - 8, c); spot("manta")
            }
            2 -> for (n in 0..2) { // dolphins
                val dx = x - dir * n * 34; val yy = y + (sin(e * 1.6 + n * 1.2) * 9).roundToInt() + n * 5
                val c = sea(0x7A94AC, 0.25f); val b = sea(0xD0DEE6, 0.25f)
                for (k in 0..26) { val hh = (4.5 * sin((0.06 + k / 26.0 * 0.88) * PI)).roundToInt(); val bend = (sin(e * 3 - k * 0.12 + n) * 1.6).roundToInt(); for (dy in -hh..hh) put(dx + dir * (k - 13), yy + dy + bend, if (dy > 1) b else c) }
                for (k in 0..4) { put(dx + dir * (14 + k / 2), yy + 1, c); put(dx - dir * k, yy - 5 - (4 - k) / 2, c); put(dx - dir * (14 + k / 2), yy + (if (k % 2 == 0) k / 2 else -k / 2), c) }
                put(dx + dir * 10, yy - 1, 0x101820); spot("dolphins")
            }
            else -> { // dugong
                val c = sea(0x9A8A7C, 0.25f); val d = sea(0x7E7066, 0.25f)
                for (k in 0..34) { val hh = (8 * Math.pow(sin((0.08 + k / 34.0 * 0.84) * PI), 0.8)).roundToInt(); for (dy in -hh..hh) put(x + dir * (k - 17), y + dy, if (dy > hh / 2) d else c) }
                val tl = (sin(e * 2) * 3).roundToInt(); for (k in 0..6) for (dy in -k / 2..k / 2) put(x - dir * (18 + k), y + dy + tl * k / 6, d)
                for (k in 0..5) put(x + dir * (8 - k), y + 7 + k / 2, d); rect(min(x + dir * 17, x + dir * 20), y - 1, max(x + dir * 17, x + dir * 20), y + 4, c); put(x + dir * 14, y - 3, 0x181818); spot("dugong")
            }
        }
        hits.add(Hit(FX_BIG, x - 40, y - 12, x + 40, y + 12))
        val hi = latestFx(FX_BIG); if (hi != null && t - hi.start < 3) sprite(Sprites.HEART, x + dir * 30, y - 20 - ((t - hi.start) * 5).toInt(), { 0xFF7A98 })
    }

    // ---------- The bottom ----------

    private fun drawBed() {
        val off = floor(s * V_BED).toInt()
        val sand = mul(0xF0D8A0, light); val d = mul(0xE2C890, light); val l = mul(0xFAE8B8, light)
        val glint = (1 - night) * (1 - cover * 0.6f) * 0.22f
        for (y in bed - 7 until h) {
            val f = 0.12f + (y - bed + 7) / (h - bed + 7f) * 0.5f
            val row = intArrayOf(mix(sand, wLow, f), mix(l, wLow, f), mix(d, wLow, f))
            val lit = IntArray(3) { mix(row[it], 0xFFFFFF, glint) }
            val near = y < bed + 1
            for (x in 0 until w) {
                val wx = x + off
                if (near && y < bed - 5 + ((fsin(wx * 0.045 + 100) + fsin(wx * 0.021 + 102)) * 2).toInt()) continue
                val k = ripple[(y - bed + 7) * TILE + (wx and TILE - 1)].toInt()
                // Nets of light from the waves above, in blocks of two pixels.
                val b = (wx shr 1) - (off shr 1)
                if (glint > 0.03f && y and 1 == 0 && (x == 0 || wx and 1 == 0)) nets[b] = fsin(wx * 0.11 + y * 0.16 + t * 0.9) + fsin(wx * 0.07 + (h - y) * 0.21 + t * 0.7)
                put(x, y, if (glint > 0.03f && nets[b] > 1.74f) lit[k] else row[k])
            }
        }
    }
    private val nets = FloatArray(w / 2 + 2)

    /** Sand ripples: 0 sand, 1 crest, 2 trough. The pattern repeats every [TILE] pixels along the bed. */
    private val ripple = ByteArray(TILE * (h - bed + 7)).also { a ->
        val turn = 2 * PI / TILE
        for (y in 0 until h - bed + 7) for (x in 0 until TILE) {
            val r = sin(15 * kotlin.math.ln(1 + y / 14.0) + sin(x * turn * 7) * 1.4 + sin(x * turn * 3 + y * 0.01) * 1.3)
            a[y * TILE + x] = if (r > 0.8) 1 else if (r < -0.8) 2 else 0
        }
    }

    private fun drawReef(front: Boolean) {
        val v = if (front) 24.0 else V_BED
        val off = s * v
        val cell = if (front) 58 else 25
        val base = if (front) (h * 0.735f).toInt() else bed - 2
        val far = if (front) 0f else 0.16f
        for (c in floor((off - 60) / cell).toInt()..floor((off + w + 60) / cell).toInt()) {
            val r = rnd(c, if (front) 841 else 840)
            if (r > (if (front) 0.75f else 0.85f)) continue
            val x = (c * cell - off + rnd(c, 842) * 12).roundToInt(); val size = (if (front) 1.9 else 1.25) * (0.75 + rnd(c, 843) * 0.6)
            val y = base + (if (front) (rnd(c, 844) * 150).toInt() else 0)
            val sway = sin(t * 0.8 + c)
            when ((rnd(c, 845) * 6).toInt()) {
                0 -> { // branching coral
                    val col = sea(intArrayOf(0xF0607A, 0xF08AC0, 0xF0A850)[Math.floorMod(c, 3)], far); val hi = mix(col, 0xFFFFFF, 0.3f)
                    for (b in -3..3) { val len = ((13 - abs(b) * 1.5) * size).toInt(); for (k in 0..len) { val px = x + (b * k * 0.28).roundToInt(); put(px, y - k, if (k > len - 2) hi else col); put(px + 1, y - k, col); if (k == len / 2) { put(px + 2, y - k - 1, col); put(px + 3, y - k - 2, hi) } } }
                }
                1 -> { // brain coral
                    val col = sea(0xC8B060, far); val dk = mix(col, 0x3A2A10, 0.35f); val rr = (9 * size).toInt()
                    for (dy in 0..rr) { val hw = sqrt((rr * rr - dy * dy).toDouble()).toInt(); for (dx in -hw..hw) put(x + dx, y - dy * 3 / 4, if (sin(dx * 0.9 + sin(dy * 0.9) * 2) > 0.35) dk else col) }
                }
                2 -> { // sea fan
                    val col = sea(0xA060D0, far); val rr = (15 * size).toInt()
                    for (a in -7..7) { val th = a * 0.17 + sway * 0.05; for (k in 0..rr - abs(a) / 2) if (k % 3 != 2 || a % 2 == 0) put(x + (sin(th) * k).roundToInt(), y - (cos(th) * k).roundToInt(), if (k % 4 == 0) mix(col, 0xFFFFFF, 0.25f) else col) }
                }
                3 -> { // table coral
                    val col = sea(0x5AB0A0, far); val dk = mix(col, 0x000000, 0.3f); val hw = (15 * size).toInt(); val hh = (10 * size).toInt()
                    rect(x - 2, y - hh, x + 2, y, dk); for (dx in -hw..hw) { val dy = abs(dx) / 9; put(x + dx, y - hh - 2 + dy, mix(col, 0xFFFFFF, 0.25f)); put(x + dx, y - hh - 1 + dy, col); if (abs(dx) < hw - 3) put(x + dx, y - hh + dy, dk) }
                }
                4 -> { // an anemone and its clownfish
                    val col = sea(0xE8C0A0, far); val tip = sea(0xF070A8, far)
                    for (a in -6..6) { val len = 8 - abs(a) / 3; for (k in 0..len) { val px = x + a + (sin(t * 1.4 + a * 0.5 + k * 0.25) * k * 0.28).roundToInt(); put(px, y - k, if (k == len) tip else col) } }
                    val fx0 = x + (sin(t * 0.9 + c) * 7).roundToInt(); val fy = y - 11 + (sin(t * 1.7 + c) * 2).roundToInt(); val fl = cos(t * 0.9 + c) < 0
                    fishBody(fx0, fy, 7, 5, sea(0xFF7A28, far * 0.5f), sea(0xFFFFFF, far * 0.5f), sea(0xFF7A28, far * 0.5f), fl, c); spot("clownfish")
                }
                else -> { // tube sponges
                    val col = sea(0xF0C840, far)
                    for (k in 0..3) { val hh = ((9 + rnd(c * 4 + k, 846) * 9) * size).toInt(); rect(x + k * 5, y - hh, x + k * 5 + 3, y, if (k % 2 == 0) col else mix(col, 0x000000, 0.15f)); rect(x + k * 5 + 1, y - hh, x + k * 5 + 2, y - hh, mix(col, 0x000000, 0.55f)) }
                }
            }
        }
    }

    /** Things on the sand: garden eels, a crab, a treasure chest, an old amphora, a blue-spotted ray. */
    private fun drawSandLife() {
        val off = s * V_BED; val cell = 210
        for (c in floor((off - 60) / cell).toInt()..floor((off + w + 60) / cell).toInt()) {
            val x = (c * cell - off).roundToInt() + 100; val y = bed + 5
            when ((rnd(c, 850) * 6).toInt()) {
                0 -> for (k in 0..6) { val near = abs(x + k * 6 - carLeft - 30) < 46; val len = if (near) 2 else 7 + (k * 5) % 4; for (j in 0..len) put(x + k * 6 + (sin(t * 1.2 + k + j * 0.4) * j * 0.22).roundToInt(), y - j, sea(if (j % 3 == 0) 0x5A6070 else 0xD8D8C8, 0.1f)); if (!near) spot("eels") }
                1 -> { val cx = x + (sin(t * 0.5 + c) * 14).roundToInt(); val col = sea(0xE85A3A, 0.05f); rect(cx - 3, y - 3, cx + 3, y - 1, col); val cl = (t * 3).toInt() % 2; put(cx - 5, y - 4 - cl, col); put(cx - 4, y - 3, col); put(cx + 5, y - 5 + cl, col); put(cx + 4, y - 3, col); for (k in -1..1) { put(cx + k * 3 - 1, y, col); put(cx + k * 3 + 1, y + (if ((t * 8).toInt() % 2 == 0) 0 else 1), col) }; put(cx - 1, y - 5, 0x101010); put(cx + 1, y - 5, 0x101010) }
                2 -> { // the chest breathes open
                    val open = (t % 9) < 2.4; val wood = sea(0x8A5228, 0.05f); val gold = sea(0xFFD050, 0f)
                    rect(x, y - 7, x + 15, y, wood); rect(x, y - 4, x + 15, y - 4, gold); rect(x + 7, y - 5, x + 8, y - 3, gold)
                    if (open) { rect(x, y - 13, x + 15, y - 11, mix(wood, 0x000000, 0.2f)); rect(x + 1, y - 9, x + 14, y - 8, gold); for (k in 0..4) { val ph = ((t % 9) / 2.4 + k * 0.18) % 1.0; put(x + 3 + k * 2, y - 12 - (ph * 46).toInt(), mix(wTop, 0xFFFFFF, 0.6f)) }; spot("treasure") } else rect(x, y - 10, x + 15, y - 8, wood)
                }
                3 -> { val clay = sea(0xC87A4A, 0.05f); for (k in 0..14) { val hh = (4.5 * sin((0.15 + k / 14.0 * 0.8) * PI)).roundToInt(); for (dy in -hh..hh) put(x + k, y - 3 + dy + k / 6, if (k % 5 == 0) mix(clay, 0x000000, 0.2f) else clay) }; put(x + 16, y - 3, clay); put(x + 17, y - 3, clay) }
                4 -> { val rx = x + (sin(t * 0.3 + c) * 30).roundToInt(); val col = sea(0xC8A860, 0.05f); for (dx in -8..8) { val hh = ((1 - abs(dx) / 9.0) * 4).roundToInt(); val fl = (sin(t * 4 + abs(dx) * 0.4) * abs(dx) / 8.0).roundToInt(); for (dy in -hh..hh) put(rx + dx, y + dy + fl, if ((dx * 3 + dy * 5) % 7 == 0) sea(0x3A90F0, 0f) else col) }; val dr = if (cos(t * 0.3 + c) > 0) -1 else 1; for (k in 0..12) put(rx + dr * (8 + k), y + (sin(t * 3 + k * 0.4)).roundToInt(), col); spot("ray") }
                else -> { val oc = sea(0xD8604A, 0.05f); val cx = x; disc(cx, y - 7, 4.2f, oc); put(cx - 2, y - 8, 0xFFFFFF); put(cx + 2, y - 8, 0xFFFFFF); put(cx - 2, y - 7, 0x101010); put(cx + 2, y - 7, 0x101010); for (a in 0..5) for (k in 0..7) put(cx - 5 + a * 2 + ((a - 2.5) * k * 0.35 + sin(t * 2 + a + k * 0.6) * k * 0.18).roundToInt(), y - 4 + k * 3 / 4, oc); spot("octopus") }
            }
        }
    }

    private fun drawTurtle() {
        val span = 97.0; val slot = floor(t / span).toInt(); val e = t - slot * span
        if (e > 44 || rnd(slot, 860) > 0.75f) return
        val x = (w + 24 - e * 10).roundToInt(); val y = (h * 0.47 + rnd(slot, 861) * 40 + sin(e * 0.7) * 6).roundToInt()
        val shell = sea(0x7A8A3A, 0.05f); val dk = sea(0x4E5E28, 0.05f); val skin = sea(0xB8C078, 0.05f)
        for (dx in -11..11) { val hh = sqrt(121.0 - dx * dx) * 0.55; for (dy in -hh.toInt()..2) put(x + dx, y + dy, if ((dx + 22) % 7 == 0 || dy == -3) dk else shell); put(x + dx, y + 3, skin) }
        rect(x - 17, y - 3, x - 12, y + 1, skin); put(x - 16, y - 2, 0x101010)
        val f = sin(e * 2.2)
        for (k in 0..11) for (q in 0..2) put(x - 5 + k / 2 + q, y + 3 + (k * (0.55 + f * 0.65)).roundToInt(), if (k % 3 == 0) dk else skin)
        for (k in 0..5) { put(x + 10 + k, y + 2 + (k * (0.3 - f * 0.4)).roundToInt(), skin); put(x + 10 + k, y + 3 + (k * (0.3 - f * 0.4)).roundToInt(), skin) }
        spot("turtle"); hits.add(Hit(FX_TURTLE, x - 17, y - 8, x + 14, y + 8))
        val hi = latestFx(FX_TURTLE); if (hi != null && t - hi.start < 3) bubble(x - 8, y - 20, "HELLO")
    }

    // ---------- Your submarine ----------

    private fun drawSub() {
        val left = carLeft; val top = carBaseTop
        // Periscope, looking around.
        val pc = sea(0xF0C040, 0f); val pd = mix(pc, 0x000000, 0.3f)
        for (k in 0..13) { put(left + 30, top - k, pc); put(left + 31, top - k, pd) }
        val look = sin(t * 0.35) > -0.3; rect(if (look) left + 30 else left + 26, top - 16, if (look) left + 35 else left + 31, top - 14, pc); put(if (look) left + 36 else left + 25, top - 15, 0x9AE8FF)
        // Light ahead at night.
        if ((lowBeam ?: (night > 0.35f)) || highBeam) for (dx in 1..100) for (dy in -(3 + dx / 5)..(3 + dx / 5)) blend(left + 65 + dx, top + 8 + dy, 0xE8FFE0, 0.24f * (1 - dx / 100f))
        drawCar()
        // Tanks under the sills, and the propeller.
        val spin = (t * (4 + 14 * pace)).toInt() % 3
        rect(left - 3, top + 9, left + 3, top + 11, pd)
        for (dy in -5..5) if (abs(dy) <= intArrayOf(5, 3, 1)[spin]) put(left - 4, top + 10 + dy, pc).also { put(left - 5, top + 10 + dy, mix(pc, 0xFFFFFF, 0.4f)) }
        val n = 9
        for (k in 0 until n) {
            val ph = (t * 0.45 * (0.5 + pace * 0.5) + k / n.toDouble()) % 1.0
            val bx = left - 6 - ph * 32 * (0.3 + pace) + sin(ph * 8 + k) * 2; val by = top + 9 - ph * ph * 70 + rnd(k, 870) * 5
            ring(bx.roundToInt(), by.roundToInt(), if (k % 3 == 0) 2 else 1, (0.7 * (1 - ph)).toFloat())
        }
        if (horn || t - hornAt < 1.2) for (k in 0..2) { val r = ((t - hornAt) * 40 + k * 9).toInt(); for (a in -5..5) blend(left + 66 + (cos(a * 0.12) * r).roundToInt(), top + 8 + (sin(a * 0.12) * r).roundToInt(), 0xFFFFFF, 0.5f) }
    }

    private fun ring(x: Int, y: Int, r: Int, a: Float) {
        if (r <= 1) { blend(x, y, 0xE8FFFF, a); return }
        for (dy in -r..r) for (dx in -r..r) { val d = dx * dx + dy * dy; if (d in (r * r - r)..(r * r + 1)) blend(x + dx, y + dy, 0xE8FFFF, a) }
        blend(x - 1, y - 1, 0xFFFFFF, a)
    }

    // ---------- Night ----------

    private fun drawJellies() {
        val a = ((night - 0.4f) / 0.6f).coerceIn(0f, 1f)
        if (a <= 0f) return
        for (k in 0 until 5) {
            val x = (w * rnd(k, 880) + sin(t * 0.11 + k * 2) * 26).roundToInt(); val y = (surface + 50 + rnd(k, 881) * (bed - surface - 110) + sin(t * 0.23 + k) * 22).roundToInt()
            val col = intArrayOf(0x80E0FF, 0xE090FF, 0xFFA0C8)[k % 3]; val pulse = sin(t * 1.8 + k)
            val hw = 6 + (if (pulse > 0) 1 else 0)
            for (dy in 0..5) { val q = (hw * sqrt(1 - (5 - dy) * (5 - dy) / 30.0)).toInt(); for (dx in -q..q) blend(x + dx, y - 5 + dy, col, a * (if (abs(dx) == q || dy == 0) 0.7f else 0.35f)) }
            for (q in -2..2) for (j in 1..11) blend(x + q * 2 + (sin(t * 1.6 + j * 0.5 + q + k) * 1.4).roundToInt(), y + j, col, a * 0.45f * (1 - j / 13f))
            for (dy in -11..11) for (dx in -11..11) if (dx * dx + dy * dy < 121) blend(x + dx, y - 2 + dy, col, a * 0.05f)
        }
        spot("jellyfish")
    }

    private fun drawPlankton() {
        for (k in 0 until 46) {
            val x = Math.floorMod((rnd(k, 890) * w - s * 9 * (0.4 + rnd(k, 891)) + sin(t * 0.3 + k) * 6).toInt(), w); val y = surface + 10 + ((rnd(k, 892) * (h - surface) - t * 1.4 * rnd(k, 893)) % (h - surface - 10) + (h - surface - 10)).toInt() % (h - surface - 10)
            if (night > 0.5f && k % 2 == 0) blend(x, y, 0x70FFE0, (0.35 + 0.35 * sin(t * 1.4 + k)).toFloat() * night) else blend(x, y, 0xE8FFFF, 0.16f)
        }
    }

    override fun drawFx() {
        for (f in fx) {
            val e = t - f.start
            if (f.kind == FX_STREAM && e < 6) for (k in 0 until 12) { val a = e - k * 0.16; if (a > 0) { val y = f.y - a * (34 + k * 2); if (y > surface + 2) ring((f.x + sin(a * 4 + k) * 3 - e * 2).roundToInt(), y.roundToInt(), if (k % 4 == 0) 3 else if (k % 2 == 0) 2 else 1, 0.75f) } }
        }
        super.drawFx()
    }

    override fun tap(x: Float, y: Float) {
        if (hits.any { x >= it.x0 && x <= it.x1 && y >= it.y0 && y <= it.y1 } || onCar(x, y)) { tapShared(x, y); return }
        if (y > bed - 8) addFx(FX_STREAM, x.toDouble(), y.toDouble()) else { addFx(FX_SCATTER, x.toDouble(), y.toDouble()); addFx(FX_STREAM, x.toDouble(), y.toDouble()) }
    }

    private companion object {
        const val V_BED = 14.0
        const val TILE = 1024
        const val FX_STREAM = FX_OWN
        const val FX_SCATTER = FX_OWN + 1
        const val FX_BIG = FX_OWN + 2
        const val FX_TURTLE = FX_OWN + 3
    }
}
