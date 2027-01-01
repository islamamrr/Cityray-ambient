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
 * A Cairo rooftop: a pigeon loft, washing on the line, a glass of tea and a radio, a cat that
 * owns the place, and below it the building with its windows, and your car parked in the street.
 * Nothing here scrolls. Tap the loft, the cat, the radio, the tea or any window.
 */
class RoofWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.55f).toInt(), (h * 0.58f).toInt()) {

    override val moves get() = false
    override val carLeft get() = (w * 0.44f).toInt()
    override val carFloor get() = h - 9

    /** Tapping the radio plays or pauses the music. */
    var onRadio: (() -> Unit)? = null

    private val roof = (h * 0.622f).toInt()          // the line everything on the roof stands on
    private val street = h - 30                      // where the pavement meets the building
    private val split = (w * 0.70f).toInt()          // left of it our building, right of it the neighbour's
    private val low = roof + 30                      // the neighbour's roof
    private val loftX = (w * 0.055f).toInt()
    private val poleX = (w * 0.45f).toInt()
    private val tableX = (w * 0.53f).toInt()
    private val switched = HashSet<Int>()

    override fun drawWorld() {
        drawSky()
        drawSkyline()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, roof, 0.6f)
        drawFlock()
        drawNeighbour()
        drawBuilding()
        drawRoofThings()
        drawStreet()
        drawCar()
        drawPasserBy()
        drawWeather()
        drawLightning()
    }

    // ---------- Behind ----------

    private fun drawSkyline() {
        val base = skyBottom + 34
        for (layer in 0..1) {
            val haze = if (layer == 0) 0.62f else 0.38f
            val wall = shade(0x8C7F74, haze)
            val wallLit = shade(0xA2948A, haze)
            val cell = if (layer == 0) 19 else 27
            for (x in 0 until w) {
                val c = x / cell
                val top = base - (if (layer == 0) 40 else 14) - (rnd(c, 600 + layer) * (if (layer == 0) 34 else 22)).toInt()
                val col = if (x % cell == 0) wallLit else if (rnd(c, 604) < 0.4f) mix(wall, wallLit, 0.5f) else wall
                for (y in top until base + 40) {
                    var p = col
                    if (y > top + 3 && x % 5 in 1..2 && (y - top) % 6 in 2..4 && x % cell in 2..cell - 3) {
                        val id = (x / 5) * 97 + (y - top) / 6 * 13 + layer * 7
                        p = if (night > 0.3f && rnd(id, 605) < lateness() * 0.4f) mix(col, 0xFFD890, 0.75f * night) else mix(col, 0x000000, 0.10f)
                    }
                    put(x, y, p)
                }
                // Rooftop clutter: dishes and tanks.
                if (x % cell == 6 && rnd(c, 606) < 0.6f) { put(x, top - 1, col); put(x - 1, top - 2, wallLit); put(x, top - 2, wallLit); put(x + 1, top - 3, wallLit) }
            }
            if (layer == 0) { drawTower((w * 0.80f).toInt(), base - 40, haze); drawMosque((w * 0.36f).toInt(), base - 44, 0.45f) }
        }
    }

    /** How many windows are still lit: most in the evening, few before dawn. */
    private fun lateness(): Float = when { hour >= 16 -> 1f; hour < 1 -> 0.7f; hour < 2.5 -> 0.4f; hour < 5 -> 0.14f; else -> 0.35f }

    private fun drawTower(x: Int, base: Int, haze: Float) {
        val c = shade(0xB8AEA2, haze); val d = shade(0x968C82, haze)
        for (k in 0..88) { val hw = if (k < 60) 3 - k / 30 else if (k < 74) 3 else 0; for (dx in -hw..hw) put(x + dx, base + 20 - k, if ((k + dx) % 3 == 0) d else c) }
        for (dx in -4..4) { put(x + dx, base - 42, c); put(x + dx, base - 51, c) }
        if (night > 0.3f) {
            // The tower's evening lights climb slowly through the colours.
            for (k in 0..70 step 3) { val hue = intArrayOf(0x5AB0FF, 0xB07AFF, 0xFF7AA8, 0x7AE0B0)[Math.floorMod((t / 6).toInt() + k / 18, 4)]; blend(x, base + 18 - k, hue, 0.7f * night); blend(x - 1, base + 18 - k, hue, 0.3f * night); blend(x + 1, base + 18 - k, hue, 0.3f * night) }
            if ((t * 0.8).toInt() % 2 == 0) put(x, base - 69, 0xFF5050)
        }
    }

    private fun drawMosque(x: Int, base: Int, haze: Float) {
        val c = shade(0xB49E84, haze); val d = shade(0x988470, haze)
        for (dy in 0..15) { val hw = sqrt(max(0.0, 225.0 - (15 - dy) * (15 - dy))).toInt(); for (dx in -hw..hw) put(x + dx, base - 12 + dy, if (dx < -hw / 3) c else d) }
        put(x, base - 13, c); put(x, base - 14, c); put(x, base - 16, shade(0xE0C060, haze))
        for (side in intArrayOf(-26, 26)) {
            for (k in 0..54) { val hw = if (k > 48) 0 else if (k in 28..30 || k in 42..43) 3 else if (k < 28) 2 else 1; for (dx in -hw..hw) put(x + side + dx, base + 22 - k, if (dx <= 0) c else d) }
            put(x + side, base - 34, shade(0xE0C060, haze))
            if (night > 0.3f) { blend(x + side - 3, base - 8, 0x9CF0B0, 0.7f * night); blend(x + side + 3, base - 8, 0x9CF0B0, 0.7f * night) }
            if (prayerNow) adhan(x + side, base - 9, side)
        }
        if (prayerNow) spot("adhan")
    }

    // ---------- Pigeons ----------

    /** The keepers fly their pigeons in the hour or two before sunset; a tap on the loft does it any time. */
    private fun drawFlock() {
        val tapped = latestFx(FX_LOFT)
        val e = if (tapped != null) t - tapped.start else 99.0
        val golden = hour in sunset - 1.8..sunset - 0.05 && !weather.wet
        val a = if (e < 26) min(1.0, min(e / 2.0, (26 - e) / 3)) else if (golden) 1.0 else 0.0
        if (a <= 0) return
        spot("pigeons")
        val c = shade(0xE8E4DC, 0.1f); val dark = shade(0x8890A0, 0.1f)
        for (i in 0 until 22) {
            // One loose cloud wheeling round and round over the roofs.
            val lag = i * 0.045 + rnd(i, 610) * 0.12
            val th = t * 0.62 - lag * 3
            val rx = (w * 0.30 + rnd(i, 611) * 22) * a
            val x = loftX + 24 + (w * 0.33 + cos(th) * rx) * a + rnd(i, 612) * 10
            val y = roof - 78 - (52 + sin(th) * 24 + rnd(i, 613) * 18 + sin(t * 0.21) * 12) * a
            val near = sin(th) > 0
            val turn = cos(th * 1.0 + 0.8) > 0
            val col = if (turn) c else dark
            val px = x.roundToInt(); val py = y.roundToInt()
            val up = ((t * 9 + i * 1.7).toInt() and 1) == 0
            put(px, py, col); put(px + (if (sin(th) > 0) -1 else 1), py, col)
            put(px, if (up) py - 1 else py + 1, col); if (near) put(px - 1, if (up) py - 1 else py + 1, col)
        }
    }

    // ---------- Buildings ----------

    private fun windowOn(id: Int): Boolean {
        val home = night > 0.25f && rnd(id, 620) < 0.75f && when {
            hour >= 16 -> hour < 21.5 + rnd(id, 621) * 3.5
            hour < 4 -> 24 + hour < 21.5 + rnd(id, 621) * 3.5
            else -> rnd(id, 622) < 0.4f // early risers
        }
        return home != (id in switched)
    }

    private fun drawWindow(x: Int, y: Int, id: Int, wall: Int, balcony: Boolean) {
        val ww = 15; val hh = 20
        val on = windowOn(id)
        val tv = on && rnd(id, 623) < 0.28f && night > 0.3f
        val frame = shade(0x5E4A3C, 0.05f)
        rect(x - 1, y - 1, x + ww, y + hh, frame)
        val flick = if (tv) 0.55f + 0.45f * rnd((t * 5).toInt(), id) else 1f
        val glass = when {
            tv -> mix(0x1E2A48, 0x9AC0FF, 0.35f + 0.45f * flick)
            on -> mix(shade(0x2C3446, 0.05f), if (rnd(id, 624) < 0.3f) 0xFFE8C0 else 0xFFCE7E, 0.35f + 0.6f * night)
            else -> mix(shade(0x3A4860, 0.05f), skyHor, 0.22f)
        }
        rect(x, y, x + ww - 1, y + hh - 1, glass)
        if (on) {
            // Curtains, and someone passing by the window now and then.
            val cur = mix(glass, intArrayOf(0xC86A5A, 0x5A8AB0, 0xD8B070, 0x7AA070)[id and 3], 0.45f)
            rect(x, y, x + 2, y + hh - 1, cur); rect(x + ww - 3, y, x + ww - 1, y + hh - 1, cur)
            val slot = floor(t / 17 + id * 0.37).toInt(); val e = (t / 17 + id * 0.37 - slot) * 17
            if (rnd(slot, id + 625) < 0.35f && e < 6) {
                val px = x + 1 + (e / 6 * (ww - 4)).toInt(); val dark = mix(glass, 0x20182A, 0.6f)
                rect(px, y + 9, px + 3, y + hh - 1, dark); rect(px + 1, y + 6, px + 2, y + 8, dark)
            }
        } else for (k in 0 until hh step 2) rect(x, y + k, x + ww / 2 - 1, y + k, mix(glass, frame, 0.35f)) // the shutter half closed
        put(x + ww / 2, y, frame); for (k in 0 until hh) put(x + ww / 2, y + k, mix(glass, frame, 0.6f))
        if (night > 0.3f && on) for (dy in -3..hh + 3) for (dx in intArrayOf(-3, -2, ww + 1, ww + 2)) blend(x + dx, y + dy, 0xFFCE7E, 0.07f * night)
        if (balcony) {
            val rail = shade(0x4A4440, 0.05f)
            rect(x - 5, y + hh + 1, x + ww + 4, y + hh + 2, mix(wall, 0x000000, 0.25f))
            for (dx in -5..ww + 4) { put(x + dx, y + hh - 6, rail); if (dx % 3 == 0) for (k in 0..5) put(x + dx, y + hh - k, rail) }
            if (rnd(id, 626) < 0.5f) for (k in 0..2) { val g = shade(0x4E8A3E, 0.05f); put(x - 3 + k * 3, y + hh - 8, g); put(x - 4 + k * 3, y + hh - 7, g); put(x - 2 + k * 3, y + hh - 7, shade(if (k == 1) 0xE8507A else 0x6AA84E, 0.05f)) }
        } else if (rnd(id, 627) < 0.45f) {
            // An air conditioner, dripping in summer.
            val ac = shade(0xD8D8D4, 0.08f)
            rect(x + 1, y + hh + 3, x + 11, y + hh + 8, ac); rect(x + 2, y + hh + 4, x + 7, y + hh + 7, shade(0x9A9CA0, 0.08f))
            if (month in 5..10) { val d = ((t * 0.9 + rnd(id, 628)) % 1.0); blend(x + 9, y + hh + 9 + (d * d * 26).toInt(), 0xCFE8FF, 0.6f) }
        }
        hits.add(Hit(FX_WINDOW + (id and 63), x - 2, y - 2, x + ww + 1, y + hh + 1))
    }

    private fun drawBuilding() {
        val wall = shade(0xC9A888, 0.04f); val wallD = shade(0xB49274, 0.04f); val trim = shade(0xDCC2A4, 0.04f)
        for (y in roof + 6 until street) for (x in 0 until split) {
            val n = rnd(x / 3 * 91 + y / 2, 630)
            put(x, y, if (n < 0.05f) wallD else if (y % 47 == 20) wallD else wall)
        }
        for (y in roof + 6 until street) { put(split - 1, y, wallD); put(split - 2, y, wallD) }
        var id = 0
        for (row in 0..3) {
            val y = roof + 20 + row * 43
            if (y + 30 > street) break
            for (col in 0..4) { val x = 16 + col * 49; if (x + 18 < split) drawWindow(x, y, id, wall, (row + col) % 2 == 0) ; id++ }
        }
        // Water pipe.
        for (y in roof + 6 until street) { put(split - 9, y, shade(0x8A8A8C, 0.05f)); if (y % 19 == 0) { put(split - 10, y, trim); put(split - 8, y, trim) } }
        // The roof slab and its low wall.
        rect(0, roof, split, roof + 5, trim); rect(0, roof + 5, split, roof + 5, wallD); rect(0, roof, split, roof, mix(trim, 0xFFFFFF, 0.25f))
    }

    private fun drawNeighbour() {
        val wall = shade(0xA8583E, 0.10f); val mort = shade(0xB87258, 0.10f); val slab = shade(0xB4ACA2, 0.10f)
        for (y in low until street) for (x in split until w) put(x, y, if (y % 4 == 0 || (x + (y / 4 % 2) * 4) % 8 == 0) mort else wall)
        for (y in low until street step 43) rect(split, y, w - 1, y + 3, slab)
        for (row in 0..3) for (col in 0..1) { val x = split + 16 + col * 46; val y = low + 14 + row * 43; if (y + 24 < street && x + 16 < w) drawWindow(x, y, 32 + row * 4 + col, wall, false) }
        // Its roof: the iron rods of the floor still to come, a tank and a dish.
        val rod = shade(0x5A4A44, 0.12f)
        for (k in 0..5) for (y in 1..(6 + (rnd(k, 640) * 8).toInt())) put(split + 6 + k * 3 + (if (k > 2) 74 else 0), low - y, rod)
        val tank = shade(0x5A86B8, 0.10f)
        rect(w - 60, low - 22, w - 40, low - 5, tank); rect(w - 60, low - 22, w - 57, low - 5, mix(tank, 0xFFFFFF, 0.3f)); rect(w - 62, low - 24, w - 38, low - 23, tank)
        rect(w - 59, low - 4, w - 58, low, rod); rect(w - 42, low - 4, w - 41, low, rod)
        dish(split + 34, low, 1)
    }

    private fun dish(x: Int, y: Int, dir: Int) {
        val c = shade(0xDADCDC, 0.06f); val d = shade(0xA8ACB0, 0.06f)
        for (k in 1..5) put(x, y - k, d)
        for (a in -6..6) { val r = sqrt(max(0.0, 36.0 - a * a)).toInt() / 2; for (q in 0..r) put(x + dir * (q - a / 3), y - 11 + a, if (q == r) c else d) }
        put(x + dir * 7, y - 13, d); put(x + dir * 6, y - 12, d)
    }

    // ---------- On the roof ----------

    private fun drawRoofThings() {
        val g = roof - 1
        drawLoft(loftX, g)
        dish((w * 0.665f).toInt(), g, 1)
        drawLaundry(loftX + 47, poleX, g)
        drawPots(g)
        drawTable(tableX, g)
        drawLights(g)
        if (festival == Festival.EID_ADHA) drawSheep(poleX - 26, g, 2, 3)
        if (festival == Festival.CHRISTMAS || festival == Festival.NEW_YEAR) drawLitTree(poleX + 10, g, 4)
        val golden = hour in sunset - 1.8..sunset - 0.05 && !weather.wet
        if (golden) drawKeeper(loftX + 44, g)
        drawCat(g)
    }

    private fun drawLoft(x: Int, g: Int) {
        val wood = shade(0xA0522E, 0.03f); val blue = shade(0x3A78A8, 0.03f); val pale = shade(0xE8DCC0, 0.03f); val leg = shade(0x6A4A34, 0.03f)
        for (lx in intArrayOf(2, 15, 28, 38)) for (k in 0..20) put(x + lx, g - k, leg)
        for (k in 0..12) { put(x + 2 + k, g - k * 20 / 13, leg); put(x + 38 - k, g - k * 20 / 13, leg) }
        for (y in 0..36) for (dx in 0..40) {
            val stripe = (dx / 4) % 3
            put(x + dx, g - 21 - y, if (y == 0 || y == 18 || y == 36) pale else when (stripe) { 0 -> wood; 1 -> blue; else -> pale })
        }
        // Little doors, some with a pigeon in them.
        for (r in 0..1) for (c in 0..2) {
            val dx = x + 4 + c * 12; val dy = g - 35 - r * 18
            rect(dx, dy, dx + 7, dy + 9, shade(0x2A2024, 0.02f)); rect(dx - 1, dy + 10, dx + 8, dy + 10, pale)
            val slot = (t / 23).toInt() + r * 3 + c
            if (rnd(slot, 650 + c) < 0.55f) {
                val b = shade(if ((r + c) % 2 == 0) 0xD8DCE4 else 0x8A94A8, 0.02f); val nod = if (sin(t * 3 + c * 2 + r) > 0.6) 1 else 0
                rect(dx + 2, dy + 5, dx + 5, dy + 9, b); rect(dx + 4, dy + 3 + nod, dx + 5, dy + 5, b); put(dx + 6, dy + 4 + nod, 0xF0A040)
            }
        }
        for (dx in -3..43) { put(x + dx, g - 58, leg); put(x + dx, g - 59, wood) }
        for (k in 0..14) put(x + 20, g - 60 - k, leg)
        val wv = sin(t * 3)
        for (k in 0..7) put(x + 21 + k, g - 73 + (sin(t * 4 - k * 0.6) * 1.2 * k / 7).roundToInt() + k / 5, shade(0xE04A3A, 0.02f)).also { put(x + 21 + k, g - 72 + (sin(t * 4 - k * 0.6) * 1.2 * k / 7 + wv * 0).roundToInt(), shade(0xE04A3A, 0.02f)) }
        hits.add(Hit(FX_LOFT, x - 2, g - 62, x + 43, g))
    }

    private fun drawLaundry(x0: Int, x1: Int, g: Int) {
        val pole = shade(0x6A4A34, 0.03f)
        for (k in 0..40) put(x1, g - k, pole)
        fun lineY(x: Int): Int { val f = (x - x0) / (x1 - x0).toDouble(); return g - 38 + (sin(f * PI) * 5).roundToInt() }
        for (x in x0 - 6..x1) put(x, lineY(x), shade(0xDADADA, 0.1f))
        if (weather.wet) return // everything was taken in
        val wind = 0.6 + windKmh * 0.05
        // A new wash every couple of days.
        val wash = dayOfMonth / 2 + month * 16
        val cols = intArrayOf(0xF2F0E8, 0xD8584E, 0x4A86C0, 0xF0C050, 0x6AA878, 0xE8A0B0, 0x3A4668)
        var x = x0 + 2; var k = 0
        while (x < x1 - 12) {
            val kind = (rnd(wash * 7 + k, 660) * 4).toInt(); val col = shade(cols[(rnd(wash * 7 + k, 661) * cols.size).toInt() % cols.size], 0.03f)
            val dark = mix(col, 0x000000, 0.18f)
            val wide = intArrayOf(14, 11, 8, 18)[kind]; val tall = intArrayOf(15, 13, 18, 16)[kind]
            for (dx in 0 until wide) {
                val top = lineY(x + dx)
                for (dy in 0..tall) {
                    val sway = (sin(t * (1.1 + wind * 0.3) + k + dy * 0.12) * wind * dy / 9).roundToInt()
                    val shape = when (kind) {
                        0 -> dy < 5 || dx in 3..10                       // a shirt
                        1 -> dx in 1..9 && (dy < 6 || dx < 5 || dx > 6)   // shorts
                        2 -> dy < 5 || dx in 0..2 || dx in 5..7           // trousers
                        else -> true                                      // a sheet
                    }
                    if (shape) put(x + dx + sway, top + 1 + dy, if ((dx + dy / 4) % 6 == 0 || kind == 3 && dy % 5 == 4) dark else col)
                }
            }
            put(x + 1, lineY(x + 1) - 1, 0xE0B060); put(x + wide - 2, lineY(x + wide - 2) - 1, 0xE0B060)
            x += wide + 4; k++
        }
    }

    private fun drawPots(g: Int) {
        for (k in 0..3) {
            val x = poleX + 12 + k * 7 - (if (k > 1) -92 else 0)
            if (x > split - 8) continue
            val clay = shade(0xB8623C, 0.03f); val leaf = shade(if (k % 2 == 0) 0x4E9A48 else 0x3A7A48, 0.03f)
            rect(x, g - 3, x + 4, g, clay); rect(x - 1, g - 4, x + 5, g - 4, mix(clay, 0xFFFFFF, 0.2f))
            for (j in 0..8) put(x + (rnd(j, 670 + k) * 6).toInt() - 0, g - 5 - (rnd(j, 671 + k) * 5).toInt(), if (j % 4 == 0) mix(leaf, 0xFFFFFF, 0.25f) else leaf)
        }
    }

    private fun drawTable(x: Int, g: Int) {
        val wood = shade(0x8A5A38, 0.03f); val lit = shade(0xAA7448, 0.03f)
        rect(x, g - 12, x + 26, g - 11, lit)
        for (k in 0..10) { put(x + 3 + k / 5, g - k, wood); put(x + 23 - k / 5, g - k, wood) }
        // The radio: taps play and pause.
        val rx = x + 2; val red = shade(0xB8443A, 0.02f)
        rect(rx, g - 21, rx + 13, g - 13, red); rect(rx, g - 21, rx + 13, g - 21, mix(red, 0xFFFFFF, 0.3f))
        for (dy in 0..4) for (dx in 0..4) if ((dx + dy) % 2 == 0) put(rx + 2 + dx, g - 19 + dy, shade(0x3A2A28, 0f))
        rect(rx + 8, g - 19, rx + 12, g - 17, if (musicPlaying) 0xFFE8A0 else shade(0xD8D0B8, 0.02f)); put(rx + 8 + (if (musicPlaying) (t * 0.2).toInt() % 5 else 2), g - 18, 0xC03030)
        put(rx + 9, g - 15, shade(0xE8D8B0, 0f)); put(rx + 11, g - 15, shade(0xE8D8B0, 0f))
        line(rx + 12, g - 22, rx + 17, g - 31, shade(0xC8C8CC, 0f))
        if (musicPlaying) for (k in 0..2) {
            val ph = (t * 0.4 + k / 3.0) % 1.0
            sprite(Sprites.NOTE, rx + 3 + (sin(ph * 5 + k) * 4).toInt() + k * 3, g - 30 - (ph * 24).toInt(), { intArrayOf(0xFFD27A, 0x9FE0FF, 0xFFA0C0)[k] }, alpha = (1 - ph).toFloat() * 0.8f)
        }
        hits.add(Hit(FX_RADIO, rx - 2, g - 26, rx + 14, g - 11))
        // A glass of tea, always just poured.
        val tx = x + 20
        rect(tx, g - 17, tx + 3, g - 13, 0xB8501E); put(tx, g - 17, 0xE8C8A0); put(tx + 3, g - 17, 0xE8C8A0); put(tx + 1, g - 16, 0xD87830)
        val fresh = fxActive(FX_TEA, 6.0)
        for (k in 0..(if (fresh) 7 else 3)) { val ph = (t * 0.45 + k / 4.0) % 1.0; blend(tx + 1 + (sin(t * 1.3 + ph * 6 + k) * 1.6).roundToInt(), g - 19 - (ph * (if (fresh) 18 else 11)).toInt(), 0xFFFFFF, (0.45 * (1 - ph)).toFloat()) }
        if (fresh) { bubble(tx + 4, g - 40, "آآآه"); spot("tea") }
        hits.add(Hit(FX_TEA, tx - 2, g - 22, tx + 6, g - 11))
        // Two chairs, one for you.
        for (cx in intArrayOf(x - 11, x + 32)) {
            val c = shade(0x3E7FA8, 0.03f); val back = if (cx < x) cx else cx + 7
            rect(cx, g - 8, cx + 7, g - 7, c); for (k in 0..6) { put(cx, g - k, c); put(cx + 7, g - k, c) }; for (k in 8..17) put(back, g - k, c); for (k in 10..16 step 2) put(back + (if (cx < x) 1 else -1), g - k, c)
        }
    }

    /** Strings of warm bulbs, coloured on special nights, and the festival's own lanterns. */
    private fun drawLights(g: Int) {
        val pole = shade(0x4A4A50, 0.03f)
        val x0 = loftX + 20; val x1 = poleX; val x2 = split - 12
        for (k in 0..52) { if (k > 40) put(x1, g - k, pole); put(x2, g - k, pole) }
        val party = festival != null
        val cols = intArrayOf(0xFF7060, 0xFFD060, 0x70D8FF, 0x8AF09A, 0xF090E0)
        fun string(a: Int, ya: Int, b: Int, yb: Int, sag: Int) {
            for (x in a..b) {
                val f = (x - a) / (b - a).toDouble(); val y = (ya + (yb - ya) * f + sin(f * PI) * sag + sin(t * 0.9 + f * 5) * windKmh * 0.03).roundToInt()
                put(x, y, pole)
                if ((x - a) % 9 == 4) {
                    val c = if (party) cols[Math.floorMod((x - a) / 9 + (if (festival == Festival.PERSONAL) (t * 2).toInt() else 0), 5)] else 0xFFD890
                    if (night > 0.2f) {
                        put(x, y + 1, c); put(x, y + 2, mix(c, 0xFFFFFF, 0.4f))
                        for (dy in -3..5) for (dx in -4..4) if (dx * dx + dy * dy < 17) blend(x + dx, y + 2 + dy, c, 0.10f * night)
                    } else { put(x, y + 1, shade(c, 0.1f)); put(x, y + 2, shade(0xE8E8E0, 0.1f)) }
                }
            }
        }
        string(x0, g - 60, x1, g - 52, 9); string(x1, g - 52, x2, g - 52, 10)
        if (festival == Festival.RAMADAN) { drawFanous(x1 + 32, g - 24, 15); drawFanous(x2 - 16, g - 26, 12) }
        festival?.let {
            val s = if (it == Festival.PERSONAL) personalSign ?: it.sign else if (it == Festival.NEW_YEAR && month == 1) "HELLO $year" else it.sign
            val bw = TinyFont.width(s) + 8
            val bx = (split - bw) / 2
            for (dx in 0..bw) for (dy in 0..9) put(bx + dx, roof + 7 + dy, shade(if (dy == 0 || dy == 9) 0xFFE890 else 0x9A3040, 0.03f))
            TinyFont.draw(this, s, bx + 4, roof + 9, if (night > 0.35f) 0xFFE8B0 else shade(0xFFF0C8, 0f))
        }
    }

    private fun drawKeeper(x: Int, g: Int) {
        sprite(Sprites.PERSON, x, g - 9, { ch -> when (ch) { 'H' -> shade(0x2A2020, 0f); 'F' -> shade(0xC89A72, 0f); 'S' -> shade(0xE8E0D0, 0f); 'P' -> shade(0x5A6A8A, 0f); else -> 0 } })
        val a = sin(t * 2.6) * 0.7 - PI / 2
        val hx = x + 4; val hy = g - 6
        val px = hx + cos(a) * 16; val py = hy + sin(a) * 16
        line(hx, hy, px.roundToInt(), py.roundToInt(), shade(0x8A6A48, 0f))
        for (k in 0..8) for (j in 0..4) put((px - cos(t * 2.6) * k * 0.9).roundToInt(), (py + j + sin(t * 5 + k * 0.7)).roundToInt(), shade(0xD8443A, 0f))
    }

    private var catX = 0.0
    private var catGoal = 0.0
    private fun drawCat(g: Int) {
        val slot = floor(t / 28).toInt()
        val mood = (rnd(slot, 680) * 4).toInt() // sit, sleep, wash, wander
        if (catX == 0.0) catX = split - 60.0
        catGoal = 12 + rnd(slot / 2, 681) * (split - 40.0)
        val d = catGoal - catX
        val walking = mood == 3 && abs(d) > 2
        if (walking) catX += (if (d > 0) 1 else -1) * min(abs(d), dt * 13)
        val x = catX.roundToInt()
        val fur = shade(0xE09A4A, 0f); val dark = shade(0xB87430, 0f); val white = shade(0xF4ECE0, 0f)
        val meow = fxActive(FX_CAT, 3.0)
        when {
            meow || mood == 0 || mood == 3 && !walking -> {
                sprite(Sprites.CAT, x, g - 8, { ch -> when (ch) { 'A' -> fur; 'E' -> if (t % 3.7 < 0.15) fur else 0x2A5A30; else -> 0 } })
                put(x + 3, g - 3, white); put(x + 3, g - 2, white)
                if (sin(t * 1.7) > 0) put(x + 10, g - 5, fur)
            }
            mood == 1 -> {
                val br = if (sin(t * 1.6) > 0) 1 else 0
                rect(x, g - 3, x + 10, g, fur); rect(x + 2, g - 4 - br, x + 8, g - 4, fur); rect(x + 8, g - 4, x + 11, g - 1, fur); put(x + 8, g - 5, fur); put(x + 11, g - 5, fur)
                put(x + 3, g - 3, dark); put(x + 5, g - 3, dark); put(x + 9, g - 2, dark); put(x + 11, g - 2, dark); rect(x - 2, g, x + 4, g, dark)
                val ph = (t * 0.35) % 1.0
                TinyFont.draw(this, "Z", x + 12 + (ph * 6).toInt(), g - 10 - (ph * 12).toInt(), mix(skyHor, 0xFFFFFF, 0.6f))
            }
            mood == 2 -> {
                sprite(Sprites.CAT, x, g - 8, { ch -> if (ch == 'A') fur else if (ch == 'E') dark else 0 })
                val lick = (t * 3).toInt() % 2; rect(x + 6, g - 6 + lick, x + 7, g - 4, white)
            }
            else -> {
                val dir = if (d > 0) 1 else -1; val step = (t * 7).toInt() % 2
                rect(x, g - 5, x + 9, g - 3, fur); for (k in 0..9 step 3) put(x + k, g - 5, dark)
                val hx = if (dir > 0) x + 9 else x - 2
                rect(hx, g - 8, hx + 3, g - 5, fur); put(hx, g - 9, fur); put(hx + 3, g - 9, fur)
                for (l in intArrayOf(1, 8)) { put(x + l + step, g - 2, fur); put(x + l + step, g - 1, fur); put(x + l - step, g - 2, dark); put(x + l - step, g - 1, dark) }
                val tx = if (dir > 0) x - 1 else x + 10; put(tx, g - 5, fur); put(tx - dir, g - 6, fur); put(tx - dir, g - 7, fur); put(tx - dir, g - 8, fur)
            }
        }
        if (meow) {
            val f = latestFx(FX_CAT)!!
            if (f.seed % 3 == 0) sprite(Sprites.HEART, x + 2, g - 18 - ((t - f.start) * 4).toInt(), { 0xFF6A88 }) else bubble(x + 5, g - 22, if (f.seed % 3 == 1) "مياو" else "خرررر")
            spot("roofcat")
        }
        hits.add(Hit(FX_CAT, x - 4, g - 12, x + 14, g + 1))
    }

    // ---------- The street ----------

    private fun drawStreet() {
        val pave = shade(0x9A948C, 0.03f); val road = shade(0x3A3B46, 0.03f)
        // Shops under the building.
        val g = street
        for (k in 0..1) {
            val x = 18 + k * 118; val ww = 74
            if (x + ww > split) break
            val open = hour in 9.0..24.0 || hour < 1
            val inside = if (open) mix(shade(0x6A5038, 0f), 0xFFD890, 0.25f + 0.6f * night) else shade(0x8A8E94, 0.05f)
            rect(x, g - 18, x + ww, g - 1, inside)
            if (open) for (s2 in 0..1) for (i in 0..(ww - 6) / 4) put(x + 3 + i * 4, g - 14 + s2 * 6, intArrayOf(0xD8483A, 0xF0C050, 0x4A9A5A, 0x4A7AC0)[(i + s2 + k) and 3]).also { put(x + 4 + i * 4, g - 14 + s2 * 6, inside) }
            else for (y in g - 18..g - 2 step 2) rect(x, y, x + ww, y, mix(inside, 0x000000, 0.2f))
            for (dx in -3..ww + 3) for (dy in 0..4) put(x + dx, g - 23 + dy, shade(if ((dx + 90) / 5 % 2 == 0) (if (k == 0) 0xC8443A else 0x3A8A5A) else 0xF0ECE0, 0.03f))
            if (open && night > 0.2f) for (dy in 0..11) for (dx in 0..ww) blend(x + dx, g + dy, 0xFFD890, 0.10f * night * (1 - dy / 12f))
        }
        rect(0, g, w - 1, g + 5, pave); rect(0, g + 5, w - 1, g + 5, mix(pave, 0x000000, 0.3f)); rect(0, g + 6, w - 1, h - 1, road)
        if (weather.wet) for (y in g + 6 until h) for (x in 0 until w) if (dith(x, y, 0.3f)) blend(x, y, skyHor, 0.22f)
        // A street lamp.
        val lx = w - 30; val c = shade(0x4A4C54, 0.03f)
        for (k in 0..46) put(lx, g + 4 - k, c); for (k in 0..8) put(lx - k, g - 43, c)
        if (night > 0.3f) { rect(lx - 9, g - 42, lx - 6, g - 42, 0xFFE8B0); for (k in 1..44) for (dx in -k / 3..k / 3) blend(lx - 7 + dx, g - 42 + k, 0xFFD890, 0.10f * night * (1 - k / 60f)) }
    }

    /** Somebody walks by, or a boy with bread on his head cycles through. */
    private fun drawPasserBy() {
        val slot = floor(t / 34).toInt(); val e = t - slot * 34.0
        if (rnd(slot, 690) > 0.7f || hour in 2.0..5.5) return
        val y = street + 4
        val bread = rnd(slot, 691) < 0.3f
        val x = if (bread) (-20 + e * 22).toInt() else (w + 8 - e * 12).toInt()
        val shirt = intArrayOf(0x3A6AB8, 0xB84A3A, 0xE8E0D0, 0x4A8A5A)[(rnd(slot, 692) * 4).toInt() % 4]
        if (bread) {
            sprite(Sprites.BICYCLE, x, y - Sprites.BICYCLE.size + 2, { ch -> when (ch) { 'O', 'K' -> 0x1E1E26; 'F' -> shade(0xC89A72, 0.02f); 'H' -> shade(0x2A2020, 0.02f); '.' -> 0; else -> shade(shirt, 0.02f) } })
            val by = y - Sprites.BICYCLE.size - 1
            rect(x - 6, by, x + 18, by, shade(0xA8794E, 0.02f)); for (k in 0..11) { put(x - 5 + k * 2, by - 1, shade(0xE0B070, 0.02f)); if (k in 1..10) put(x - 4 + k * 2, by - 2, shade(0xD8A060, 0.02f)) }
            spot("breadbike")
        } else {
            val step = (t * 4).toInt() % 2
            sprite(Sprites.PERSON, x, y - 9, { ch -> when (ch) { 'H' -> shade(0x2A2020, 0.02f); 'F' -> shade(0xC89A72, 0.02f); 'S' -> shade(shirt, 0.02f); 'P' -> shade(0x2E3448, 0.02f); else -> 0 } }, flip = true)
            put(x + 1 + step * 2, y, 0x1E1E26)
            if (weather.wet) { for (dx in -5..5) put(x + 2 + dx, y - 14 + abs(dx) / 2, shade(0xB03A50, 0.02f)); for (k in 0..4) put(x + 2, y - 13 + k, 0x3A3A40) }
        }
    }

    override fun tap(x: Float, y: Float) {
        val hit = hits.lastOrNull { x >= it.x0 && x <= it.x1 && y >= it.y0 && y <= it.y1 }
        if (hit != null && hit.kind >= FX_WINDOW) {
            val id = hit.kind - FX_WINDOW
            if (!switched.remove(id)) switched.add(id)
            return
        }
        if (hit?.kind == FX_RADIO) onRadio?.invoke()
        tapShared(x, y)
    }

    private companion object {
        const val FX_LOFT = FX_OWN
        const val FX_RADIO = FX_OWN + 1
        const val FX_TEA = FX_OWN + 2
        const val FX_CAT = FX_OWN + 3
        const val FX_WINDOW = 1000 // plus the window's number
    }
}
