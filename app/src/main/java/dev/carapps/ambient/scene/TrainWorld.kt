package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Your car rides a flat wagon through the Delta: villages with their pigeon towers, the canal and
 * its water wheel, buffalo, rice in summer and clover in winter, tuktuks waiting at the crossing.
 * Every couple of minutes the train calls at a town.
 */
class TrainWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.52f).toInt(), (h * 0.545f).toInt()) {

    override val moves get() = false
    override val castsShadow get() = false
    private val rail = (h * 0.678f).toInt()
    private val deck = rail - 14
    override val carLeft get() = (w * 0.30f).toInt()
    override val carFloor get() = deck + 2 + jolt
    override fun isRoad(y: Float) = false

    // ---------- The timetable ----------

    /** Pixels travelled, and the speed now. */
    private var run = -1.0
    private var speed = CRUISE
    private var leaveAt = -1.0
    private val towns = arrayOf("BENHA", "TANTA", "KAFR EL ZAYAT", "DAMANHUR", "MAHALLA", "MANSOURA", "ZAGAZIG", "SHIBIN EL KOM", "DESOUK", "KAFR EL SHEIKH")
    private val halted get() = leaveAt > t
    private val jolt get() = if (speed > 12 && (run / 60).toInt() != ((run - 2.5) / 60).toInt()) 1 else 0

    private fun travel() {
        if (run < 0) run = (t * CRUISE) % (LEG * towns.size)
        if (leaveAt - t > 30) leaveAt = -1.0
        if (halted) { speed = 0.0; return }
        val to = LEG - run % LEG                       // how far to the next platform
        val top = if (to < 260) max(5.0, CRUISE * sqrt(to / 260)) else CRUISE
        speed = if (speed > top) top else min(top, speed + 7 * dt)
        val before = floor(run / LEG); run += speed * dt
        if (floor(run / LEG) > before) { run = (before + 1) * LEG; leaveAt = t + 11; speed = 0.0 }
        if (run > 1e7) run %= LEG * towns.size
    }

    override fun drawWorld() {
        travel()
        drawSky()
        drawFar()
        drawVillages()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, rail - 40, 0.6f)
        drawCanal()
        drawRoadside()
        drawFields()
        drawStation(behind = true)
        drawTrack()
        drawCrossingFar()
        drawTrain()
        drawCar()
        drawStation(behind = false)
        drawNear()
        drawWeather()
        drawLightning()
    }

    /** Runs [body] for every cell of a layer that is on screen: the cell's number and its left edge. */
    private inline fun cells(rate: Double, wide: Int, margin: Int, body: (Int, Int) -> Unit) {
        val v = run * rate
        for (c in floor((v - margin) / wide).toInt()..floor((v + w + margin) / wide).toInt()) body(c, (c * wide - v).roundToInt())
    }

    // ---------- Far away ----------

    private fun drawFar() {
        val v = run * 0.06; val base = shade(0x5E8A52, 0.62f); val lit = shade(0x86A868, 0.6f)
        for (x in 0 until w) { val q = x + v; val top = horizon - 3 - (3 * fsin(q * 0.05) + 3 * fsin(q * 0.13 + 1) + 2 * fsin(q * 0.31)).toInt(); for (y in top..horizon + 34) put(x, y, if (y == top) lit else base) }
        cells(0.06, 46, 40) { c, x -> if (rnd(c, 2100) < 0.6f) drawPalm(x, horizon, 15 + (rnd(c, 2101) * 7).toInt(), 0.55f, c, 0.6) }
        // Pylons marching across the fields to Cairo.
        cells(0.10, 120, 30) { _, x -> val k = shade(0x707880, 0.5f); for (y in 0..40) { val hw = y / 9; put(x - hw, horizon - 40 + y, k); put(x + hw, horizon - 40 + y, k) }; for (q in intArrayOf(5, 12)) rect(x - 7, horizon - 40 + q, x + 7, horizon - 40 + q, k); for (dx in 0..119 step 1) { val sag = (sin(dx / 120.0 * PI) * 8).toInt(); if (dx % 2 == 0) blend(x + dx, horizon - 28 + sag, k, 0.6f) } }
    }

    /** Red-brick villages: each cell of the layer is one house, tower, mosque or grove. */
    private fun drawVillages() {
        val g = horizon + 19; val hz = 0.30f
        for (y in horizon + 8..g + 6) for (x in 0 until w) put(x, y, shade(if (rnd((x + (run * 0.3).toInt()) / 5 + y * 77, 2110) < 0.3f) 0x6E9A50 else 0x628C48, 0.36f))
        cells(0.3, 38, 60) { c, x ->
            // Villages come in clusters, with open land between.
            val town = rnd(Math.floorDiv(c, 9), 2111) < 0.8f && Math.floorMod(c, 9) < 6; val r = rnd(c, 2112)
            if (!town) { if (r < 0.55f) drawPalm(x + 12, g, 24 + (r * 14).toInt(), 0.28f, c, 0.9); if (r > 0.75f) grove(x + 10, g, c); return@cells }
            when {
                Math.floorMod(c, 9) == 2 -> mosque(x + 16, g, c)
                Math.floorMod(c, 9) == 4 -> { dovecote(x + 6, g, c); dovecote(x + 23, g + 1, c + 1) }
                else -> house(x + 2, g + (r * 3).toInt(), 24 + (r * 10).toInt(), 20 + (rnd(c, 2113) * 22).toInt(), c, hz)
            }
        }
    }

    private fun house(x: Int, g: Int, bw: Int, bh: Int, seed: Int, hz: Float) {
        val brick = rnd(seed, 2120) < 0.65f; val a = shade(if (brick) 0xB4614A else intArrayOf(0xE8D8B0, 0x9CC0B8, 0xE4B8A0)[Math.floorMod(seed, 3)], hz); val b = shade(if (brick) 0x944C3A else 0xBCA888, hz); val slab = shade(0xB8B4A8, hz)
        for (y in g - bh..g) for (xx in x..x + bw) put(xx, y, if ((g - y) % 12 == 0 || brick && (xx == x || xx == x + bw || (xx - x) % 12 == 0)) slab else if (brick && (xx + y * 3) % 5 == 0) b else if (xx > x + bw - 5) b else a)
        for (fl in 0 until bh / 12) for (k in 0 until bw / 9) { val wx = x + 4 + k * 9; val wy = g - fl * 12 - 9; val lit = night > 0.3f && rnd(seed * 31 + fl * 7 + k, 2121) < 0.5f; rect(wx, wy, wx + 3, wy + 4, if (lit) mix(0xFFC870, 0, 0.05f) else shade(if (brick) 0x3E3A3C else 0x4A6A58, hz)); if (rnd(seed * 17 + fl * 5 + k, 2122) < 0.25f && fl > 0) for (q in 0..5) put(wx - 1 + q, wy + 6 + q % 2, shade(intArrayOf(0xE86A5A, 0xF0F0E8, 0x5A9AD0)[q % 3], hz)) }
        // Rods left standing for the floor the son will build one day.
        for (k in 0..2) rect(x + 1 + k * (bw - 2) / 2, g - bh - 5, x + 1 + k * (bw - 2) / 2, g - bh - 1, shade(0x7A6A60, hz))
        if (seed % 2 == 0) { disc(x + bw / 3, g - bh - 4, 3f, shade(0xD0D4D8, hz)); put(x + bw / 3 + 1, g - bh - 5, shade(0x707880, hz)) } else { for (k in 0..3) rect(x + bw / 2 + k, g - bh - 3 - (3 - k) / 2, x + bw / 2 + k, g - bh - 1, shade(0xC8A860, hz)) }
    }

    private fun mosque(x: Int, g: Int, seed: Int) {
        val a = shade(0xF0E8D4, 0.26f); val b = shade(0xCCC0A4, 0.28f); val gr = shade(0x3E9A6A, 0.24f)
        rect(x - 14, g - 17, x + 14, g, a); rect(x + 9, g - 17, x + 14, g, b); for (k in -14..14 step 3) put(x + k, g - 18, a); for (k in -1..1) { rect(x + k * 8 - 1, g - 12, x + k * 8 + 1, g - 5, if (night > 0.3f) 0xFFD890 else shade(0x4A5A60, 0.3f)); put(x + k * 8, g - 13, shade(0x4A5A60, 0.3f)) }
        for (dy in 0..7) { val hw = (7 * sqrt(1 - (dy / 8.0) * (dy / 8.0))).toInt(); rect(x - 4 - hw, g - 18 - dy, x - 4 + hw, g - 18 - dy, gr) }; rect(x - 4, g - 29, x - 4, g - 26, shade(0xD8B050, 0.2f))
        val m = x + 18; rect(m - 2, g - 44, m + 2, g, a); rect(m + 1, g - 44, m + 2, g, b); for (yy in intArrayOf(g - 30, g - 43)) { rect(m - 4, yy, m + 4, yy, b); rect(m - 4, yy - 2, m + 4, yy - 1, a) }; for (k in 0..7) rect(m - 2 + k / 3, g - 45 - k, m + 2 - k / 3, g - 45 - k, gr); put(m, g - 54, shade(0xD8B050, 0.2f))
        if (night > 0.3f) { for (yy in intArrayOf(g - 31, g - 44)) { rect(m - 4, yy, m + 4, yy, 0x90FFB8); disc(m, yy, 9f, 0x60F098, 0.16f * night) } }
    }

    /** A white mud cone full of holes; every village is proud of its pigeons. */
    private fun dovecote(x: Int, g: Int, seed: Int) {
        val hh = 34 + (rnd(seed, 2130) * 8).toInt(); val a = shade(0xF2E6CC, 0.2f); val b = shade(0xCDB998, 0.22f)
        for (k in 0..hh) { val hw = (6.5 * (1 - Math.pow(k / (hh + 3.0), 2.4))).roundToInt().coerceAtLeast(1); for (dx in -hw..hw) put(x + dx, g - k, if (k > 4 && k % 4 == 1 && Math.floorMod(dx + k / 4, 3) == 0) shade(0x5A4636, 0.2f) else if (dx > hw / 3) b else a); if (k > 8 && k % 8 == 0) { put(x - hw - 1, g - k, shade(0x7A5A3E, 0.2f)); put(x + hw + 1, g - k, shade(0x7A5A3E, 0.2f)) } }
        if (night > 0.5f) { hit(FX_DOVES, x - 7, g - hh, x + 7, g); val z = latestFx(FX_DOVES); if (z != null && t - z.start < 2 && abs(z.x - x) < 26) bubble(x.coerceIn(20, w - 20), g - hh - 12, "COO"); return }
        val f = latestFx(FX_DOVES); val out = f != null && t - f.start < 9 && abs(f.x - x) < 60
        for (k in 0..(if (out) 11 else 3)) { val q = t * (0.9 + 0.05 * k) + k * 0.55 + seed; val r = if (out) 16 + k * 2.4 else 12.0 + k; val px = (x + kotlin.math.cos(q) * r * 1.4).roundToInt(); val py = (g - hh - 4 + sin(q) * r * 0.4 - (if (out) min(1.0, t - f!!.start) * 12 else 0.0)).roundToInt(); val c = shade(0xFFFFFF, 0.05f); put(px, py, c); val up = if ((t * 7 + k).toInt() % 2 == 0) -1 else 1; put(px - 1, py + up, c); put(px + 1, py + up, c) }
        hit(FX_DOVES, x - 7, g - hh, x + 7, g); if (out && t - f!!.start < 3) spot("dovecote")
    }

    private fun grove(x: Int, g: Int, seed: Int) { for (k in 0..3) { val q = x + k * 6; val r = 5f + rnd(seed * 5 + k, 2131) * 3; disc(q, g - 7, r, shade(0x4A7A3E, 0.28f)); disc(q - 1, g - 9, r * 0.6f, shade(0x6A9A50, 0.28f)); rect(q, g - 3, q + 1, g, shade(0x6A4A34, 0.28f)) } }

    // ---------- The canal, the road beside it and the fields ----------

    private val canal = horizon + 26
    private val lane = horizon + 42        // the dirt road

    private fun drawCanal() {
        val v = (run * 0.5).toInt(); val base = mix(shade(0x4A8A8E, 0.1f), skyHor, 0.35f)
        for (y in canal..canal + 10) for (x in 0 until w) { val q = rnd((x + v + (sin(t * 0.8 + y) * 2).toInt()) / 9 + y * 43, 2140); put(x, y, if (y == canal) shade(0x4E6E3A, 0.12f) else if (q < 0.18f) mix(base, 0xFFFFFF, 0.22f) else if (q > 0.86f) mix(base, 0x20404A, 0.2f) else base) }
        cells(0.5, 13, 20) { c, x -> if (rnd(c, 2141) < 0.5f) { val hh = 4 + (rnd(c, 2142) * 6).toInt(); val sw = if (sin(t * 1.3 + c) > 0.4) 1 else 0; rect(x, canal - hh, x, canal + 1, shade(0x5E8A44, 0.12f)); put(x + 1 + sw, canal - hh, shade(0xC8B070, 0.12f)); put(x + 2, canal - hh / 2, shade(0x6E9A50, 0.12f)) } }
        cells(0.5, 330, 40) { c, x -> if (c % 2 == 0) waterWheel(x + 60, canal + 5) else { // buffalo up to their necks, which is how they like it
            for (k in 0..2) { val bx = x + 80 + k * 21; val by = canal + 6 + k % 2 * 2; val nod = if (sin(t * 0.9 + k * 2) > 0.7) 1 else 0; val bk = shade(0x3A3438, 0.06f); rect(bx, by - 3, bx + 9, by, bk); rect(bx + 10, by - 6 + nod, bx + 14, by - 2 + nod, bk); put(bx + 9, by - 7 + nod, shade(0x8A8078, 0.06f)); put(bx + 14, by - 7 + nod, shade(0x8A8078, 0.06f)); put(bx + 13, by - 4 + nod, 0xE8E0D0); blend(bx - 2, by + 1, 0xFFFFFF, 0.4f); blend(bx + 11, by + 1, 0xFFFFFF, 0.4f); if (k == 1 && night < 0.5f) { rect(bx + 3, by - 6, bx + 5, by - 4, 0xFCFCFC); put(bx + 6, by - 7, 0xFCFCFC); put(bx + 7, by - 7, 0xF0B040) } }
            hit(FX_BUFFALO, x + 78, canal - 6, x + 140, canal + 8); val f = latestFx(FX_BUFFALO); if (f != null && t - f.start < 2) { bubble((x + 110).coerceIn(20, w - 20), canal - 20, "MOOO"); spot("buffalo") } } }
    }

    private fun waterWheel(x: Int, y: Int) {
        val f = latestFx(FX_WHEEL); val fast = f != null && t - f.start < 5; val ang = t * (if (fast) 2.4 else 0.55); val wood = shade(0x7A5236, 0.08f); val dk = shade(0x523624, 0.08f); val r = 14
        rect(x - 1, y - 12, x + 1, y + 2, dk)
        for (k in 0..47) { val a = k * PI / 24; put(x + (kotlin.math.cos(a) * r).roundToInt(), y - 11 + (sin(a) * r).roundToInt(), wood); put(x + (kotlin.math.cos(a) * (r - 1)).roundToInt(), y - 11 + (sin(a) * (r - 1)).roundToInt(), dk) }
        for (k in 0..5) { val a = ang + k * PI / 3; line(x, y - 11, x + (kotlin.math.cos(a) * r).roundToInt(), y - 11 + (sin(a) * r).roundToInt(), wood); val px = x + (kotlin.math.cos(a) * (r + 1)).roundToInt(); val py = y - 11 + (sin(a) * (r + 1)).roundToInt(); rect(px - 1, py - 1, px + 1, py + 1, shade(0xB0643C, 0.08f)); if (py < y - 16) for (d in 1..4) if ((t * 9 + d + k).toInt() % 3 == 0) blend(px, py + d * 3, 0xD0F0FF, 0.7f) }
        hit(FX_WHEEL, x - r, y - 26, x + r, y + 2); if (f != null && t - f.start < 2.2) { bubble(x.coerceIn(26, w - 26), y - 42, "CREEEAK"); spot("waterwheel") }
    }

    private fun drawRoadside() {
        val v = (run * 0.62).toInt()
        for (y in canal + 11..lane + 5) for (x in 0 until w) put(x, y, if (y < lane - 1) shade(if (rnd((x + v) / 3 + y * 61, 2150) < 0.35f) 0x7AA04E else 0x6A9244, 0.1f) else if (y == lane - 1) shade(0x9A8460, 0.1f) else shade(if (rnd((x + v) / 2 + y * 67, 2151) < 0.2f) 0xB0966C else 0xC2A87C, 0.1f))
        // Three things use this road, and all of them think they can beat the train.
        val slot = floor(t / 36).toInt(); val e = t - slot * 36.0; val kind = (rnd(slot, 2152) * 4).toInt(); val mad = latestFx(FX_RACE); val push = if (mad != null) (t - mad.start).coerceAtMost(6.0) * 14 else 0.0
        val x = (-50 + e * (w + 100) / 34.0 + (if (mad != null && mad.start > slot * 36.0) push else 0.0)).roundToInt(); if (e > 35 || x > w + 40) return
        val body = shade(intArrayOf(0xF0B828, 0xF4F0E8, 0x9A6A44, 0x3A70B0)[kind], 0.05f)
        when (kind) {
            0 -> { sprite(Sprites.TUKTUK, x, lane - 7, { ch -> when (ch) { 'K' -> 0x20202A; 'B' -> body; 'b' -> shade(0xC88A18, 0.05f); 'G' -> mix(0x304050, skyHor, 0.3f); 'O' -> 0x18181E; 'L' -> 0xFFF0C0; else -> 0 } }); rect(x + 6, lane - 4, x + 8, lane - 2, shade(0x3A5A8A, 0f)); rect(x + 6, lane - 6, x + 8, lane - 5, shade(0xA87850, 0f)) }
            1, 3 -> sprite(Sprites.MICROBUS, x, lane - 10, { ch -> when (ch) { 'K' -> 0x20202A; 'B' -> body; 'b' -> mix(body, 0, 0.2f); 'S' -> shade(if (kind == 1) 0x3A7AC0 else 0xF4E8D0, 0.05f); 'G' -> if (night > 0.4f) 0xC8A060 else mix(0x304050, skyHor, 0.3f); 'O' -> 0x18181E; 'T' -> 0xE03030; 'L' -> 0xFFF0C0; else -> 0 } })
            else -> { val st = (t * 5).toInt() % 2; sprite(Sprites.DONKEY_CART, x, lane - 9, { ch -> when (ch) { 'A' -> shade(0x8A8078, 0.05f); 'P' -> shade(0xE8E0CC, 0.05f); 'K' -> shade(0x5A3E2A, 0.05f); 'B' -> shade(0x6AA048, 0.05f); 'O' -> 0x201C1C; else -> 0 } }, flip = true); if (st == 0) put(x + 26, lane + 3, shade(0xC2A87C, 0.1f)) }
        }
        if (night > 0.35f && kind != 2) for (d in 1..26) for (yy in -d / 8..d / 6) blend(x + (if (kind == 0) 17 else 38) + d, lane - 1 + yy, 0xFFE8B0, 0.22f * (1 - d / 27f))
        hit(FX_RACE, x, lane - 11, x + 36, lane + 5); if (mad != null && t - mad.start < 2.4) { bubble((x + 16).coerceIn(30, w - 30), lane - 24, if (kind == 2) "NO HURRY" else "YALLA!"); spot("race") }
        if (kind != 2) for (k in 0..3) { val p = (t * 1.2 + k / 4.0) % 1.0; disc((x - 2 - p * 16).roundToInt(), (lane + 2 - p * 5).roundToInt(), (1 + p * 3).toFloat(), shade(0xD8C49C, 0.1f), (0.3 * (1 - p)).toFloat()) }
    }

    /** What the land grows depends on the month: rice, cotton or clover, or fresh brown furrows. */
    private fun drawFields() {
        val y0 = lane + 6; val y1 = rail - 7; val v = run * 0.8
        val crop = when (month) { in 6..9 -> 0; 10 -> 1; 11 -> 3; else -> 2 }
        for (y in y0..y1) { val z = (y - y0) / (y1 - y0 + 1f); for (x in 0 until w) { val q = x + v; val field = floor((q + (y - y0) * 0.9) / 170).toInt(); val kind = if (rnd(field, 2160) < 0.7f) crop else (crop + 2) % 4; val u = floor(q + (y - y0) * 0.9).toInt()
            val edge = Math.floorMod(u, 170) < 3
            val c = if (edge) 0x9A7E54 else when (kind) { 0 -> if (y % 4 == 0) 0x9AD0C0 else if ((u + y) % 3 == 0) 0x86C84A else 0x6AB03E; 1 -> if (rnd(u + y * 91, 2161) < 0.14f) 0xFCFCF4 else if (y % 5 == 0) 0x6A5236 else 0x4E7E38; 2 -> if (rnd(u / 2 + y * 91, 2162) < 0.25f) 0x7EC04A else if (rnd(u + y * 13, 2163) < 0.02f) 0xF4F0FF else 0x5EA23E; else -> if (y % 4 < 2) 0x7A5638 else 0x8E6844 }
            put(x, y, shade(c, 0.08f * (1 - z))) } }
        cells(0.8, 210, 40) { c, x ->
            val y = y0 + 9
            if (night < 0.5f && weather.rain < 0.5f) when (Math.floorMod(c, 3)) {
                0 -> grove(x + 40, y + 2, c)
                1 -> { // egrets follow the farmer
                    val bend = sin(t * 1.1 + c) > 0; val fx0 = x + 60; val rb = shade(0x7A9AC0, 0f); if (bend) { rect(fx0, y - 6, fx0 + 7, y - 3, rb); rect(fx0 + 7, y - 4, fx0 + 9, y - 2, shade(0x9A6A48, 0f)); rect(fx0, y - 3, fx0 + 2, y + 2, rb) } else { rect(fx0, y - 11, fx0 + 4, y + 2, rb); rect(fx0 + 1, y - 15, fx0 + 3, y - 12, shade(0x9A6A48, 0f)); rect(fx0, y - 16, fx0 + 4, y - 15, shade(0xF4F0E4, 0f)) }
                    for (k in 0..4) { val ex = fx0 + 16 + k * 8 + (rnd(c * 5 + k, 2165) * 4).toInt(); val ey = y - 1 + k % 3 * 2; val pk = sin(t * 1.8 + k * 1.9) > 0.5; rect(ex, ey - 4, ex + 3, ey - 2, 0xFCFCFA); put(ex + 1, ey, 0x504840); put(ex + 1, ey - 1, 0x504840); if (pk) { put(ex + 4, ey - 2, 0xFCFCFA); put(ex + 5, ey - 1, 0xF0B040) } else { rect(ex + 4, ey - 7, ex + 4, ey - 4, 0xFCFCFA); put(ex + 5, ey - 7, 0xF0B040) } } }
                else -> { // a scarecrow in somebody's old football shirt
                    val sx = x + 90; rect(sx, y - 16, sx, y + 2, shade(0x7A5A3A, 0f)); rect(sx - 7, y - 12, sx + 7, y - 12, shade(0x7A5A3A, 0f)); rect(sx - 4, y - 12, sx + 4, y - 5, shade(0xD0302A, 0f)); rect(sx - 1, y - 11, sx + 1, y - 7, shade(0xF8F4EC, 0f)); disc(sx, y - 15, 2.6f, shade(0xE0C080, 0f)); rect(sx - 4, y - 18, sx + 4, y - 18, shade(0xC89A4A, 0f)); rect(sx - 2, y - 20, sx + 2, y - 19, shade(0xC89A4A, 0f)) }
            }
            if (rnd(c, 2166) < 0.6f) drawPalm(x + 150, y + 4, 52 + (rnd(c, 2167) * 14).toInt(), 0.04f, c, 1.3)
        }
        // Telegraph poles beside the line, with bee-eaters on the wires in spring and autumn.
        cells(0.95, 150, 30) { c, x -> val p = shade(0x5E4836, 0f); rect(x, rail - 86, x + 1, rail - 8, p); rect(x - 7, rail - 82, x + 8, rail - 81, p); for (dx in intArrayOf(-6, 7)) { rect(x + dx, rail - 85, x + dx, rail - 83, shade(0xE8F0F0, 0f)); for (q in 0..149) blend(x + dx + q, rail - 85 + (sin(q / 150.0 * PI) * 9).toInt(), 0x303038, 0.55f) }; if (month in 3..5 || month in 9..11) for (k in 0..2) if (rnd(c * 3 + k, 2168) < 0.5f) { val q = 40 + k * 21; val by = rail - 87 + (sin(q / 150.0 * PI) * 9).toInt(); rect(x + 7 + q, by - 2, x + 8 + q, by, shade(0x3AA890, 0f)); put(x + 8 + q, by - 3, shade(0xE8A030, 0f)); put(x + 7 + q, by + 1, shade(0x3A70A0, 0f)) } }
    }

    // ---------- The railway ----------

    private fun drawTrack() {
        val v = run.toInt()
        for (y in rail - 6..rail + 11) for (x in 0 until w) { val q = rnd((x + v) * 3 + y * 101, 2170); put(x, y, shade(if (q < 0.25f) 0x6E6862 else if (q > 0.8f) 0x9E968C else 0x857E76, 0f)) }
        cells(1.0, 9, 10) { _, x -> rect(x, rail + 1, x + 4, rail + 4, shade(0x5E4634, 0f)); rect(x, rail + 4, x + 4, rail + 4, shade(0x46342A, 0f)) }
        rect(0, rail, w - 1, rail, shade(0xD0D4DA, 0f)); rect(0, rail + 1, w - 1, rail + 1, shade(0x6A5A50, 0f))
    }

    private fun wheels(x: Int) {
        val dk = 0x22222A; disc(x, rail - 5, 5.2f, dk); disc(x, rail - 5, 3.6f, shade(0x6A6E78, 0f)); val a = run / 5.2; for (k in 0..1) { val q = a + k * PI / 2; line(x - (kotlin.math.cos(q) * 3.4).roundToInt(), rail - 5 - (sin(q) * 3.4).roundToInt(), x + (kotlin.math.cos(q) * 3.4).roundToInt(), rail - 5 + (sin(q) * 3.4).roundToInt(), 0x3A3C46) }; put(x, rail - 5, shade(0xC0C4CC, 0f))
    }

    private fun drawTrain() {
        val j = jolt; val y = deck + j; val steel = shade(0x3E4452, 0f)
        // Our flat wagon, with chocks and chains, and a pot of basil someone left on it.
        val x0 = carLeft - 18; val x1 = carLeft + Sprites.CAR_W + 16
        rect(x0, y, x1, y + 2, shade(0x9A6E44, 0f)); for (x in x0..x1 step 7) rect(x, y, x, y + 2, shade(0x6E4C30, 0f)); rect(x0, y + 3, x1, y + 6, shade(0xB04A34, 0f)); rect(x0, y + 7, x1, y + 7, steel); TinyFont.draw(this, "FRAGILE", (x0 + x1) / 2 - 13, y + 3 - 1 + 1, shade(0xF4E4C0, 0f))
        for (x in intArrayOf(x0 + 9, x0 + 22, x1 - 22, x1 - 9)) wheels(x)
        for (x in intArrayOf(carLeft + 8, carLeft + 24, carLeft + 45, carLeft + 61)) { rect(x - 1, y - 2, x + 1, y - 1, shade(0xE8B030, 0f)) }
        rect(x0 + 3, y - 5, x0 + 8, y - 1, shade(0xB8643C, 0f)); disc(x0 + 5, y - 8, 3.8f, shade(0x4A9A3E, 0f)); put(x0 + 4, y - 9, shade(0x7AC05A, 0f)); put(x0 + 7, y - 8, shade(0x7AC05A, 0f))
        rect(x1 + 1, y + 4, x1 + 6, y + 5, steel); rect(x0 - 7, y + 4, x0 - 1, y + 5, steel)
        // The last carriage before us, full of people going home.
        val cx1 = x0 - 7; val cx0 = cx1 - 150; val red = shade(0xA83A30, 0f); val cream = shade(0xF2E6C8, 0f); val gl = if (night > 0.3f) mix(0xFFD890, 0x203040, 0.12f) else mix(shade(0x4A6478, 0f), skyHor, 0.35f)
        for (yy in y - 34..y + 6) rect(cx0, yy, cx1, yy, if (yy < y - 31) shade(0x8A909C, 0f) else if (yy < y - 10) cream else if (yy < y - 8) shade(0xE0B040, 0f) else red); rect(cx0, y - 35, cx1 - 2, y - 35, shade(0xB0B6C0, 0f))
        for (k in 0..8) { val wx = cx1 - 14 - k * 16; if (wx < -14) break; if (k == 0) { rect(wx + 1, y - 27, wx + 9, y + 4, red); rect(wx + 3, y - 25, wx + 7, y - 14, gl) } else { rect(wx, y - 26, wx + 11, y - 14, shade(0x6A5A4A, 0f)); rect(wx + 1, y - 25, wx + 10, y - 15, gl); if (rnd(k + floor(run / LEG).toInt() * 13, 2180) < 0.65f) { val top = shade(intArrayOf(0x3A6A9A, 0xB85A6A, 0x5A8A4A, 0xE0A040)[k % 4], 0f); rect(wx + 3, y - 18, wx + 8, y - 15, top); rect(wx + 4, y - 22, wx + 7, y - 19, shade(0xA87850, 0f)); rect(wx + 4, y - 23, wx + 7, y - 22, shade(if (k % 2 == 0) 0x302420 else 0xE8D8E0, 0f)) } } }
        for (x in intArrayOf(cx1 - 14, cx1 - 28)) wheels(x)
        // And the engine in front, blue and cream with a brass number.
        val lx = x1 + 7; val blue = shade(0x2A5A9A, 0f); val hi = shade(0x3E74B8, 0f); val lw = 176
        rect(lx, y - 26, lx + lw, y + 6, blue); rect(lx, y - 27, lx + lw, y - 26, hi); rect(lx, y - 10, lx + lw, y - 7, cream); rect(lx, y + 5, lx + lw, y + 7, steel)
        rect(lx + 2, y - 40, lx + 34, y - 26, blue); rect(lx, y - 42, lx + 36, y - 40, hi); for (k in 0..1) { rect(lx + 6 + k * 14, y - 37, lx + 15 + k * 14, y - 29, shade(0xE8D8B0, 0f)); rect(lx + 7 + k * 14, y - 36, lx + 14 + k * 14, y - 30, gl) }
        val dx = lx + 8; rect(dx + 1, y - 33, dx + 5, y - 30, shade(0x3A5A8A, 0f)); rect(dx + 2, y - 36, dx + 4, y - 34, shade(0xA87850, 0f)); rect(dx + 1, y - 37, dx + 5, y - 36, shade(0x2A3A5A, 0f))
        for (k in 0..7) { val gx = lx + 44 + k * 14; for (q in 0..3) rect(gx, y - 23 + q * 3, gx + 9, y - 23 + q * 3, mix(blue, 0, 0.35f)) }
        TinyFont.draw(this, "2027", lx + 12, y - 5, shade(0xF0C860, 0f)); TinyFont.draw(this, "EGYPT", lx + 40, y - 5, shade(0xF0C860, 0f))
        rect(lx + 60, y - 32, lx + 68, y - 27, steel); for (x in intArrayOf(lx + 12, lx + 27, lx + 42, lx + 110, lx + 125)) wheels(x)
        val f = latestFx(FX_WHISTLE); val e = if (f == null) 99.0 else t - f.start; val puff = if (e < 4) 9 else 5
        for (k in 0 until puff) { val p = (t * 0.5 + k / puff.toDouble()) % 1.0; disc((lx + 64 - p * (6 + speed * 1.5)).roundToInt(), (y - 34 - p * 30).roundToInt(), (2 + p * 7).toFloat(), shade(if (e < 4) 0x9098A0 else 0x707680, 0.2f), (0.38 * (1 - p)).toFloat()) }
        hit(FX_WHISTLE, lx, y - 42, w, y + 8); if (e < 2.4) { bubble(min(w - 34, lx + 40), y - 62, "TOOOT TOOOT"); spot("whistle") }
    }

    // ---------- Towns ----------

    /** The town whose platform is nearest, and how far its middle is from the car. */
    private fun drawStation(behind: Boolean) {
        val n = Math.round(run / LEG).toInt(); val x = (w / 2 + n * LEG - run).roundToInt(); if (abs(x - w / 2) > w / 2 + 230) return
        val name = towns[Math.floorMod(n, towns.size)]
        if (behind) {
            val g = rail - 7; val a = shade(0xEAD9B0, 0f); val b = shade(0xC8B084, 0f)
            // An old brick station house, a clock and a name board over the roofs of the train.
            rect(x - 150, g - 62, x + 150, g, a); rect(x - 150, g - 64, x + 150, g - 62, shade(0xA84A38, 0f)); for (k in 0..2) rect(x - 150, g - 60 + k, x + 150, g - 60 + k, if (k == 1) b else a)
            rect(x - 34, g - 84, x + 34, g - 64, a); for (k in 0..11) rect(x - 38 + k * 3, g - 85 - k, x + 38 - k * 3, g - 85 - k, shade(if (k % 3 == 0) 0x8A3A2C else 0xB04E3A, 0f))
            for (k in 0..8) { val wx = x - 136 + k * 33; if (abs(wx + 5 - x) < 40) continue; for (q in 0..15) rect(wx + max(0, 3 - q), g - 54 + q, wx + 10 - max(0, 3 - q), g - 54 + q, if (night > 0.25f) 0xFFD084 else shade(0x4A6A70, 0f)) }
            disc(x, g - 78, 5.4f, shade(0x4A3A30, 0f)); disc(x, g - 78, 4.3f, if (night > 0.25f) 0xFFF4D0 else shade(0xF8F4E8, 0f)); val hh = (hour % 12) / 12 * 2 * PI - PI / 2; val mm = (hour % 1) * 2 * PI - PI / 2; line(x, g - 78, x + (kotlin.math.cos(hh) * 2).roundToInt(), g - 78 + (sin(hh) * 2).roundToInt(), 0x202028); line(x, g - 78, x + (kotlin.math.cos(mm) * 3.4).roundToInt(), g - 78 + (sin(mm) * 3.4).roundToInt(), 0x202028)
            val tw = TinyFont.width(name); rect(x - tw / 2 - 5, g - 70 + 1, x + tw / 2 + 5, g - 60, shade(0x2E5A8A, 0f)); rect(x - tw / 2 - 4, g - 68, x + tw / 2 + 4, g - 61, shade(0x3A6EA4, 0f)); TinyFont.draw(this, name, x - tw / 2, g - 67, 0xFFFFFF)
        } else {
            // The near platform, and those who will catch the next one instead.
            val p = rail + 6; for (y in p..p + 17) for (xx in max(0, x - 190)..min(w - 1, x + 190)) put(xx, y, if (y < p + 2) shade(0xF0D050, 0f) else if (y < p + 5) shade(0xC8C0B0, 0f) else shade(if ((xx - x) % 16 == 0 || (y - p) % 6 == 0) 0x8A8478 else 0xA39C8E, 0f))
            for (k in 0..6) { val px = x - 150 + k * 47 + (rnd(k + n * 9, 2190) * 14).toInt(); if (rnd(k + n * 9, 2191) < 0.25f) continue; val y = p + 11 + k % 2 * 3; val c = shade(intArrayOf(0x3E6AA0, 0xE8E0CC, 0xB85A72, 0x5A8A5A, 0xE0A040)[Math.floorMod(k + n, 5)], 0f); val wave = halted && sin(t * 5 + k) > 0
                rect(px - 2, y - 11, px + 2, y - 4, c); rect(px - 2, y - 3, px - 1, y, shade(0x303648, 0f)); rect(px + 1, y - 3, px + 2, y, shade(0x303648, 0f)); rect(px - 1, y - 15, px + 1, y - 12, shade(0xA87850, 0f)); rect(px - 1, y - 16, px + 1, y - 15, shade(if (k % 3 == 0) 0xE8D0D8 else 0x302420, 0f)); if (wave) rect(px + 3, y - 16, px + 3, y - 10, shade(0xA87850, 0f)); if (k % 3 == 1) { rect(px + 5, y - 5, px + 10, y, shade(0x8A5A3A, 0f)); rect(px + 6, y - 6, px + 9, y - 6, shade(0x5A3A24, 0f)) } }
            for (k in -1..1) { val lx = x + k * 96 + 20; rect(lx, p - 44, lx + 1, p + 10, shade(0x2E4A48, 0f)); rect(lx - 4, p - 46, lx + 5, p - 44, shade(0x2E4A48, 0f)); rect(lx - 2, p - 43, lx + 3, p - 42, if (night > 0.25f) 0xFFF0C0 else shade(0xF0F0E0, 0f)); if (night > 0.25f) for (q in 1..4) disc(lx, p - 41, q * 7f, 0xFFD890, 0.05f * night) }
            if (halted && leaveAt - t < 2.4) bubble((x + 60).coerceIn(30, w - 40), p - 22, "ALL ABOARD!"); if (halted) spot("station")
        }
    }

    /** A level crossing between towns: the gate is down and nobody is patient. */
    private fun drawCrossingFar() {
        val n = floor(run / LEG).toInt(); val x = (w / 2 + (n + 0.55) * LEG - run).roundToInt(); if (x < -90 || x > w + 90) return
        for (y in lane + 4..rail - 7) { val z = (y - lane) / 3; rect(x - 13 - z, y, x + 13 + z, y, shade(0x6A6A70, 0.03f)) }
    }

    private fun drawCrossingNear(pad: Int) {
        val n = floor(run / LEG).toInt(); val x = (w / 2 + (n + 0.55) * LEG - run).roundToInt(); if (x < -120 || x > w + 90) return
        for (y in rail + 1..pad) { val z = (y - rail) / 2; for (xx in x - 28 - z..x + 28 + z) if (y > rail + 4 || xx % 4 != 0) put(xx, y, shade(if (rnd(xx + y * 91, 2195) < 0.1f) 0x60606A else 0x6E6E76, 0f)) }
        rect(max(0, x - 30), rail, min(w - 1, x + 30), rail, shade(0xD0D4DA, 0f))
        for (k in 0..1) { val y = rail + 34 + k * 5; val vx = x - 46 + k * 34; val c = shade(if (k == 0) 0xF0B828 else 0x3A70B0, 0f)
            sprite(Sprites.TUKTUK, vx, y - 9, { ch -> when (ch) { 'K' -> 0x20202A; 'B' -> c; 'b' -> mix(c, 0, 0.2f); 'G' -> mix(0x304050, skyHor, 0.3f); 'O' -> 0x18181E; 'L' -> 0xFFF0C0; else -> 0 } }); rect(vx + 6, y - 6, vx + 8, y - 4, shade(0x5A3A5A, 0f)); rect(vx + 6, y - 8, vx + 8, y - 7, shade(0xA87850, 0f)) }
        val px = x + 38; for (dx in -72..0) rect(px + dx, rail + 15, px + dx, rail + 17, if ((dx + 72) / 7 % 2 == 0) shade(0xE03A30, 0f) else shade(0xF8F4EC, 0f)); rect(px, rail + 4, px + 2, rail + 28, shade(0x484C58, 0f))
        val on = (t * 2.4).toInt() % 2 == 0; for (d in 0..1) { val lit = (d == 0) == on; disc(px + 1, rail - 6 + d * 7, 2.8f, if (lit) 0xFF3020 else 0x501814); if (lit) disc(px + 1, rail - 6 + d * 7, 9f, 0xFF4030, 0.14f) }
        if (sin(t * 1.4) > 0.6) bubble((x - 36).coerceIn(12, w - 12), rail + 10, "BEEP")
    }

    /** Children on the bank who wave at every train. */
    private fun drawKids(y: Int) {
        if (night > 0.5f || weather.rain > 0.5f) return
        val f = latestFx(FX_KIDS); val wild = f != null && t - f.start < 4
        cells(1.1, 700, 40) { c, x -> for (k in 0..2) { val hop = if (wild) (abs(sin(t * 7 + k)) * 4).roundToInt() else 0; sprite(if ((t * 4 + k).toInt() % 2 == 0) Sprites.PERSON_WAVE else Sprites.PERSON, x + 300 + k * 9, y - 9 - hop - k % 2, { ch -> when (ch) { 'H' -> shade(0x2E2420, 0f); 'F' -> shade(0xA87850, 0f); 'S' -> shade(intArrayOf(0xE85A4A, 0xF0C040, 0x4A9AD0)[Math.floorMod(k + c, 3)], 0f); 'P' -> shade(0x3A4A6A, 0f); else -> 0 } }) }
            hit(FX_KIDS, x + 298, y - 12, x + 326, y + 2); if (wild && t - f!!.start < 2.4 && x + 312 in 0..w) { bubble((x + 312).coerceIn(30, w - 30), y - 26, "HELLO TRAIN!"); spot("wavers") } }
    }

    // ---------- Close to us ----------

    private fun drawNear() {
        // The bank slopes down to flooded paddies that hold the sky.
        val y0 = rail + 12; val pad = (h * 0.755f).toInt(); val v = (run * 1.25).toInt(); val station = Math.round(run / LEG).toInt() * LEG - run + w / 2
        for (y in y0 until pad) for (x in 0 until w) { if (y < rail + 24 && abs(x - station) <= 190) continue; put(x, y, shade(if (rnd((x + v) / 2 + y * 83, 2200) < 0.4f) 0x5E9240 else if (rnd(x + v + y * 47, 2201) < 0.03f) 0xF0D850 else 0x4E8036, 0f)) }
        drawCrossingNear(pad); drawKids(pad - 5)
        for (y in pad until h) {
            val u = (y - pad) / (h - pad).toFloat(); val sky = mix(skyHor, skyTop, (u * 0.8f).coerceIn(0f, 1f)); val base = mix(shade(0x4A7A78, 0f), sky, 0.72f); val z = 1.25 + u * 0.9; val off = (run * z)
            for (x in 0 until w) { val q = (x + off); val rip = fsin(q * 0.06 + t * 1.2 + y * 0.7) > 0.965f; put(x, y, if (rip) mix(base, 0xFFFFFF, 0.2f) else base) }
        }
        // The moon and sun lie in the water too.
        val gx = if (night < 0.5f) sunX else moonX; if (gx > 0 && cover < 0.7f) for (y in pad + 4 until h step 2) { val hw = 2 + (rnd(y + (t * 3).toInt() * 7, 2202) * 8).toInt(); rect((gx - hw).roundToInt(), y, (gx + hw).roundToInt(), y, mix(get(gx.roundToInt(), y), if (night < 0.5f) 0xFFF0C8 else 0xE8ECFF, 0.45f)) }
        // Rows of young rice, passing faster the closer they are.
        for (row in 0..11) { val u = row / 11f; val y = pad + 6 + (u * (0.35f + 0.65f * u) * (h - pad - 8)).toInt(); val z = 1.25 + (y - pad) / (h - pad).toDouble() * 0.9; val wide = 7 + row; val off = run * z; val hh = 4 + row * 2 / 3
            for (c in floor(off / wide).toInt()..floor((off + w) / wide).toInt() + 1) { val x = (c * wide - off).roundToInt(); if (rnd(c / 40 + row * 7, 2203) < 0.12f) continue; val sw = if (sin(t * 1.6 + c * 0.35) > 0.3) 1 else 0; val g1 = shade(0x7AC048, 0f); val g2 = shade(0x4E8E36, 0f); rect(x, y - hh, x, y, g1); line(x - 1, y, x - 2 + sw, y - hh + 2, g2); line(x + 1, y, x + 3 + sw, y - hh + 1, g2); blend(x, y + 1, 0x204030, 0.4f); blend(x, y + 2, 0x204030, 0.25f) } }
        // A dyke across the paddies now and then, with somebody's bicycle.
        val f = floor(run * 1.25 / 620).toInt(); for (c in f..f + 1) { val x = (c * 620 + 300 - run * 1.25).roundToInt(); if (x in -60..w + 60) { sprite(Sprites.BICYCLE.copyOfRange(5, 11), x, pad - 5, { ch -> if (ch == 'O') 0x20202A else shade(0xB83A34, 0f) }) } }
        if (night > 0.6f && month in 4..10) for (k in 0..13) { val b = sin(t * 1.4 + k * 2.1); if (b > 0) { val x = (rnd(k, 2204) * w + sin(t * 0.5 + k) * 9).roundToInt(); val y = pad + 8 + (rnd(k, 2205) * (h - pad - 20)).toInt(); put(x, y, 0xD8FF80); disc(x, y, 4f, 0xC0F060, (0.18 * b).toFloat()) } }
    }

    private companion object {
        const val CRUISE = 30.0
        const val LEG = 3000.0
        const val FX_WHISTLE = FX_OWN
        const val FX_DOVES = FX_OWN + 1
        const val FX_WHEEL = FX_OWN + 2
        const val FX_BUFFALO = FX_OWN + 3
        const val FX_KIDS = FX_OWN + 4
        const val FX_RACE = FX_OWN + 5
    }
}
