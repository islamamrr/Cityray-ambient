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
 * From the driver's seat, the way the old arcade racers drew it: the road rushes towards you,
 * bends and climbs, and the dashboard shows the real speed. The wipers, indicators and
 * headlights are the car's own. Beads swing from the mirror and a duck rides on the dash.
 */
open class SeatWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.515f).toInt(), (h * 0.53f).toInt()) {

    /** One of the [RoadTripScene] landscapes, or -1 to change every ten minutes. */
    var land = -1

    private val hor = horizon
    private val dash = (h * 0.645f).toInt()
    override fun isRoad(y: Float) = y > hor && y < dash
    override fun onCar(x: Float, y: Float) = false

    /** Where we sit across the road: -1 the left edge, 0 the middle, 1 the right edge. */
    protected var lane = 0.425
    /** For a game: called before each frame is drawn. */
    protected open fun beforeDraw() {}

    private var z0 = 0.0        // how far we have driven, in road lengths
    private var bend = 0.0
    private var hill = 0.0
    private var sway = 0.0      // the beads, pushed by braking and bends
    private var swayV = 0.0
    private var lastPace = 1.0
    private var here = 0

    override fun focus() = w / 2 to (h * 0.52f).toInt()

    override fun drawWorld() {
        beforeDraw()
        here = if (land >= 0) land else ((rnd(floor(epoch / 600_000.0).toInt(), 1200) * RoadTripScene.LANDSCAPE_NAMES.size).toInt()).coerceAtMost(RoadTripScene.LANDSCAPE_NAMES.size - 1)
        z0 = dist / 30.0
        bend += ((sin(z0 * 0.021) + 0.6 * sin(z0 * 0.047 + 1)) - bend) * min(1.0, dt * 1.5)
        hill = sin(z0 * 0.03 + 2) * 5
        val push = (pace - lastPace) / max(dt, 0.01) * -0.9 + bend * pace * 0.55; lastPace = pace
        swayV += (-sway * 9 - swayV * 0.9 + push * 2 + (if (pace > 0.1) (rnd((t * 6).toInt(), 1201) - 0.5) * 1.6 else 0.0)) * dt; sway = (sway + swayV * dt).coerceIn(-1.2, 1.2)
        drawSky()
        drawFarLand()
        drawRoadAhead()
        drawRoadsideAhead()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, dash, 0.7f)
        drawBeams()
        drawGlassWeather()
        drawLightning()
        drawCabin()
    }

    // ---------- Outside ----------

    private val y0 get() = hor + hill.roundToInt()

    private fun groundColor(k: Int): Pair<Int, Int> = when (k) {
        RoadTripScene.DESERT -> 0xD8A868 to 0xCC9A5A
        RoadTripScene.WHITE_DESERT -> 0xE8E0CC to 0xDCD2BC
        RoadTripScene.CITY, RoadTripScene.OLD_CAIRO -> 0x9A9488 to 0x8E887C
        RoadTripScene.COAST, RoadTripScene.CANAL -> 0xE0C890 to 0xD4BA80
        RoadTripScene.HILLS -> 0x5E9A4A to 0x528C40
        else -> 0x6AA84A to 0x5E9A40
    }

    private fun drawFarLand() {
        val shift = z0 * 0.10 + bend * 6
        val by = y0
        fun ridge(amp: Double, f: Double, col: Int, seed: Int) { for (x in 0 until w) { val q = x + shift * 3; val top = by - (amp * (0.5 + 0.35 * sin(q * f + seed) + 0.25 * sin(q * f * 2.7))).toInt(); for (y in max(0, top)..by + 8) put(x, y, col) } }
        when (here) {
            RoadTripScene.DESERT -> {
                ridge(10.0, 0.02, shade(0xD0A070, 0.5f), 1)
                val px0 = Math.floorMod((210 - shift * 3).roundToInt() + 140, w + 280) - 140
                for ((dx, s2) in listOf(0 to 44, 46 to 34, 78 to 20)) for (k in 0..s2) for (q in -(s2 - k) * 5 / 4..(s2 - k) * 5 / 4) put(px0 + dx + q, by - k, shade(if (q > (s2 - k) / 5) 0xB08850 else 0xE8C080, 0.3f))
            }
            RoadTripScene.HILLS -> { ridge(46.0, 0.017, shade(0x7A8A96, 0.45f), 2); ridge(18.0, 0.03, shade(0x5A8A50, 0.25f), 4) }
            RoadTripScene.WHITE_DESERT -> { ridge(9.0, 0.02, shade(0xE0D4BC, 0.5f), 3); for (k in 0..3) { val x = Math.floorMod((k * 130 - shift * 3).roundToInt(), w + 80) - 40; drawChalkRock(x, by + 2, 16 + k * 5, k + 4, 0.35f) } }
            RoadTripScene.COAST, RoadTripScene.CANAL, RoadTripScene.NILE -> {
                // Water on the far side of the road.
                val sea = mix(shade(0x2E86B0, 0.15f), skyHor, 0.25f)
                for (y in by - 9..by + 8) for (x in 0 until w) put(x, y, if (rnd((x + shift * 3).toInt() / 4 + y * 91, (t * 1.5).toInt()) < 0.05f) mix(sea, 0xFFFFFF, 0.3f) else sea)
                if (here == RoadTripScene.NILE) ridge(12.0, 0.03, shade(0x5A8A50, 0.45f), 5)
                for (k in 0..2) { val x = Math.floorMod((k * 170 - shift * 3 + t * 1.5).roundToInt(), w + 60) - 30; if (here == RoadTripScene.CANAL && k == 0) { rect(x - 34, by - 8, x + 30, by - 2, shade(0x3A4454, 0.15f)); for (q in 0..11) rect(x - 32 + q * 5, by - 9 - (rnd(q, 1203) * 3).toInt() * 4, x - 29 + q * 5, by - 9, shade(intArrayOf(0xD8584A, 0x4A8AC0, 0xE0A040, 0x5AA070)[q and 3], 0.15f)); rect(x + 22, by - 24, x + 28, by - 9, shade(0xF0F0EC, 0.1f)) } else for (j in 0..11) for (q in 0..(11 - j) / 2) put(x + q, by - 4 - j, shade(0xFFFFFF, 0.1f)) }
            }
            RoadTripScene.DELTA -> { ridge(8.0, 0.04, shade(0x5A9048, 0.35f), 6); for (k in 0..4) { val x = Math.floorMod((k * 97 - shift * 3).roundToInt(), w + 60) - 30; drawPalm(x, by, 16, 0.3f, k, 0.7) } }
            else -> for (layer in 0..1) for (x in 0 until w) {
                val q = x + (shift * (3 + layer * 2)).toInt(); val c = Math.floorDiv(q, 17 + layer * 6); val top = by - 14 - (rnd(c, 1204 + layer) * (if (here == RoadTripScene.CITY) 48 - layer * 18 else 26 - layer * 8)).toInt(); val col = shade(if (here == RoadTripScene.CITY) 0x7A8494 else 0xB49878, 0.5f - layer * 0.22f)
                for (y in top..by + 8) put(x, y, if (night > 0.3f && q % 4 == 1 && (y - top) % 5 in 2..3 && rnd(c * 40 + (y - top) / 5 * 7 + Math.floorMod(q, 17 + layer * 6) / 4, 1206) < 0.35f) mix(col, 0xFFD890, 0.8f * night) else col)
                if (here == RoadTripScene.OLD_CAIRO && Math.floorMod(q, 128) in 60..63 && layer == 0) for (y in by - 62..by) put(x, y, shade(0xC0A888, 0.45f))
            }
        }
    }

    /** Depth of a screen row, and where the middle of the road is there. */
    private fun depth(y: Int) = 52.0 / (y - y0 + 0.6)
    // We drive on the right, so the middle of the road is to our left.
    private fun centre(z: Double) = w * 0.5 + bend * z * z * 0.20 - 235 * lane / z

    private fun drawRoadAhead() {
        val (g1, g2) = groundColor(here)
        val ga = shade(g1, 0.05f); val gb = shade(g2, 0.05f); val ra = shade(0x44454F, 0.03f); val rb = shade(0x3E3F49, 0.03f); val line = shade(0xF0E8D0, 0.02f); val yel = shade(0xE8C050, 0.02f)
        val kerbA = shade(0xD84A40, 0.03f); val kerbB = shade(0xF4F0E8, 0.03f); val town = here == RoadTripScene.CITY || here == RoadTripScene.OLD_CAIRO
        for (y in max(0, y0 + 1)..dash) {
            val z = depth(y); val zz = z * 3 + z0 * 1.0; val alt = floor(zz * 0.5).toInt() and 1 == 0
            val c = centre(z); val half = 235 / z; val far = ((z - 6) / 40).coerceIn(0.0, 0.6).toFloat()
            val road = mix(if (alt) ra else rb, hazeCol, far); val gnd = mix(if (alt) ga else gb, hazeCol, far); val wet = weather.wet
            for (x in 0 until w) {
                val d = (x - c) / half
                val a = abs(d)
                put(x, y, when {
                    a > 1.09 -> gnd
                    a > 1.0 -> if (town) (if (floor(zz * 1.4).toInt() and 1 == 0) kerbA else kerbB) else road
                    a in 0.93..0.965 -> mix(line, hazeCol, far)
                    a < 0.02 -> if (floor(zz * 0.8).toInt() and 1 == 0) mix(yel, hazeCol, far) else road
                    wet && dith(x, y, 0.35f) -> mix(road, skyHor, 0.35f)
                    else -> road
                })
            }
        }
    }

    /** Everything that stands beside the road or drives on it, far things first. */
    private fun drawRoadsideAhead() {
        val step = 7.0
        val first = floor(z0 / step).toInt()
        for (k in 11 downTo 0) {
            val id = first + k + 1; val z = (id * step - z0) / 3.0
            val zHigh = z + step / 6
            drawTraffic(if (k == 0) 0.0 else z - step / 6, if (k == 11) 99.0 else zHigh)
            if (z < 0.7) continue
            for (side in intArrayOf(-1, 1)) { val r = rnd(id * 2 + side, 1212); if (r < 0.62f) drawThingAt(z, side * (1.35 + rnd(id, 1213) * 0.9 * (if (r < 0.3f) 1.0 else 0.25)), id * 2 + side, r) }
        }
    }

    /** Draws the other cars whose distance is between [from] and [to]. */
    protected open fun drawTraffic(from: Double, to: Double) {
        // Traffic keeps its own pace: slot by slot, coming towards us or being caught up with.
        val slot = floor(t / 13).toInt(); val e = t - slot * 13.0
        val oz = 42.0 - e * (5.5 + pace * 4); val az = 11 + 7 * sin(t * 0.13)
        if (oz in from..to && rnd(slot, 1210) < 0.75f) drawCarAt(oz, -0.48, true, slot)
        if (az in from..to && rnd(slot / 3, 1211) < 0.6f && pace > 0.05) drawCarAt(az, 0.48, false, slot / 3)
    }

    private fun ground(z: Double) = y0 + 52.0 / z

    private fun drawThingAt(z: Double, side: Double, id: Int, r: Float) {
        val x = (centre(z) + side * 235 / z).roundToInt(); val y = ground(z).roundToInt(); val s2 = 1.0 / z
        if (x < -90 || x > w + 90 || y > dash + 60) return
        val far = ((z - 6) / 40).coerceIn(0.0, 0.5).toFloat()
        fun c(v: Int) = shade(v, far)
        when (here) {
            RoadTripScene.CITY, RoadTripScene.OLD_CAIRO -> if (r < 0.34f) {
                // A street lamp leaning over the road.
                val hh = (150 * s2).toInt(); val ww = max(1, (3 * s2).toInt()); rect(x, y - hh, x + ww - 1, y, c(0x5A5E68)); val dir = if (side > 0) -1 else 1
                val arm = (30 * s2).toInt(); rect(min(x, x + dir * arm), y - hh, max(x, x + dir * arm), y - hh + ww / 2, c(0x5A5E68))
                if (night > 0.3f) { val lx = x + dir * arm; val rr = (9 * s2).toFloat() + 1; disc(lx, y - hh + ww, rr, 0xFFE0A0, 0.9f); disc(lx, y - hh + ww, rr * 2.4f, 0xFFC870, 0.16f * night) }
            } else { val bw = (60 * s2).toInt(); val bh = ((90 + rnd(id, 1214) * 120) * s2).toInt(); val wl = c(if (here == RoadTripScene.CITY) intArrayOf(0xB0A090, 0x9AA0A8, 0xC0A078)[Math.floorMod(id, 3)] else 0xC8A47C); val bx = if (side > 0) x + (20 * s2).toInt() else x - (20 * s2).toInt() - bw; rect(bx, y - bh, bx + bw, y, wl); val g = max(2, (14 * s2).toInt()); for (yy in y - bh + g until y - g step g * 2) for (xx in bx + g / 2 until bx + bw - g / 2 step g + g / 2) rect(xx, yy, xx + g / 2, yy + g / 2, if (night > 0.3f && rnd(xx - bx + (yy - y) * 7, id) < 0.5f) 0xFFD890 else mix(wl, 0x203040, 0.45f)) }
            RoadTripScene.DESERT, RoadTripScene.WHITE_DESERT -> if (r < 0.2f) { if (here == RoadTripScene.WHITE_DESERT) drawChalkRock(x, y, (60 * s2).toInt().coerceAtMost(90), id, far) else { val rr = (12 * s2).toFloat(); disc(x, y - rr.toInt() / 2, rr, c(0x9A8A4A)) } }
                else if (r < 0.4f) { val ww = max(1, (3 * s2).toInt()); val hh = (120 * s2).toInt(); rect(x, y - hh, x + ww, y, c(0x6A5444)); rect(x - (16 * s2).toInt(), y - hh + ww * 3, x + (16 * s2).toInt(), y - hh + ww * 4, c(0x6A5444)) } else kmStone(x, y, s2, far)
            else -> if (r < 0.42f) { if (here == RoadTripScene.HILLS) { val hh = (90 * s2).toInt(); rect(x - (3 * s2).toInt(), y - hh / 5, x + (3 * s2).toInt(), y, c(0x5A4030)); for (k in 0..hh) { val hw = ((hh - k) * 0.30 + (k % max(2, hh / 4)) * 0.12).toInt(); rect(x - hw, y - hh / 6 - k, x + hw, y - hh / 6 - k, c(if (k % max(2, hh / 4) < 2) 0x2A5A3A else 0x3A7A4A)) } } else bigPalm(x, y, s2, far, id) }
                else { val rr = (15 * s2).toFloat(); disc(x, y - rr.toInt(), rr, c(0x3E7A3A)); disc(x - (rr / 3).toInt(), y - (rr * 1.3f).toInt(), rr * 0.6f, c(0x5A9A4A)) }
        }
    }

    private fun kmStone(x: Int, y: Int, s2: Double, far: Float) { val a = (7 * s2).toInt(); rect(x - a, y - a * 2, x + a, y, shade(0xF0ECE0, far)); rect(x - a, y - a * 2 - a / 2, x + a, y - a * 2, shade(0xD04838, far)) }

    private fun bigPalm(x: Int, y: Int, s2: Double, far: Float, id: Int) {
        val hh = (125 * s2).toInt(); val ww = max(1, (6 * s2).toInt()); val trunk = shade(0x7A5A40, far); val lit = shade(0x94704E, far); val lean = if (rnd(id, 1215) < 0.5f) 1 else -1
        for (k in 0..hh) { val q = x + lean * k * k / max(1, hh * 9); rect(q, y - k, q + ww, y - k, if (k / max(1, hh / 14) % 2 == 0) trunk else lit) }
        val tx = x + lean * hh / 9; val ty = y - hh; val len = 46 * s2
        for (f in -4..4) for (k in 0..len.toInt()) { val u = k / len; val px = tx + (sin(f * 0.42) * k * 1.0).roundToInt(); val py = ty + (-kotlin.math.cos(f * 0.42) * k * 0.55 + u * u * len * 0.85 + sin(t * 1.2 + f) * u * 1.5).roundToInt(); for (q in 0..max(1, (5 * s2 * (1 - u * 0.5)).toInt())) put(px, py + q, shade(if (q == 0) 0x6AAA4E else 0x3E7E3C, far)) }
    }

    protected fun drawCarAt(z: Double, lane: Double, towards: Boolean, id: Int) {
        if (z < 0.75) return
        val x = (centre(z) + lane * 235 / z).roundToInt(); val y = ground(z).roundToInt(); val s2 = 1.0 / z
        if (y > dash + 50) return
        val kind = (rnd(id, 1220) * 3).toInt(); val far = ((z - 6) / 40).coerceIn(0.0, 0.5).toFloat()
        val hw = ((if (kind == 1) 34 else 32) * s2).toInt(); val hh = ((if (kind == 1) 62 else 44) * s2).toInt()
        val col = shade(if (kind == 1) 0xF2F2EE else if (kind == 0) intArrayOf(0xB83A34, 0x2E5A9A, 0xE8E8E4, 0x3E7A4A)[Math.floorMod(id, 4)] else 0xF0C040, far)
        for (k in 0..hh) { val f = k / max(1, hh).toFloat(); val q = if (f > 0.55f && kind != 1) (hw * (1 - (f - 0.55f) * 0.55f)).toInt() else hw; for (dx in -q..q) put(x + dx, y - k, when { f < 0.12f -> shade(0x22222A, far); f in 0.58f..0.9f && abs(dx) < q * 0.86f -> mix(shade(0x30405A, far), skyHor, 0.25f); else -> col }) }
        if (kind == 1) rect(x - hw, y - (hh * 0.42).toInt(), x + hw, y - (hh * 0.36).toInt(), shade(0x3A78C0, far))
        val ly = y - (hh * 0.32).toInt(); val rr = max(0.8f, (5.5 * s2).toFloat())
        for (sd in intArrayOf(-1, 1)) { val lx = x + sd * (hw * 0.76).toInt(); if (towards) { disc(lx, ly, rr, if (night > 0.3f) 0xFFF8DC else shade(0xF4F0E0, far)); if (night > 0.3f) disc(lx, ly, rr * 3.2f, 0xFFF0C0, 0.16f) } else { disc(lx, ly, rr, if (night > 0.3f || brakeOn) 0xFF3A30 else shade(0xC83028, far)); if (night > 0.3f) disc(lx, ly, rr * 2.4f, 0xFF4030, 0.14f) } }
        for (dx in -hw..hw) blend(x + dx, y + 1, 0x000000, 0.4f)
    }

    private fun drawBeams() {
        val on = lowBeam ?: (night > 0.35f || weather.fog > 0f)
        if (!on && !highBeam) return
        val reach = if (highBeam) 14.0 else 7.0; val power = (if (highBeam) 0.30f else 0.22f) * max(night, 0.3f)
        for (y in y0 + 2..dash) { val z = depth(y); if (z > reach) continue; val c = centre(z) + 0.48 * 235 / z; val hw = 190 / z + 26; val f = (1 - z / reach).toFloat(); for (x in max(0, (c - hw).toInt())..min(w - 1, (c + hw).toInt())) blend(x, y, 0xFFE8B8, power * min(1f, f * 2f) * (1 - (abs(x - c) / hw).toFloat())) }
    }

    // ---------- The windscreen ----------

    private val drops = 120

    private fun drawGlassWeather() {
        if (weather.snow || weather.dust > 0f) drawWeather()
        if (!weather.wet && t - wipedAt > 3) return
        // Fat drops on the glass: they sit, shiver and run. The wipers clear an arc behind them.
        val ang = wiperAngle()
        for (k in 0 until (drops * max(0.35f, weather.rain)).toInt()) {
            val life = 5.0 + rnd(k, 1230) * 5; val n = floor((t + k * 1.7) / life).toInt(); val a = ((t + k * 1.7) / life) % 1.0
            val x = (rnd(k * 7 + n, 1231) * w).toInt(); val y = (rnd(k * 7 + n, 1232) * dash * 0.98 + (if (a > 0.6) (a - 0.6) * (a - 0.6) * 260 else 0.0)).toInt()
            if (y > dash - 2 || weather.rain == 0f) continue
            if (ang >= 0 && cleared(x, y, ang)) continue
            val r = 1 + (rnd(k * 7 + n, 1233) * 1.9).toInt()
            // Each drop is a tiny lens: the view upside down.
            for (dy in -r..r) for (dx in -r..r) if (dx * dx + dy * dy <= r * r + 1) { val src = get((x - dx * 6).coerceIn(0, w - 1), (y - dy * 9 - 12).coerceIn(0, dash - 1)); put(x + dx, y + dy, mix(src, 0xFFFFFF, if (dy < 0) 0.10f else 0.26f)) }
            blend(x - 1, y - r + 1, 0xFFFFFF, 0.7f)
            if (a > 0.6) for (j in 1..7) blend(x, y - r - j, 0xE8F0FF, 0.18f)
        }
        // Far rain, thin and fast.
        val c = mix(0xC0D0E4, skyHor, 0.3f)
        for (k in 0 until (weather.rain * 110).toInt()) { val yy = ((rnd(k, 1234) * dash + t * 260) % dash).toInt(); val xx = (rnd(k, 1235) * w + (rnd(k, 1235) - 0.5f) * yy * 0.4f).toInt(); for (j in 0..4) blend(xx, yy + j, c, 0.22f) }
    }

    private var wipedAt = -99.0
    private fun wiperAngle(): Double {
        val speed = if (wipers > 0) (if (wipers > 1) 1.1 else 0.7) else if (weather.wet) 0.38 else 0.0
        if (speed == 0.0) return -1.0
        wipedAt = t
        val q = (t * speed) % 1.0
        return if (q > 0.55 && wipers <= 1) 0.0 else sin(PI * (q / (if (wipers <= 1) 0.55 else 1.0)))
    }
    private val pivots = intArrayOf((w * 0.30f).toInt(), (w * 0.74f).toInt())
    private fun cleared(x: Int, y: Int, a: Double): Boolean = pivots.any { p -> val dx = x - p; val dy = dash + 6 - y; val r2 = dx * dx + dy * dy; r2 < 150 * 150 && kotlin.math.atan2(dy.toDouble(), -dx.toDouble()) < 0.12 + a * 2.5 && a > 0.03 }

    private fun drawCabin() {
        val a = wiperAngle()
        val rest = a < 0
        for (p in pivots) { val th = 0.12 + (if (rest) 0.0 else a * 2.5); val x1 = p - kotlin.math.cos(th) * 148; val y1 = dash + 6 - sin(th) * 148; for (o in 0..1) line(p, dash + 4 + o, x1.roundToInt(), y1.roundToInt() + o, 0x14141A) }
        val lit = mix(tint, 0xFFFFFF, 0.25f); val glow = night
        val top = mul(0x3A3C46, lit); val face = mul(0x2A2C36, lit); val soft = mul(0x4A4D58, lit); val trim = mul(0x8A8E98, lit)
        // Pillars and roof lining.
        for (y in 0 until dash + 4) { val k = 12 - y * 12 / dash + (if (y > dash - 40) (y - dash + 40) / 6 else 0); if (k > 0) { rect(0, y, k, y, face); put(k + 1, y, soft); rect(w - 1 - k, y, w - 1, y, face); put(w - 2 - k, y, soft) } }
        for (x in 0 until w) { val d = 5 + (x - w / 2) * (x - w / 2) / 5200; rect(x, 0, x, d, face); put(x, d + 1, soft) }
        // The dash, a long soft curve, stitched.
        for (x in 0 until w) { val y1 = dash + ((x - w * 0.5) * (x - w * 0.5) / 5400).toInt(); for (y in y1 until h) put(x, y, if (y == y1) soft else if (y < y1 + 9) top else if (y == y1 + 9) (if (x % 5 < 3) soft else top) else face) }
        // A strip of light along it, in the mood of the hour.
        val mood = if (musicPlaying) intArrayOf(0x5AC8FF, 0xC07AFF, 0xFF7AA8, 0xFFC060)[Math.floorMod((t / 4).toInt(), 4)] else 0x5AB8E8
        for (x in 8 until w - 8) blend(x, dash + 16 + ((x - w * 0.5) * (x - w * 0.5) / 5400).toInt(), mood, 0.25f + 0.6f * glow)
        drawCluster(top)
        drawDuckAndMirror(face, soft, trim)
        drawWheelRim()
        if (musicPlaying) for (k in 0..15) { val hh = (2 + 9 * abs(sin(t * (2 + k * 0.37) + k))).toInt(); for (j in 0 until hh step 2) { put(w - 78 + k * 4, dash + 33 - j, mood); put(w - 77 + k * 4, dash + 33 - j, mood) } }
    }

    private fun drawCluster(hood: Int) {
        // The hood over the instruments, with the real speed in it.
        val cx = (w * 0.30f).toInt(); val cy = dash + 4
        for (dy in 0..33) { val hw = (56 - max(0, 9 - dy) * max(0, 9 - dy) / 3); rect(cx - hw, cy - 13 + dy, cx + hw, cy - 13 + dy, if (dy < 2) mix(hood, 0xFFFFFF, 0.18f) else if (dy < 5 || abs(hw) < 1) hood else 0x0A0C14); if (dy >= 5) { rect(cx - hw, cy - 13 + dy, cx - hw + 2, cy - 13 + dy, hood); rect(cx + hw - 2, cy - 13 + dy, cx + hw, cy - 13 + dy, hood) } }
        val moving = !carSpeedKmh.isNaN()
        val sp = if (moving) carSpeedKmh.roundToInt().toString() else "P"
        val x = cx - (if (sp == "P") 8 else PixelFont.width(sp) * 2 / 2)
        if (sp == "P") { for ((r, l) in arrayOf("####.", "#...#", "#...#", "####.", "#....", "#....", "#....").withIndex()) for ((q, ch) in l.withIndex()) if (ch == '#') rect(x + q * 2 + 3, cy - 5 + r * 2, x + q * 2 + 4, cy - 4 + r * 2, 0xEAF6FF) }
        else { PixelFont.forEachPixel(sp) { q, r -> rect(x + q * 2, cy - 5 + r * 2, x + q * 2 + 1, cy - 4 + r * 2, 0xEAF6FF) }; TinyFont.draw(this, "KM/H", cx - 7, cy + 12, 0x7A92A8) }
        // Two arcs: speed on the left, the road's rhythm on the right.
        val f = if (moving) (carSpeedKmh / 160f).coerceIn(0f, 1f) else 0f
        for (k in 0..20) { val q = k / 20f; put(cx - 34 - (sin(q * PI) * 6).toInt(), cy + 13 - (q * 20).toInt(), if (q <= f) 0x5AE0FF else 0x26303C); put(cx - 35 - (sin(q * PI) * 6).toInt(), cy + 13 - (q * 20).toInt(), if (q <= f) 0x5AE0FF else 0x26303C); val g = (pace / 1.6).toFloat() * (0.8f + 0.2f * sin(t * 3).toFloat()); put(cx + 34 + (sin(q * PI) * 6).toInt(), cy + 13 - (q * 20).toInt(), if (q <= g) 0xFFB050 else 0x26303C); put(cx + 35 + (sin(q * PI) * 6).toInt(), cy + 13 - (q * 20).toInt(), if (q <= g) 0xFFB050 else 0x26303C) }
        val blink = (t * 2.6).toInt() % 2 == 0
        for (sd in intArrayOf(-1, 1)) { val on = (if (sd < 0) turnLeft else turnRight) && blink; for (k in 0..4) for (q in -(4 - k)..(4 - k)) if (abs(q) <= 4 - k) put(cx + sd * (18 + k), cy - 1 + q, if (on) 0x50F078 else 0x18241C) }
        if (highBeam) { for (k in 0..4) put(cx + 18 + k, cy + 10, 0x60A0FF); disc(cx + 25, cy + 10, 2f, 0x60A0FF) } else if (lowBeam == true) { for (k in 0..4) put(cx + 18 + k, cy + 10, 0x50E070); disc(cx + 25, cy + 10, 2f, 0x50E070) }
    }

    private fun drawDuckAndMirror(face: Int, soft: Int, trim: Int) {
        // The mirror, with a bit of the road behind in it.
        val mx = (w * 0.56f).toInt(); val my = 26
        rect(mx - 2, 6, mx + 2, my, face); for (dy in 0..23) { val hw = if (dy == 0 || dy == 23) 38 else 40; rect(mx - hw, my + dy, mx + hw, my + dy, if (dy in 2..21) (if (dy < 12) mix(skyMid, 0x101018, 0.25f) else mix(shade(groundColor(here).first, 0.3f), 0x101018, 0.3f)) else face); put(mx - hw, my + dy, soft); put(mx + hw, my + dy, soft) }
        for (dy in 12..21) { val hw = (dy - 11) * 2; rect(mx - hw, my + dy, mx + hw, my + dy, mix(shade(0x3A3B46, 0.2f), 0x101018, 0.3f)) }
        // Beads on a string, with a tassel.
        val bx0 = mx.toDouble(); val by0 = my + 24.0
        for (k in 0..10) { val a = sway * 0.7; val px = bx0 + sin(a) * k * 4.4; val py = by0 + kotlin.math.cos(a) * k * 4.4; disc(px.roundToInt(), py.roundToInt(), if (k == 9) 2.4f else 1.5f, mul(if (k == 9) 0xF0D070 else 0x3AA0A8, mix(tint, 0xFFFFFF, 0.4f))); put(px.roundToInt() - 1, py.roundToInt() - 1, 0xE8FFFF); if (k == 10) for (j in 1..9) for (q in -1..1) put((px + sin(a + q * 0.12) * j).roundToInt() + q, (py + j).roundToInt(), mul(0xC84848, mix(tint, 0xFFFFFF, 0.4f))) }
        // The duck. It nods.
        if (passenger == Passenger.DUCK || passenger == Passenger.NONE) {
            val dx0 = (w * 0.60f).toInt(); val nod = (sway * 2).roundToInt(); val dy0 = dash - 2 + ((dx0 - w * 0.5) * (dx0 - w * 0.5) / 5400).toInt()
            fun c(v: Int) = mul(v, mix(tint, 0xFFFFFF, 0.45f))
            for (k in 0..7) { val hw = intArrayOf(7, 9, 10, 10, 9, 7, 4, 3)[k]; rect(dx0 - hw, dy0 - k, dx0 + hw - (if (k > 4) 3 else 0), dy0 - k, c(if (k < 2) 0xE8B020 else 0xFFD63A)) }
            put(dx0 - 11, dy0 - 5, c(0xFFD63A)); put(dx0 - 11, dy0 - 6, c(0xFFD63A)); disc(dx0 + 4 + nod, dy0 - 12, 5f, c(0xFFD63A)); rect(dx0 + 9 + nod, dy0 - 12, dx0 + 12 + nod, dy0 - 11, c(0xF08030)); put(dx0 + 6 + nod, dy0 - 14, 0x201818); put(dx0 + 6 + nod, dy0 - 13, 0x201818)
            hits.add(Hit(FX_DUCK, dx0 - 12, dy0 - 18, dx0 + 14, dy0)); val q = latestFx(FX_DUCK); if (q != null && t - q.start < 1.8) { bubble(dx0 + 6, dy0 - 30, "واك واك"); spot("quack") }
        } else {
            // Sitting up on the dash, looking back at us.
            val dog = passenger == Passenger.DOG
            val cx = (w * 0.60f).toInt(); val by = dash + 2; val nod = (sway * 1.5).roundToInt()
            fun c(v: Int) = mul(v, mix(tint, 0xFFFFFF, 0.45f))
            val fur = c(if (dog) 0xC89050 else 0xE8A860); val dark = c(if (dog) 0x8A5A30 else 0xC07A3C); val pale = c(0xF6E6C8)
            for (k in 0..12) { val hw = 8 - k / 4; rect(cx - hw, by - k, cx + hw, by - k, fur); if (k in 2..9) rect(cx - 3, by - k, cx + 3, by - k, pale) }
            rect(cx - 7, by - 1, cx - 4, by, pale); rect(cx + 4, by - 1, cx + 7, by, pale)
            val tail = (sin(t * (if (dog) 9.0 else 1.6)) * 3).roundToInt(); for (k in 0..6) rect(cx + 9 + k / 2, by - 2 - k + tail * k / 8, cx + 10 + k / 2, by - 2 - k + tail * k / 8, dark)
            val hx = cx + nod; val hy = by - 18
            for (dy in -6..6) { val hw = if (dy in -4..3) 9 else 7 - (abs(dy) - 5); rect(hx - hw, hy + dy, hx + hw, hy + dy, fur) }
            for (sd in intArrayOf(-1, 1)) {
                if (dog) { for (k in 0..8) rect(hx + sd * 10 - 1, hy - 5 + k, hx + sd * 10 + 1, hy - 5 + k, dark) }
                else for (k in 0..5) rect(hx + sd * 6 - (5 - k) / 2, hy - 7 - k, hx + sd * 6 + (5 - k) / 2, hy - 7 - k, if (k in 1..2) c(0xF0A0A0) else fur)
                if ((t % 4.3) < 0.18) rect(hx + sd * 4 - 1, hy - 1, hx + sd * 4 + 1, hy - 1, dark)
                else { rect(hx + sd * 4 - 1, hy - 2, hx + sd * 4, hy, if (dog) 0x201818 else c(0xB8E060)); put(hx + sd * 4, hy - 1, 0x201818); put(hx + sd * 4 - 1, hy - 2, 0xFFFFFF) }
                if (!dog) { rect(min(hx + sd * 5, hx + sd * 11), hy + 3, max(hx + sd * 5, hx + sd * 11), hy + 3, pale); for (k in 0..2) put(hx - 2 + k * 2, hy - 6, dark) }
            }
            rect(hx - 3, hy + 2, hx + 3, hy + 5, pale); rect(hx - 1, hy + 2, hx + 1, hy + 3, if (dog) 0x201818 else c(0xE08080))
            if (dog && (t % 9) < 6) rect(hx, hy + 6, hx + 1, hy + 8, c(0xF07888))
            hits.add(Hit(FX_DUCK, cx - 13, by - 30, cx + 13, by)); val q = latestFx(FX_DUCK); if (q != null && t - q.start < 1.8) { bubble(cx, by - 42, if (passenger == Passenger.DOG) "هو هو" else "مياو"); spot("quack") }
        }
    }

    private fun drawWheelRim() {
        // The steering wheel, turning a little into the bends.
        val cx = (w * 0.30f).toInt(); val cy = (h * 0.925f).toInt(); val r = 118; val lit = mix(tint, 0xFFFFFF, 0.2f)
        val a0 = bend * 0.20 * min(1.0, pace + 0.1)
        val rim = mul(0x1C1D24, lit); val hi = mul(0x565A66, lit); val hub = mul(0x24262E, lit)
        for (y in cy - r - 5..h - 1) for (x in max(0, cx - r - 5)..min(w - 1, cx + r + 5)) {
            val dx = (x - cx).toDouble(); val dy = (y - cy) * 1.12; val d = sqrt(dx * dx + dy * dy)
            if (d in (r - 9.0)..(r + 1.0)) put(x, y, if (d > r - 2.5 && dy < 0) hi else rim)
            else if (d < r - 9) { val q = kotlin.math.atan2(dy, dx) - a0; if (d < 36 || abs(sin(q)) * d < 11 && d < r - 8) put(x, y, if (d < 36 && d > 33) hi else hub) }
        }
        // A plain round badge: nothing copied, just a star.
        for (k in -5..5) { put(cx + k, cy, hi); put(cx, cy + k, hi) }; for (k in -3..3) { put(cx + k, cy + k, hi); put(cx + k, cy - k, hi) }
        hits.add(Hit(FX_HONK, cx - 34, cy - 34, cx + 34, cy + 34)); val q = latestFx(FX_HONK)
        if (q != null && t - q.start < 1.2 || horn) bubble(w / 2 + 20, dash - 26, "بيب بيب")
    }

    override fun tap(x: Float, y: Float) {
        val hit = hits.lastOrNull { x >= it.x0 && x <= it.x1 && y >= it.y0 && y <= it.y1 }
        if (hit != null) { addFx(hit.kind, x.toDouble(), y.toDouble()); return }
        if (y < hor) tapShared(x, y) else if (y < dash) boost = min(8.0, boost + 2.5)
    }

    private companion object {
        const val FX_DUCK = FX_OWN
        const val FX_HONK = FX_OWN + 1
    }
}
