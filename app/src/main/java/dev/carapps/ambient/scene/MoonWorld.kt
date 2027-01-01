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
 * The Cityray on the moon. The earth hangs in the sky, turning, in the phase it really has as
 * seen from there (the opposite of the moon's). The car floats over bumps in low gravity.
 * Tap the earth, the lander, the flag or the ground; tap the car for a very long jump.
 */
class MoonWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.56f).toInt(), (h * 0.58f).toInt()) {

    private val ground = (h * 0.63f).toInt()
    override val carFloor get() = ground + 12 - bounce.roundToInt()
    override val castsShadow get() = false
    override fun isRoad(y: Float) = y > h * 0.56f && y < h * 0.68f
    private var bounce = 0.0

    private var light = 0xFFFFFF
    private fun lit(c: Int, haze: Float = 0f) = mix(mul(c, light), 0x05060C, haze)

    override fun drawWorld() {
        // A long slow bounce every now and then, a big one when tapped.
        val e = t % 7.0
        val tapped = latestFx(FX_HOP)
        bounce = (if (e < 1.7 && pace > 0.1) sin(PI * e / 1.7) * (2 + rnd(floor(t / 7).toInt(), 900) * 6) else 0.0) +
            (if (tapped != null && t - tapped.start in 0.6..3.6) sin(PI * (t - tapped.start - 0.6) / 3.0) * 34 else 0.0)
        // It is never quite dark here: the earth lights the night.
        light = mix(0x5E6884, 0xFFFAF0, 1f - night)
        drawSpace()
        drawEarth()
        drawTraffic()
        drawHills()
        drawGroundLayer()
        drawThings()
        drawShadow()
        drawCar()
        drawDustTrail()
        drawNear()
    }

    private val spaceStars = IntArray(330 * 3) { i -> val k = i / 3; when (i % 3) { 0 -> (rnd(k, 901) * w).toInt(); 1 -> (rnd(k, 902) * horizon).toInt(); else -> (40 + rnd(k, 903) * rnd(k, 904) * 215).toInt() } }

    private fun drawSpace() {
        for (y in 0 until skyBottom + 30) { val c = mix(0x04050C, 0x0C1024, y / horizon.toFloat()); for (x in 0 until w) pixels[y * w + x] = c or OPAQUE }
        for (i in spaceStars.indices step 3) { val a = spaceStars[i + 2] / 255f * (if (i % 7 == 0) 0.7f + 0.3f * sin(t + i).toFloat() else 1f); blend(spaceStars[i], spaceStars[i + 1], if (i % 5 == 0) 0xBFD4FF else 0xFFF6E8, a) }
        // The river of stars and a pink nebula, faint.
        for (i in 0 until 420) { val f = rnd(i, 905); val o = (rnd(i, 906) + rnd(i, 907) - 1f) * 40; blend((f * w).toInt(), (horizon * (0.75 - 0.6 * f) + o).toInt(), if (i % 6 == 0) 0xFFB8D8 else 0xD0D8FF, 0.22f) }
        val sl = floor(t / 21).toInt(); val e = t - sl * 21.0 - 4
        if (e in 0.0..1.6 && rnd(sl, 908) < 0.7f) shootingStar(w * (0.3 + 0.6 * rnd(sl, 909)), horizon * 0.2 * (0.3 + rnd(sl, 910)), e, 0.9)
    }

    // A tiny map of the world, 48 x 20: # land, d desert, i ice.
    private val map = arrayOf(
        "iiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiii",
        "....iiii..iiiii.............####................",
        "..##########.iii....#..#####################....",
        "...#########..i....#.#######################....",
        "....########.......#########################....",
        ".....######........###.######d##############....",
        ".....#####.........#..##.###ddd##########.#.....",
        "......###.........ddddd.dddd.#.#######..........",
        ".......##........dddddddddd...##..###...........",
        "........##.......#dddddd#d.....#...##...........",
        "..........###.....#########........#..#.........",
        "..........#####......#####..........###.##......",
        "..........######......####...........#.#.##.....",
        "...........#####......####.#............ddd.....",
        "...........####.......###..#...........ddddd....",
        "...........###.........##..............#ddd#....",
        "...........##............................#......",
        "...........#....................................",
        "................................................",
        "iiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiiii",
    )
    private val ex = (w * 0.76f).toInt()
    private val ey = (h * 0.40f).toInt()

    private val globe = IntArray(63 * 63)
    private var globeAt = -99.0

    private fun drawEarth() {
        for (dy in -46..46) for (dx in -46..46) { val d = sqrt((dx * dx + dy * dy).toDouble()); if (d > 31 && d < 44) blend(ex + dx, ey + dy, 0x6AB8FF, (0.20 * (1 - (d - 31) / 13)).toFloat()) }
        if (abs(t - globeAt) > 0.4) { globeAt = t; paintGlobe() }
        for (dy in -31..31) for (dx in -31..31) { val c = globe[(dy + 31) * 63 + dx + 31]; if (c != 0) put(ex + dx, ey + dy, c) }
        if (fxActive(FX_EARTH, 6.0)) { bubble(ex, ey - 48, "البيت"); spot("home") }
        hits.add(Hit(FX_EARTH, ex - 31, ey - 31, ex + 31, ey + 31))
    }

    private fun paintGlobe() {
        val r = 31.0
        val phase = (moonPhase(epoch) + 0.5) % 1.0 // seen from the moon it is the other way round
        val k = cos(2 * PI * phase)
        // It turns once a day in truth; here once in twelve minutes, so there is something to watch.
        val spin = t / 720.0 * 48
        for (dy in -31..31) for (dx in -31..31) {
            val d = sqrt((dx * dx + dy * dy).toDouble())
            if (d > r) continue
            val lat = dy / r
            val row = ((lat + 1) / 2 * 19.99).toInt().coerceIn(0, 19)
            val ring = sqrt(max(0.0001, 1 - lat * lat))
            val lon = kotlin.math.asin((dx / r / ring).coerceIn(-1.0, 1.0)) / PI // -0.5..0.5 across the disc
            val col = Math.floorMod((lon * 24 + 24 + spin).roundToInt(), 48)
            var c = when (map[row][col]) { '#' -> 0x4E9A5A; 'd' -> 0xD8B878; 'i' -> 0xF0F6FA; else -> 0x2A6AB8 }
            val cl = sin(col * 0.9 + row * 1.7 + t * 0.02) + sin(row * 2.3 - col * 0.4 + t * 0.013)
            if (cl > 1.15) c = mix(c, 0xFFFFFF, 0.75f) else if (cl > 0.85) c = mix(c, 0xFFFFFF, 0.35f)
            val hw = sqrt(max(0.0, r * r - dy * dy))
            val day = if (phase < 0.5) dx - k * hw else -k * hw - dx
            val shade = (day / 5).coerceIn(-1.0, 1.0).toFloat() * 0.5f + 0.5f
            var night = mix(0x060A1C, c, 0.24f)
            // City lights on the dark side; Cairo is the bright one.
            if (map[row][col] == '#' && rnd(col * 31 + row, 911) < 0.3f && (dx + dy) % 3 == 0) night = 0xD8A850
            val cairo = Math.floorMod(col - 25, 48) == 0 && row == 7
            if (cairo && shade < 0.5f) night = 0xFFE070
            c = mix(night, c, shade)
            if (cairo && shade >= 0.5f && fxActive(FX_EARTH, 6.0) && (t * 3).toInt() % 2 == 0) c = 0xFF4040
            globe[(dy + 31) * 63 + dx + 31] = OPAQUE or (if (d > r - 1.3) mix(c, 0x9AD8FF, 0.45f * shade + 0.1f) else c)
        }
    }

    /** Rockets leaving, satellites, a visitor in a saucer, and very rarely a teapot. */
    private fun drawTraffic() {
        val slot = floor(t / 70).toInt(); val e = t - slot * 70.0 - 8
        if (e < 0 || e > 40) return
        val r = rnd(slot, 920)
        when {
            r < 0.3f -> { // a rocket climbing from behind the hills
                val y = horizon - 4 - e * e * 0.55 - e * 3; val x = (w * 0.24 + e * e * 0.05).roundToInt(); if (y < -50) return
                val iy = y.roundToInt(); for (k in 0..14) { val hw = if (k < 4) k / 2 else 2; rect(x - hw, iy + k, x + hw, iy + k, if (k == 8) 0xC83A3A else 0xE8ECF0) }; put(x - 3, iy + 13, 0xC83A3A); put(x + 3, iy + 13, 0xC83A3A); put(x - 3, iy + 14, 0xC83A3A); put(x + 3, iy + 14, 0xC83A3A); put(x, iy + 5, 0x3A6AA8)
                for (k in 0..22) { val hw = 1 + k / 7; for (dx in -hw..hw) blend(x + dx, iy + 15 + k, if (k < 6) 0xFFF0A0 else if (k < 12) 0xFFA040 else 0xC8C8D0, (1f - k / 23f) * (if ((t * 12).toInt() % 2 == 0) 0.9f else 0.65f)) }
                spot("rocket")
            }
            r < 0.6f -> { // a satellite tumbling by
                val x = (-10 + e * 10).roundToInt(); val y = (horizon * 0.62 - e * 1.6).roundToInt(); rect(x - 2, y - 1, x + 2, y + 2, 0xC8C0A0); rect(x - 10, y, x - 4, y + 1, 0x3A6AC8); rect(x + 4, y, x + 10, y + 1, 0x3A6AC8); put(x, y - 3, 0xE8E8E8); if ((t * 1.3).toInt() % 2 == 0) put(x + 2, y - 1, 0xFF4040)
            }
            r < 0.8f -> { // the neighbours
                val x = (w + 20 - e * 11).roundToInt(); val y = (horizon * 0.72 + sin(e * 1.3) * 7).roundToInt(); for (dx in -9..9) { put(x + dx, y, 0xA8B8C8); if (abs(dx) < 7) put(x + dx, y + 1, 0x7A8A9A); if (abs(dx) < 5) put(x + dx, y - 1, 0xC8D8E8) }; for (dy in 0..3) for (dx in -(3 - dy / 2)..(3 - dy / 2)) put(x + dx, y - 2 - dy + 0, 0x9AF0D0); for (k in -2..2) put(x + k * 4, y + 1, if (((t * 5).toInt() + k) % 3 == 0) 0xFFE060 else 0xF06080); spot("moonufo")
            }
            r < 0.86f -> { val x = (e * 9).roundToInt(); val y = (horizon * 0.4 + e * 2).roundToInt(); disc(x, y, 5f, 0xE8E4F0); rect(x - 2, y - 7, x + 2, y - 6, 0xC8C0D8); put(x, y - 8, 0xC8C0D8); line(x + 5, y, x + 9, y - 3, 0xE8E4F0); put(x - 6, y - 2, 0xE8E4F0); put(x - 7, y, 0xE8E4F0); put(x - 6, y + 2, 0xE8E4F0); spot("teapot") }
        }
    }

    // ---------- Ground ----------

    private fun drawHills() {
        val off = s * 0.8
        for (layer in 0..1) {
            val o = off * (1 + layer * 1.6); val base = lit(if (layer == 0) 0x6E7078 else 0x8E9098, if (layer == 0) 0.35f else 0.12f); val dk = mix(base, 0x000000, 0.4f)
            for (x in 0 until w) {
                val wx = x + o; val f = 0.016 + layer * 0.008
                val y0 = ground - 14 + layer * 8 - ((sin(wx * f) + 0.6 * sin(wx * f * 2.7 + 1) + 0.25 * sin(wx * f * 7)) * (17 - layer * 6)).toInt() - (if (layer == 0) 14 else 2)
                val slope = cos(wx * f) + 1.6 * cos(wx * f * 2.7 + 1)
                for (y in y0 until ground + 4) put(x, y, if (y == y0) mix(base, 0xFFFFFF, 0.2f) else if (slope + (y - y0) * 0.05 > 0.7 && dith(x, y, ((slope + (y - y0) * 0.05 - 0.7)).toFloat())) dk else base)
            }
        }
    }

    /** Grit in the dust: 1 dark, 2 bright. Repeats every 512 pixels. */
    private val grit = ByteArray(512 * (h - ground + 4)).also { a ->
        for (y in 0 until h - ground + 4) for (x in 0 until 512) { val n = rnd((x shr 1) * 733 + y / 2, 930); a[y * 512 + x] = if (n < 0.06f) 1 else if (n > 0.965f) 2 else 0 }
    }

    private fun drawGroundLayer() {
        val off = floor(s * V_ROAD).toInt()
        val a = lit(0xB4B4B8); val b = lit(0xA2A2A8); val c = lit(0xC8C8CA); val deep = lit(0x5A5C68)
        for (y in ground - 4 until h) { val f = (y - ground + 4) / (h - ground + 4f)
            val ra = mix(a, deep, f * 0.8f); val rb = mix(b, deep, f * 0.8f); val rc = mix(c, deep, f * 0.8f)
            for (x in 0 until w) { val wx = x + off; if (y < ground + 1 && y < ground - 2 + (fsin(wx * 0.05) * 2).toInt()) continue
                val n = grit[(y - ground + 4) * 512 + (wx and 511)].toInt(); put(x, y, if (n == 1) rb else if (n == 2) rc else ra) } }
        // Craters, squashed by perspective: a bright far lip and a dark bowl.
        val cell = 64
        for (row in 0..4) {
            val v = V_ROAD; val y = ground + 24 + row * row * 9 + row * 20
            for (k in floor((off - 80.0) / cell).toInt()..((off + w + 80) / cell)) {
                val id = k * 7 + row; if (rnd(id, 931) > 0.42f || y > h + 20) continue
                val cx = (k * cell - s * v + rnd(id, 932) * 40).roundToInt(); val rx = 7 + rnd(id, 933) * (9 + row * 6); val ry = rx * 0.34
                for (dy in -ry.toInt() - 1..ry.toInt() + 1) for (dx in -rx.toInt() - 1..rx.toInt() + 1) {
                    val q = (dx * dx) / (rx * rx).toDouble() + (dy * dy) / (ry * ry)
                    if (q <= 1) blend(cx + dx, y + dy, if (dy > ry * 0.35) lit(0xD8D8DC) else 0x101420, if (dy > ry * 0.35) 0.35f else (0.42 * (1 - q * 0.4)).toFloat())
                    else if (q < 1.35) blend(cx + dx, y + dy, if (dy < 0) lit(0xF0F0F4) else 0x000000, if (dy < 0) 0.4f else 0.15f)
                }
            }
        }
        // The tracks the Cityray leaves behind.
        for (x in 0 until carLeft + 14) { val wx = x + off; if (wx % 3 != 0) { blend(x, ground + 9, 0x000000, 0.20f); blend(x, ground + 12, 0x000000, 0.20f) } }
    }

    private fun drawThings() {
        val off = s * 12.0; val cell = 330
        for (k in floor((off - 80) / cell).toInt()..floor((off + w + 80) / cell).toInt()) {
            val x = (k * cell - off).roundToInt() + 140; val g = ground + 2
            when (Math.floorMod(k, 6)) {
                0 -> { // the lander in gold foil
                    val gold = lit(0xE8B040); val gd = lit(0xB07C28); val grey = lit(0xC0C4CC); val leg = lit(0x8A8E98)
                    rect(x, g - 16, x + 24, g - 8, gold); for (j in 0..24 step 3) for (d in 0..8) if ((j + d) % 5 == 0) put(x + j, g - 16 + d, gd)
                    rect(x + 4, g - 28, x + 20, g - 17, grey); rect(x + 7, g - 26, x + 11, g - 22, 0x182438); rect(x + 14, g - 25, x + 17, g - 19, lit(0x8A92A0)); line(x + 12, g - 29, x + 16, g - 38, leg); put(x + 16, g - 39, if ((t * 1.5).toInt() % 2 == 0) 0xFF5050 else leg)
                    line(x, g - 10, x - 7, g, leg); line(x + 24, g - 10, x + 31, g, leg); rect(x - 9, g, x - 5, g, leg); rect(x + 29, g, x + 33, g, leg); rect(x + 10, g - 7, x + 14, g - 4, leg)
                    hits.add(Hit(FX_LANDER, x - 8, g - 40, x + 32, g))
                    if (fxActive(FX_LANDER, 3.0)) { bubble(x + 12, g - 52, "يا هيوستن!"); spot("lander") }
                }
                1 -> { // the flag, which waves here all the same
                    for (j in 0..32) put(x, g - j, lit(0xD8DCE0)); for (dx in 1..18) { val wv = (sin(t * 1.2 + dx * 0.4) * 1.1).roundToInt(); for (dy in 0..11) put(x + dx, g - 32 + dy + wv, lit(if (dy < 4) 0xD02838 else if (dy < 8) 0xFFFFFF else 0x20202A)); if (dx in 8..10) for (dy in 5..6) put(x + dx, g - 32 + dy + wv, lit(0xE0B038)) }; spot("moonflag")
                }
                2 -> { // an astronaut hopping about
                    val hop = abs(sin(t * 0.9)) * 11; sprite(Sprites.ASTRONAUT, x, (g - Sprites.ASTRONAUT.size + 1 - hop).roundToInt(), { ch -> when (ch) { 'V', 'G' -> 0xE8B850; 'K', 'E' -> 0x30343E; '.' -> 0; else -> lit(0xF0F2F6) } }); if (abs(x - carLeft - 30) < 80) bubble(x + 5, g - 32 - hop.toInt(), "عربية حلوة"); for (dx in 1..8) blend(x + dx, g + 1, 0x000000, 0.3f)
                }
                3 -> { // someone looks out of a crater
                    val near = abs(x - carLeft - 30) in 20..150; val up = if (near) 6 + (sin(t * 2) * 1.5).roundToInt() else 0
                    for (dx in -12..12) { put(x + dx, g, 0x20242E); if (abs(dx) < 10) put(x + dx, g - 1, 0x14161E) }
                    if (up > 0) { for (dy in 0..up) { val hw = if (dy > up - 2) 2 else 3; rect(x - hw, g - dy, x + hw, g - dy, 0x7AD88A) }; put(x - 2, g - up + 2, 0x101010); put(x + 2, g - up + 2, 0x101010); put(x - 3, g - up - 1, 0x7AD88A); put(x + 3, g - up - 1, 0x7AD88A); put(x - 4, g - up - 2, 0xF0F080); put(x + 4, g - up - 2, 0xF0F080); spot("moonalien") }
                    for (dx in -13..13) put(x + dx, g + 1, lit(0xD0D0D4))
                }
                4 -> { // a small pyramid. Nobody knows.
                    for (j in 0..20) for (dx in -(20 - j)..(20 - j)) put(x + dx, g - j, lit(if (dx > 0) 0x7A7A84 else if (j % 4 == 0) 0xB8B8C0 else 0xCACAD0)); if (night > 0.4f) put(x, g - 21, mix(0x80FFE0, 0xFFFFFF, (sin(t * 2) * 0.5 + 0.5).toFloat())); spot("moonpyramid")
                }
                else -> { // a koshk, open late
                    rect(x, g - 20, x + 30, g, lit(0x3A78B8)); rect(x + 3, g - 15, x + 27, g - 7, 0xFFE0A0); for (dx in -2..32) for (dy in 0..3) put(x + dx, g - 24 + dy, lit(if ((dx + 2) / 4 % 2 == 0) 0xE04838 else 0xF4F0E4)); for (j in 0..5) { put(x + 5 + j * 4, g - 9, intArrayOf(0xD83A30, 0x4A9A5A, 0xE8A030)[j % 3]); put(x + 5 + j * 4, g - 8, intArrayOf(0xD83A30, 0x4A9A5A, 0xE8A030)[j % 3]) }
                    TinyFont.draw(this, "KOSHK", x + 6, g - 31, 0xFFE070); rect(x + 13, g - 14, x + 16, g - 10, 0x7AD88A); put(x + 13, g - 13, 0x101010); put(x + 16, g - 13, 0x101010); spot("moonkoshk")
                }
            }
        }
    }

    private fun drawShadow() {
        val hw = (33 - bounce * 0.4).toInt().coerceAtLeast(12)
        for (dx in -hw..hw) for (dy in 0..2) blend(carLeft + 33 + dx + (bounce * 0.3).toInt(), ground + 10 + dy, 0x000000, (0.42 - bounce * 0.005).toFloat())
    }

    /** Dust here flies in clean arcs, with no air to hang in. */
    private fun drawDustTrail() {
        if (pace < 0.1 || bounce > 3) return
        for (k in 0 until 26) { val ph = (t * 0.7 + k / 26.0) % 1.0; val wx = if (k % 2 == 0) 15 else 52; val x = carLeft + wx - 5 - ph * (22 + rnd(k, 940) * 18); val y = ground + 10 - sin(ph * PI) * (5 + rnd(k, 941) * 9); blend(x.roundToInt(), y.roundToInt(), lit(0xE0E0E4), 0.75f) }
    }

    private fun drawNear() {
        val v = 23.0; val cell = 90; val off = s * v
        for (k in floor((off - 40) / cell).toInt()..floor((off + w + 40) / cell).toInt()) {
            if (rnd(k, 950) > 0.7f) continue
            val x = (k * cell - off + rnd(k, 951) * 50).roundToInt(); val y = (h * 0.70f + rnd(k, 952) * h * 0.27f).toInt(); val r = 3 + rnd(k, 953) * 6
            val c = lit(0x7C7E88); for (dy in -r.toInt()..r.toInt() / 2) { val hw = sqrt(max(0f, r * r - dy * dy)).toInt(); for (dx in -hw..hw) put(x + dx, y + dy, if (dx + dy < -r * 0.5f) mix(c, 0xFFFFFF, 0.3f) else if (dx > r * 0.3f) mix(c, 0x000000, 0.35f) else c) }
        }
        for (f in fx) if (f.kind == FX_POOF) { val e = t - f.start; if (e < 3) for (k in 0 until 16) { val a = -PI * (0.1 + 0.8 * rnd(k, f.seed)); val sp = 14 + rnd(k, f.seed + 1) * 22; blend((f.x + cos(a) * sp * e).roundToInt(), min(f.y + 2, f.y + sin(a) * sp * e + 5.5 * e * e).roundToInt(), lit(0xF0F0F4), (0.9 * (1 - e / 3)).toFloat()) } }
    }

    override fun tap(x: Float, y: Float) {
        if (tapShared(x, y)) return
        if (y > ground - 6) addFx(FX_POOF, x.toDouble(), y.toDouble())
    }

    private companion object {
        const val FX_EARTH = FX_OWN
        const val FX_LANDER = FX_OWN + 1
        const val FX_POOF = FX_OWN + 2
    }
}
