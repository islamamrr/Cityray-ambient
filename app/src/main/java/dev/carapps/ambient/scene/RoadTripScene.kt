package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * "Road trip": a pixel-art world that a little white Cityray drives through forever.
 *
 * It is drawn into a low-resolution buffer (about 360 pixels across a portrait screen) that
 * the view scales up without smoothing, so every scene pixel stays a crisp square.
 *
 * What changes, and how often:
 *  - The sky follows the real clock, with sunrise and sunset computed for the date, stars,
 *    and the moon in its real phase.
 *  - The landscape changes every 10 minutes of driving: desert with pyramids, the Nile,
 *    the coast, the city, and green hills.
 *  - The weather is set from outside (live weather, or a fixed choice): clear, clouds, fog,
 *    drizzle, rain, thunderstorms, snow or a dust storm.
 *  - Small things happen all the time, on four independent schedules: traffic on the far
 *    lane (about every half minute), life by the road (cats, cows, people waving, a dog
 *    racing the car, trains), sky events (birds, planes, balloons, shooting stars) and,
 *    every several minutes, a rare easter egg.
 *  - It reacts to touch: see [tap] and [swipe].
 */
open class RoadTripScene(w: Int, h: Int) : PixelWorld(w, h, (h * 0.530f).toInt(), (h * 0.574f).toInt()) {

    // =====================================================================
    // Frame
    // =====================================================================

    override fun drawWorld() {
        refreshEgg()
        updateTunnel()
        drawSky()
        drawEasterEggsSky()
        drawFarLayer()
        drawFarSpecials()
        drawEasterEggsFar()
        drawIftarCannon()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, midBase, 0.55f)
        drawMidLayer()
        drawMidObjects()
        drawTrain()
        drawVerge()
        drawRoadside()
        drawTunnel(false)
        drawRoad()
        drawOnRoad()
        drawCar()
        drawTunnel(true)
        drawForeground()
        drawDog()
        drawEasterEggsGround()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(midBase, roadBottom + 10, 0.22f)
        drawWeather()
        drawLightning()
    }

    /** What shares the road with the car. */
    protected open fun drawOnRoad() = drawTraffic()

    override fun tap(x: Float, y: Float) {
        if (tapShared(x, y)) return
        val cx = x.toDouble()
        val cy = y.toDouble()
        if (y < midBase) {
            if (isWater(biomeAndEdge(floor(x + s * V_MID), V_MID).first)) addFx(FX_SPLASH, cx, cy) else addFx(FX_BIRDS, cx, cy)
            return
        }
        if (y <= roadBottom) { boost = min(8.0, boost + 2.0); return }
        if (y < roadBottom + 40) {
            // Plant a flower where the finger touched; it stays on the verge as we drive on.
            addFx(FX_FLOWER, x + s * V_FORE, min(y.toDouble(), roadBottom + 12.0))
        }
    }

    override fun isRoad(y: Float): Boolean = y >= roadTop - 24 && y <= roadBottom + 14

    private fun isWater(biome: Int) = biome == NILE || biome == COAST || biome == CANAL


    /**
     * A place the car just reached (from the location settings), shown on a big welcome sign by
     * the road, and seconds since it was reached. Null or NaN shows nothing.
     */
    var placeName: String? = null
    var placeAge = Double.NaN

    /** -1 lets the landscape change every 10 minutes; otherwise one of the landscapes below. */
    var landscapeOverride = -1

    /** Kilometres driven on the [GrandTour], or NaN when the landscape doesn't follow it. */
    var tourKm = Double.NaN

    override val bySea get() = biomeAt(s) == COAST
    override val dustyRoad get() = biomeAt(s).let { it == DESERT || it == WHITE_DESERT }
    override val moonFace get() = eggActive(EGG_MOON_WINK)
    override val cloudWhale get() = eggActive(EGG_WHALE_CLOUD)

    // ---------- Layout, in scene pixels ----------

    private val midBase = skyBottom
    protected val roadTop = (h * 0.594f).toInt()
    protected val roadBottom = (h * 0.644f).toInt()
    override val carFloor get() = roadBottom
    private val laneY = (roadTop + roadBottom) / 2


    // =====================================================================
    // Landscape
    // =====================================================================

    private fun biomeAt(time: Double): Int = shownLandscape.coerceAtLeast(0)

    /** Which landscape is under the car right now, for the view. */
    override fun currentLandscape(): Int = biomeAt(s)

    private fun biomeOfSegment(seg: Long): Int {
        // Each run of segments visits every landscape once, in a shuffled order.
        val n = LANDSCAPES
        val cycle = Math.floorDiv(seg, n.toLong())
        if (cycle != orderCycle) {
            orderCycle = cycle
            for (i in 0 until n) order[i] = i
            for (i in n - 1 downTo 1) {
                val j = (rnd(cycle.toInt(), 40 + i) * (i + 1)).toInt().coerceAtMost(i)
                val tmp = order[i]; order[i] = order[j]; order[j] = tmp
            }
        }
        return order[(seg - cycle * n).toInt()]
    }

    private val order = IntArray(LANDSCAPES)
    private var orderCycle = Long.MIN_VALUE

    /**
     * For a layer moving at [v] pixels per second, world coordinate [wx] corresponds to
     * scroll time wx / v. Returns the biome there and how far (in pixels) it is from the
     * nearest change of landscape, so shapes can flatten out at the seams.
     */
    private fun biomeAndEdge(wx: Double, v: Double): Pair<Int, Double> {
        return shownLandscape.coerceAtLeast(0) to 1e9
    }

    private fun farHeight(biome: Int, wx: Double): Double = when (biome) {
        DESERT -> 8 + 6 * sin(wx * 0.016) + 4 * sin(wx * 0.039 + 1.3)
        NILE -> 6 + 3 * sin(wx * 0.011) + 2.4 * sin(wx * 0.027 + 2)
        HILLS -> {
            val tri = 1 - 4 * abs(((wx / 104 + 0.3) % 1.0) - 0.5)
            18 + 26 * tri.coerceAtLeast(0.0) * (0.65 + 0.35 * sin(wx * 0.0065)) + 4 * sin(wx * 0.055)
        }
        WHITE_DESERT -> 5 + 3 * sin(wx * 0.013) + 2 * sin(wx * 0.031 + 1)
        CANAL -> 5 + 2.5 * sin(wx * 0.009) + 1.5 * sin(wx * 0.023 + 2)
        DELTA -> 4 + 2 * rnd((wx / 3).toInt(), 230) + 2.5 * sin(wx * 0.021)
        OLD_CAIRO -> 0.0
        else -> 0.0
    }

    private fun drawFarLayer() {
        val v = V_FAR
        val off = s * v
        val haze = 0.42f + weather.fog * 0.35f + weather.dust * 0.35f
        val lightFromRight = sunX > w / 2
        for (x in 0 until w) {
            val wx = floor(x + off)
            val (biome, edge) = biomeAndEdge(wx, v)
            val fade = smooth(edge / 40.0)
            var hgt = farHeight(biome, wx) * fade
            var col = 0
            var face = 0 // -1 shadowed side, 1 lit side
            var stone = false
            var pyrH = 0.0
            when (biome) {
                DESERT -> {
                    col = 0xD3A36A
                    val cell = floor(wx / 260).toInt()
                    if (rnd(cell, 1) < 0.65f && edge > 100) {
                        val cx = cell * 260 + 70 + rnd(cell, 2) * 120.0
                        val half = 18 + floor(rnd(cell, 3) * 16.0)
                        for ((pcx, ph0) in arrayOf(cx to half, cx + half * 1.5 to floor(half * 0.62), cx + half * 2.4 to floor(half * 0.35))) {
                            val d = abs(wx - pcx)
                            if (d < ph0) {
                                val ph = floor(ph0 - d) + 1
                                if (ph > pyrH) {
                                    pyrH = ph; stone = true
                                    face = if ((wx > pcx) == lightFromRight) 1 else -1
                                }
                            }
                        }
                    }
                }
                NILE -> col = 0xB09878
                COAST -> {
                    val cell = floor(wx / 360).toInt()
                    if (rnd(cell, 5) < 0.55f) {
                        val cx = cell * 360 + 80 + rnd(cell, 6) * 200
                        val d = abs(wx - cx) / 64
                        if (d < 1) hgt = (14 * cos(d * PI / 2) + 2) * fade
                    }
                    col = 0x6E8C7C
                }
                CITY -> {
                    val cell = floor(wx / 9).toInt()
                    hgt = if (rnd(cell, 5) < 0.15f) 8.0 else 14 + rnd(cell, 6) * 40.0
                    hgt *= fade
                    col = 0x5F6D8C
                }
                WHITE_DESERT -> {
                    col = 0xD8C8A8
                    // Flat-topped chalk mesas.
                    val cell = floor(wx / 90).toInt()
                    if (rnd(cell, 231) < 0.6f && edge > 60) {
                        val half = 12 + rnd(cell, 232) * 22
                        val d = abs(wx - (cell * 90 + 45))
                        if (d < half) {
                            val m = min(8.0 + rnd(cell, 233) * 14, (half - d) * 1.6)
                            if (m > hgt) { hgt = m; col = 0xF2EBDC; face = if ((wx > cell * 90 + 45) == lightFromRight) 1 else -1 }
                        }
                    }
                }
                CANAL -> col = 0xCDB07C
                DELTA -> col = 0x5E7E4A
                OLD_CAIRO -> {
                    val cell = floor(wx / 11).toInt()
                    hgt = (9 + rnd(cell, 234) * 15) * fade
                    col = if (rnd(cell, 235) < 0.5f) 0xA88C6C else 0x937A62
                }
                HILLS -> {
                    col = 0x6D7C9E
                    val slope = farHeight(HILLS, wx + 1) - farHeight(HILLS, wx)
                    face = if ((slope < 0) == lightFromRight) 1 else -1
                }
            }
            var base = shade(col, haze)
            if (biome == HILLS && face == 1 && night < 0.6f) base = mix(base, shade(0xFFF0D8, haze), 0.12f)
            if (biome == WHITE_DESERT && face != 0) base = mix(base, shade(if (face == 1) 0xFFFFFF else 0x8A8296, haze), 0.3f)
            if (biome == HILLS && face == -1) base = mix(base, shade(0x7E5E44, haze), 0.25f)
            // Pyramids stand in front of the far dunes, lit on the side facing the sun.
            var pyr = shade(0xE6C088, haze * 0.65f)
            if (face == 1 && night < 0.6f) pyr = mix(pyr, shade(0xFFF2DA, haze * 0.6f), 0.25f)
            if (face == -1) pyr = mix(pyr, shade(0x8A6444, haze * 0.65f), 0.5f)
            if (pyrH > hgt) hgt = pyrH
            if (snowy && biome != CITY) base = mix(base, shade(0xF0F4FA, haze), 0.55f)
            val yTop = horizon - hgt.toInt()
            for (y in max(0, yTop) until midBase) {
                val inPyr = stone && horizon - y < pyrH
                var c = if (inPyr) pyr else base
                if (y == yTop && night < 0.6f) c = mix(c, skyHor, 0.3f)
                if (inPyr && (horizon - y) % 4 == 0 && y > yTop) c = mix(c, 0x000000, 0.07f)
                if (biome == HILLS && hgt > 36 && y < yTop + 7) c = shade(if (face == 1) 0xF2F6FA else 0xD6DEEA, haze * 0.8f)
                if ((biome == CITY || biome == OLD_CAIRO) && y > yTop && night > 0.35f && x % 3 == 0 && (y - yTop) % 4 == 2 && y < horizon) {
                    val lit = rnd(wx.toInt() * 131 + y, floor(t / 47 + rnd(wx.toInt(), 7) * 9).toInt()) < 0.32f
                    if (lit) c = mix(c, 0xFFD58A, 0.55f * night)
                }
                put(x, y, c)
            }
        }
    }

    /** Landmarks on the far layer: minarets, domes and a lotus tower in the city. */
    private fun drawFarSpecials() {
        val v = V_FAR
        val off = s * v
        val cell = 70
        val first = floor((off - 40) / cell).toInt()
        val last = floor((off + w + 40) / cell).toInt()
        val haze = 0.4f + weather.fog * 0.35f + weather.dust * 0.35f
        drawSphinxes(off, haze)
        drawQaitbay(off, haze)
        drawNewFarSpecials(off, haze)
        for (c in first..last) {
            val wx = c * cell + rnd(c, 120) * 40.0
            val (biome, edge) = biomeAndEdge(wx, v)
            if (biome != CITY || edge < 60) continue
            val x = (wx - off).roundToInt()
            val col = shade(0x55627E, haze)
            val r = rnd(c, 121)
            when {
                r < 0.14f -> drawCitadelMosque(x, col)
                r < 0.35f -> { // mosque: dome and minaret
                    for (dy in 0..10) {
                        val hw = sqrt(max(0.0, 100.0 - dy * dy)).toInt()
                        for (dx in -hw..hw) put(x + dx, horizon - 18 - dy, col)
                    }
                    rect(x - 12, horizon - 18, x + 12, horizon, col)
                    put(x, horizon - 29, col); put(x, horizon - 30, col)
                    rect(x + 16, horizon - 50, x + 18, horizon, col)
                    rect(x + 15, horizon - 40, x + 19, horizon - 39, col)
                    put(x + 17, horizon - 51, col); put(x + 17, horizon - 52, col); put(x + 17, horizon - 53, col)
                    if (night > 0.4f) put(x + 17, horizon - 44, mix(col, 0x9CF0B0, 0.7f * night))
                    hit(FX_TAP_MOSQUE, x - 12, horizon - 53, x + 19, horizon)
                    val tm = latestFx(FX_TAP_MOSQUE)
                    if (prayerNow || (tm != null && t - tm.start < 4 && abs(tm.x - x) < 24)) adhan(x + 17, horizon - 44, c)
                }
                r < 0.45f -> { // a lotus tower
                    for (k in 0 until 70) {
                        val hw = if (k < 50) 2 else 1
                        for (dx in -hw..hw) put(x + dx, horizon - k, col)
                    }
                    for (k in 0..5) for (dx in -(k / 2 + 2)..(k / 2 + 2)) put(x + dx, horizon - 76 + k, col)
                    if (night > 0.4f && (t % 2.5) < 0.4) put(x, horizon - 78, 0xFF5050)
                }
            }
        }
    }

    /**
     * The Citadel's great mosque on its hill: a big central dome stepping down through
     * half-domes, and two very tall, very thin pencil minarets.
     */
    private fun drawCitadelMosque(x: Int, col: Int) {
        val hill = mix(col, 0x000000, 0.08f)
        for (dx in -30..30) {
            val hh = (7 * cos(dx / 30.0 * PI / 2)).toInt()
            for (k in 0..hh) put(x + dx, horizon - k, hill)
        }
        val base = horizon - 6
        rect(x - 17, base - 12, x + 17, base, col)
        // Wall on the hill.
        for (dx in -26..26) if (dx % 4 != 0) put(x + dx, base - 1, col)
        fun dome(cx: Int, cy: Int, r: Int) {
            for (dy in 0..r) {
                val hw = sqrt(max(0.0, (r * r - dy * dy).toDouble())).roundToInt()
                for (dx in -hw..hw) put(cx + dx, cy - dy, col)
            }
        }
        dome(x - 11, base - 12, 5)
        dome(x + 11, base - 12, 5)
        dome(x - 6, base - 15, 6)
        dome(x + 6, base - 15, 6)
        rect(x - 8, base - 18, x + 8, base - 12, col)
        dome(x, base - 18, 9)
        for (k in 1..4) put(x, base - 27 - k, col)
        // Pencil minarets, each with two balconies and a sharp cone.
        for (mx in intArrayOf(x - 21, x + 21)) {
            rect(mx, base - 46, mx + 1, base, col)
            rect(mx - 1, base - 30, mx + 2, base - 30, col)
            rect(mx - 1, base - 40, mx + 2, base - 40, col)
            for (k in 1..7) put(mx + (if (k < 4) 0 else 0), base - 46 - k, col)
            put(mx + 1, base - 47, col); put(mx + 1, base - 48, col)
            if (night > 0.4f) put(mx, base - 35, mix(col, 0x9CF0B0, 0.7f * night))
            if (prayerNow) adhan(mx, base - 40, mx)
        }
        if (night > 0.4f) for (dx in -14..14 step 4) put(x + dx, base - 4, mix(col, 0xFFD58A, 0.6f * night))
    }

    /** A small village mosque with one minaret, shown by the road around prayer time. */
    private fun drawVillageMosque(x: Int, baseY: Int) {
        val haze = 0.25f + weather.fog * 0.3f + weather.dust * 0.3f
        val wall = shade(0xEEE6D6, haze)
        val shadow = shade(0xC8BCA8, haze)
        val dome = shade(0x7FB89A, haze)
        rect(x, baseY - 7, x + 11, baseY, wall)
        rect(x + 8, baseY - 7, x + 11, baseY, shadow)
        for (dy in 0..3) {
            val hw = sqrt(max(0.0, 16.0 - dy * dy)).toInt()
            for (dx in -hw..hw) put(x + 5 + dx, baseY - 8 - dy, dome)
        }
        put(x + 5, baseY - 12, dome); put(x + 5, baseY - 13, shade(0xE8C860, haze))
        rect(x + 3, baseY - 4, x + 4, baseY, shade(0x5A4A3A, haze))
        rect(x + 13, baseY - 19, x + 14, baseY, wall)
        rect(x + 12, baseY - 14, x + 15, baseY - 14, shadow)
        put(x + 13, baseY - 20, dome); put(x + 14, baseY - 20, dome); put(x + 13, baseY - 21, dome)
        put(x + 13, baseY - 22, shade(0xE8C860, haze))
        adhan(x + 13, baseY - 15, x)
    }

    /** The Sphinx lies in front of some of the pyramid groups, facing the road. */
    private fun drawSphinxes(off: Double, haze: Float) {
        val first = floor((off - 300) / 260).toInt()
        val last = floor((off + w + 40) / 260).toInt()
        for (cell in first..last) {
            if (rnd(cell, 1) >= 0.65f || rnd(cell, 8) >= 0.6f) continue
            val cx = cell * 260 + 70 + rnd(cell, 2) * 120.0
            val half = 18 + floor(rnd(cell, 3) * 16.0)
            val wx = cx - half - 12
            val (biome, edge) = biomeAndEdge(wx, V_FAR)
            if (biome != DESERT || edge < 100) continue
            val x = (wx - off).roundToInt()
            val body = shade(0xE2BA80, haze * 0.6f)
            val lit = if (night < 0.6f) shade(0xF6DCA8, haze * 0.55f) else body
            val dark = shade(0x8E6A48, haze * 0.65f)
            val stripe = shade(0xB08A5E, haze * 0.65f)
            val ground = shade(0x9C7450, haze * 0.7f)
            sprite(SPHINX, x - 8, horizon + 8 - SPHINX.size, { ch ->
                when (ch) { 'l' -> lit; 'b' -> body; 'd' -> dark; 'h' -> stripe; 'g' -> ground; else -> 0 }
            })
        }
    }

    private val SPHINX = arrayOf(
        "..hhhh.....................",
        ".hlllhh....................",
        ".hlbbhhd...................",
        "hhldbbhd...................",
        "hhlbbbhd...................",
        ".hlllbd..lllllllllll.......",
        "..lbbbblllbbbbbbbbbbllll...",
        "..lbbbbbbbbbbbbbbbbbbbbbbd.",
        "..lbbbbbbbbbbbbbbbbbbbbbbbd",
        "llllllbbbbbbbbbbbbbbbbbbbbd",
        "bbbbbbbdbbbbbbbbbbbbbbbbbdd",
        "gggggggggggggggggggggggggggg",
    )

    /** Qaitbay Citadel on some of the coastal headlands: a square keep with a small minaret. */
    private fun drawQaitbay(off: Double, haze: Float) {
        val first = floor((off - 80) / 360).toInt()
        val last = floor((off + w + 80) / 360).toInt()
        for (cell in first..last) {
            if (rnd(cell, 5) >= 0.55f || rnd(cell, 9) >= 0.5f) continue
            val wx = cell * 360 + 80 + rnd(cell, 6) * 200.0
            val (biome, edge) = biomeAndEdge(wx, V_FAR)
            if (biome != COAST || edge < 80) continue
            val x = (wx - off).roundToInt()
            val wall = shade(0xD9C8A4, haze * 0.7f)
            val lit = if (night < 0.6f) shade(0xF2E4C4, haze * 0.6f) else wall
            val dark = shade(0x9A8A6E, haze * 0.7f)
            val top = horizon - 15
            // Outer wall with round corner towers, the keep, crenellations.
            rect(x - 18, top - 4, x + 18, top + 1, wall)
            for (dx in -18..18 step 3) put(x + dx, top - 5, wall)
            rect(x - 20, top - 6, x - 17, top + 1, wall); rect(x + 17, top - 6, x + 20, top + 1, wall)
            rect(x - 8, top - 14, x + 8, top - 4, wall)
            rect(x - 8, top - 14, x + 8, top - 14, lit)
            for (dx in -8..8 step 2) put(x + dx, top - 15, wall)
            rect(x - 9, top - 13, x - 9, top - 5, wall); rect(x + 9, top - 13, x + 9, top - 5, wall)
            // Windows, lit at night.
            for (dx in intArrayOf(-5, 0, 5)) {
                val wc = if (night > 0.4f) mix(dark, 0xFFD58A, 0.6f * night) else dark
                rect(x + dx, top - 10, x + dx, top - 8, wc)
            }
            // The little minaret on the keep.
            rect(x - 1, top - 22, x, top - 15, wall)
            rect(x - 2, top - 19, x + 1, top - 19, wall)
            put(x, top - 23, wall); put(x - 1, top - 23, wall); put(x, top - 24, wall)
        }
    }

    private fun drawMidLayer() {
        val v = V_MID
        val off = s * v
        val haze = 0.22f + weather.fog * 0.3f + weather.dust * 0.25f
        for (x in 0 until w) {
            val wx = floor(x + off)
            val (biome, edge) = biomeAndEdge(wx, v)
            val fade = smooth(edge / 60.0)
            when (biome) {
                DESERT -> {
                    val hgt = ((8 + 5 * sin(wx * 0.025) + 3 * sin(wx * 0.055 + 2)) * fade).toInt()
                    var base = shade(0xC98C55, haze)
                    if (snowy) base = mix(base, shade(0xF0F4FA, haze), 0.5f)
                    val crest = shade(0xE2A86A, haze * 0.9f)
                    val yTop = midBase - hgt
                    for (y in yTop until midBase) {
                        var c = if (y <= yTop + 1) crest else base
                        if (y > yTop + 2 && (y + (wx.toInt() shr 3)) % 5 == 0) c = mix(base, 0x000000, 0.06f)
                        put(x, y, c)
                    }
                }
                NILE, COAST, CANAL -> {
                    val water = mix(shade(when (biome) { NILE -> 0x3E7D93; CANAL -> 0x2C8296; else -> 0x2D6C96 }, 0.1f), skyHor, 0.22f + weather.grey * 0.2f)
                    val deep = mix(water, 0x000000, 0.12f)
                    val ix = wx.toInt()
                    for (y in horizon until midBase) {
                        var c = if (dith(x, y, (y - horizon) / (midBase - horizon).toFloat())) deep else water
                        // Short horizontal glints, each lasting a couple of seconds.
                        val gl = floor(t * 0.45 + rnd(y, 9) * 3).toInt()
                        if (rnd((ix shr 2) * 7 + y * 131, gl) < 0.02f) c = mix(c, mix(0xFFFFFF, skyHor, 0.3f), 0.35f)
                        // The sun or moon's path on the water, in shimmering dashes.
                        val sx = if (night > 0.5f) moonX else sunX
                        val depth = y - horizon
                        if (sx > 0 && abs(x - sx) < 5 + depth * 0.7) {
                            val shimmer = rnd(((x + (t * 3).toInt() * (if (depth % 2 == 0) 1 else -1)) shr 2) * 13 + y, 7)
                            if (shimmer < 0.55f) c = mix(c, if (night > 0.5f) 0xF1EBD6 else 0xFFE6B0, (0.5f - depth * 0.01f).coerceAtLeast(0.15f) * (1f - weather.grey))
                        }
                        if (weather.wet && rnd(ix * 5 + y, floor(t * 6).toInt()) < 0.02f * weather.rain) c = mix(c, 0xFFFFFF, 0.25f)
                        put(x, y, c)
                    }
                    if (biome == CANAL) {
                        // Stone-lined banks on both sides.
                        put(x, horizon, shade(0xE0C890, 0.25f)); put(x, horizon + 1, shade(0x9A8460, 0.2f))
                        put(x, midBase - 1, shade(0xCDB48A, 0.1f)); put(x, midBase - 2, shade(if (ix % 6 == 0) 0x7A6A50 else 0xA08C68, 0.1f))
                    } else if (biome == NILE) {
                        for (k in 0..2) put(x, horizon - k, shade(0x55783E, 0.3f + haze * 0.3f))
                    } else {
                        put(x, midBase - 1, shade(0xD8C08A, 0.15f))
                        put(x, midBase - 2, mix(shade(0xD8C08A, 0.15f), water, 0.5f))
                        // Little waves on the shore, coming and going.
                        val wave = ((sin(t * 0.8 + wx * 0.05) + 1) * 1.5).toInt()
                        if (wave > 1) put(x, midBase - 2, mix(water, 0xFFFFFF, 0.5f))
                    }
                }
                CITY -> {
                    val cell = floor(wx / 26).toInt()
                    val inCell = (wx - cell * 26).toInt()
                    val bw = 18 + (rnd(cell, 11) * 7).toInt()
                    if (inCell < bw && edge > 20) {
                        val hgt = 18 + (rnd(cell, 12) * 36).toInt()
                        val tone = rnd(cell, 15)
                        val base = shade(mix(0x3A4562, 0x5A4A52, tone), haze)
                        val yTop = midBase - hgt
                        for (y in yTop until midBase) {
                            var c = base
                            val wy = y - yTop
                            if (inCell in 2 until bw - 2 && inCell % 4 != 0 && wy % 5 in 2..3 && y < midBase - 3) {
                                c = if (night > 0.35f) {
                                    val on = rnd(cell * 977 + (inCell shr 2) * 31 + wy / 5, floor(t / 61 + rnd(cell, 13) * 11).toInt()) < 0.4f
                                    if (on) mix(base, if (rnd(cell, 16) < 0.3f) 0xBFE0FF else 0xFFCF7A, 0.75f * night) else mix(base, 0x000000, 0.15f)
                                } else mix(base, skyMid, 0.25f)
                            }
                            if (y == yTop && night < 0.6f) c = mix(c, skyHor, 0.25f)
                            if (snowy && y == yTop) c = 0xF0F4FA
                            put(x, y, c)
                        }
                        // Satellite dishes and antennas on the roofs, very Cairo.
                        if (rnd(cell, 14) < 0.5f && inCell == bw / 3) {
                            val dish = shade(0xD8DCE2, haze)
                            put(x, yTop - 1, dish); put(x + 1, yTop - 2, dish); put(x + 2, yTop - 3, dish); put(x + 1, yTop - 1, dish)
                        }
                        if (rnd(cell, 18) < 0.3f && inCell == bw * 2 / 3) {
                            for (y in yTop - 8 until yTop) put(x, y, base)
                            if (night > 0.4f && (t % 2.0) < 0.3) put(x, yTop - 9, 0xFF5A5A)
                        }
                    }
                }
                WHITE_DESERT -> {
                    val hgt = ((6 + 3 * sin(wx * 0.021) + 2 * sin(wx * 0.05 + 1)) * fade).toInt()
                    val base = shade(0xE6D9BE, haze)
                    val crest = shade(0xFAF4E6, haze * 0.8f)
                    val yTop = midBase - hgt
                    for (y in yTop until midBase) {
                        var c = if (y <= yTop) crest else base
                        // Wind ripples, and patches of black pebbles.
                        if (y > yTop + 1 && (y * 2 + (wx.toInt() shr 2)) % 7 == 0) c = mix(base, 0x000000, 0.06f)
                        if (rnd(wx.toInt() / 2 * 7 + y, 236) < 0.02f) c = shade(0x5A5048, haze)
                        put(x, y, c)
                    }
                }
                DELTA -> drawFieldColumn(x, wx, haze, edge)
                OLD_CAIRO -> drawOldCairoColumn(x, wx, haze, edge)
                HILLS -> {
                    val hgt = ((10 + 6 * sin(wx * 0.015) + 4 * sin(wx * 0.036 + 1)) * fade).toInt()
                    var base = shade(0x4E8A4A, haze)
                    if (snowy) base = mix(base, shade(0xF0F4FA, haze), 0.7f)
                    val yTop = midBase - hgt
                    for (y in yTop until midBase) put(x, y, if (y == yTop && night < 0.6f) mix(base, skyHor, 0.25f) else base)
                    val cell = floor(wx / 13).toInt()
                    if (rnd(cell, 15) < 0.45f && edge > 16) {
                        val th = 10 + (rnd(cell, 16) * 9).toInt()
                        val cx = cell * 13 + 6
                        val d = abs(wx - cx).toInt()
                        val pine = shade(0x2E5C3A, haze)
                        val pineLit = shade(0x4A7A48, haze)
                        for (k in 0 until th) {
                            val hw = (k % 5 + 1 + k / 5) / 2
                            if (d <= hw) {
                                var c = if (wx < cx && night < 0.6f) pineLit else pine
                                if (snowy && k % 5 == 0) c = 0xF0F4FA
                                put(x, yTop - th + k, c)
                            }
                        }
                        if (d == 0) { put(x, yTop, shade(0x5A4030, haze)); put(x, yTop + 1, shade(0x5A4030, haze)) }
                    }
                }
            }
            // Railway along the desert and the hills.
            if ((biome == DESERT || biome == HILLS) && edge > 30) {
                put(x, midBase - 1, shade(0x4A4440, haze))
                if (wx.toInt() % 5 == 0) put(x, midBase - 2, shade(0x6A5440, haze))
            }
        }
    }

    /** Sprites that sit on the mid layer: palms, boats, lighthouses, turbines, camels, a farm. */
    private fun drawMidObjects() {
        val v = V_MID
        val off = s * v
        val cell = 52
        val first = floor((off - 70) / cell).toInt()
        val last = floor((off + w + 70) / cell).toInt()
        for (c in first..last) {
            val wx = c * cell + rnd(c, 50) * 28.0
            val (biome, edge) = biomeAndEdge(wx, v)
            if (edge < 60) continue
            val sx = (wx - off).roundToInt()
            val r = rnd(c, 51)
            if (prayerNow && biome != CITY && biome != OLD_CAIRO) {
                val band = when (biome) { NILE -> 0.66f; COAST -> 0.5f; HILLS -> 0.3f; else -> 0.16f }
                if (r in band..band + 0.12f) drawVillageMosque(sx, if (isWater(biome)) horizon - 1 else midBase - 4)
            }
            when (biome) {
                WHITE_DESERT, DELTA, OLD_CAIRO, CANAL -> drawNewMidObject(biome, c, sx, r)
                NILE -> {
                    if (r in 0.6f..0.645f) drawTemple(sx, horizon - 1)
                    if (r < 0.6f) drawPalm(sx, horizon - 1, 12 + (rnd(c, 52) * 10).toInt(), 0.35f, c, 0.7)
                    if (r < 0.3f) drawPalm(sx + 9, horizon - 1, 9 + (rnd(c, 55) * 6).toInt(), 0.38f, c + 7, 0.6)
                    val r2 = rnd(c, 53)
                    if (r2 < 0.35f) drawFelucca(sx + 18, midBase - 3, c)
                    else if (r2 < 0.42f) drawCruiseBoat(sx, horizon + 6)
                    else if (r2 < 0.5f && eggActive(EGG_DUCK)) drawDuck(sx, midBase - 4)
                }
                COAST -> {
                    if (r < 0.12f) drawLighthouse(sx, horizon + 3)
                    else if (r < 0.45f) drawSailboat(sx, horizon + 5 + (rnd(c, 54) * 8).toInt(), c)
                    else if (r < 0.5f) drawFerry(sx, horizon + 4)
                }
                HILLS -> {
                    if (r < 0.22f) drawTurbine(sx, midBase - 10, c)
                    else if (r < 0.3f) drawFarmhouse(sx, midBase - 4)
                }
                DESERT -> {
                    if (r < 0.1f) drawCamelCaravan(sx, midBase - 8)
                    else if (r < 0.16f) { drawPalm(sx, midBase - 6, 14, 0.25f, c, 0.8); drawPalm(sx + 8, midBase - 6, 11, 0.25f, c + 3, 0.7) }
                }
            }
        }
    }

    /** A Luxor-style temple on the far bank: two pylon towers, a gate and an obelisk. */
    private fun drawTemple(x: Int, baseY: Int) {
        val haze = 0.4f + weather.fog * 0.3f + weather.dust * 0.3f
        val stone = shade(0xC9A678, haze)
        val lit = shade(0xE2C494, haze)
        val dark = shade(0x9A7A58, haze)
        val sunRight = sunX > x
        // Pylons: tapering towers, 13 high, with a cornice on top.
        for ((px0, dir) in arrayOf(x to 1, x + 20 to -1)) {
            for (k in 0 until 13) {
                val inset = k / 4
                val l = px0 + if (dir == 1) inset else 0
                val r = px0 + 9 - if (dir == -1) inset else 0
                for (xx in l..r) {
                    var c = stone
                    if (night < 0.6f && ((sunRight && xx == r) || (!sunRight && xx == l))) c = lit
                    if (k % 3 == 1 && xx in (l + 2)..(r - 2)) c = mix(c, 0x000000, 0.06f)
                    put(xx, baseY - k, c)
                }
            }
            val top = baseY - 13
            rect(px0 + (if (dir == 1) 3 else 0), top, px0 + 9 - (if (dir == -1) 3 else 0), top, lit)
        }
        // The gate between them, lower, with a dark doorway.
        rect(x + 9, baseY - 8, x + 20, baseY, stone)
        rect(x + 9, baseY - 9, x + 20, baseY - 9, lit)
        rect(x + 13, baseY - 5, x + 16, baseY, dark)
        // Obelisk in front of the left pylon, with a gilded tip that catches the sun.
        val ox = x - 4
        for (k in 0 until 17) {
            val hw = if (k < 6) 1 else 0
            for (dx in -hw..hw + (if (k < 6) 0 else 1)) put(ox + dx, baseY - k, if (dx == 1 || (hw == 0 && dx == 0 && !sunRight)) dark else stone)
        }
        put(ox, baseY - 17, shade(0xF2D27A, haze * 0.6f))
        put(ox + 1, baseY - 17, shade(0xE0BC60, haze * 0.6f))
        put(ox, baseY - 18, shade(0xF2D27A, haze * 0.6f))
    }

    private fun drawFelucca(x: Int, waterY: Int, seed: Int) {
        hit(FX_TAP_BOAT, x - 2, waterY - 14, x + 12, waterY + 2)
        val tb = latestFx(FX_TAP_BOAT)
        if (tb != null && t - tb.start < 1.6 && abs(tb.x - x) < 14) bubble(x + 5, waterY - 20, "AHLAN!")
        val sail = shade(0xF2EEE2, 0.18f)
        val sailShade = shade(0xD8D2C4, 0.18f)
        val hull = shade(0x6A4A34, 0.18f)
        val bob = if (sin(t * 1.3 + seed) > 0) 0 else 1
        // The felucca's tall slanted lateen sail.
        for (k in 0 until 13) for (dx in 0..k / 2) put(x + dx - 2, waterY - 13 + k + bob, if (dx > k / 4) sailShade else sail)
        line(x - 3, waterY - 15 + bob, x + 5, waterY - 1 + bob, hull)
        rect(x - 4, waterY + bob, x + 7, waterY + bob, hull)
        rect(x - 3, waterY + 1 + bob, x + 6, waterY + 1 + bob, mix(hull, 0x000000, 0.2f))
        if (night > 0.5f && rnd(seed, 61) < 0.6f) blend(x + 4, waterY - 1 + bob, 0xFFD27A, 0.9f)
    }

    private fun drawCruiseBoat(x: Int, waterY: Int) {
        val hull = shade(0xF0F0EC, 0.2f)
        val deck = shade(0xD8DAD8, 0.2f)
        rect(x, waterY - 4, x + 50, waterY, hull)
        rect(x + 4, waterY - 8, x + 44, waterY - 5, deck)
        rect(x + 10, waterY - 11, x + 34, waterY - 9, hull)
        for (i in 0 until 10) {
            val wx = x + 3 + i * 5
            put(wx, waterY - 2, if (night > 0.4f) mix(hull, 0xFFD27A, 0.8f) else shade(0x4A5A70, 0.2f))
            put(wx + 1, waterY - 6, if (night > 0.4f && i % 3 != 0) mix(deck, 0xFFD27A, 0.8f) else shade(0x4A5A70, 0.2f))
        }
    }

    private fun drawSailboat(x: Int, waterY: Int, seed: Int) {
        val sail = shade(0xF4F2EA, 0.2f)
        val hull = shade(if (rnd(seed, 62) < 0.5f) 0x2E4A6A else 0xA8483A, 0.2f)
        val bob = if (sin(t * 1.1 + seed) > 0) 0 else 1
        for (k in 0 until 10) for (dx in 0..k / 2) put(x + dx, waterY - 11 + k + bob, sail)
        for (k in 3 until 10) for (dx in 0..k / 3) put(x - 1 - dx, waterY - 11 + k + bob, mix(sail, 0x000000, 0.08f))
        rect(x - 4, waterY + bob, x + 6, waterY + bob, hull)
        rect(x - 3, waterY + 1 + bob, x + 5, waterY + 1 + bob, hull)
    }

    private fun drawFerry(x: Int, waterY: Int) {
        val hull = shade(0x2E4E7A, 0.25f)
        val top = shade(0xEEEEEA, 0.25f)
        rect(x, waterY - 3, x + 30, waterY, hull)
        rect(x + 5, waterY - 7, x + 24, waterY - 4, top)
        rect(x + 12, waterY - 10, x + 14, waterY - 8, shade(0xC84A3A, 0.25f))
        if (night > 0.4f) for (i in 0 until 5) put(x + 7 + i * 4, waterY - 5, 0xFFD27A)
    }

    private fun drawLighthouse(x: Int, baseY: Int) {
        val white = shade(0xEDE8DE, 0.25f)
        val red = shade(0xC2584A, 0.25f)
        val rock = shade(0x4E5A58, 0.25f)
        for (k in 0..3) rect(x - 7 + k, baseY - k, x + 7 - k, baseY - k, rock)
        val hgt = 28
        for (k in 4..hgt) {
            val c = if ((k / 5) % 2 == 0) white else red
            val hw = if (k < hgt - 8) 3 else 2
            rect(x - hw, baseY - k, x + hw, baseY - k, c)
        }
        val lampY = baseY - hgt - 2
        val lampOn = night > 0.4f
        rect(x - 1, lampY, x + 1, lampY + 1, if (lampOn) 0xFFE9A0 else white)
        rect(x - 3, lampY - 2, x + 3, lampY - 1, red)
        put(x, lampY - 3, red)
        if (lampOn) {
            val a = t * 0.9
            val reach = abs(cos(a)) * 70
            val dir = if (cos(a) > 0) 1 else -1
            for (i in 2..reach.toInt()) {
                val fall = (1 - i / 70.0).toFloat()
                val spread = i / 10
                for (sy in -spread..spread) blend(x + dir * i, lampY + sy, 0xFFF0C0, 0.3f * fall * night * (1f - abs(sy) / (spread + 1f)))
            }
        }
    }

    private fun drawTurbine(x: Int, baseY: Int, seed: Int) {
        val c = shade(0xE6EAF0, 0.3f)
        val hgt = 28
        for (k in 0..hgt) { put(x, baseY - k, c); if (k < hgt / 2) put(x + 1, baseY - k, c) }
        val hy = baseY - hgt
        val a0 = t * (0.4 + windKmh * 0.025 + rnd(seed, 62) * 0.2) + rnd(seed, 63) * 6
        for (b in 0 until 3) {
            val a = a0 + b * 2 * PI / 3
            line(x, hy, x + (cos(a) * 12).roundToInt(), hy + (sin(a) * 12).roundToInt(), c)
        }
        put(x, hy, shade(0xB0B4BC, 0.3f))
        if (night > 0.4f && (t % 3.0) < 0.4) put(x, hy - 1, 0xFF5A5A)
    }

    private fun drawFarmhouse(x: Int, baseY: Int) {
        val wall = shade(0xE8DCC4, 0.25f)
        val roof = shade(0xA84A3A, 0.25f)
        rect(x, baseY - 8, x + 14, baseY, wall)
        for (k in 0..5) rect(x - 1 + k, baseY - 9 - k, x + 15 - k, baseY - 9 - k, roof)
        rect(x + 3, baseY - 5, x + 5, baseY - 3, if (night > 0.4f) 0xFFD27A else shade(0x4A5A70, 0.25f))
        rect(x + 9, baseY - 5, x + 11, baseY, shade(0x6A4A34, 0.25f))
        rect(x + 11, baseY - 16, x + 12, baseY - 12, shade(0x8A5A4A, 0.25f))
        // Chimney smoke drifting with the wind.
        for (i in 0 until 5) {
            val ph = ((t * 0.3 + i / 5.0) % 1.0)
            blend(x + 12 - (ph * (10 + windKmh)).toInt(), baseY - 18 - (ph * 14).toInt(), 0xE8ECF2, (0.4 * (1 - ph)).toFloat())
        }
    }

    private fun drawCamelCaravan(x: Int, baseY: Int) {
        val c = shade(0x7A5230, 0.25f)
        val walk = (t * 2).toInt() % 2
        for (n in 0 until 3) {
            val ox = x + n * 16
            sprite(Sprites.CAMEL_RIDER, ox, baseY - 13 + (if ((n + walk) % 2 == 0) 0 else 1), { ch -> if (ch == 'S') shade(if (n == 0) 0x3A5A8A else 0xE8E0D0, 0.25f) else c })
        }
    }

    private fun drawDuck(x: Int, waterY: Int) {
        val y = shade(0xF2CC40, 0.15f)
        rect(x, waterY - 5, x + 12, waterY, y)
        rect(x + 8, waterY - 10, x + 13, waterY - 5, y)
        put(x + 14, waterY - 7, shade(0xE8803A, 0.15f)); put(x + 15, waterY - 7, shade(0xE8803A, 0.15f))
        put(x + 11, waterY - 8, 0x202020)
    }

    // ---------- The train ----------

    private fun drawTrain() {
        val slot = floor(t / TRAIN_SLOT).toInt()
        if (rnd(slot, 130) > 0.55f) return
        val biome = biomeAt(s + 3)
        if (biome != DESERT && biome != HILLS) return
        val dur = 30.0
        val start = slot * TRAIN_SLOT + rnd(slot, 131) * (TRAIN_SLOT - dur - 1)
        val e = t - start
        if (e < 0 || e > dur) return
        val cars = 5
        val len = Sprites.LOCO[0].length + cars * Sprites.CARRIAGE[0].length
        val oncoming = rnd(slot, 132) < 0.6f
        val x = if (oncoming) w + 10 - (w + len + 20) * (e / dur) else -len - 10 + (w + len + 20) * (e / dur)
        val y = midBase - 1 - Sprites.LOCO.size
        val livery = if (rnd(slot, 133) < 0.5f) 0x2E5A9A else 0xC8643A
        val pal = { ch: Char ->
            when (ch) {
                'K' -> shade(0x1E1E26, 0.2f)
                'B' -> shade(0xD8DCE0, 0.2f)
                'S' -> shade(livery, 0.2f)
                'G' -> if (night > 0.4f) mix(shade(0x2A3448, 0.2f), 0xFFD27A, 0.8f * night) else shade(0x4A5A78, 0.2f)
                'O' -> shade(0x26262C, 0.2f)
                'L' -> 0xFFF0C0
                else -> 0
            }
        }
        var cx = x.roundToInt()
        if (oncoming) {
            sprite(Sprites.LOCO, cx, y, pal, flip = true)
            cx += Sprites.LOCO[0].length
            for (i in 0 until cars) { sprite(Sprites.CARRIAGE, cx, y, pal, flip = true); cx += Sprites.CARRIAGE[0].length }
        } else {
            for (i in 0 until cars) { sprite(Sprites.CARRIAGE, cx, y, pal); cx += Sprites.CARRIAGE[0].length }
            sprite(Sprites.LOCO, cx, y, pal)
        }
        val x0 = x.roundToInt()
        hit(FX_TAP_TRAIN, x0, y, x0 + len, midBase)
        val toot = latestFx(FX_TAP_TRAIN)
        if (toot != null && t - toot.start < 2.5) {
            // The driver sounds the horn; a puff rises from the engine.
            val lx = if (oncoming) x0 + 4 else x0 + len - 6
            bubble(lx, y - 10, "TOOT TOOT")
            val e2 = t - toot.start
            for (k in 0..3) blend(lx + k - 2, y - 2 - (e2 * 6).toInt() - k, 0xF4F4F4, (0.6 * (1 - e2 / 2.5)).toFloat())
        }
    }

    // =====================================================================
    // Verge and roadside
    // =====================================================================

    private fun vergeColor(biome: Int): Int = when (biome) {
        DESERT -> 0xB98A58
        NILE -> 0x5E8A40
        COAST -> 0xD6BE88
        CITY -> 0x62626E
        WHITE_DESERT -> 0xDCCDB0
        CANAL -> 0xC8AC78
        DELTA -> 0x5C8638
        OLD_CAIRO -> 0x8C7C68
        else -> 0x4C7C3C
    }

    private fun drawVerge() {
        val v = V_NEAR
        val off = s * v
        for (x in 0 until w) {
            val wx = floor(x + off)
            val (biome, _) = biomeAndEdge(wx, v)
            var base = shade(vergeColor(biome), 0.08f)
            if (snowy) base = mix(base, shade(0xF4F6FA, 0.05f), 0.75f)
            for (y in midBase until roadTop) {
                val speck = rnd(wx.toInt() * 13 + y, 70)
                val c = when {
                    speck < 0.1f -> mix(base, 0x000000, 0.15f)
                    speck > 0.94f -> mix(base, 0xFFFFFF, 0.1f)
                    else -> base
                }
                put(x, y, c)
            }
            if (biome == CITY) { put(x, roadTop - 1, shade(0x9A9AA4, 0.08f)); if (wx.toInt() % 8 == 0) put(x, roadTop - 1, shade(0x6A6A74, 0.08f)) }
            if (biome == OLD_CAIRO) { put(x, roadTop - 1, shade(0xB0A08A, 0.08f)); if (wx.toInt() % 6 == 0) put(x, roadTop - 1, shade(0x7A6C5A, 0.08f)) }
            if (biome == HILLS || biome == NILE || biome == DELTA) {
                if (rnd(wx.toInt(), 71) < 0.18f) put(x, midBase - 1, base)
                if (rnd(wx.toInt(), 72) < 0.08f) { put(x, midBase - 1, base); put(x, midBase - 2, base) }
            }
        }
    }
    private val ramadan get() = festival == Festival.RAMADAN

    private val festive: Boolean get() = (month == 12 && dayOfMonth >= 20) || (month == 1 && dayOfMonth <= 7)

    private fun drawRoadside() {
        val v = V_NEAR
        val off = s * v
        val cell = 44
        val first = floor((off - 80) / cell).toInt()
        val last = floor((off + w + 80) / cell).toInt()
        for (c in first..last) {
            val wx = c * cell.toDouble()
            val (biome, edge) = biomeAndEdge(wx, v)
            val sx = (wx - off).roundToInt()
            val r = rnd(c, 80)
            when (biome) {
                CITY -> if (c % 2 == 0) drawLampPost(sx, roadTop) else if (r < 0.45f && edge > 40) drawTree(sx, roadTop, c)
                DESERT -> {
                    if (c % 3 == 0) drawPole(sx, roadTop)
                    else if (r < 0.25f) drawShrub(sx, roadTop, c, 0x8A7A3E)
                    else if (r < 0.32f) drawKmStone(sx, roadTop, c)
                }
                NILE -> if (r < 0.45f) drawPalm(sx, roadTop - 1, 30 + (rnd(c, 81) * 14).toInt(), 0.05f, c, 1.6) else if (r < 0.7f) drawReeds(sx, roadTop)
                COAST -> when {
                    r < 0.35f -> drawPalm(sx, roadTop - 1, 28 + (rnd(c, 81) * 12).toInt(), 0.05f, c, 1.5)
                    r < 0.5f -> drawUmbrella(sx, roadTop, c)
                }
                WHITE_DESERT -> if (r < 0.3f) drawChalkRock(sx, roadTop, 5 + (rnd(c, 88) * 7).toInt(), c, 0.05f) else if (r < 0.42f) drawShrub(sx, roadTop, c, 0x9A8E5A) else if (r < 0.48f) drawKmStone(sx, roadTop, c)
                CANAL -> if (c % 3 == 0) drawPole(sx, roadTop) else if (r < 0.2f) drawPalm(sx, roadTop - 1, 26 + (rnd(c, 81) * 10).toInt(), 0.05f, c, 1.4) else if (r < 0.3f) drawShrub(sx, roadTop, c, 0x7A8A4A)
                DELTA -> when {
                    r < 0.22f -> drawTree(sx, roadTop, c)
                    r < 0.36f -> drawPalm(sx, roadTop - 1, 26 + (rnd(c, 81) * 12).toInt(), 0.05f, c, 1.5)
                    r < 0.5f -> drawReeds(sx, roadTop)
                    r < 0.56f -> drawFruitStand(sx, roadTop, c)
                }
                OLD_CAIRO -> if (c % 2 == 0) drawLanternPost(sx, roadTop) else if (r < 0.2f) drawCafe(sx, roadTop, c) else if (r < 0.36f) drawFruitStand(sx, roadTop, c)
                HILLS -> {
                    if (r < 0.35f) drawTree(sx, roadTop, c)
                    else if (r < 0.6f) drawShrub(sx, roadTop, c, 0x3E6E36)
                    drawFencePost(sx + 22, roadTop)
                }
            }
            if (c % 7 == 3 && c % 9 != 4 && musicPlaying && albumArt != null && biome != NILE && edge > 60) drawBillboard(sx + 14, roadTop)
            drawCritter(c, sx, biome, edge)
            drawFestivalRoadside(c, sx, biome, edge)
        }
        // Road signs and festival banners stand clear of each other and in front of the trees.
        for (c in first..last) if (c % 9 == 4 || c % 9 == 0) {
            val wx = c * cell.toDouble()
            val (biome, edge) = biomeAndEdge(wx, v)
            if (edge <= 60) continue
            val sx = (wx - off).roundToInt()
            if (c % 9 == 4) drawSign(sx + 20, roadTop, c, biome) else drawFestivalBanner(sx)
        }
        if (festival == Festival.RAMADAN || festival == Festival.EID_FITR || festival == Festival.MOULID) drawBunting(first, last, cell, off)
        drawPoleWires(first, last, cell, off)
        drawPlaceSign()
    }

    /** A big green welcome sign that passes by when the car reaches a saved place. */
    private fun drawPlaceSign() {
        val name = placeName ?: return
        val age = placeAge
        if (age.isNaN() || age < 0 || age > 60) return
        val text = name.uppercase().take(22)
        val tw = TinyFont.width(text)
        val label = "WELCOME TO"
        val lw = TinyFont.width(label)
        val bw = max(tw, lw) + 8
        // It comes in from the right and stops by the car for a while, then drives past.
        val stopX = carLeft + 80
        val x = when {
            age < 4 -> (w + 4 - (w + 4 - stopX) * (age / 4)).roundToInt()
            age < 40 -> stopX
            else -> (stopX - (age - 40) * V_NEAR * max(pace, 0.4)).roundToInt()
        }
        val baseY = roadTop
        val post = shade(0x8A8E96, 0.05f)
        val plate = shade(0x2E7A52, 0.05f)
        val top = baseY - 34
        for (k in 1..20) { put(x + 3, baseY - k, post); put(x + bw - 4, baseY - k, post) }
        rect(x, top, x + bw, top + 15, plate)
        rect(x + 1, top + 1, x + bw - 1, top + 1, mix(plate, 0xFFFFFF, 0.4f))
        rect(x + 1, top + 14, x + bw - 1, top + 14, mix(plate, 0xFFFFFF, 0.4f))
        TinyFont.draw(this, label, x + (bw - lw) / 2, top + 3, shade(0xD8E8D8, 0.05f))
        TinyFont.draw(this, text, x + (bw - tw) / 2, top + 9, shade(0xFFFFFF, 0.05f))
        // A little confetti while it first arrives.
        if (age in 3.0..9.0) {
            val colors = intArrayOf(0xFFD27A, 0xFF7AA8, 0x9FE0FF, 0xB8F0A0)
            for (k in 0 until 14) {
                val fx0 = x + (rnd(k, 401) * bw).toInt()
                val fy = top - 6 + ((age - 3) * (8 + rnd(k, 402) * 10)).toInt()
                put(fx0 + (sin(age * 4 + k) * 2).toInt(), fy, colors[k % 4])
            }
        }
    }

    /** Life by the road: sometimes a cat, a cow, someone waving, kids playing, a camel. */
    private fun drawCritter(c: Int, sx: Int, biome: Int, edge: Double) {
        if (edge < 50) return
        // A different crowd each time a stretch of road comes round again.
        val r = rnd(c, 500 + (floor(s / 600)).toInt())
        if (r > 0.13f) return
        val x = sx + 10
        val y = roadTop - 1
        val kind = (rnd(c, 501) * 6).toInt()
        val fur = shade(intArrayOf(0x3A3434, 0xE8A050, 0xF0F0EC, 0x8A8A90)[(rnd(c, 502) * 4).toInt() % 4], 0.05f)
        val skin = shade(0xC89A72, 0.05f)
        val shirt = shade(intArrayOf(0xC8443A, 0x3A6AB8, 0xF0E8D8, 0x4A9A5A)[(rnd(c, 503) * 4).toInt() % 4], 0.05f)
        val pants = shade(0x2E3448, 0.05f)
        val hair = shade(0x2A2020, 0.05f)
        val person = { ch: Char ->
            when (ch) { 'H' -> hair; 'F' -> skin; 'S' -> shirt; 'P' -> pants; else -> 0 }
        }
        when {
            kind == 0 || biome == CITY && kind < 3 -> { // cat, tail swishing
                val frame = Sprites.CAT
                val said = answered(FX_TAP_CAT, x + 6)
                // Tapped, it sits up, looks at you and says so.
                sprite(frame, x, y - frame.size + 1 - (if (said) 1 else 0), { ch -> if (ch == 'E') (if (night > 0.5f) 0xC8F070 else 0x2A2A20) else fur })
                if (sin(t * (if (said) 9 else 3) + c) > 0.3) put(x + 10, y - 5, fur)
                hit(FX_TAP_CAT, x, y - frame.size, x + 12, y)
                if (said) { bubble(x + 6, y - frame.size - 9, if (c % 3 == 0) "MRRP?" else "MEOW"); spot("roadcat") }
            }
            kind == 1 -> { // someone waving as we pass
                val near = abs(x - (carLeft + 30)) < 70
                val said = answered(FX_TAP_PERSON, x + 4)
                // Tapped, they wave back with everything they have, and hop.
                val frame = if ((near || said) && (t * (if (said) 9 else 4)).toInt() % 2 == 0) Sprites.PERSON_WAVE else Sprites.PERSON
                val hop = if (said && sin(t * 9) > 0.5) 1 else 0
                sprite(frame, x, y - frame.size + 1 - hop, person)
                hit(FX_TAP_PERSON, x, y - frame.size, x + 8, y)
                if (said) { bubble(x + 4, y - frame.size - 9, HELLOS[c.mod(HELLOS.size)]); spot("hello") }
            }
            kind == 2 && (biome == NILE || biome == HILLS) -> { // a cow, grazing
                sprite(Sprites.COW, x, y - Sprites.COW.size + 1, { ch -> when (ch) { 'W' -> shade(0xF4F2EC, 0.05f); 'H' -> shade(0xE8E0C8, 0.05f); 'E' -> 0x202020; else -> shade(0x5A3A2A, 0.05f) } })
            }
            kind == 3 && biome == DESERT -> {
                sprite(Sprites.CAMEL_RIDER, x, y - Sprites.CAMEL_RIDER.size + 1, { ch -> if (ch == 'S') shirt else shade(0x9A6A3A, 0.05f) })
            }
            kind == 4 && biome != COAST -> { // two kids passing a ball
                val ph = (t * 0.8 + c) % 2.0
                val a = if (ph < 1) ph else 2 - ph
                val kidFrame = if ((t * 3).toInt() % 2 == 0) Sprites.KID_A else Sprites.KID_B
                sprite(kidFrame, x, y - 6, person)
                sprite(kidFrame, x + 18, y - 6, person, flip = true)
                val bx = x + 3 + (a * 13).toInt()
                val by = y - 2 - (sin(a * PI) * 6).toInt()
                rect(bx, by, bx + 1, by + 1, 0xF0F0F0)
            }
            kind == 5 && biome == COAST -> { // a seagull on a post
                rect(x, y - 6, x + 1, y, shade(0x7A5E42, 0.05f))
                put(x - 1, y - 8, 0xF4F4F4); put(x, y - 8, 0xF4F4F4); put(x + 1, y - 8, 0xF4F4F4); put(x, y - 9, 0xF4F4F4)
                put(x + 2, y - 9, 0xE8A040); put(x - 2, y - 7, 0x9A9AA0)
            }
            else -> {
                val frame = if ((t * 0.5 + c).toInt() % 2 == 0) Sprites.PERSON else Sprites.PERSON_WAVE
                sprite(frame, x, y - frame.size + 1, person)
            }
        }
    }

    /** True while somebody near [x] is answering a tap of [kind]. */
    private fun answered(kind: Int, x: Int): Boolean {
        val f = latestFx(kind) ?: return false
        return t - f.start < 1.8 && abs(f.x - x) < 14
    }

    private fun drawLampPost(x: Int, baseY: Int) {
        val pole = shade(0x40444E, 0.05f)
        val hgt = 46
        for (k in 1..hgt) { put(x, baseY - k, pole); if (k < 8) put(x + 1, baseY - k, pole) }
        for (k in 1..7) put(x + k, baseY - hgt - (if (k < 3) 1 else 0), pole)
        val lampX = x + 7
        val lampY = baseY - hgt + 1
        val on = night > 0.35f || weather.grey > 0.5f
        rect(lampX - 1, lampY, lampX + 1, lampY, if (on) 0xFFE2A0 else shade(0xB8BCC4, 0.05f))
        if (ramadan) {
            // A Ramadan lantern (fanous) hanging from the arm.
            val fanous = if (night > 0.4f) 0xFFC860 else shade(0xD8A040, 0.05f)
            put(x + 3, baseY - hgt + 1, pole); put(x + 3, baseY - hgt + 2, pole)
            rect(x + 2, baseY - hgt + 3, x + 4, baseY - hgt + 6, fanous)
            put(x + 3, baseY - hgt + 7, fanous)
        }
        if (festive && night > 0.3f) {
            val col = intArrayOf(0xFF6060, 0x60FF90, 0xFFD060, 0x60B0FF)
            for (k in 0 until 5) put(x - 1, baseY - 10 - k * 7, col[(k + (t * 1.5).toInt()) % 4])
        }
        if (on) {
            val strength = if (night > 0.35f) night else 0.4f
            for (dy in 1..hgt + 6) {
                val spread = dy / 3
                for (dx in -spread..spread) {
                    val a = 0.14f * strength * (1f - dy / (hgt + 7f)) * (1f - abs(dx) / (spread + 1.5f))
                    if (dith(lampX + dx, lampY + dy, 0.75f)) blend(lampX + dx, lampY + dy, 0xFFD890, a)
                }
            }
        }
    }

    private fun drawTree(x: Int, baseY: Int, seed: Int) {
        val trunk = shade(0x5A4030, 0.05f)
        // Cairo's trees flower: jacaranda purple in May, flame trees red in June and July.
        val bloom = when {
            snowy -> 0
            month == 5 && rnd(seed, 89) < 0.6f -> 0x9A7AD8
            (month == 6 || month == 7) && rnd(seed, 89) < 0.6f -> 0xE0503A
            month == 3 && rnd(seed, 89) < 0.35f -> 0xF0B8C8
            else -> 0
        }
        val leaf = shade(if (bloom != 0) bloom else 0x3A6E3A, 0.05f)
        val leafLit = shade(if (bloom != 0) mix(bloom, 0xFFFFFF, 0.25f) else 0x5A8E48, 0.05f)
        val leafDark = shade(if (bloom != 0) mix(bloom, 0x2A5430, 0.45f) else 0x2A5430, 0.05f)
        val hgt = 8 + (rnd(seed, 82) * 6).toInt()
        for (k in 1..hgt) { put(x, baseY - k, trunk); put(x + 1, baseY - k, trunk) }
        val r = 7.0 + rnd(seed, 83) * 3.5
        val cy = baseY - hgt - r.toInt() + 2
        val sway = (sin(t * 0.7 + seed) * windKmh * 0.03).roundToInt()
        for (dy in -r.toInt()..r.toInt()) for (dx in -r.toInt()..r.toInt()) {
            val d2 = dx * dx + dy * dy
            if (d2 <= r * r) {
                val bumpy = rnd((x + dx) * 7 + dy, seed) < 0.12f && d2 > (r - 1.5) * (r - 1.5)
                if (bumpy) continue
                var c = when {
                    dx + dy < -r * 0.4 && night < 0.6f -> leafLit
                    dx + dy > r * 0.6 -> leafDark
                    else -> leaf
                }
                if (snowy && dy < -r * 0.4) c = 0xF2F6FA
                if (festive && night > 0.3f && rnd(dx * 31 + dy, seed + (t * 1.2).toInt()) < 0.03f) c = 0xFFD860
                put(x + dx + (if (dy < 0) sway else 0), cy + dy, c)
            }
        }
    }

    private fun drawShrub(x: Int, baseY: Int, seed: Int, col: Int) {
        val c = shade(col, 0.05f)
        val lit = mix(c, 0xFFFFFF, 0.12f)
        for (dx in -4..4) put(x + dx, baseY - 1, c)
        for (dx in -3..3) put(x + dx, baseY - 2, if (dx < 0) lit else c)
        for (dx in -2..2) put(x + dx, baseY - 3, if (dx < 0) lit else c)
        if (rnd(seed, 84) < 0.5f) { put(x, baseY - 4, c); put(x - 1, baseY - 4, lit) }
    }

    private fun drawReeds(x: Int, baseY: Int) {
        val c = shade(0x6E8E3E, 0.05f)
        val top = shade(0x8A6A3A, 0.05f)
        for (i in 0 until 6) {
            val hh = 5 + (i * 7 % 5)
            val sway = if (sin(t * 1.2 + i) > 0.5) 1 else 0
            for (k in 1..hh) put(x + i * 2 + (if (k > hh - 2) sway else 0), baseY - k, c)
            put(x + i * 2 + sway, baseY - hh - 1, top)
        }
    }

    private fun drawPole(x: Int, baseY: Int) {
        val c = shade(0x5A4632, 0.05f)
        for (k in 1..34) { put(x, baseY - k, c); put(x + 1, baseY - k, c) }
        for (dx in -4..5) put(x + dx, baseY - 32, c)
        put(x - 4, baseY - 33, shade(0xD8D8D0, 0.05f)); put(x + 5, baseY - 33, shade(0xD8D8D0, 0.05f))
    }

    private fun drawPoleWires(first: Int, last: Int, cell: Int, off: Double) {
        val c = shade(0x2E2A2A, 0.1f)
        for (cc in first..last) {
            if (cc % 3 != 0) continue
            val wx = cc * cell.toDouble()
            val wx2 = (cc + 3) * cell.toDouble()
            if (biomeAndEdge(wx, V_NEAR).first != DESERT || biomeAndEdge(wx2, V_NEAR).first != DESERT) continue
            val x1 = (wx - off).roundToInt()
            val x2 = (wx2 - off).roundToInt()
            for (wire in 0..1) {
                val y = roadTop - 33 + wire * 2
                val xa = x1 + (if (wire == 0) -4 else 5)
                val xb = x2 + (if (wire == 0) -4 else 5)
                for (x in xa + 1 until xb) {
                    val f = (x - xa).toDouble() / (xb - xa)
                    put(x, (y + 22 * f * (1 - f)).roundToInt(), c)
                }
            }
            // Birds resting on the wire, now and then.
            if (rnd(cc, 140) < 0.35f) {
                val n = 2 + (rnd(cc, 141) * 4).toInt()
                for (b in 0 until n) {
                    val f = 0.25 + b * 0.09
                    val bx = (x1 - 4 + f * (x2 - x1)).roundToInt()
                    val by = (roadTop - 33 + 22 * f * (1 - f)).roundToInt()
                    val bird = shade(0x2A2830, 0.08f)
                    put(bx, by - 1, bird); put(bx + 1, by - 1, bird); put(bx, by - 2, bird)
                    if (sin(t * 2 + b + cc) > 0.9) put(bx + 1, by - 3, bird)
                }
            }
        }
    }

    /** Road-sign destinations that fit the landscape being driven through. */
    private val places = arrayOf(
        arrayOf("GIZA", "FAYOUM", "SIWA", "BAHARIYA"), // desert
        arrayOf("LUXOR", "ASWAN", "MINYA", "SOHAG"), // Nile
        arrayOf("ALEX", "ALAMEIN", "MATROUH", "RASHID"), // coast
        arrayOf("CAIRO", "MAADI", "HELIOPOLIS", "ZAMALEK"), // city
        arrayOf("DAHAB", "ST CATHERINE", "NUWEIBA", "TABA"), // hills
        arrayOf("FARAFRA", "BAHARIYA", "CRYSTAL MT", "DAKHLA"), // White Desert
        arrayOf("SUEZ", "ISMAILIA", "PORT SAID", "FAYED"), // canal
        arrayOf("TANTA", "MANSOURA", "ZAGAZIG", "DAMIETTA"), // Delta
        arrayOf("KHAN KHALILI", "AL AZHAR", "FUSTAT", "CITADEL"), // Old Cairo
    )

    private fun drawSign(x: Int, baseY: Int, seed: Int, biome: Int) {
        val post = shade(0x8A8E96, 0.05f)
        val plate = shade(0x2E7A52, 0.05f)
        val places = places[biome.coerceIn(0, places.size - 1)]
        // On the grand tour the signs count the real kilometres down to the next town.
        val tour = if (tourKm.isNaN()) null else GrandTour.at(tourKm)
        val text = if (tour != null) tour.next.name + " " + kotlin.math.ceil(tour.left).toInt()
            else places[(rnd(seed, 85) * places.size).toInt() % places.size] + " " + (10 + (rnd(seed, 86) * 290).toInt())
        val tw = TinyFont.width(text)
        for (k in 1..12) { put(x, baseY - k, post); put(x + tw + 3, baseY - k, post) }
        rect(x - 1, baseY - 21, x + tw + 4, baseY - 12, plate)
        rect(x, baseY - 20, x + tw + 3, baseY - 20, mix(plate, 0xFFFFFF, 0.4f))
        TinyFont.draw(this, text, x + 2, baseY - 18, shade(0xF2F4F0, 0.05f))
        hit(FX_TAP_SIGN, x - 1, baseY - 21, x + tw + 4, baseY)
        val tp = latestFx(FX_TAP_SIGN)
        if (tp != null && t - tp.start < 1.6 && abs(tp.x - (x + tw / 2)) < tw) bubble(x + tw / 2, baseY - 30, "ARE WE THERE YET?")
    }

    /** A roadside billboard showing the cover of the song that's playing. */
    private fun drawBillboard(x: Int, baseY: Int) {
        val art = albumArt ?: return
        val n = ART_SIZE
        val post = shade(0x5A5E66, 0.05f)
        val frame = shade(0x2A2C34, 0.05f)
        val top = baseY - 12 - n - 2
        hit(FX_TAP_BILLBOARD, x - 1, top, x + n, baseY)
        if (fxActive(FX_TAP_BILLBOARD, 1.2)) bubble(x + n / 2, top - 8, "NEXT!")
        for (k in 1..12) { put(x + 4, baseY - k, post); put(x + n - 3, baseY - k, post) }
        rect(x - 1, top, x + n, top + n + 1, frame)
        val lit = night > 0.35f
        for (yy in 0 until n) for (xx in 0 until n) {
            val c = art[yy * n + xx]
            put(x + xx, top + 1 + yy, if (lit) mix(c, 0x000000, 0.1f) else mul(c, mix(tint, 0xFFFFFF, 0.4f)))
        }
        if (lit) {
            // Two little lamps lighting it from below.
            put(x + 2, top + n + 2, 0xFFF0C0); put(x + n - 3, top + n + 2, 0xFFF0C0)
            for (xx in 0 until n) blend(x + xx, top + n, 0xFFF0C0, 0.2f)
        }
    }

    private fun drawKmStone(x: Int, baseY: Int, seed: Int) {
        rect(x, baseY - 6, x + 4, baseY - 1, shade(0xEDEDEA, 0.05f))
        rect(x, baseY - 8, x + 4, baseY - 7, shade(0xC8443A, 0.05f))
        put(x + 2, baseY - 4, shade(0x404040, 0.05f))
    }

    private fun drawUmbrella(x: Int, baseY: Int, seed: Int) {
        val cols = intArrayOf(0xE85A4A, 0x3A8AD8, 0xF0C040, 0x40B080)
        val a = shade(cols[(rnd(seed, 87) * 4).toInt() % 4], 0.05f)
        val b = shade(0xF4F2EC, 0.05f)
        for (k in 1..12) put(x, baseY - k, shade(0x8A7A6A, 0.05f))
        for (dy in 0..3) for (dx in -(dy * 2 + 3)..(dy * 2 + 3)) put(x + dx, baseY - 15 + dy, if (((dx + 20) / 3) % 2 == 0) a else b)
    }

    private fun drawFencePost(x: Int, baseY: Int) {
        val c = shade(0x7A5E42, 0.05f)
        for (k in 1..6) put(x, baseY - k, c)
        for (dx in -21..0) { put(x + dx, baseY - 4, mix(c, hazeCol, 0.12f)); put(x + dx, baseY - 2, mix(c, hazeCol, 0.12f)) }
    }

    // =====================================================================
    // White Desert, Suez Canal, Delta, Old Cairo
    // =====================================================================

    /** More flowers by the road in spring. */
    private val flowerSeason get() = if (month in 2..4) 2.6f else 1f

    private fun drawNewFarSpecials(off: Double, haze: Float) {
        val cell = 150
        val first = floor((off - 90) / cell).toInt()
        val last = floor((off + w + 90) / cell).toInt()
        for (c in first..last) {
            val wx = c * cell + 40 + rnd(c, 240) * 60.0
            val (biome, edge) = biomeAndEdge(wx, V_FAR)
            if (edge < 90) continue
            val x = (wx - off).roundToInt()
            val r = rnd(c, 241)
            when (biome) {
                OLD_CAIRO -> if (r < 0.3f) drawCitadelMosque(x, shade(0x7E6A58, haze)) else drawMamlukMinaret(x, horizon, 34 + (r * 26).toInt(), shade(0x94785C, haze), c)
                CANAL -> if (r < 0.45f) drawCableBridge(x, haze) else for (k in 0..4) drawPalm(x + k * 9, horizon - 3, 7 + (rnd(c * 7 + k, 242) * 5).toInt(), 0.45f, c + k, 0.45)
                DELTA -> {
                    // A village on the skyline: boxes, a dome, a slim minaret, and palms.
                    val wall = shade(0xC4A888, haze)
                    for (k in 0..5) { val hh = 4 + (rnd(c * 9 + k, 243) * 6).toInt(); rect(x + k * 6, horizon - 5 - hh, x + k * 6 + 4, horizon - 4, wall); if (night > 0.4f && k % 2 == 0) put(x + k * 6 + 2, horizon - 7, 0xFFD27A) }
                    rect(x + 14, horizon - 24, x + 15, horizon - 4, wall); rect(x + 13, horizon - 18, x + 16, horizon - 18, wall); put(x + 14, horizon - 25, wall)
                    if (prayerNow) adhan(x + 14, horizon - 19, c)
                    for (k in 0..3) drawPalm(x - 6 + k * 13, horizon - 4, 9 + (rnd(c * 5 + k, 244) * 5).toInt(), 0.4f, c + k, 0.5)
                }
            }
        }
    }

    /** A Mamluk minaret: square base, octagonal shaft, two balconies and a bulb on top. */
    private fun drawMamlukMinaret(x: Int, baseY: Int, hgt: Int, col: Int, seed: Int) {
        val lit = mix(col, skyHor, 0.25f)
        rect(x - 3, baseY - hgt * 4 / 10, x + 3, baseY, col)
        rect(x - 4, baseY - hgt * 4 / 10, x + 4, baseY - hgt * 4 / 10 + 1, lit)
        rect(x - 2, baseY - hgt * 7 / 10, x + 2, baseY - hgt * 4 / 10, col)
        rect(x - 3, baseY - hgt * 7 / 10, x + 3, baseY - hgt * 7 / 10, lit)
        rect(x - 1, baseY - hgt * 9 / 10, x + 1, baseY - hgt * 7 / 10, col)
        rect(x - 1, baseY - hgt - 1, x + 1, baseY - hgt + 1, col); put(x, baseY - hgt - 2, col); put(x, baseY - hgt - 4, lit); put(x, baseY - hgt - 3, col)
        if (night > 0.4f) { put(x - 2, baseY - hgt * 7 / 10 - 1, mix(col, 0x9CF0B0, 0.7f * night)); put(x + 2, baseY - hgt * 7 / 10 - 1, mix(col, 0x9CF0B0, 0.7f * night)) }
        hit(FX_TAP_MOSQUE, x - 4, baseY - hgt, x + 4, baseY)
        val tm = latestFx(FX_TAP_MOSQUE)
        if (prayerNow || (tm != null && t - tm.start < 4 && abs(tm.x - x) < 14)) adhan(x, baseY - hgt * 7 / 10 - 1, seed)
    }

    /** The big cable-stayed bridge over the canal. */
    private fun drawCableBridge(x: Int, haze: Float) {
        val c = shade(0xB8B2A4, haze)
        val cable = shade(0xD8D2C4, haze)
        val deck = horizon - 14
        rect(x - 76, deck, x + 76, deck + 1, c)
        for (px in intArrayOf(x - 34, x + 34)) {
            for (k in 0..46) { put(px - 1, horizon - k, c); if (k < 30) put(px + 1, horizon - k, c) }
            for (i in 1..6) { line(px - 1, horizon - 45 + i * 2, px - i * 6, deck, cable, 0.7f); line(px - 1, horizon - 45 + i * 2, px + i * 6, deck, cable, 0.7f) }
            if (night > 0.4f && (t % 2.4) < 0.4) put(px - 1, horizon - 47, 0xFF5050)
        }
        for (k in 0..5) rect(x - 72 + k * 6, deck + 2, x - 71 + k * 6, horizon, c)
        for (k in 0..5) rect(x + 42 + k * 6, deck + 2, x + 43 + k * 6, horizon, c)
        if (night > 0.4f) for (k in -7..7) put(x + k * 10, deck - 1, 0xFFD890)
    }

    /** One column of the Delta's fields: plots of different crops with ditches between them. */
    private fun drawFieldColumn(x: Int, wx: Double, haze: Float, edge: Double) {
        val rows = midBase - horizon
        val hgt = (rows - 6 + (2 * sin(wx * 0.02)).toInt())
        val top = midBase - hgt
        val plot = floor((wx + 6 * sin(wx * 0.03)) / 58).toInt()
        val crop = (rnd(plot, 245) * 4).toInt()
        val base = when {
            crop == 0 && month in 4..5 -> 0xE0BC58 // wheat before the harvest
            crop == 0 && month in 1..3 -> 0x6EA048
            crop == 1 && month in 8..9 -> 0x8CA060 // cotton
            crop == 1 -> 0x5A9440
            crop == 2 && month in 6..8 -> 0x7CC04A // rice
            crop == 2 -> 0x4E8A3C
            else -> 0x739E44 // clover
        }
        val c0 = shade(base, haze)
        for (y in horizon until top) put(x, y, shade(0x6A8E4C, haze + 0.1f))
        for (y in top until midBase) {
            val d = y - top
            // Furrows get wider towards us.
            val step = 2 + d * 3 / rows
            var c = if ((y % (step + 1)) == 0) mix(c0, 0x000000, 0.12f) else c0
            if (crop == 1 && month in 8..10 && rnd(wx.toInt() * 3 + y * 17, 246) < 0.16f) c = shade(0xF4F2EC, haze)
            if (crop == 0 && month in 4..5 && sin(wx * 0.4 + t * 1.6 + y) > 0.75) c = mix(c, 0xFFF0B0, 0.2f)
            put(x, y, c)
        }
        // An irrigation ditch near the road, and dividing paths.
        val ditch = mix(shade(0x4E8CA0, 0.1f), skyHor, 0.3f)
        put(x, midBase - 3, ditch); put(x, midBase - 4, if (rnd(wx.toInt() / 3, floor(t).toInt()) < 0.1f) mix(ditch, 0xFFFFFF, 0.3f) else ditch)
        if (Math.floorMod(floor(wx + 6 * sin(wx * 0.03)).toInt(), 58) < 2) for (y in top until midBase - 4) put(x, y, shade(0x9A7E54, haze))
        if (edge < 40) for (y in top until midBase) blend(x, y, shade(0x4C7C3C, haze), (1 - edge / 40).toFloat() * 0.5f)
    }

    /** One column of Old Cairo's street front: striped stone, carved arches, wooden bays. */
    private fun drawOldCairoColumn(x: Int, wx: Double, haze: Float, edge: Double) {
        val cw = 34
        val cell = floor(wx / cw).toInt()
        val i = (wx - cell * cw).toInt()
        val kind = rnd(cell, 250)
        val hgt = if (edge < 20) 0 else 24 + (rnd(cell, 251) * 18).toInt()
        val yTop = midBase - hgt
        val stoneA = shade(intArrayOf(0xD8BC92, 0xC9A67C, 0xE0CBA6, 0xBE9A78)[(rnd(cell, 252) * 4).toInt() % 4], haze)
        val stoneB = if (kind < 0.35f) shade(0xB0705A, haze) else mix(stoneA, 0x000000, 0.05f)
        val dark = shade(0x4A362C, haze)
        val wood = shade(0x7E5436, haze)
        val glow = 0xFFC86A
        for (y in yTop until midBase) {
            val wy = y - yTop
            var c = if ((wy / 3) % 2 == 0) stoneA else stoneB
            val fromBase = midBase - 1 - y
            // The ground floor: a pointed arch with a shop or a door inside.
            val ax = abs(i - cw / 2)
            val archTop = 13 - ax * ax / 10
            if (ax <= 9 && fromBase < archTop) {
                val shop = kind > 0.4f
                c = if (night > 0.35f && shop) mix(dark, glow, 0.55f * night * (0.6f + 0.4f * fromBase / 13f)) else dark
                // Goods hanging in the shop: brass, cloth, lanterns.
                if (shop && fromBase in 5..10 && (i * 7 + cell) % 5 == 0) c = shade(intArrayOf(0xE0A840, 0xC84A5A, 0x3A8AA0, 0xE8E0C8)[(i + cell) and 3], haze * 0.6f)
            } else if (ax <= 10 && fromBase < archTop + 1) c = mix(stoneA, 0xFFFFFF, 0.2f)
            // Upstairs: a mashrabiya, the carved wooden bay window.
            val b0 = if (cell % 2 == 0) 5 else 19
            if (i in b0..b0 + 9 && wy in 4..13 && hgt > 30) {
                c = if (wy == 4 || wy == 13 || i == b0 || i == b0 + 9) mix(wood, 0x000000, 0.2f) else if ((i + wy) % 2 == 0) wood else if (night > 0.35f && rnd(cell, 253) < 0.7f) mix(wood, glow, 0.7f * night) else mix(wood, 0x000000, 0.35f)
            } else if (wy in 6..11 && (i in b0 + 13..b0 + 15 || i in b0 - 13..b0 - 11) && hgt > 28) c = if (night > 0.35f && rnd(cell, 254) < 0.5f) mix(dark, glow, 0.7f * night) else dark
            // Stepped battlements along the roof.
            if (wy < 3 && (i / 2) % 3 == wy % 3 && wy < 2) continue
            if (i == 0) c = mix(c, 0x000000, 0.2f)
            put(x, y, c)
        }
        // Awnings over some of the shops.
        if (hgt > 0 && kind > 0.55f && abs(i - cw / 2) <= 12) {
            val aw = shade(if ((i / 3) % 2 == 0) (if (kind > 0.8f) 0x3E8A6A else 0xC8503E) else 0xF0E6D0, haze * 0.6f)
            val ay = midBase - 15 + abs(i - cw / 2) / 6
            put(x, ay, aw); put(x, ay + 1, aw); put(x, ay + 2, mix(aw, 0x000000, 0.15f))
        }
    }

    private fun drawNewMidObject(biome: Int, c: Int, sx: Int, r: Float) {
        when (biome) {
            WHITE_DESERT -> when {
                r < 0.5f -> drawChalkRock(sx, midBase - 3, 11 + (rnd(c, 255) * 12).toInt(), c, 0.2f)
                r < 0.58f -> drawDesertCamp(sx, midBase - 3)
                r < 0.64f -> drawFennec(sx, midBase - 4, c)
            }
            DELTA -> when {
                r < 0.14f -> drawPigeonTower(sx, midBase - 5, c)
                r < 0.3f -> drawPalm(sx, midBase - 6, 15 + (rnd(c, 52) * 8).toInt(), 0.25f, c, 0.8)
                r < 0.4f -> drawBuffalo(sx, midBase - 6, c)
                r < 0.52f -> drawEgrets(sx, midBase - 7, c)
                r < 0.6f -> drawWaterwheel(sx, midBase - 3)
                r < 0.68f -> drawTractor(sx, midBase - 6)
            }
            OLD_CAIRO -> if (r < 0.2f) drawMamlukMinaret(sx, midBase, 50 + (rnd(c, 256) * 18).toInt(), shade(0xC8A882, 0.2f), c)
            CANAL -> if (r < 0.1f) drawFelucca(sx, midBase - 4, c) else if (r in 0.1f..0.2f) drawPilotBoat(sx, midBase - 5)
        }
        if (biome == CANAL) drawShips()
    }

    private var shipFrame = -1.0

    /** Container ships and tankers gliding through the canal, far bigger than anything else here. */
    private fun drawShips() {
        if (shipFrame == t) return // once per frame
        shipFrame = t
        val slot = floor(t / SHIP_SLOT).toInt()
        for (sl in slot - 1..slot) {
            val e = t - sl * SHIP_SLOT - rnd(sl, 260) * 10
            val len = 120 + (rnd(sl, 261) * 70).toInt()
            val ltr = rnd(sl, 262) < 0.5f
            val p = e / 70.0
            if (p < 0 || p > 1) continue
            val x = (if (ltr) -len - 6 + (w + len + 12) * p else w + 6 - (w + len + 12) * p).roundToInt()
            val y = horizon + 9
            val kind = rnd(sl, 263)
            val hull = shade(intArrayOf(0x2E4A6E, 0x3A3A42, 0x7A2E2E, 0x2E5E50)[(rnd(sl, 264) * 4).toInt() % 4], 0.12f)
            val keel = shade(0x8E3A34, 0.12f)
            // Hull with a raked bow.
            for (dy in 0..9) {
                val cut = (9 - dy) * 0 + dy / 2
                val x0 = if (ltr) x + dy / 3 else x + cut
                val x1 = if (ltr) x + len - cut else x + len - dy / 3
                rect(x0, y - 9 + dy, x1, y - 9 + dy, if (dy >= 8) keel else hull)
            }
            rect(x + 1, y - 9, x + len - 1, y - 9, mix(hull, 0xFFFFFF, 0.35f))
            val white = shade(0xEEECE4, 0.12f)
            val bridge = if (ltr) x + 8 else x + len - 20
            rect(bridge, y - 30, bridge + 11, y - 10, white)
            for (f in 0..3) for (k in 0..3) put(bridge + 1 + k * 3, y - 27 + f * 4, if (night > 0.4f) 0xFFD890 else shade(0x3A5068, 0.12f))
            rect(bridge - 2, y - 29, bridge + 13, y - 28, white)
            rect(bridge + 3, y - 36, bridge + 6, y - 31, shade(0xD8763A, 0.12f))
            for (k in 0 until 6) { val ph = (t * 0.25 + k / 6.0) % 1.0; blend(bridge + 5 + (if (ltr) -1 else 1) * (ph * 16).toInt(), y - 37 - (ph * 8).toInt(), 0xB8BCC4, (0.35 * (1 - ph)).toFloat()) }
            if (kind < 0.7f) {
                // Stacks of containers in every colour.
                val cols = intArrayOf(0xC8483C, 0x3A78B0, 0xE09A3A, 0x4A9A6A, 0xD8D4CA, 0x7A5AA0, 0x2E8A9A)
                var cx = if (ltr) x + 22 else x + 8
                val endX = if (ltr) x + len - 14 else x + len - 24
                var n = 0
                while (cx + 9 < endX) {
                    val tall = 2 + (rnd(sl * 40 + n, 265) * 4).toInt()
                    for (k in 0 until tall) {
                        val col = shade(cols[(rnd(sl * 400 + n * 9 + k, 266) * cols.size).toInt() % cols.size], 0.14f)
                        rect(cx, y - 13 - k * 4, cx + 8, y - 10 - k * 4, col)
                        rect(cx, y - 13 - k * 4, cx + 8, y - 13 - k * 4, mix(col, 0xFFFFFF, 0.2f))
                        for (q in 2..6 step 2) put(cx + q, y - 11 - k * 4, mix(col, 0x000000, 0.12f))
                    }
                    cx += 10; n++
                }
            } else {
                // A tanker: pipes and a low deck.
                val pipe = shade(0xB86A3A, 0.14f)
                rect(x + 24, y - 11, x + len - 24, y - 10, pipe)
                for (k in 0 until (len - 50) / 14) { rect(x + 26 + k * 14, y - 14, x + 27 + k * 14, y - 11, pipe) }
            }
            if (night > 0.4f) { put(if (ltr) x + len - 4 else x + 4, y - 12, 0xFFFFFF); put(if (ltr) x + len - 6 else x + 6, y - 7, if (ltr) 0x50FF70 else 0xFF5050) }
            // The wash along the waterline.
            for (dx in 0..len step 3) blend(x + dx, y + 1, 0xFFFFFF, 0.22f + 0.2f * sin(t * 2 + dx).toFloat().coerceAtLeast(0f))
            hit(FX_TAP_SHIP, x, y - 34, x + len, y)
            val horn = latestFx(FX_TAP_SHIP)
            if (horn != null && t - horn.start < 3) bubble((bridge + 6).coerceIn(30, w - 30), y - 46, "BWAAAAMP")
            if (p in 0.4..0.6) spot("ship")
        }
    }

    private fun drawPilotBoat(x: Int, y: Int) {
        val bob = (sin(t * 1.6 + x * 0.1) * 0.8).roundToInt()
        rect(x, y - 1 + bob, x + 10, y + bob, shade(0xE07A2E, 0.12f)); rect(x + 2, y - 4 + bob, x + 6, y - 2 + bob, shade(0xF2F0E8, 0.12f))
        put(x + 5, y - 3 + bob, shade(0x3A5068, 0.12f)); put(x + 4, y - 6 + bob, shade(0x60606A, 0.12f)); put(x + 4, y - 5 + bob, shade(0x60606A, 0.12f))
        for (k in 1..7) blend(x - k, y + 1 + bob, 0xFFFFFF, 0.4f * (1 - k / 8f))
    }

    /** A few tents and a fire, glowing after dark. */
    private fun drawDesertCamp(x: Int, baseY: Int) {
        for (n in 0..1) {
            val x0 = x + n * 17
            val cloth = if (night > 0.4f) mix(shade(0xC87A4A, 0.2f), 0xFFC070, 0.5f * night) else shade(if (n == 0) 0xC87A4A else 0xE0D0A8, 0.2f)
            for (k in 0..6) rect(x0 - 7 + k, baseY - k, x0 + 7 - k, baseY - k, if (k % 3 == 1) mix(cloth, 0x000000, 0.12f) else cloth)
            rect(x0 - 1, baseY - 3, x0 + 1, baseY, shade(0x4A3428, 0.2f))
        }
        if (night > 0.3f) {
            val fx0 = x + 30
            for (dy in -6..3) for (dx in -8..8) { val d = dx * dx + dy * dy * 2; if (d < 64) blend(fx0 + dx, baseY - 1 + dy, 0xFF9A3A, 0.2f * night * (1 - d / 64f)) }
            val fl = (t * 9).toInt() % 3
            put(fx0, baseY - 1, 0xFFE070); put(fx0 + 1, baseY - 1, 0xFFB040); put(fx0 - 1, baseY - 1, 0xFF8030); put(fx0 + fl - 1, baseY - 2, 0xFFB040); put(fx0, baseY - 3, if (fl == 1) 0xFFE070 else 0xFF8030)
        }
    }

    private fun drawFennec(x: Int, baseY: Int, seed: Int) {
        val c = shade(0xE8C890, 0.15f); val ear = shade(0xC89A6A, 0.15f)
        rect(x, baseY - 3, x + 5, baseY - 2, c); put(x, baseY - 1, c); put(x + 2, baseY - 1, c); put(x + 5, baseY - 1, c)
        rect(x + 5, baseY - 5, x + 7, baseY - 4, c); put(x + 8, baseY - 4, 0x201818)
        val twitch = if (sin(t * 2.3 + seed) > 0.8) 1 else 0
        put(x + 5, baseY - 6, ear); put(x + 5, baseY - 7 + twitch, ear); put(x + 7, baseY - 6, ear); put(x + 7, baseY - 7, ear)
        put(x - 1, baseY - 4, c); put(x - 2, baseY - 5, c); put(x - 3, baseY - 5, shade(0x7A5A3A, 0.15f))
        spot("fennec")
    }

    /** A whitewashed pigeon tower, pierced with nest holes, and its pigeons. */
    private fun drawPigeonTower(x: Int, baseY: Int, seed: Int) {
        val wall = shade(0xEFE4D0, 0.2f); val dark = shade(0xB49E84, 0.2f); val hole = shade(0x5A4636, 0.2f)
        val hgt = 24 + (rnd(seed, 258) * 6).toInt()
        for (k in 0..hgt) {
            val hw = (6 - 4.2 * k / hgt).roundToInt()
            for (dx in -hw..hw) put(x + dx, baseY - k, if (dx > hw / 2) dark else wall)
            if (k % 4 == 2 && k < hgt - 2) for (dx in -hw + 1..hw - 1 step 2) put(x + dx, baseY - k, hole)
            if (k % 8 == 5) { put(x - hw - 1, baseY - k, shade(0x7A5A3A, 0.2f)); put(x + hw + 1, baseY - k, shade(0x7A5A3A, 0.2f)) }
        }
        if (night < 0.5f) for (i in 0 until 5) {
            val a = t * (0.9 + i * 0.07) + i * 1.3
            val bx = x + (cos(a) * (12 + i * 2)).toInt(); val by = baseY - hgt - 4 + (sin(a) * 4).toInt() - i
            val c = shade(0xF4F4F4, 0.1f)
            put(bx, by, c); if ((t * 6 + i).toInt() % 2 == 0) { put(bx - 1, by - 1, c); put(bx + 1, by - 1, c) } else { put(bx - 1, by, c); put(bx + 1, by, c) }
        }
    }

    private fun drawBuffalo(x: Int, baseY: Int, seed: Int) {
        val c = shade(0x4A4644, 0.15f)
        rect(x, baseY - 6, x + 11, baseY - 3, c)
        for (lx in intArrayOf(1, 3, 8, 10)) rect(x + lx, baseY - 2, x + lx, baseY, c)
        val graze = if (sin(t * 0.5 + seed) > 0) 2 else 0
        rect(x + 12, baseY - 6 + graze, x + 15, baseY - 4 + graze, c)
        put(x + 12, baseY - 7 + graze, shade(0xC8BCA8, 0.15f)); put(x + 11, baseY - 8 + graze, shade(0xC8BCA8, 0.15f)); put(x + 14, baseY - 7 + graze, shade(0xC8BCA8, 0.15f))
        // A cattle egret riding along.
        if (seed % 2 == 0) { put(x + 5, baseY - 7, shade(0xFFFFFF, 0.1f)); put(x + 6, baseY - 8, shade(0xFFFFFF, 0.1f)); put(x + 7, baseY - 9, shade(0xF0C050, 0.1f)); put(x + 4, baseY - 7, shade(0xFFFFFF, 0.1f)) }
    }

    private fun drawEgrets(x: Int, baseY: Int, seed: Int) {
        val c = shade(0xFFFFFF, 0.1f)
        for (i in 0 until 5) {
            val bx = x + i * 6 + (rnd(seed * 5 + i, 259) * 4).toInt()
            val by = baseY + (i % 3)
            val peck = sin(t * 1.4 + i * 2) > 0.6
            put(bx, by, c); put(bx + 1, by, c); put(bx + 2, by, c); put(bx + 1, by + 1, shade(0x5A5048, 0.1f))
            if (peck) { put(bx + 3, by, c); put(bx + 4, by + 1, shade(0xF0B040, 0.1f)) } else { put(bx + 3, by - 1, c); put(bx + 3, by - 2, c); put(bx + 4, by - 2, shade(0xF0B040, 0.1f)) }
        }
    }

    /** A sakia, the old waterwheel, still turning. */
    private fun drawWaterwheel(x: Int, baseY: Int) {
        val c = shade(0x7A5636, 0.15f); val a0 = t * 0.6
        val cy = baseY - 9
        for (k in 0 until 40) { val a = k * PI / 20; put(x + (cos(a) * 8).roundToInt(), cy + (sin(a) * 8).roundToInt(), c) }
        for (k in 0 until 4) { val a = a0 + k * PI / 4; line(x - (cos(a) * 8).roundToInt(), cy - (sin(a) * 8).roundToInt(), x + (cos(a) * 8).roundToInt(), cy + (sin(a) * 8).roundToInt(), c) }
        for (k in 0 until 8) { val a = a0 + k * PI / 4; val bx = x + (cos(a) * 9).roundToInt(); val by = cy + (sin(a) * 9).roundToInt(); put(bx, by, shade(0xC07A4A, 0.1f)); if (cos(a) > 0.3) blend(bx + 1, by + 1, 0xBFE6F4, 0.7f) }
        line(x, cy, x - 5, baseY, c); line(x, cy, x + 5, baseY, c)
    }

    private fun drawTractor(x: Int, baseY: Int) {
        val c = shade(0xC83A34, 0.12f)
        rect(x + 6, baseY - 6, x + 14, baseY - 3, c); rect(x, baseY - 9, x + 6, baseY - 3, c); rect(x + 1, baseY - 8, x + 4, baseY - 6, shade(0x9ABCD0, 0.12f))
        put(x + 12, baseY - 8, shade(0x303038, 0.12f)); put(x + 12, baseY - 7, shade(0x303038, 0.12f))
        disc(x + 2, baseY - 2, 3f, shade(0x26262C, 0.1f)); put(x + 2, baseY - 2, shade(0xE0C040, 0.1f)); disc(x + 12, baseY - 1, 2f, shade(0x26262C, 0.1f))
        if ((t % 1.0) < 0.5) blend(x + 12, baseY - 10, 0x909098, 0.6f)
    }

    /** A cart of whatever is in season: oranges, strawberries, watermelons, mangoes, dates. */
    private fun drawFruitStand(x: Int, baseY: Int, seed: Int) {
        val fruit = when (month) { 12, 1, 2 -> 0xF08A2A; 3, 4 -> 0xE0384A; 5, 6 -> 0x4E9A48; 7, 8, 9 -> 0xF0B030; else -> 0x8A3A2A }
        val wood = shade(0x8A6240, 0.05f)
        rect(x, baseY - 7, x + 20, baseY - 5, wood); put(x + 2, baseY - 4, wood); put(x + 18, baseY - 4, wood)
        disc(x + 4, baseY - 2, 2f, shade(0x3A2E26, 0.05f)); disc(x + 16, baseY - 2, 2f, shade(0x3A2E26, 0.05f))
        for (k in 0..3) for (dx in k..(18 - k)) put(x + 1 + dx, baseY - 8 - k, shade(if ((dx + k) % 3 == 0) mix(fruit, 0xFFFFFF, 0.25f) else fruit, 0.05f))
        // A striped shade and a lamp.
        rect(x, baseY - 20, x, baseY - 8, wood); rect(x + 20, baseY - 20, x + 20, baseY - 8, wood)
        for (dx in -2..22) { val aw = shade(if (((dx + 2) / 3) % 2 == 0) 0xD8483A else 0xF4EEDC, 0.05f); put(x + dx, baseY - 21, aw); put(x + dx, baseY - 20, aw); if (((dx + 2) / 3) % 2 == 0) put(x + dx, baseY - 19, aw) }
        if (night > 0.35f) { put(x + 10, baseY - 18, 0xFFF0B0); for (dy in -6..6) for (dx in -9..9) blend(x + 10 + dx, baseY - 13 + dy, 0xFFD890, 0.12f * night * (1 - (abs(dx) + abs(dy)) / 15f).coerceAtLeast(0f)) }
    }

    private fun drawLanternPost(x: Int, baseY: Int) {
        val iron = shade(0x2E2A2C, 0.05f)
        for (k in 1..30) put(x, baseY - k, iron)
        rect(x - 1, baseY - 2, x + 1, baseY - 1, iron); rect(x - 2, baseY - 30, x + 2, baseY - 30, iron); rect(x - 2, baseY - 36, x + 2, baseY - 36, iron); put(x, baseY - 37, iron); put(x, baseY - 38, iron)
        val on = night > 0.35f
        val g = if (on) 0xFFD27A else shade(0xC8CCD0, 0.05f)
        rect(x - 1, baseY - 35, x + 1, baseY - 31, g)
        for (k in 31..35) { put(x - 2, baseY - k, iron); put(x + 2, baseY - k, iron) }
        if (on) for (dy in -12..26) for (dx in -11..11) { val d = sqrt((dx * dx + dy * dy * 0.4).toDouble()); if (d < 11 && dith(x + dx, baseY + dy, 0.75f)) blend(x + dx, baseY - 33 + dy, 0xFFC878, (0.2 * night * (1 - d / 11)).toFloat()) }
    }

    /** An ahwa: two chairs, a brass table, tea and someone in no hurry at all. */
    private fun drawCafe(x: Int, baseY: Int, seed: Int) {
        val wood = shade(0x6A4630, 0.05f); val skin = shade(0xC89A72, 0.05f); val gala = shade(intArrayOf(0xB8C4D0, 0xE8E0D0, 0x8AA6B8)[seed and 1], 0.05f)
        rect(x + 9, baseY - 5, x + 15, baseY - 5, shade(0xD8A848, 0.05f)); put(x + 12, baseY - 4, wood); put(x + 12, baseY - 3, wood); put(x + 11, baseY - 1, wood); put(x + 13, baseY - 1, wood); put(x + 12, baseY - 2, wood)
        put(x + 11, baseY - 6, shade(0xB84A28, 0.05f)); put(x + 11, baseY - 7, shade(0xE8E8E8, 0.05f))
        for (k in 0..2) blend(x + 11 + (sin(t * 2 + k) * 1).roundToInt(), baseY - 9 - k, 0xFFFFFF, 0.3f - k * 0.08f)
        for ((cx, dir) in listOf(x + 4 to 1, x + 20 to -1)) {
            rect(cx - 1, baseY - 4, cx + 1, baseY - 4, wood); put(cx - dir, baseY - 7, wood); put(cx - dir, baseY - 6, wood); put(cx - dir, baseY - 5, wood); put(cx - 1, baseY - 1, wood); put(cx + 1, baseY - 1, wood); put(cx - 1, baseY - 2, wood); put(cx + 1, baseY - 2, wood)
            if (dir == 1 || seed % 3 == 0) {
                rect(cx - 1, baseY - 8, cx + 1, baseY - 5, gala); rect(cx - 1, baseY - 11, cx, baseY - 9, skin); put(cx - 1, baseY - 12, shade(0xF4F4F0, 0.05f)); put(cx, baseY - 12, shade(0xF4F4F0, 0.05f))
                put(cx + dir * 2, baseY - 4, gala); put(cx + dir * 2, baseY - 3, gala); put(cx + dir * 2, baseY - 2, gala)
            }
        }
    }

    // ---------- Festivals by the road ----------

    /** Strings of little flags and lamps between the posts, the way streets dress for Ramadan. */
    private fun drawBunting(first: Int, last: Int, cell: Int, off: Double) {
        val cols = intArrayOf(0xE8483E, 0xFFC83A, 0x3AA87A, 0x3A88D0, 0xF07AB0)
        for (c in first..last) {
            val (biome, edge) = biomeAndEdge(c * cell.toDouble(), V_NEAR)
            if (biome == DESERT || biome == WHITE_DESERT || biome == CANAL || edge < 50) continue
            val x0 = (c * cell - off).roundToInt()
            for (x in 0 until cell) {
                val f = x / cell.toDouble()
                val y = roadTop - 34 + (4 * 7 * f * (1 - f)).roundToInt() + (sin(t * 1.3 + x * 0.1 + c) * 0.6).roundToInt()
                if (x % 2 == 0) put(x0 + x, y, shade(0x4A4440, 0.05f))
                if (x % 5 == 2) {
                    val col = cols[Math.floorMod(c * cell / 5 + x / 5, cols.size)]
                    val lit = if (night > 0.35f) mix(shade(col, 0.05f), col, 0.7f) else shade(col, 0.05f)
                    put(x0 + x - 1, y + 1, lit); put(x0 + x, y + 1, lit); put(x0 + x + 1, y + 1, lit); put(x0 + x, y + 2, lit)
                    if (night > 0.35f && Math.floorMod(x / 5 + (t * 1.5).toInt(), 3) == 0) { put(x0 + x, y + 3, 0xFFF0B0); blend(x0 + x, y + 4, 0xFFF0B0, 0.4f) }
                }
            }
            if (biome != CITY && biome != OLD_CAIRO) for (k in 1..34) put(x0, roadTop - k, shade(0x6A5644, 0.05f))
        }
    }

    /** The iftar cannon on the skyline, firing at Maghrib in Ramadan. */
    private fun drawIftarCannon() {
        if (!ramadan || maghribAge !in 0.0..75.0) return
        // It stands on a rise behind the roofs.
        val x = (w * 0.72 - maghribAge * V_FAR).roundToInt(); val y = midBase - 58
        val rise = shade(0x9A8468, 0.35f)
        for (dx in -70..70) { val top = y + (dx * dx / 110.0).roundToInt(); for (yy in top until midBase) put(x + dx, yy, rise) }
        val c = shade(0x3A3634, 0.12f)
        rect(x - 8, y - 6, x + 6, y, shade(0x8A7656, 0.15f)); rect(x - 9, y - 7, x + 7, y - 7, shade(0xA89068, 0.15f))
        disc(x, y - 9, 2.4f, c)
        for (k in 0..11) { put(x - 1 - k, y - 10 - k / 2, c); put(x - 1 - k, y - 9 - k / 2, c) }
        val mx = x - 14; val my = y - 17
        val e = maghribAge % 25.0
        if (e < 0.25) { disc(mx, my, 6f, 0xFFF0B0); disc(mx, my, 10f, 0xFFB050, 0.4f) }
        if (e < 7) for (k in 0 until 9) {
            val r = 2 + e * 1.3 * (0.5 + rnd(k, 510))
            disc((mx - e * 3 * rnd(k, 511) - k).roundToInt(), (my - e * 1.6 * rnd(k, 512)).roundToInt(), r.toFloat(), mix(shade(0xE8E4DC, 0.1f), 0xFFC070, (0.4 * (1 - e / 2)).toFloat().coerceAtLeast(0f)), (0.4 * (1 - e / 7)).toFloat())
        }
        if (e in 0.1..2.2) bubble(mx - 6, my - 18, "BOOM")
        spot("cannon")
    }

    private fun drawFestivalBanner(sx: Int) {
        val f = festival ?: return
        val sign = if (f == Festival.PERSONAL) personalSign ?: f.sign else if (f == Festival.NEW_YEAR && month == 1) "HELLO $year" else f.sign
        val (plate, ink) = when (f) {
            Festival.RAMADAN, Festival.MOULID -> 0x1E4A5A to 0xFFD890
            Festival.EID_FITR, Festival.EID_ADHA -> 0x2E7A52 to 0xFFF4D0
            Festival.SHAM -> 0xF0D060 to 0x2A5A3A
            Festival.MOTHERS_DAY -> 0xE87AA0 to 0xFFFFFF
            Festival.PERSONAL -> 0x7A4AA8 to 0xFFE890
            else -> 0xB83A40 to 0xFFF0D0
        }
        drawBanner(sx, roadTop, sign, plate, ink)
    }

    private fun drawFestivalRoadside(c: Int, sx: Int, biome: Int, edge: Double) {
        val f = festival ?: return
        if (edge < 60) return
        val r = rnd(c, 270)
        if (c % 9 == 0) return // room for the banner
        when (f) {
            Festival.RAMADAN -> if (r < 0.16f) drawFanous(sx + 12, roadTop - 1, 15) else if (r < 0.24f && night > 0.5f && hour in 1.5..4.5) drawMesaharaty(sx, roadTop - 1)
            Festival.EID_FITR -> if (r < 0.2f) drawBalloonSeller(sx + 8, roadTop - 1, c)
            Festival.EID_ADHA -> if (r < 0.34f) drawSheep(sx, roadTop - 1, 2 + (r * 9).toInt(), c)
            Festival.MOULID -> if (r < 0.2f) drawSugarDoll(sx + 8, roadTop - 1)
            Festival.SHAM -> if (r < 0.4f && biome != DESERT && biome != WHITE_DESERT) drawPicnic(sx, roadTop - 1, c)
            Festival.OCTOBER -> if (r < 0.4f) drawFlag(sx + 6, roadTop - 1, c)
            Festival.MOTHERS_DAY -> if (r < 0.4f) for (k in 0..3) { val hx = sx + k * 6; for (j in 1..4) put(hx + 2, roadTop - j, shade(0x4E8A3E, 0.05f)); sprite(Sprites.HEART, hx, roadTop - 8 - (k % 2), { shade(if (k % 2 == 0) 0xF0587A else 0xFFA0B8, 0.03f) }) }
            Festival.CHRISTMAS, Festival.NEW_YEAR -> if (r < 0.22f) drawLitTree(sx + 8, roadTop - 1, c)
            Festival.PERSONAL -> if (r < 0.25f) drawBalloonSeller(sx + 8, roadTop - 1, c)
        }
    }

    /** The mesaharaty, drumming the street awake for suhoor. */
    private fun drawMesaharaty(x: Int, y: Int) {
        val gala = shade(0xE8E0D0, 0.03f); val skin = shade(0xC89A72, 0.03f)
        rect(x, y - 7, x + 3, y, gala); rect(x + 1, y - 10, x + 2, y - 8, skin); rect(x, y - 11, x + 3, y - 11, shade(0xF4F4F0, 0.03f))
        val beat = (t * 3).toInt() % 2 == 0
        rect(x + 4, y - 6, x + 7, y - 4, shade(0xB06A3A, 0.03f)); put(if (beat) x + 5 else x + 6, y - 7, skin)
        put(x - 2, y - 6, skin); put(x - 2, y - 5, 0xFFD060); put(x - 2, y - 4, 0xFFB040)
        for (dy in -7..7) for (dx in -7..7) if (dx * dx + dy * dy < 50) blend(x - 2 + dx, y - 5 + dy, 0xFFC060, 0.12f)
        if (beat) { put(x + 9, y - 8, 0xFFFFFF); put(x + 10, y - 6, 0xFFFFFF) }
        spot("mesaharaty")
    }

    private fun drawBalloonSeller(x: Int, y: Int, seed: Int) {
        val cols = intArrayOf(0xF0586A, 0xFFC84A, 0x58B0E8, 0x7AD08A, 0xC88AE8, 0xFF9A4A)
        sprite(Sprites.PERSON, x, y - 9, { ch -> when (ch) { 'H' -> shade(0x2A2020, 0.05f); 'F' -> shade(0xC89A72, 0.05f); 'S' -> shade(0x3A6AB8, 0.05f); 'P' -> shade(0x2E3448, 0.05f); else -> 0 } })
        for (k in 0 until 9) {
            val bx = x + 5 + (k % 3) * 5 + (sin(t * 1.4 + k) * 1.2).roundToInt() - (k / 3) * 1
            val by = y - 20 - (k / 3) * 5 + (k % 2)
            line(x + 4, y - 7, bx, by + 2, shade(0xD8D8D8, 0.1f), 0.35f)
            val col = shade(cols[(k + seed) % 6], 0.03f)
            for (dy in -2..2) for (dx in -2..2) if (dx * dx + dy * dy <= 5) put(bx + dx, by + dy, col)
            put(bx - 1, by - 1, mix(col, 0xFFFFFF, 0.6f))
        }
    }

    /** The sugar doll and her paper fans, for the Moulid. */
    private fun drawSugarDoll(x: Int, y: Int) {
        for (a in -6..6) { val th = a * 0.24; for (r in 5..10) put(x + (sin(th) * r).roundToInt(), y - 10 - (cos(th) * r).roundToInt(), shade(if ((a + 6) % 3 == 0) 0xF07AB0 else if ((a + 6) % 3 == 1) 0xFFD84A else 0x5AC0D8, 0.03f)) }
        for (k in 0..8) { val hw = 6 - k / 2; rect(x - hw, y - k, x + hw, y - k, shade(if (k % 3 == 0) 0xFFD84A else 0xF0587A, 0.03f)) }
        rect(x - 1, y - 12, x + 1, y - 9, shade(0xFFE0D0, 0.03f)); rect(x - 2, y - 13, x + 2, y - 13, shade(0x3A2420, 0.03f)); put(x - 1, y - 11, 0x2A2020); put(x + 1, y - 11, 0x2A2020)
    }

    /** A family on a blanket, coloured eggs, and a kite up above. */
    private fun drawPicnic(x: Int, y: Int, seed: Int) {
        for (dx in 0..24) for (dy in 0..2) put(x + dx - dy, y - 2 + dy, shade(if ((dx / 3 + dy) % 2 == 0) 0xD8483A else 0xF6F2E6, 0.05f))
        for (k in 0..2) {
            val px = x + 3 + k * 8
            val shirt = shade(intArrayOf(0x3A88D0, 0xF0B040, 0x7A4AA8, 0x3AA87A)[(seed + k) and 3], 0.05f)
            rect(px, y - 6, px + 2, y - 3, shirt); rect(px, y - 8, px + 1, y - 7, shade(0xC89A72, 0.05f)); rect(px, y - 9, px + 2, y - 9, shade(0x2A2020, 0.05f)); rect(px + 2, y - 3, px + 4, y - 3, shade(0x2E3448, 0.05f))
        }
        val eggs = intArrayOf(0xF07AB0, 0xFFD84A, 0x5AC0D8, 0x9AD86A)
        for (k in 0..4) put(x + 6 + k * 3, y - 2, shade(eggs[k and 3], 0.02f))
        if (night < 0.4f) {
            val kx = x + 20 + (sin(t * 0.8 + seed) * 6).toInt(); val ky = horizon - 60 - (seed and 7) * 6 + (sin(t * 1.3 + seed) * 4).toInt()
            drawKite(kx.toDouble(), ky.toDouble(), t)
        }
    }

    private fun drawFlag(x: Int, y: Int, seed: Int) {
        for (k in 0..30) put(x, y - k, shade(0xC8CCD0, 0.05f))
        for (dx in 1..16) { val wv = (sin(t * 4 + dx * 0.5 + seed) * 1.4 * dx / 16).roundToInt(); for (dy in 0..8) put(x + dx, y - 30 + dy + wv, shade(if (dy < 3) 0xC8202E else if (dy < 6) 0xFFFFFF else 0x18181C, 0.04f)) ; if (dx in 7..9) put(x + dx, y - 26 + wv, shade(0xD8A830, 0.04f)) }
    }

    // ---------- Tunnels, between landscapes ----------

    private var shownLandscape = -2 // -2: nothing shown yet
    private var tunnelE = 99.0 // how far through the tunnel we are, in seconds of driving

    /** For previews: how many seconds into a tunnel to be, or NaN. */
    var forceTunnel = Double.NaN

    /** Shows [landscape] at once, without a tunnel: for something that is over in a minute. */
    fun cutTo(landscape: Int) { shownLandscape = landscape; tunnelE = 99.0 }

    /** A new choice of landscape is reached through a tunnel, so the world never just jumps. */
    private fun updateTunnel() {
        val want = when {
            !tourKm.isNaN() -> GrandTour.at(tourKm).next.land
            landscapeOverride >= 0 -> landscapeOverride
            else -> biomeOfSegment(floor(s / SEGMENT_S).toLong())
        }
        if (shownLandscape < 0) { shownLandscape = want; return }
        if (!forceTunnel.isNaN()) { tunnelE = forceTunnel; return }
        // The mountain only passes while we drive; it waits at a red light like everything else.
        if (tunnelE <= TUNNEL_S) tunnelE += dt * min(1.6, pace + boost)
        if (want != shownLandscape) {
            if (tunnelE > TUNNEL_S) tunnelE = 0.0
            else if (tunnelE >= TUNNEL_S / 2) shownLandscape = want
        }
    }

    /**
     * A mountain slides over the view with a gallery cut into it. The rock goes behind the road
     * ([front] false); the near pillars and the lamps' light go in front of the car.
     */
    private fun drawTunnel(front: Boolean) {
        val e = tunnelE
        if (e > TUNNEL_S) return
        val slope = 90
        val len = w + 260
        // World x of the mountain's left foot; it covers the whole view in the middle.
        val x0 = w - ((w + len + 2 * slope) * e / TUNNEL_S)
        val x1 = x0 + len + 2 * slope
        val ceiling = roadTop - 26
        if (!front) {
            val rock = shade(0x70645E, 0.10f); val rockLit = shade(0x7C7068, 0.10f); val rockDark = shade(0x625650, 0.10f)
            val wall = 0x2A2A34
            for (x in max(0, x0.toInt())..min(w - 1, x1.toInt())) {
                val inX = min(x - x0, x1 - x)
                val wx = (x - x0).toInt()
                val hgt = min(1.0, inX / slope) * (74 + 10 * sin(wx * 0.05) + 6 * sin(wx * 0.13))
                val yTop = roadTop - hgt.toInt()
                val inside = inX > slope * 0.62
                for (y in max(0, yTop) until roadTop) {
                    val c = if (inside && y >= ceiling) {
                        if (y == ceiling) rockLit else if (y > roadTop - 7) mix(wall, 0xC8A860, 0.25f) else if (y == roadTop - 8) 0xE0B848 else mix(wall, 0xFFB860, 0.10f)
                    } else {
                        val n = rnd((wx / 5) * 31 + (y + wx / 3) / 4, 280)
                        if (y == yTop) rockLit else if (n < 0.25f) rockDark else if (n > 0.8f) rockLit else rock
                    }
                    put(x, y, c)
                }
                if (inside) {
                    // Sodium lamps along the ceiling.
                    val l = Math.floorMod(wx, 34)
                    if (l < 5) { put(x, ceiling + 2, 0xFFD890); put(x, ceiling + 3, 0xFFC060) }
                }
            }
        } else {
            for (x in max(0, x0.toInt())..min(w - 1, x1.toInt())) {
                val inX = min(x - x0, x1 - x)
                if (inX <= slope * 0.62) continue
                val wx = (x - x0).toInt()
                val l = Math.floorMod(wx, 34) - 2
                for (y in ceiling + 4 until roadBottom) {
                    val lit = (1f - abs(l) / 18f).coerceAtLeast(0f) * 0.16f
                    blend(x, y, 0x000008, 0.28f); blend(x, y, 0xFFB050, lit)
                }
            }
        }
    }

    // =====================================================================
    // Road, traffic, our car
    // =====================================================================

    private fun drawRoad() {
        val off = dist
        val wet = weather.wet || weather.snow
        var asphalt = shade(0x3A3B46, 0.04f)
        if (wet) asphalt = mix(asphalt, 0x000000, 0.18f)
        val edgeLine = shade(0xA2A2AA, 0.04f)
        val dash = shade(0xE0CC70, 0.04f)
        val sheen = mix(asphalt, skyHor, 0.22f)
        for (x in 0 until w) {
            val wx = floor(x + off).toInt()
            for (y in roadTop until roadBottom) {
                var c = asphalt
                if (y == roadTop || y == roadBottom - 1) c = edgeLine
                else if ((y == laneY || y == laneY + 1) && Math.floorMod(wx, 24) < 12) c = dash
                else {
                    val n = rnd(wx * 17 + y, 90)
                    if (n < 0.06f) c = mix(asphalt, 0x000000, 0.2f)
                    else if (n > 0.97f) c = mix(asphalt, 0xFFFFFF, 0.06f)
                    if (wet && dith(x, y, 0.25f)) c = mix(c, sheen, 0.5f)
                }
                if (snowy && (y < roadTop + 3 || y > roadBottom - 4) && rnd(wx * 3 + y, 91) < 0.6f) c = mix(c, 0xF0F4FA, 0.7f)
                put(x, y, c)
            }
        }
        if (weather.wet) {
            // Rain drops splashing on the road.
            val n = (weather.rain * 40).toInt()
            val frame = floor(t * 8).toInt()
            for (i in 0 until n) {
                val x = (rnd(i * 7 + frame, 92) * w).toInt()
                val y = roadTop + 2 + (rnd(i * 7 + frame, 93) * (roadBottom - roadTop - 4)).toInt()
                blend(x, y, 0xDDE6F0, 0.45f); blend(x - 1, y, 0xDDE6F0, 0.2f); blend(x + 1, y, 0xDDE6F0, 0.2f)
            }
        }
    }

    private fun drawTraffic() {
        val slot = floor(t / TRAFFIC_SLOT).toInt()
        // Everyone is at the iftar table: the roads are empty after Maghrib in Ramadan.
        if (rnd(slot, 150) > 0.75f || ramadan && maghribAge in 0.0..2700.0) return
        val biome = biomeAt(s)
        val r = rnd(slot, 151)
        // Oncoming cars cross in a few seconds; slow things (bikes, carts) drift back past us.
        val kind = when {
            eggActive(EGG_TWIN) -> 6
            r < 0.36f -> 0
            r < 0.56f -> 1
            r < 0.68f -> 2
            r < 0.80f && biome != HILLS -> 3
            r < 0.90f && biome != DESERT -> 4
            biome == NILE || biome == DESERT -> 5
            else -> 0
        }
        val slow = kind == 4 || kind == 5
        if (slow && pace < 0.5) return
        val dur = if (slow) 22.0 else 8.0
        val start = slot * TRAFFIC_SLOT + rnd(slot, 152) * (TRAFFIC_SLOT - dur - 1)
        val e = t - start
        if (e < 0 || e > dur) return
        val rows = when (kind) {
            1 -> Sprites.MICROBUS
            2 -> Sprites.TRUCK
            3 -> Sprites.TUKTUK
            4 -> Sprites.BICYCLE
            5 -> Sprites.DONKEY_CART
            6 -> Sprites.CAR
            else -> Sprites.SEDAN
        }
        val sw = rows.maxOf { it.length }
        val x = (w + 10 - (w + sw + 20) * (e / dur)).roundToInt()
        val bottom = laneY - 1
        val y = bottom - rows.size + 1
        val colors = intArrayOf(0xB83A34, 0x2E5A9A, 0xE8E8E4, 0x2A2A30, 0x9A9EA8, 0x3E7A4A, 0xD8A040)
        val body = shade(colors[(rnd(slot, 153) * colors.size).toInt() % colors.size], 0.05f)
        val glass = mix(shade(0x30405A, 0.05f), skyHor, 0.25f)
        val pal = { ch: Char ->
            when (ch) {
                'K' -> 0x1B1A24
                'B' -> if (kind == 1) shade(0xF0F0EC, 0.05f) else if (kind == 3) shade(0xD84A3A, 0.05f) else body
                'b' -> mix(if (kind == 1) shade(0xF0F0EC, 0.05f) else body, 0x000000, 0.2f)
                'G' -> glass
                'S' -> if (kind == 1) shade(0x2E6AB8, 0.05f) else shade(0xE8E4DA, 0.05f)
                'O' -> 0x202026
                'T' -> if (night > 0.4f) 0xFF4A4A else shade(0xB03434, 0.05f)
                'L', 'l' -> if (night > 0.4f) 0xFFF1B8 else shade(0xF0E6C8, 0.05f)
                'A' -> shade(0x8A7A6A, 0.05f)
                'P' -> shade(0x3A6AB8, 0.05f)
                'W' -> shade(0xF0F0EC, 0.05f)
                'w' -> shade(0xDCDEDE, 0.05f)
                's' -> shade(0xC4C8CC, 0.05f)
                'R' -> 0x1C1E26
                'X' -> shade(0xAAAEB8, 0.05f)
                'g' -> mix(glass, 0xFFFFFF, 0.3f)
                'C' -> 0x32343C
                'D' -> shade(0xC4C8CE, 0.05f)
                'H' -> shade(0x969AA2, 0.05f)
                't' -> 0x8A1E1E
                else -> 0
            }
        }
        if (kind == 6) {
            // Easter egg: another white Cityray says hello.
            sprite(rows, x, y + 4, pal, flip = true)
            if (abs(x - carLeft) < 60) bubble(x + 20, y - 6, "HI!")
            return
        }
        sprite(rows, x, y, pal, flip = true)
        hit(FX_TAP_TRAFFIC, x, y, x + sw, bottom)
        if (fxActive(FX_TAP_TRAFFIC, 1.6)) {
            // It answers: a flash of the headlights and a honk (a bell from a bike, a bray from a donkey).
            val say = when (kind) { 4 -> "DRING!"; 5 -> "HEE-HAW"; 3 -> "TOOT!"; else -> "BEEP BEEP" }
            bubble(x + sw / 2, y - 8, say)
            if (!slow && ((t * 8).toInt() % 2 == 0)) for (dx in 1..14) for (yy in bottom - 6..bottom - 3) blend(x - dx, yy, 0xFFF4C8, 0.45f * (1f - dx / 15f))
        }
        if (night > 0.4f && !slow) {
            // Headlights shining ahead of it, to the left.
            for (dx in 1..30) {
                val a = 0.2f * night * (1f - dx / 31f)
                for (yy in bottom - 6..bottom - 3 + dx / 8) blend(x - dx, yy, 0xFFE8B0, a)
            }
        }
    }

    // =====================================================================
    // Foreground: the near verge
    // =====================================================================

    private fun drawForeground() {
        val off = s * V_FORE
        val (biome, _) = biomeAndEdge(floor(off + carLeft), V_FORE)
        var verge = shade(when (biome) {
            DESERT -> 0x8E6A44
            NILE -> 0x456A32
            COAST -> 0xA8935E
            CITY -> 0x4A4A54
            WHITE_DESERT -> 0xB4A688
            CANAL -> 0x9A8258
            OLD_CAIRO -> 0x66594A
            else -> 0x3C6230
        }, 0.03f)
        if (snowy) verge = mix(verge, 0xE8ECF4, 0.7f)
        val vergeRows = 14
        for (y in roadBottom until roadBottom + vergeRows) {
            val dark = (y - roadBottom) / vergeRows.toFloat() * 0.35f
            val base = mix(verge, 0x000000, dark)
            for (x in 0 until w) {
                val wx = floor(x + off).toInt()
                val speck = rnd(wx * 13 + y, 96)
                put(x, y, if (speck < 0.12f) mix(base, 0x000000, 0.2f) else if (speck > 0.95f) mix(base, 0xFFFFFF, 0.08f) else base)
            }
        }
        if (biome == CITY || biome == OLD_CAIRO) for (x in 0 until w) put(x, roadBottom, shade(0x9A9AA4, 0.03f))
        val top = mix(verge, 0x000000, 0.5f)
        val deep = 0x07080D
        val start = roadBottom + vergeRows
        val span = (h - start).coerceAtLeast(1)
        for (y in start until h) {
            val f = ((y - start) / (span * 0.3f)).coerceIn(0f, 1f)
            val a = mix(top, deep, f)
            val b = mix(top, deep, min(1f, f + 0.08f))
            val row = y * w
            for (x in 0 until w) pixels[row + x] = if (dith(x, y, 0.5f)) a else b
        }
        // Tufts, pebbles and the odd flower.
        val tuft = mix(shade(if (biome == DESERT || biome == COAST || biome == WHITE_DESERT || biome == CANAL) 0x8A7A42 else 0x5A8A3E, 0.02f), 0x000000, 0.1f)
        val flowers = intArrayOf(0xE8C060, 0xE88A9A, 0xF0F0F0, 0xB090E0)
        for (x in 0 until w) {
            val wx = floor(x + off).toInt()
            val r = rnd(wx, 97)
            if (r < 0.06f) {
                val y = roadBottom + 2 + (rnd(wx, 99) * 10).toInt()
                val hh = 2 + (rnd(wx, 100) * 3).toInt()
                for (k in 0 until hh) put(x + (if (k == hh - 1 && r < 0.03f) 1 else 0), y - k, tuft)
                if (r < 0.01f * flowerSeason && biome != DESERT && biome != CITY && biome != WHITE_DESERT && biome != OLD_CAIRO) put(x, y - hh, shade(flowers[(rnd(wx, 98) * 4).toInt() % 4], 0.03f))
            } else if (r > 0.985f) {
                val y = roadBottom + 3 + (rnd(wx, 101) * 10).toInt()
                put(x, y, shade(0x8A8478, 0.03f)); put(x + 1, y, shade(0x6A665E, 0.03f))
            }
        }
        // Flowers planted by touch, staying where they were planted.
        for (f in fx) {
            if (f.kind != FX_FLOWER) continue
            val x = (f.x - off).roundToInt()
            if (x < -6 || x > w + 6) continue
            val grow = ((t - f.start) / 0.6).coerceIn(0.0, 1.0)
            val y = f.y.roundToInt()
            val stem = (grow * 6).toInt()
            for (k in 0 until stem) put(x, y - k, shade(0x4E8A3E, 0.02f))
            if (grow >= 1) {
                val pc = flowers[f.seed % 4]
                val cy = y - stem
                put(x - 1, cy, pc); put(x + 1, cy, pc); put(x, cy - 1, pc); put(x, cy + 1, pc)
                put(x, cy, 0xF2D040)
                put(x + 1, y - 2, shade(0x5E9A48, 0.02f))
            }
        }
    }

    /** A dog that races the car for a while, then gives up. */
    private fun drawDog() {
        val slot = floor(t / DOG_SLOT).toInt()
        if (rnd(slot, 160) > 0.4f) return
        val dur = 18.0
        val start = slot * DOG_SLOT + rnd(slot, 161) * (DOG_SLOT - dur - 1)
        val e = t - start
        if (e < 0 || e > dur) return
        val target = carLeft + 30.0
        val x = when {
            e < 5 -> -16 + (target + 16) * (e / 5)
            e < 12 -> target + sin(e * 1.5) * 10
            else -> target - (e - 12) * (e - 12) * 8
        }
        val frame = if ((t * 7).toInt() % 2 == 0) Sprites.DOG_A else Sprites.DOG_B
        val fur = shade(if (rnd(slot, 162) < 0.5f) 0xC8964E else 0xEDE6DA, 0.02f)
        val y = roadBottom + 11 - frame.size
        val pat = latestFx(FX_TAP_DOG)
        val jump = if (pat != null && t - pat.start < 0.5) (sin((t - pat.start) / 0.5 * PI) * 6).toInt() else 0
        sprite(frame, x.roundToInt(), y - jump, { ch -> if (ch == 'E') 0x1A1A1A else fur })
        hit(FX_TAP_DOG, x.roundToInt(), y, x.roundToInt() + frame[0].length, y + frame.size)
        if (pat != null && t - pat.start < 1.6) {
            bubble(x.roundToInt() + 10, y - 8, "WOOF!")
            sprite(Sprites.HEART, x.roundToInt() + 4, y - 16 - ((t - pat.start) * 4).toInt(), { 0xFF6A8A }, alpha = 0.9f)
        } else if (e in 6.0..7.5) bubble(x.roundToInt() + 10, y - 8, "WOOF")
    }

    // =====================================================================
    // Easter eggs: rare, small and a bit silly
    // =====================================================================

    /** For previews: show this easter egg (0 until [EGG_COUNT]) [forceEggAge] seconds in. */
    var forceEgg = -1
    var forceEggAge = 5.0

    private var eggKind = -1
    private var eggStart = 0.0
    private var eggSecond = Long.MIN_VALUE
    private val eggE get() = t - eggStart

    private var summoned = -1
    private var summonedAt = 0.0

    /** Shows an easter egg right now, from its beginning. */
    fun summonEgg(kind: Int) { summoned = kind; summonedAt = t; eggSecond = Long.MIN_VALUE }

    private fun updateEgg() {
        eggKind = -1
        if (forceEgg >= 0) { eggKind = forceEgg; eggStart = t - forceEggAge; return }
        if (summoned >= 0) {
            if (t - summonedAt in 0.0..eggDuration(summoned)) { eggKind = summoned; eggStart = summonedAt; return }
            summoned = -1
        }
        val slot = floor(t / EGG_SLOT).toInt()
        if (rnd(slot, 200) > 0.6f) return
        val biome = biomeAt(s)
        val r = rnd(slot, 201)
        val nightNow = night > 0.55f
        val kind = if (nightNow) {
            when {
                month == 12 && r < 0.3f -> EGG_SANTA
                r < 0.2f -> EGG_ALIEN
                r < 0.32f -> EGG_ASTRONAUT
                r < 0.42f -> EGG_MOON_WINK
                r < 0.52f -> EGG_CONSTELLATION
                // Local ones only where they belong: Giza's sound and light, Alexandria's fireworks.
                r < 0.7f && biome == DESERT -> EGG_LIGHTSHOW
                r < 0.7f && biome == COAST -> EGG_FIREWORKS
                r < 0.82f && (biome == NILE || biome == HILLS) -> EGG_COW_BEAM
                r < 0.88f && biome == DESERT -> EGG_PYRAMID_BEAM
                else -> EGG_TWIN
            }
        } else {
            when {
                r < 0.15f -> EGG_WHALE_CLOUD
                // Local ones only in their own landscape.
                biome == HILLS && r < 0.3f -> EGG_DINO
                biome == HILLS && r < 0.5f -> EGG_IBEX // Sinai
                biome == DESERT && r < 0.33f -> EGG_MUMMY
                biome == DESERT && r < 0.5f -> EGG_SANDBOARD // Siwa's dunes
                biome == NILE && r < 0.36f -> EGG_CROC // Aswan
                biome == NILE && r < 0.5f -> EGG_DUCK
                biome == COAST && r < 0.5f -> EGG_DOLPHIN
                // Before noon in Cairo, breakfast comes first: the ful cart.
                biome == CITY && r < 0.5f && hour in 6.0..11.5 && rnd(slot, 203) < 0.5f -> EGG_FUL
                biome == CITY && r < 0.5f -> EGG_BREAD // Cairo's bread bikes
                r < 0.88f -> EGG_TWIN
                else -> EGG_ALIEN
            }
        }
        val dur = eggDuration(kind)
        val start = slot * EGG_SLOT + rnd(slot, 202) * (EGG_SLOT - dur - 1)
        val e = t - start
        if (e < 0 || e > dur) return
        eggKind = kind
        spot(EGG_KEYS[kind])
        eggStart = start
    }

    private fun eggDuration(kind: Int): Double = when (kind) {
        EGG_ASTRONAUT -> 70.0
        EGG_WHALE_CLOUD -> 90.0
        EGG_DUCK -> 120.0
        EGG_MUMMY -> 40.0
        EGG_SANTA -> 26.0
        EGG_CONSTELLATION -> 30.0
        EGG_DOLPHIN, EGG_CROC, EGG_LIGHTSHOW, EGG_FIREWORKS -> 30.0
        EGG_BREAD -> 24.0
        EGG_FUL -> 40.0
        EGG_IBEX -> 26.0
        EGG_SANDBOARD -> 20.0
        EGG_TWIN -> TRAFFIC_SLOT * 2
        else -> 18.0
    }

    private fun refreshEgg() {
        // The schedule only needs checking once a second.
        val sec = floor(t).toLong()
        if (sec != eggSecond) { eggSecond = sec; updateEgg() }
    }

    private fun eggActive(kind: Int): Boolean {
        refreshEgg()
        return eggKind == kind && eggE <= eggDuration(kind) + 0.5
    }

    private fun drawEasterEggsSky() {
        eggActive(-2) // refresh
        val e = eggE
        when (eggKind) {
            EGG_ALIEN -> {
                // A tiny saucer parks next to the moon (or high up) and its pilot waves.
                val ax = (if (moonX > 0) moonX + 18 else w * 0.75)
                val ay = (if (moonY > 0) moonY - 4 else horizon * 0.25)
                val inX = if (e < 3) ax + (3 - e) * 60 else if (e > 15) ax + (e - 15) * (e - 15) * 30 else ax
                val iy = ay.roundToInt() + (sin(e * 2) * 1.2).roundToInt()
                val ix = inX.roundToInt()
                sprite(Sprites.SAUCER, ix - 7, iy, { ch -> when (ch) { 'G' -> 0x9FE8C8; 'K' -> 0x8A93A8; 'Y' -> if ((t * 4).toInt() % 2 == 0) 0xFFE070 else 0xFF8060; else -> 0 } })
                if (e in 3.0..15.0) {
                    val frame = if ((t * 3).toInt() % 2 == 0) Sprites.ALIEN_A else Sprites.ALIEN_B
                    sprite(frame, ix - 3, iy - 6, { ch -> if (ch == 'E') 0x101010 else 0x7CE07C })
                    if (e in 6.0..10.0) bubble(ix + 8, iy - 14, "HI")
                }
            }
            EGG_ASTRONAUT -> {
                val p = e / 70.0
                val ax = w + 10 - (w + 30) * p
                val ay = horizon * 0.2 + sin(e * 0.3) * 8
                sprite(Sprites.ASTRONAUT, ax.roundToInt(), ay.roundToInt(), { ch ->
                    when (ch) { 'W' -> 0xE8ECF2; 'G' -> 0x5A7AB8; 'B' -> 0xB0B4C0; else -> 0 }
                }, alpha = 0.9f)
                if ((t % 3.0) < 0.3) blend(ax.roundToInt() + 9, ay.roundToInt() + 6, 0xE8ECF2, 0.6f)
            }
            EGG_SANTA -> {
                val p = e / 26.0
                val sx = w + 10 - (w + 50) * p
                val sy = (if (moonY > 0) moonY else horizon * 0.25) - 6 + sin(e * 1.5) * 3
                sprite(Sprites.SLEIGH, sx.roundToInt(), sy.roundToInt(), { ch ->
                    when (ch) { 'A' -> 0x6A4A34; 'R' -> 0xD83A3A; 'W' -> 0xF4F4F4; 'S' -> 0xD8A040; else -> 0 }
                }, alpha = 0.85f)
            }
            EGG_CONSTELLATION -> {
                // Stars that slowly arrange into the shape of our car, then drift apart.
                val a = (if (e < 8) e / 8 else if (e > 22) (30 - e) / 8 else 1.0).toFloat()
                val ox = (w * 0.55).toInt()
                val oy = (horizon * 0.18).toInt()
                for (r in Sprites.CAR.indices step 3) {
                    val line = Sprites.CAR[r]
                    for (i in line.indices step 4) {
                        if (line[i] == '.' || line[i] == 'K') continue
                        blend(ox + i, oy + r, 0xFFF2DA, a * night * 0.85f)
                    }
                }
            }
            EGG_WHALE_CLOUD -> Unit // drawn with the clouds
        }
    }

    override fun drawExtraCloud(lit: Int, shade: Int) {
        val p = eggE / 90.0
        val x = w + 20 - (w + 120) * p
        val y = horizon * 0.25
        // Body, tail and a little spout, all made of cloud.
        drawCloud(x, y, 9.0, 6, 777, lit, mix(lit, shade, 0.4f), shade)
        val tx = (x + 52).roundToInt()
        val ty = y.roundToInt() - 2
        for (k in 0..6) { put(tx + k, ty - k / 2, lit); put(tx + k, ty + k / 2 - 3, lit) }
        put(x.roundToInt() + 6, y.roundToInt() - 3, 0x4A5060)
        if ((t % 4.0) < 1.6) for (k in 0..5) { blend(x.roundToInt() + 14, y.roundToInt() - 14 - k, 0xFFFFFF, 0.6f); blend(x.roundToInt() + 12 + (k % 2) * 4, y.roundToInt() - 20, 0xFFFFFF, 0.5f) }
    }

    private fun drawLocalEggsFar() {
        val e = eggE
        when (eggKind) {
            EGG_LIGHTSHOW -> if (eggActive(EGG_LIGHTSHOW)) {
                // Giza's sound and light show: the pyramids wash through colours, beams sweep the sky.
                val off = s * V_FAR
                val colors = intArrayOf(0x5A8CFF, 0xFF5AA0, 0x6AE0A0, 0xFFC84A, 0xB070FF)
                val first = floor((off - 300) / 260).toInt()
                val last = floor((off + w + 40) / 260).toInt()
                for (cell in first..last) {
                    if (rnd(cell, 1) >= 0.65f) continue
                    val cx = cell * 260 + 70 + rnd(cell, 2) * 120.0
                    val (biome, edge) = biomeAndEdge(cx, V_FAR)
                    if (biome != DESERT || edge < 100) continue
                    val half = 18 + floor(rnd(cell, 3) * 16.0)
                    val x = (cx - off).roundToInt()
                    val col = colors[Math.floorMod((e / 4).toInt() + cell, colors.size)]
                    for (d in -half.toInt()..half.toInt()) {
                        val hh = (half - abs(d)).toInt()
                        for (k in 0..hh) blend(x + d, horizon - k, col, 0.28f)
                    }
                    for (b in 0..1) {
                        val ang = sin(e * 0.6 + b * 2.1) * 0.5 + (if (b == 0) -0.25 else 0.25)
                        for (k in 0 until 90) {
                            val bx = x + (sin(ang) * k).roundToInt()
                            val by = horizon - half.toInt() - (cos(ang) * k).roundToInt()
                            blend(bx, by, colors[(b + 2 + (e / 4).toInt()) % colors.size], 0.16f * (1f - k / 90f))
                        }
                    }
                }
            }
            EGG_FIREWORKS -> if (eggActive(EGG_FIREWORKS)) {
                // Fireworks over Alexandria's bay.
                val colors = intArrayOf(0xFFD27A, 0xFF7AA8, 0x9FE0FF, 0xB8F0A0, 0xFFFFFF)
                for (k in 0..1) {
                    val period = 2.6
                    val n = floor((e + k * 1.3) / period).toInt()
                    val age = (e + k * 1.3) - n * period
                    val bx = (w * (0.4 + rnd(n * 2 + k, 301) * 0.5)).roundToInt()
                    val by = (horizon - 40 - rnd(n * 2 + k, 302) * 50).roundToInt()
                    val col = colors[(rnd(n * 2 + k, 303) * colors.size).toInt() % colors.size]
                    if (age < 0.6) {
                        val y = (horizon - (horizon - by) * (age / 0.6)).roundToInt()
                        put(bx, y, col)
                    } else {
                        val r = (age - 0.6) * 20
                        val a = (1 - (age - 0.6) / 2.0).toFloat().coerceAtLeast(0f)
                        for (j in 0 until 22) {
                            val th = j * PI * 2 / 22
                            blend(bx + (cos(th) * r * 0.7).roundToInt(), by + (sin(th) * r * 0.7 + (age - 0.6) * (age - 0.6) * 3).roundToInt(), col, a * 0.5f)
                            val px = bx + (cos(th) * r).roundToInt()
                            val py = by + (sin(th) * r + (age - 0.6) * (age - 0.6) * 3).roundToInt()
                            blend(px, py, col, a)
                        }
                        // Reflection on the water.
                        blend(bx, horizon + 3 + (r / 3).toInt(), col, a * 0.3f)
                    }
                }
            }
        }
    }

    private fun drawEasterEggsGround() {
        val e = eggE
        when (eggKind) {
            EGG_MUMMY -> {
                val p = e / 40.0
                val x = (w * 0.9 - p * w * 0.5).roundToInt()
                val frame = if ((t * 2).toInt() % 2 == 0) Sprites.MUMMY_A else Sprites.MUMMY_B
                sprite(frame, x, midBase - 11, { ch -> if (ch == 'E') 0xE04040 else shade(0xE8DCC0, 0.2f) })
            }
            EGG_IBEX -> {
                // A Sinai ibex on the hill crest, hopping now and then.
                val x = (w * 0.86 - e * V_MID * pace).roundToInt()
                val wx = x + s * V_MID
                val hgt = (10 + 6 * sin(wx * 0.015) + 4 * sin(wx * 0.036 + 1)).toInt()
                val hop = if ((e % 5.0) < 0.5) (sin((e % 5.0) / 0.5 * PI) * 4).toInt() else 0
                val y = midBase - hgt - hop
                val c = shade(0x8A6A48, 0.2f)
                val horn = shade(0x4A3A2A, 0.2f)
                rect(x, y - 4, x + 5, y - 3, c)
                put(x, y - 2, c); put(x, y - 1, c); put(x + 5, y - 2, c); put(x + 5, y - 1, c)
                put(x + 6, y - 5, c); put(x + 7, y - 5, c); put(x + 6, y - 4, c)
                put(x + 6, y - 6, horn); put(x + 5, y - 7, horn); put(x + 4, y - 7, horn); put(x + 4, y - 6, horn)
            }
            EGG_CROC -> {
                // A Nile crocodile drifting, eyes and snout above the water; now and then it yawns.
                val x = (w * 0.85 - e * 4 * max(pace, 0.3)).roundToInt()
                val y = midBase - 6
                val c = shade(0x6E8C48, 0.1f)
                val dark = shade(0x3A5228, 0.1f)
                rect(x, y, x + 16, y + 1, c)
                rect(x, y + 1, x + 16, y + 1, dark)
                for (k in 0..3) put(x + 5 + k * 3, y - 1, dark)
                put(x + 13, y - 1, c); put(x + 14, y - 1, c); put(x + 14, y - 2, 0xF2E070)
                val yawn = (e % 9.0) in 5.0..6.6
                if (yawn) {
                    line(x - 1, y, x - 7, y - 5, c); line(x - 1, y - 1, x - 7, y - 6, c)
                    line(x - 1, y + 1, x - 7, y + 1, c)
                    for (k in 0..2) put(x - 3 - k * 2, y - 2 - k, 0xF4F0E0)
                } else rect(x - 6, y, x - 1, y, c)
                for (k in 0..6) blend(x + 18 + k * 2, y + 1, 0xFFFFFF, 0.25f)
            }
            EGG_DOLPHIN -> {
                // Dolphins leaping out of the sea, one after another.
                for (d in 0..1) {
                    val ph = ((e + d * 1.1) % 3.2) / 1.4
                    if (ph > 1) continue
                    val bx = (w * 0.75 - e * 3 - d * 14).roundToInt() - (ph * 16).roundToInt()
                    val by = midBase - 6
                    val body = shade(0x8AA0B8, 0.08f)
                    for (k in 0..6) {
                        val q = (ph - k * 0.045).coerceIn(0.0, 1.0)
                        val px = bx + (k * 1.6).roundToInt()
                        val py = by - (sin(q * PI) * 9).roundToInt()
                        put(px, py, body); put(px, py + 1, body); put(px, py + 2, mix(body, 0xFFFFFF, 0.4f))
                    }
                    put(bx + 4, by - (sin(ph * PI) * 9).roundToInt() - 1, body)
                    if (ph < 0.12 || ph > 0.88) for (k in -2..2) blend(bx + 4 + k * 2, by + 1, 0xFFFFFF, 0.5f)
                }
            }
            EGG_BREAD -> {
                // A baker's boy on a bicycle with a long tray of bread on his head.
                val x = (w * 1.0 + 10 - e * (8 + 10 * pace)).roundToInt()
                val y = roadTop - Sprites.BICYCLE.size
                sprite(Sprites.BICYCLE, x, y, { ch ->
                    when (ch) { 'P' -> shade(0xE8E2D4, 0.05f); 'K' -> 0x2A2A30; 'O' -> 0x26262C; else -> 0 }
                })
                val ty = y - 2 + (if (sin(t * 8) > 0) 0 else 1)
                rect(x + 2, ty, x + 16, ty, shade(0x8A6A44, 0.05f))
                for (k in 0..4) {
                    val bx = x + 3 + k * 3
                    rect(bx, ty - 2, bx + 1, ty - 1, shade(0xD8A860, 0.05f))
                    put(bx, ty - 2, shade(0xEEC47E, 0.05f))
                }
                put(x + 8, ty + 1, shade(0xC89068, 0.05f))
            }
            EGG_FUL -> drawFulCart(e)
            EGG_SANDBOARD -> {
                // Sandboarding down a dune, a plume of sand behind.
                val run = e % 6.5
                if (run < 4.5) {
                    val p = run / 4.5
                    val x = (w * 0.68 - p * 34).roundToInt()
                    val y = (horizon - 10 + p * 12).roundToInt()
                    val c = shade(0x3A3A48, 0.3f)
                    put(x, y - 3, c); put(x, y - 2, shade(0xD84A3A, 0.3f)); put(x, y - 1, c)
                    line(x - 2, y, x + 2, y + 1, shade(0x2E6AB8, 0.3f))
                    for (k in 1..8) blend(x + 2 + k, y - (k % 3), shade(0xE8C890, 0.2f), 0.5f * (1f - k / 9f))
                }
            }
            EGG_COW_BEAM -> {
                val x = (w * 0.7).toInt()
                val lift = if (e < 4) 0.0 else min(1.0, (e - 4) / 8) * 30
                for (y in horizon - 40 until midBase) {
                    val spread = 3 + (y - (horizon - 40)) / 4
                    for (dx in -spread..spread) if (dith(x + dx, y, 0.4f)) blend(x + dx, y, 0xB8FFD0, 0.14f)
                }
                sprite(Sprites.SAUCER, x - 7, horizon - 46, { ch -> when (ch) { 'G' -> 0x9FE8C8; 'K' -> 0x8A93A8; 'Y' -> 0xFFE070; else -> 0 } })
                if (lift < 29) sprite(Sprites.COW, x - 8, midBase - 9 - lift.toInt(), { ch -> when (ch) { 'W' -> 0xF4F2EC; 'E' -> 0x202020; 'H' -> 0xE8E0C8; else -> 0x5A3A2A } })
            }
        }
    }

    private var fulFor = Double.NaN
    private var fulS0 = 0.0

    /**
     * A ful cart parked by the kerb: a copper qedra steaming away, the man with the ladle, and
     * somebody already eating standing up. It stays where it is, so the car drives past it,
     * and a little more slowly when the car is stopped, as the cart moves on to its next corner.
     */
    private fun drawFulCart(e: Double) {
        if (fulFor != eggStart) { fulFor = eggStart; fulS0 = s - e * pace }
        val x = (w + 6 - (s - fulS0) * V_NEAR - e * 4).roundToInt()
        if (x < -40 || x > w + 40) return
        val y = roadTop
        val wood = shade(0x7A5234, 0.05f); val dark = shade(0x3A2A22, 0.05f)
        val copper = shade(0xC8783A, 0.05f); val copperHi = shade(0xF0A860, 0.05f); val copperLo = shade(0x8A4A26, 0.05f)
        // The cart: a painted box on two big wheels, with handles to push it by.
        rect(x, y - 12, x + 26, y - 6, shade(0x2E7A5A, 0.05f))
        rect(x, y - 12, x + 26, y - 12, shade(0xF0D060, 0.05f))
        for (k in 0..4) put(x + 3 + k * 5, y - 9, shade(intArrayOf(0xE84A3A, 0xF0D060, 0xF4F0E4)[k % 3], 0.05f))
        rect(x + 26, y - 10, x + 31, y - 10, wood); put(x + 31, y - 9, wood)
        disc(x + 6, y - 3, 3f, dark); disc(x + 20, y - 3, 3f, dark)
        put(x + 6, y - 3, shade(0xB8B0A0, 0.05f)); put(x + 20, y - 3, shade(0xB8B0A0, 0.05f))
        // The qedra: a big round-bellied copper pot with a narrow neck.
        val px = x + 8
        for (dy in 0..6) { val half = intArrayOf(2, 4, 5, 6, 6, 5, 4)[dy]; for (dx in -half..half) put(px + dx, y - 13 - dy, if (dx < -half / 2) copperLo else if (dx > half / 2) copperHi else copper) }
        rect(px - 1, y - 22, px + 1, y - 20, copper); rect(px - 2, y - 23, px + 2, y - 23, copperHi)
        // Bread in the glass box, and the jars of oil and cumin.
        rect(x + 15, y - 17, x + 24, y - 13, shade(0xC8D8DC, 0.1f))
        for (k in 0..2) rect(x + 16 + k * 3, y - 15, x + 17 + k * 3, y - 14, shade(0xD8A860, 0.05f))
        put(x + 25, y - 14, shade(0xD8B040, 0.05f)); put(x + 25, y - 13, shade(0xD8B040, 0.05f))
        // Steam, which leans with the wind of the street.
        for (k in 0..5) {
            val q = ((t * 0.6 + k / 6.0) % 1.0)
            val sx = px + (sin(t * 1.3 + k) * 2 + q * 5).roundToInt(); val sy = (y - 24 - q * 16).roundToInt()
            disc(sx, sy, (1.2 + q * 1.8).toFloat(), 0xFFFFFF, (0.35 * (1 - q)).toFloat())
        }
        // The ful man behind the pot, ladle going up and down.
        val skin = shade(0xB4825A, 0.05f); val gala = shade(0xE8E2D2, 0.05f)
        val vx = x - 4
        rect(vx - 1, y - 14, vx + 2, y - 1, gala); put(vx, y, dark); put(vx + 2, y, dark)
        rect(vx - 1, y - 18, vx + 2, y - 15, skin); rect(vx - 1, y - 19, vx + 2, y - 19, shade(0xF4F0E8, 0.05f))
        val lift = if (sin(t * 3) > 0.3) 2 else 0
        rect(vx + 3, y - 12 - lift, vx + 7, y - 12 - lift, skin); put(vx + 8, y - 13 - lift, shade(0x9AA0A8, 0.05f)); put(vx + 8, y - 14 - lift, shade(0x9AA0A8, 0.05f))
        // A customer in a shirt, sandwich in hand, in no hurry at all.
        val cx = x + 36
        val shirt = shade(intArrayOf(0x4A6AA8, 0xC85A4A, 0x6A9A5A)[(eggStart.toInt() / 7).mod(3)], 0.05f)
        rect(cx, y - 7, cx + 3, y, shade(0x3A3A48, 0.05f)); rect(cx, y - 14, cx + 3, y - 8, shirt)
        rect(cx, y - 18, cx + 3, y - 15, skin); rect(cx, y - 19, cx + 3, y - 19, dark)
        val bite = if ((t % 4.0) < 0.6) 3 else 0
        rect(cx - 3, y - 13 - bite, cx - 1, y - 12 - bite, shade(0xD8A860, 0.05f)); put(cx - 1, y - 13 - bite, skin)
    }

    /** Easter eggs that live behind the mid layer, so the hills hide part of them. */
    private fun drawEasterEggsFar() {
        drawLocalEggsFar()
        eggActive(-2)
        val e = eggE
        if (eggKind == EGG_DINO) {
            // A long neck rises behind the hills, looks around, and ducks back down.
            val up = when { e < 4 -> e / 4; e < 14 -> 1.0; else -> (18 - e) / 4 }.coerceIn(0.0, 1.0)
            val x = (w * 0.7).toInt()
            val y = midBase - 6 - (up * 26).toInt()
            val flip = (e % 6) > 3
            val c = shade(0x5A8A6A, 0.3f)
            val rows = Sprites.DINO
            for (r in rows.indices) for (i in rows[r].indices) {
                val ch = rows[r][i]
                if (ch == '.') continue
                val col = when (ch) { 'E' -> 0x101010; 'W' -> 0xF0F0F0; else -> if (i < 7) mix(c, 0x000000, 0.1f) else c }
                val xi = if (flip) 11 - i else i
                rect(x + xi * 2, y + r * 2, x + xi * 2 + 1, y + r * 2 + 1, col)
            }
        }
        if (eggKind == EGG_PYRAMID_BEAM) {
            val x = (w * 0.6).toInt()
            val a = (if (e < 2) e / 2 else if (e > 16) (18 - e) / 2 else 1.0).toFloat()
            for (y in 0 until horizon - 20) if (dith(x, y, 0.7f)) { blend(x, y, 0xBFE8FF, 0.35f * a); blend(x + 1, y, 0xBFE8FF, 0.2f * a) }
        }
    }

    companion object {
        const val SEGMENT_S = 600.0        // a new landscape every 10 minutes of driving
        const val TRAFFIC_SLOT = 24.0      // one vehicle on the far lane per slot, most of the time
        const val TRAIN_SLOT = 150.0
        const val SHIP_SLOT = 62.0
        const val TUNNEL_S = 9.0          // how long a tunnel takes
        private const val FX_TAP_SHIP = FX_OWN
        private const val FX_TAP_CAT = FX_OWN + 1
        private const val FX_TAP_PERSON = FX_OWN + 2
        /** What people by the road call back. */
        private val HELLOS = arrayOf("AHLAN!", "HELLO!", "SALAM!", "YA HALA!", "WELCOME!")
        const val DOG_SLOT = 170.0
        const val EGG_SLOT = 300.0

        // Scroll speeds in scene pixels per second: slow far away, steady on the road.
        const val V_FAR = 0.6
        const val V_MID = 2.6
        const val V_NEAR = 8.0
        const val V_FORE = 20.0

        const val DESERT = 0
        const val NILE = 1
        const val COAST = 2
        const val CITY = 3
        const val HILLS = 4
        const val WHITE_DESERT = 5
        const val CANAL = 6
        const val DELTA = 7
        const val OLD_CAIRO = 8
        const val LANDSCAPES = 9
        val LANDSCAPE_NAMES = arrayOf("Desert", "Nile", "Coast", "City", "Hills", "White Desert", "Suez Canal", "Delta", "Old Cairo")


        private const val EGG_ALIEN = 0
        private const val EGG_ASTRONAUT = 1
        private const val EGG_MOON_WINK = 2
        private const val EGG_SANTA = 3
        private const val EGG_CONSTELLATION = 4
        private const val EGG_COW_BEAM = 5
        private const val EGG_PYRAMID_BEAM = 6
        private const val EGG_WHALE_CLOUD = 7
        private const val EGG_DINO = 8
        private const val EGG_MUMMY = 9
        private const val EGG_CROC = 10
        private const val EGG_DUCK = 11
        private const val EGG_TWIN = 12


        /** For previews: forces an easter egg by number. */
        private const val EGG_DOLPHIN = 13
        private const val EGG_BREAD = 14
        private const val EGG_SANDBOARD = 15
        private const val EGG_IBEX = 16
        private const val EGG_LIGHTSHOW = 17
        private const val EGG_FIREWORKS = 18
        const val EGG_FUL = 19
        const val EGG_COUNT = 20
        /** Names for the settings, and keys for the [Spotter]. */
        val EGG_NAMES = arrayOf("A small alien", "An astronaut", "The moon winks", "Santa", "A constellation", "Cow and saucer", "The pyramid beam", "A whale of a cloud", "A dinosaur",
            "A mummy", "A crocodile", "A giant duck", "Your twin", "Dolphins", "The bread bike", "Sandboarding in Siwa", "An ibex in Sinai", "Sound and light at Giza", "Fireworks over Alexandria", "The ful cart")
        val EGG_KEYS = arrayOf("alien", "astronaut", "moonwink", "santa", "drawnstars", "cowbeam", "pyramidbeam", "whalecloud", "dino", "mummy", "croc", "duck", "twin", "seadolphin", "breadbike", "sandboard", "ibex", "lightshow", "alexfireworks", "fulcart")
        /** Where each belongs, or -1 for anywhere; and whether it needs the night (1), the day (0) or neither (-1). */
        val EGG_LAND = intArrayOf(-1, -1, -1, -1, -1, NILE, DESERT, -1, HILLS, DESERT, NILE, NILE, -1, COAST, CITY, DESERT, HILLS, DESERT, COAST, CITY)
        val EGG_NIGHT = intArrayOf(-1, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 1, 0)

    }
}
