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
 * Your car on a little Nile ferry in Upper Egypt. The far bank slides by with palms, painted
 * Nubian houses and a temple; feluccas pass; and the whole view lies upside down in the river.
 * Tap the captain, the goat, the birds, a felucca or the water.
 */
class FerryWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.52f).toInt(), (h * 0.54f).toInt()) {

    override val moves get() = false
    private val shore = (h * 0.535f).toInt()       // where the far bank meets the river
    private val boatX = (w * 0.50f).toInt()        // middle of the ferry
    private val deck = (h * 0.648f).toInt()        // the deck's own line at rest
    private val bob get() = (sin(t * 0.9) * 1.6 + sin(t * 0.53 + 1) * 0.9 + rock() * sin(t * 5)).roundToInt()
    private fun rock(): Double { val f = latestFx(FX_WAVE) ?: return 0.0; return max(0.0, 2.5 - (t - f.start)) }

    override val carLeft get() = boatX - 47
    override val carFloor get() = deck + 4 + bob
    override val castsShadow get() = false
    override fun isRoad(y: Float) = false

    // The river carries us along, a little faster with a wind in the sails.
    private val along get() = t * 5.0

    override fun drawWorld() {
        drawSky()
        drawFarBank()
        drawFeluccas(far = true)
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, shore, 0.6f)
        drawRiver()
        drawFeluccas(far = false)
        drawFisherman()
        drawHyacinths()
        drawEgretIsland()
        drawJumpingFish()
        drawKingfisher()
        drawFerry()
        drawNearReeds()
        drawRings()
        drawWeather()
        drawLightning()
    }

    // ---------- The far bank ----------

    private fun drawFarBank() {
        val v = along * 0.35
        // Sandstone hills with the old tombs cut into them.
        for (x in 0 until w) {
            val q = x + v * 0.5
            val top = shore - 26 - (15 * sin(q * 0.013) + 8 * sin(q * 0.031 + 2) + 3 * sin(q * 0.11)).toInt()
            for (y in top until shore) {
                val band = (y - top) / 5
                val c = shade(if (band % 3 == 0) 0xDDB083 else if (band % 3 == 1) 0xD0A074 else 0xC49468, 0.42f)
                put(x, y, if (y == top) mix(c, 0xFFFFFF, 0.18f) else c)
            }
            val door = Math.floorMod(q.toInt(), 26)
            if (door < 3 && rnd(Math.floorDiv(q.toInt(), 26), 1300) < 0.6f && top < shore - 24) for (y in 0..4) put(x, top + 13 + y, shade(0x7A5840, 0.4f))
        }
        // The green strip, and what stands on it.
        val base = shore - 1
        for (x in 0 until w) {
            val q = (x + v).toInt(); val top = base - 5 - (rnd(q / 3, 1301) * 3).toInt()
            for (y in top..base) put(x, y, shade(if (rnd(q / 2 + y * 31, 1302) < 0.3f) 0x5E9A48 else 0x4A8440, 0.22f))
            put(x, base, shade(0x7A5E42, 0.15f))
        }
        val cell = 58
        val first = floor(v / cell).toInt() - 2
        for (c in first..first + w / cell + 4) {
            val x = (c * cell - v).roundToInt(); val r = rnd(c, 1303)
            when {
                Math.floorMod(c, 13) == 6 -> drawTemple(x, base - 4)
                Math.floorMod(c, 13) in 5..7 -> Unit
                r < 0.42f -> drawNubianHouse(x, base - 3, c)
                r < 0.52f -> { val wall = shade(0xD8C4A0, 0.25f); rect(x, base - 14, x + 16, base - 3, wall); rect(x + 5, base - 50, x + 9, base - 14, wall); rect(x + 4, base - 38, x + 10, base - 37, mix(wall, 0x000000, 0.15f)); rect(x + 6, base - 54, x + 8, base - 50, wall); disc(x + 13, base - 15, 4f, wall); if (night > 0.3f) { put(x + 7, base - 46, 0x70F0A0); disc(x + 7, base - 46, 3f, 0x60E890, 0.2f * night) } }
            }
            if (Math.floorMod(c, 13) != 6) for (k in 0..1) if (rnd(c * 3 + k, 1304) < 0.8f) drawPalm(x + 24 + k * 14 + (rnd(c + k, 1305) * 8).toInt(), base - 3, 15 + (rnd(c * 5 + k, 1306) * 9).toInt(), 0.24f, c + k, 0.62)
        }
    }

    /** Domed and vaulted houses in the bright colours of the Nubian villages. */
    private fun drawNubianHouse(x: Int, y: Int, c: Int) {
        val wall = shade(intArrayOf(0x5AA8D0, 0xF0C860, 0xF4EEE0, 0xE88A70, 0x7AC0A0)[Math.floorMod(c * 7, 5)], 0.18f)
        val trim = shade(intArrayOf(0xF4EEE0, 0x3A78B0, 0xE07050, 0xF4EEE0, 0xF0D070)[Math.floorMod(c * 7, 5)], 0.18f)
        val ww = 17 + (rnd(c, 1310) * 7).toInt(); val hh = 10 + (rnd(c, 1311) * 4).toInt()
        rect(x, y - hh, x + ww, y, wall)
        if (rnd(c, 1312) < 0.6f) disc(x + ww / 2, y - hh, 5f, wall) else for (k in 0..ww step 3) put(x + k, y - hh - 1, trim)
        // A zigzag of paint, a blue door, small high windows.
        for (k in 1 until ww) put(x + k, y - hh + 2 + (if (k % 4 < 2) k % 2 else 1 - k % 2), trim)
        rect(x + ww / 2 - 1, y - 6, x + ww / 2 + 2, y, shade(0x3A5E88, 0.12f))
        val lit = night > 0.3f && rnd(c, 1313) < 0.7f
        for (wx in intArrayOf(x + 3, x + ww - 4)) rect(wx, y - 7, wx + 1, y - 5, if (lit) mix(wall, 0xFFD070, 0.95f * night) else mix(wall, 0x203040, 0.55f))
    }

    /** Two pylons, a row of columns, and at night the lamps at their feet. */
    private fun drawTemple(x: Int, y: Int) {
        val st = shade(0xDCB888, 0.2f); val dk = shade(0xB08A60, 0.2f)
        val glow = 0.75f * night
        fun stone(px: Int, py: Int, c: Int) { val u = ((y - py) / 34f).coerceIn(0f, 1f); put(px, py, if (glow > 0f) mix(c, 0xFFB860, glow * (1 - u * 0.75f)) else c) }
        for (p in intArrayOf(0, 30)) for (yy in 0..32) { val inset = yy / 8; for (xx in inset..22 - inset) stone(x + p + xx, y - yy, if (xx > 17 - inset) dk else if (yy in 8..22 && (xx + yy) % 7 == 0) dk else st) }
        for (xx in 1..21) for (p in intArrayOf(0, 30)) if (xx in 3..19) stone(x + p + xx, y - 33, dk)
        for (xx in 22..30) { for (yy in 14..19) stone(x + xx, y - yy, st) }
        for (k in 0..6) { val cx = x + 60 + k * 7; for (yy in 0..17) { stone(cx, y - yy, st); stone(cx + 1, y - yy, st); stone(cx + 2, y - yy, dk) }; for (xx in -1..3) stone(cx + xx, y - 18, st) }
        for (xx in 58..106) for (yy in 19..21) stone(x + xx, y - yy, if (yy == 21) dk else st)
        // Two flags once flew from the pylons; now it's pigeons.
        hit(FX_TEMPLE, x, y - 36, x + 106, y)
        if (x in 0..w - 60 && night > 0.5f) spot("philae")
        val f = latestFx(FX_TEMPLE); if (f != null && t - f.start < 3) bubble((x + 50).coerceIn(30, w - 30), y - 48, "2300 YEARS OLD")
    }

    // ---------- The river ----------

    /** The world above, upside down and trembling, in water that takes the sky's colour. */
    private fun drawRiver() {
        val deep = mix(shade(0x2F7E96, 0f), skyTop, 0.30f)
        val near = mix(shade(0x1E5E72, 0f), skyTop, 0.25f)
        val rough = 0.6f + min(1f, windKmh / 40f) + weather.rain
        val glintX = if (night < 0.5f) sunX else moonX
        val glint = if (night < 0.5f) (1f - cover) * (1f - night) else (1f - cover) * night * 0.8f
        val glintC = if (night < 0.5f) mix(0xFFF0C8, skyHor, 0.25f) else 0xE8ECFF
        for (y in shore until h) {
            val d = y - shore
            val u = d / (h - shore).toFloat()
            val water = mix(deep, near, min(1f, u * 1.4f))
            val keep = (0.62f - u * 0.62f).coerceAtLeast(0.06f)
            val amp = (0.6f + d * 0.05f) * rough
            val wave = fsin(d * 0.9 / (1 + d * 0.02) - t * 1.6) * amp + fsin(d * 0.37 + t * 0.9) * amp * 0.6f
            val sy = shore - 1 - (d * 0.92f).toInt()
            val rowGlint = glint * (0.55f - u * 0.4f)
            val spread = 5 + d * 0.16f
            val off = floor((along * (0.4 + u * 1.6)))
            val band = max(2, 2 + d / 26)
            for (x in 0 until w) {
                val sx = (x + wave).toInt().coerceIn(0, w - 1)
                var c = if (sy >= 0) mix(water, pixels[sy * w + sx], keep) else water
                // Broken ripples, longer and wider apart towards us.
                val q = ((x + off) / (6 + d * 0.10)).toInt()
                val rr = rnd(q + (y / band) * 517, 1320 + (t * 1.4 + (y / band) * 0.37).toInt() % 9)
                if (rr < 0.07f) c = mix(c, skyHor, 0.38f) else if (rr > 0.95f) c = mix(c, 0x0A2030, 0.18f)
                if (rowGlint > 0.02f) { val g = abs(x - glintX) / spread; if (g < 1 && rr < 0.55f * (1 - g)) c = mix(c, glintC, min(0.9f, rowGlint * 1.6f)) }
                pixels[y * w + x] = c or OPAQUE
            }
        }
        for (x in 0 until w) blend(x, shore, 0xFFFFFF, 0.22f)
    }

    // ---------- Sails ----------

    private fun drawFeluccas(far: Boolean) {
        val n = if (far) 2 else 2
        for (k in 0 until n) {
            val slotLen = if (far) 150.0 else 95.0
            val e = t / slotLen + k * 0.5 + (if (far) 0.2 else 0.0); val c = floor(e).toInt(); val p = e - c
            if (!far && rnd(c * 5 + k, 1330) < 0.25f) continue
            val dir = if (rnd(c * 3 + k, 1331) < 0.5f) 1 else -1
            val x = (if (dir > 0) -50 + p * (w + 100) else w + 50 - p * (w + 100)).roundToInt()
            if (far) sail(x, shore - 1, 17, dir, c + k, 0.3f, false) else sail(x, shore + 14 + k * 11 + (rnd(c + k, 1332) * 5).toInt(), 58, dir, c * 2 + k, 0.05f, true)
        }
    }

    private fun sail(x: Int, y: Int, size: Int, dir: Int, seed: Int, haze: Float, near: Boolean) {
        val cloth = shade(if (night > 0.5f) 0xE8E4F0 else 0xFBF7EC, haze); val fold = shade(0xD8D2C2, haze)
        val hull = shade(intArrayOf(0xF4F0E4, 0x3E86B8, 0xC85A48)[Math.floorMod(seed, 3)], haze); val rim = shade(0x5A4030, haze)
        val b = if (near) (sin(t * 1.1 + seed) * 1.2).roundToInt() else 0
        val hl = size * 0.62
        // A reflection of the white sail first, broken by the ripples.
        if (near) for (k in 0..size step 1) { val hw = sailWidth(k, size); val wob = (sin(k * 0.7 - t * 3) * (1 + k * 0.05)).roundToInt(); if (k % 4 != 3) for (q in 0..hw) blend(x + dir * (sailEdge(k, size) + q) + wob, y + 4 + k * 2 / 3, cloth, 0.20f * (1 - k / size.toFloat())) }
        for (k in 0..size) {
            val hw = sailWidth(k, size)
            for (q in 0..hw) put(x + dir * (sailEdge(k, size) + q), y + b - 5 * size / 58 - k, if ((q + k / 3) % 9 == 0 && near) fold else if (q >= hw - 1) fold else cloth)
        }
        // The long slanting yard and the short mast.
        line(x + dir * (sailEdge(0, size) - 2), y + b - 3 * size / 58, x + dir * (sailEdge(size, size) + 1), y + b - size - 5 * size / 58, rim)
        rect(x, y + b - size / 2, x + (if (near) 1 else 0), y + b, rim)
        val th = max(1, size / 9)
        for (k in 0..th) { val r = (hl * (1 - k / (th + 1.0) * 0.35)).toInt(); rect(x - r, y + b + k - 1, x + r, y + b + k - 1, if (k == 0) rim else if (k == th / 2 && near) mix(hull, 0x000000, 0.25f) else hull) }
        if (near) {
            // Someone at the tiller, and a lantern after dark.
            val tx = x - dir * (hl * 0.7).toInt(); rect(tx, y + b - 9, tx + 3, y + b - 3, shade(0x4A78B0, haze)); rect(tx, y + b - 12, tx + 3, y + b - 10, shade(0x9A6A48, haze)); rect(tx, y + b - 13, tx + 3, y + b - 13, shade(0xF4F0E4, haze))
            if (night > 0.3f) { disc(x + dir * 6, y + b - 7, 1.6f, 0xFFE090); disc(x + dir * 6, y + b - 7, 11f, 0xFFB850, 0.16f * night) }
            hit(FX_FELUCCA, (x - hl).toInt(), y - size, (x + hl).toInt(), y + 6)
            val f = latestFx(FX_FELUCCA); if (f != null && t - f.start < 2.5 && abs(f.x - x) < hl + 30) { bubble(tx + 4, y + b - 24, "AHLAN!"); spot("felucca") }
        }
    }
    private fun sailWidth(k: Int, size: Int) = (size * 0.62 * (1 - k / size.toDouble()) * (0.55 + 0.75 * k / size)).toInt()
    private fun sailEdge(k: Int, size: Int) = (-size * 0.38 + k * 0.62).toInt()

    // ---------- Small life ----------

    private fun drawFisherman() {
        // One rows, the other beats the water to drive the fish into the net.
        val e = t / 130.0; val c = floor(e).toInt(); if (rnd(c, 1340) < 0.35f) return
        val p = e - c; val x = (w + 40 - p * (w + 80)).roundToInt(); val y = shore + 48; val b = (sin(t * 1.3) * 1.2).roundToInt()
        val wood = shade(0x3E7A5A, 0.03f); val rim = shade(0xE8D8A0, 0.03f); val skin = shade(0x8A5E40, 0.03f)
        for (k in 0..5) rect(x - 24 + k * k / 2, y + b + k, x + 24 - k * k / 2, y + b + k, if (k == 0) rim else wood)
        rect(x + 9, y + b - 8, x + 14, y + b, shade(0xE8E4DA, 0.03f)); rect(x + 10, y + b - 12, x + 13, y + b - 9, skin); rect(x + 9, y + b - 13, x + 14, y + b - 12, shade(0xF4F0E4, 0.03f))
        val row = sin(t * 2.0) * 7; line(x + 11, y + b - 4, (x + 20 + row).roundToInt(), y + b + 7, rim)
        rect(x - 13, y + b - 13, x - 8, y + b, shade(0x5A78B0, 0.03f)); rect(x - 12, y + b - 17, x - 9, y + b - 14, skin); rect(x - 13, y + b - 18, x - 8, y + b - 17, shade(0xC85848, 0.03f))
        val beat = (t * 0.8) % 1.0; val up = if (beat < 0.6) beat / 0.6 else 1 - (beat - 0.6) / 0.4
        line(x - 11, y + b - 9, x - 30, (y + b + 6 - up * 30).roundToInt(), shade(0x8A6A48, 0f))
        if (up < 0.12) for (k in 0..7) blend(x - 32 + (rnd(k, 1341) * 12 - 6).toInt(), y + 4 - (rnd(k, 1342) * 7).toInt(), 0xFFFFFF, 0.7f)
        for (dx in -22..22) if ((dx + (t * 4).toInt()) % 5 != 0) blend(x + dx, y + b + 7, 0x0A2030, 0.3f)
        if (x in 20..w - 20) spot("fisherman")
    }

    /** Ward el Nil: green rafts with violet flowers that drift downstream. */
    private fun drawHyacinths() {
        val v = along * 1.5; val cell = 150; val first = floor(v / cell).toInt() - 1
        for (c in first..first + w / cell + 2) {
            if (rnd(c, 1350) < 0.35f) continue
            val x = (c * cell - v + rnd(c, 1351) * 80).roundToInt(); val y = shore + 72 + (rnd(c, 1352) * 26).toInt(); val n = 5 + (rnd(c, 1353) * 6).toInt()
            for (k in 0 until n) { val px = x + k * 5; val b = (sin(t * 1.4 + k * 0.6) * 0.8).roundToInt(); disc(px, y + b, 3.2f, shade(0x3E8A48, 0f)); disc(px - 1, y + b - 1, 1.8f, shade(0x6AB858, 0f)); if (k % 3 == 1) { rect(px, y + b - 7, px + 1, y + b - 4, shade(0xB48AE8, 0f)); put(px, y + b - 8, shade(0xE0C8FF, 0f)) } }
        }
    }

    /** A sandbank with egrets. They leave if you come too close. */
    private fun drawEgretIsland() {
        val v = along * 1.05; val cell = 520; val c = floor((v + 120) / cell).toInt()
        val x = (c * cell - v + 250).roundToInt().let { if (it < -80) it + cell else it }; val y = shore + 28
        if (x > w + 70) return
        for (k in 0..6) rect(x - 44 + k * k, y + k - 3, x + 44 - k * k, y + k - 3, shade(if (k < 2) 0x7AA858 else 0xC8A878, 0.08f))
        for (k in 0..16) { val gx = x - 38 + k * 5; val sw = (sin(t * 1.2 + k) * 1.2).roundToInt(); line(gx, y - 3, gx + sw, y - 9 - (rnd(k, 1360) * 6).toInt(), shade(if (k % 2 == 0) 0x5A8E48 else 0x7AAA58, 0.08f)) }
        val scare = latestFx(FX_EGRETS); val away = if (scare != null) t - scare.start else 99.0
        for (k in 0..4) {
            val bx = x - 30 + k * 14 + (rnd(k, 1361) * 5).toInt(); val white = shade(0xFFFFFF, 0f)
            if (away < 14) { if (away < 7) { val fx0 = bx + away * (22 + k * 3); val fy = y - 14 - away * (9 + k * 2) - away * away; val f = sin(t * 9 + k) > 0; for (q in 1..4) { put((fx0 - q).roundToInt(), (fy + (if (f) -q else q / 2)).roundToInt(), white); put((fx0 + q).roundToInt(), (fy + (if (f) -q else q / 2)).roundToInt(), white) }; put(fx0.roundToInt(), fy.roundToInt(), white) }; continue }
            val peck = (t / 3 + k * 0.7) % 1.0 < 0.15
            rect(bx, y - 5, bx, y - 3, shade(0x40404A, 0f)); rect(bx + 2, y - 5, bx + 2, y - 3, shade(0x40404A, 0f)); rect(bx - 2, y - 9, bx + 3, y - 6, white); put(bx - 3, y - 7, white)
            if (peck) { rect(bx + 4, y - 8, bx + 5, y - 6, white); put(bx + 6, y - 5, shade(0xF0B040, 0f)) } else { rect(bx + 3, y - 14, bx + 3, y - 9, white); rect(bx + 3, y - 15, bx + 5, y - 14, white); rect(bx + 6, y - 14, bx + 7, y - 14, shade(0xF0B040, 0f)) }
        }
        hit(FX_EGRETS, x - 40, y - 18, x + 40, y + 4)
        if (away in 0.0..1.0) spot("egrets")
    }

    private fun drawJumpingFish() {
        val slot = floor(t / 11).toInt(); if (rnd(slot, 1370) < 0.4f) return
        val e = t - slot * 11.0; if (e > 2.2) return
        val x0 = 30 + rnd(slot, 1371) * (w - 60); val y0 = shore + 70 + rnd(slot, 1372) * 70
        if (e < 1.0) sprite(Sprites.FISH, (x0 - 3 + e * 16).roundToInt(), (y0 - sin(PI * e) * 16).roundToInt(), { ch -> if (ch == 'E') 0x101010 else shade(0xB8C4CC, 0f) })
        else ring(x0 + 14.0, y0.toDouble(), e - 1.0)
    }

    private fun drawKingfisher() {
        // Sits on the ferry's rail, dives, comes back with something silver.
        val slot = floor(t / 70).toInt(); if (rnd(slot, 1375) < 0.3f || night > 0.5f) return
        val e = t - slot * 70.0; if (e > 40) return
        val sx = boatX + 92.0; val sy = deck - 25.0 + bob
        val (x, y) = when { e < 24 -> sx to sy; e < 25 -> sx + (e - 24) * 26 to sy + (e - 24) * (e - 24) * 58; e < 25.7 -> return ring(sx + 26, sy + 58, e - 25); e < 27.5 -> sx + 26 * (1 - (e - 25.7) / 1.8) to sy + 58 * (1 - (e - 25.7) / 1.8); else -> sx to sy }
        val px = x.roundToInt(); val py = y.roundToInt(); val blue = shade(0x2A9AD8, 0f)
        rect(px - 2, py - 4, px + 1, py, blue); rect(px - 1, py - 1, px + 1, py + 1, shade(0xF08838, 0f)); rect(px, py - 7, px + 2, py - 5, blue); rect(px + 3, py - 6, px + 6, py - 6, shade(0x302828, 0f)); put(px + 1, py - 6, 0x101010); put(px + 1, py - 5, shade(0xFFFFFF, 0f))
        if (e > 25.7 && e < 33) rect(px + 5, py - 5, px + 6, py - 4, shade(0xD8E4F0, 0f))
        if (e in 24.0..25.0) spot("kingfisher")
    }

    private fun ring(x: Double, y: Double, e: Double) {
        if (e < 0 || e > 2.4) return
        for (r in 0..1) { val rad = e * 13 - r * 6; if (rad > 1) { val n = (rad * 5).toInt().coerceIn(12, 90); for (k in 0 until n) { val a = 2 * PI * k / n; blend((x + cos(a) * rad).roundToInt(), (y + sin(a) * rad * 0.34).roundToInt(), 0xFFFFFF, (0.55 * (1 - e / 2.4)).toFloat()) } } }
    }
    private fun drawRings() { for (f in fx) if (f.kind == FX_WAVE) ring(f.x, f.y, t - f.start) }

    // ---------- The ferry ----------

    private fun drawFerry() {
        val b = bob; val y = deck + b; val x0 = boatX - 104; val x1 = boatX + 104
        val lit = tint
        fun c(v: Int) = mul(v, lit)
        // Its dark shape in the water, and the wake.
        for (k in 0..26) { val wob = (sin(k * 0.8 - t * 2.6) * (1 + k * 0.12)).roundToInt(); for (x in x0 + k / 2..x1 - k / 2) if (k % 5 != 4) blend(x + wob, y + 27 + k, if (k < 12) 0x123042 else 0x1A4050, 0.42f * (1 - k / 27f)) }
        for (k in 0..60) { val a = 0.5f * (1 - k / 60f); if ((k + (t * 9).toInt()) % 6 < 4) { blend(x0 - k, y + 25 + k / 7, 0xFFFFFF, a); blend(x0 - k - 4, y + 21 + k / 14, 0xFFFFFF, a * 0.6f) } }
        // Hull: a broad flat boat, painted white, blue and red, with an eye at the bow.
        for (k in 0..24) {
            val l = x0 + (if (k < 6) 0 else (k - 6) * (k - 6) / 22); val r = x1 + 8 - (if (k < 3) 0 else (k - 3) * (k - 3) / 11)
            rect(l, y + 2 + k, r, y + 2 + k, c(when { k < 2 -> 0xF0D890; k < 9 -> 0xF6F2E6; k < 11 -> 0xD85040; k < 19 -> 0x2E78B4; else -> 0x1E4E7C }))
        }
        for (k in 0..15) { val px = x0 + 12 + k * 12; if (px < x1 - 22) { val v = Math.floorMod(k, 2) == 0; for (q in 0..3) rect(px + q, y + 5 + q / 2, px + 6 - q, y + 5 + q / 2, c(if (v) 0xE8A838 else 0x3AA088)) } }
        disc(x1 - 10, y + 7, 3.4f, c(0xFFFFFF)); disc(x1 - 9, y + 7, 1.6f, c(0x203048)); line(x1 - 15, y + 3, x1 - 5, y + 2, c(0x203048))
        for (k in 0..3) { val tx = x0 + 28 + k * 46; disc(tx, y + 14, 5.4f, c(0x26262C)); disc(tx, y + 14, 2.2f, c(0x2E78B4)) }
        // Deck boards.
        for (x in x0 + 2..x1 + 4) { put(x, y, c(if (x % 9 == 0) 0x7A5A3C else 0xB08A5E)); put(x, y + 1, c(if (x % 9 == 0) 0x6A4C32 else 0x9A764E)) }

        drawCabin(x0 + 10, y)
        drawCar()
        // The rail runs in front of the car, low enough to see it.
        val wood = c(0xE8E0CC)
        for (x in x0 + 2..x1 + 4 step 17) rect(x, y - 9, x + 1, y, wood)
        rect(x0 + 2, y - 9, x1 + 5, y - 8, c(0xD85040))
        drawGoat(boatX + 62, y - 1)
        drawTeaTable(boatX + 32, y - 1)
        // A string of bulbs from the cabin to the bow, and the flag.
        val mastX = x1 - 4; rect(mastX, y - 62, mastX + 1, y - 1, c(0x6A4C32))
        val lx = x0 + 36; val ly = y - 47
        for (k in 0..40) { val u = k / 40.0; val px = (lx + (mastX - lx) * u).roundToInt(); val py = (ly + (y - 60 - ly) * u + sin(PI * u) * 13 + sin(t * 1.3 + u * 6) * 0.7).roundToInt(); put(px, py, c(0x3A3230)); if (k % 4 == 2) { val col = intArrayOf(0xFFD060, 0xFF7A60, 0x70D8A0, 0x78B8FF)[(k / 4) and 3]; val on = night > 0.2f; val tw = if (musicPlaying && (t * 3.8).toInt() % 2 == (k / 4) % 2) 1f else 0.75f; rect(px, py + 1, px + 1, py + 2, if (on) mix(c(col), col, tw) else c(col)); if (on) { disc(px, py + 2, 6f, col, 0.17f * night * tw); for (j in 0..8) blend(px + (sin(j * 0.9 - t * 3) * 1.6).roundToInt(), y + 30 + j * 2, col, 0.4f * night * tw * (1 - j / 9f)) } } }
        for (k in 0..13) { val wv = (sin(k * 0.55 - t * 5) * (k * 0.12)).roundToInt(); for (q in 0..7) put(mastX - 1 - k, y - 62 + q + wv, c(if (q < 3) 0xCE2B37 else if (q < 5) 0xF8F8F4 else 0x202024)); if (k in 6..7) put(mastX - 1 - k, y - 59 + wv, c(0xD8A830)) }
    }

    private fun drawCabin(x: Int, y: Int) {
        fun c(v: Int) = mul(v, tint)
        // Wheelhouse with the captain, a chimney that puffs, louder when he sounds the horn.
        rect(x, y - 38, x + 32, y - 1, c(0xF6F2E6)); rect(x, y - 38, x + 32, y - 36, c(0x3AA088)); rect(x, y - 8, x + 32, y - 6, c(0xD85040))
        for (dy in 0..3) rect(x - 4 + dy, y - 42 + dy, x + 36 - dy, y - 42 + dy, c(if (dy == 0) 0x5AB0D8 else 0x2E78B4))
        val glass = if (night > 0.3f) mix(c(0x5A6A78), 0xFFD890, 0.8f * night) else mix(c(0x8AB8CC), skyHor, 0.3f)
        rect(x + 13, y - 33, x + 29, y - 18, glass)
        val nod = if (musicPlaying && sin(t * PI * 3.8) > 0) 1 else 0
        val skin = c(0x8E6042); rect(x + 17, y - 23, x + 26, y - 18, c(0x5A86B8)); rect(x + 19, y - 29 + nod, x + 24, y - 24 + nod, skin); rect(x + 18, y - 31 + nod, x + 25, y - 29 + nod, c(0xF8F6F0)); rect(x + 21, y - 25 + nod, x + 25, y - 25 + nod, c(0x3A3030)); put(x + 24, y - 27 + nod, 0x181818)
        rect(x + 3, y - 30, x + 9, y - 1, c(0x3AA088)); put(x + 8, y - 15, c(0xF0D890))
        rect(x + 12, y - 33, x + 12, y - 18, c(0x3A6A88)); rect(x + 30, y - 33, x + 30, y - 18, c(0x3A6A88))
        rect(x + 5, y - 52, x + 9, y - 42, c(0x3A3A42)); rect(x + 5, y - 49, x + 9, y - 48, c(0xD85040))
        val toot = latestFx(FX_TOOT); val te = if (toot != null) t - toot.start else if (t - hornAt < 2) t - hornAt else 99.0
        val puffs = if (te < 2.5) 7 else 3
        for (k in 0 until puffs) { val p = ((t * 0.34 + k / puffs.toDouble()) % 1.0); val px = x + 7 - p * (18 + windKmh * 0.6) + sin(p * 6 + k) * 2; disc(px.roundToInt(), (y - 54 - p * 24).roundToInt(), (1.5 + p * 5).toFloat(), mix(c(0xE8E8E8), skyMid, 0.2f), (0.42 * (1 - p)).toFloat()) }
        hit(FX_TOOT, x, y - 52, x + 32, y - 2)
        if (te < 2.0) { bubble(x + 24, y - 66, "TOOOT!"); if (toot != null) spot("captain") }
    }

    private fun drawGoat(x: Int, y: Int) {
        fun c(v: Int) = mul(v, tint)
        val f = latestFx(FX_GOAT); val e = if (f != null) t - f.start else 99.0
        val j = if (e < 0.9) (abs(sin(e * PI / 0.45)) * 6).roundToInt() else 0
        val chew = (t * 2).toInt() % 2; val yy = y - j; val w0 = c(0xF2EADC); val br = c(0x9A6844)
        for (lx in intArrayOf(x, x + 3, x + 9, x + 12)) rect(lx, yy - 4, lx, yy, br)
        rect(x - 1, yy - 11, x + 12, yy - 5, w0); rect(x + 2, yy - 11, x + 6, yy - 7, br); put(x - 2, yy - 12, w0); put(x - 2, yy - 11, w0)
        rect(x + 12, yy - 15, x + 14, yy - 9, w0); rect(x + 13, yy - 17, x + 18, yy - 13, w0); rect(x + 17, yy - 13 + chew, x + 19, yy - 12 + chew, w0); put(x + 17, yy - 15, 0x181818); rect(x + 11, yy - 15, x + 12, yy - 14, br); put(x + 13, yy - 18, br); put(x + 12, yy - 19, br); put(x + 11, yy - 20, br); rect(x + 16, yy - 11 + chew, x + 16, yy - 9 + chew, c(0xD8CCB8))
        hit(FX_GOAT, x - 3, y - 20, x + 19, y)
        if (e < 1.8) { bubble(x + 10, y - 34, "MAAA"); spot("goat") }
    }

    private fun drawTeaTable(x: Int, y: Int) {
        fun c(v: Int) = mul(v, tint)
        rect(x, y - 7, x + 14, y - 6, c(0x9A6A40)); rect(x + 2, y - 5, x + 2, y, c(0x7A5030)); rect(x + 12, y - 5, x + 12, y, c(0x7A5030))
        rect(x + 3, y - 13, x + 7, y - 8, c(0x4A90C0)); put(x + 8, y - 12, c(0x4A90C0)); put(x + 9, y - 13, c(0x4A90C0)); put(x + 2, y - 11, c(0x2A5A80)); rect(x + 11, y - 10, x + 12, y - 8, c(0xB04828))
        for (k in 0..5) blend(x + 11 + (sin(t * 2 + k * 0.8) * 1.3).roundToInt(), y - 12 - k, 0xFFFFFF, 0.3f * (1 - k / 6f))
    }

    // ---------- Close to us ----------

    private fun drawNearReeds() {
        val v = along * 2.3; val cell = 260; val first = floor(v / cell).toInt() - 1; val y0 = (h * 0.80f).toInt()
        for (c in first..first + w / cell + 2) {
            if (rnd(c, 1380) < 0.45f) continue
            val x = (c * cell - v + rnd(c, 1381) * 90).roundToInt()
            for (k in 0..8) {
                val px = x + k * 6 + (rnd(c * 9 + k, 1382) * 4).toInt(); val hh = 34 + (rnd(c * 9 + k, 1383) * 26).toInt(); val lean = sin(t * 0.9 + k * 0.5) * (2 + windKmh * 0.06)
                val stem = shade(if (k % 2 == 0) 0x3E7A40 else 0x56944A, 0f)
                for (j in 0..hh) { val q = j / hh.toDouble(); put((px + lean * q * q).roundToInt(), y0 - j, stem); if (j < hh * 0.8) put((px + lean * q * q).roundToInt() + 1, y0 - j, stem) }
                // Papyrus: a soft green burst on top.
                val tx = px + lean; for (a in -4..4) for (j in 0..7) put((tx + sin(a * 0.38) * j).roundToInt(), (y0 - hh - cos(a * 0.38) * j + j * j * 0.05).roundToInt(), shade(if (j > 5) 0xB8D070 else 0x7AB050, 0f))
            }
        }
    }

    override fun tap(x: Float, y: Float) {
        if (tapShared(x, y)) return
        if (y > shore) addFx(FX_WAVE, x.toDouble(), y.toDouble())
    }

    private companion object {
        const val FX_WAVE = FX_OWN
        const val FX_TOOT = FX_OWN + 1
        const val FX_GOAT = FX_OWN + 2
        const val FX_EGRETS = FX_OWN + 3
        const val FX_FELUCCA = FX_OWN + 4
        const val FX_TEMPLE = FX_OWN + 5
    }
}
