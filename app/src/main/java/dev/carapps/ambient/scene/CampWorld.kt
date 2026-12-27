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
 * A night in the desert: your car parked by a tent, a fire that throws real light, tea on it,
 * friends on a rug, a fennec who comes when it's quiet, and the Milky Way.
 * Tap the fire, the tent, the friends or the fennec.
 */
class CampWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.56f).toInt(), (h * 0.60f).toInt()) {

    override val moves get() = false
    override val carLeft get() = (w * 0.66f).toInt()
    override val carFloor get() = (h * 0.662f).toInt()
    override fun isRoad(y: Float) = false

    private val ground = (h * 0.655f).toInt()   // where the tent and the rug stand
    private val fireX = (w * 0.45f).toInt()
    private val fireY = (h * 0.678f).toInt()
    private val tentX = (w * 0.16f).toInt()
    private var tentLamp = true

    private val burning get() = !weather.wet && (night > 0.12f || fxActive(FX_FIRE, 90.0))

    override fun drawWorld() {
        drawSky()
        drawMilkyWay()
        drawDunes()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, ground, 0.6f)
        drawGround()
        drawTent()
        drawCar()
        drawPeople()
        drawFennec()
        drawForeground()
        if (burning) drawFireLight()
        drawFire()
        drawWeather()
        drawLightning()
    }

    // ---------- Sky and land ----------

    /** Far from any city the whole river of stars shows, with its dark lanes. */
    private fun drawMilkyWay() {
        val v = ((night - 0.6f) / 0.4f) * (1f - cover) * (1f - weather.dust) * (1f - weather.fog)
        if (v < 0.05f) return
        val drift = (hour + (if (hour < 12) 24 else 0) - 18) / 12 // it wheels over during the night
        for (i in 0 until 1100) {
            val f = rnd(i, 701)
            val off = (rnd(i, 702) + rnd(i, 703) + rnd(i, 704) - 1.5f) * 58
            val lane = abs(off - 6 - 8 * sin(f * 9.0)) < 5 + 4 * sin(f * 23.0)
            if (lane && rnd(i, 705) < 0.8f) continue
            val x = (f * (w + 60) - 30 + off * 0.5).toInt()
            val y = (horizon * (1.02 - 0.95 * f - drift * 0.25 + 0.12) + off).toInt()
            if (y >= horizon - 2) continue
            val c = if (rnd(i, 706) < 0.18f) 0xFFC8B0 else if (rnd(i, 706) < 0.4f) 0xB8C8FF else 0xE8E4FF
            blend(x, y, c, v * (0.12f + 0.30f * rnd(i, 707) * rnd(i, 708)) * (if (abs(off) < 20) 1.4f else 1f))
        }
    }

    private fun drawDunes() {
        // Three ridges, each with a lit and a shaded side.
        for (layer in 0..2) {
            val haze = floatArrayOf(0.55f, 0.35f, 0.15f)[layer]
            val lit = shade(intArrayOf(0xE8C090, 0xE4B078, 0xE0A868)[layer], haze); val dark = shade(intArrayOf(0xC89870, 0xB88058, 0xB07A50)[layer], haze)
            for (x in 0 until w) {
                val a = x * (0.011 + layer * 0.004) + layer * 2.3
                val yTop = horizon + layer * 12 - (sin(a) * (17 - layer * 4) + sin(a * 2.3 + 1) * 6).toInt()
                val slope = kotlin.math.cos(a) * (17 - layer * 4) + kotlin.math.cos(a * 2.3 + 1) * 13
                for (y in yTop until ground + 4) {
                    // The shaded face of a dune falls away from its crest in an S.
                    val side = slope + (y - yTop) * 0.8 + sin(y * 0.3) * 2
                    put(x, y, if (y == yTop) mix(lit, 0xFFFFFF, 0.18f * (1 - night)) else if (side > 6 && dith(x, y, ((side - 6) / 6).toFloat())) dark else lit)
                }
            }
            if (layer == 0) { drawChalkRock((w * 0.57f).toInt(), horizon + 12, 36, 6, 0.42f); drawChalkRock((w * 0.93f).toInt(), horizon + 10, 26, 13, 0.45f) }
            if (layer == 1) drawChalkRock((w * 0.33f).toInt(), horizon + 24, 24, 9, 0.28f)
        }
    }

    private fun drawGround() {
        val base = shade(0xDDAA6C, 0.06f); val d1 = shade(0xC8945A, 0.06f); val d2 = shade(0xEABB80, 0.06f)
        val deep = shade(0x8A6040, 0f)
        for (y in ground - 8 until h) {
            val f = (y - ground + 8) / (h - ground + 8f) * 0.35f
            val row = intArrayOf(mix(base, deep, f), mix(d2, deep, f), mix(d1, deep, f))
            for (x in 0 until w) put(x, y, row[ripple[(y - ground + 8) * w + x].toInt()])
        }
    }

    /** Wind ripples, wider the closer they are: 0 sand, 1 crest, 2 trough. They don't move, so once is enough. */
    private val ripple = ByteArray(w * (h - ground + 8)).also { a ->
        for (y in 0 until h - ground + 8) for (x in 0 until w) {
            val r = sin(16 * kotlin.math.ln(1 + y / 14.0) + sin(x * 0.03 + y * 0.012) * 1.5 + sin(x * 0.011 - y * 0.02) * 1.2)
            a[y * w + x] = if (rnd(x * 311 + y, 710) < 0.03f || r < -0.75) 2 else if (r > 0.72) 1 else 0
        }
    }

    // ---------- Camp ----------

    private fun drawTent() {
        val x = tentX; val g = ground
        val lampOn = tentLamp && night > 0.25f
        val stripes = intArrayOf(0xC8503C, 0xF0E0C0, 0x3A6A8A, 0xF0E0C0)
        for (k in 0..44) {
            val hw = (46 * (1 - k / 45.0) + 6 * sin(k / 45.0 * PI)).roundToInt()
            for (dx in -hw..hw) {
                val s2 = stripes[Math.floorMod(((dx + 60) * 45 / (hw + 14) / 8), 4)]
                var c = shade(s2, 0.03f)
                if (lampOn) c = mix(c, mix(s2, 0xFFC878, 0.45f), 0.55f * night)
                if (dx > hw * 0.45) c = mix(c, 0x000000, 0.18f)
                put(x + dx, g - k, c)
            }
        }
        // The open door, and the lamp inside.
        for (k in 0..27) { val hw = (11 * (1 - k / 28.0)).roundToInt(); for (dx in -hw..hw) put(x + dx, g - k, if (lampOn) mix(0x5A3018, 0xFFC060, 0.75f - k * 0.012f) else shade(0x3A2620, 0.02f)) }
        if (lampOn) { rect(x - 1, g - 20, x + 1, g - 16, 0xFFF0C0); put(x, g - 21, 0x4A3020) }
        for (k in 0..8) put(x, g - 45 - k, shade(0x5A4030, 0.03f))
        for (k in 0..6) for (j in 0..2) put(x + 1 + k, g - 53 + j + (sin(t * 3 + k * 0.7) * 0.9).roundToInt(), shade(0xE8B040, 0.02f))
        line(x - 46, g - 1, x - 58, g + 5, shade(0x8A7050, 0.03f)); line(x + 46, g - 1, x + 58, g + 5, shade(0x8A7050, 0.03f))
        if (weather.wet) { val ph = (t * 0.35) % 1.0; if (night > 0.5f) TinyFont.draw(this, "ZZ", x + 16 + (ph * 6).toInt(), g - 30 - (ph * 14).toInt(), 0xF0E8D8) }
        if (festival == Festival.RAMADAN) drawFanous(x + 38, g + 6, 15)
        if (festival == Festival.EID_ADHA) drawSheep(x + 60, g - 3, 2, 5)
        festival?.let { val s2 = if (it == Festival.PERSONAL) personalSign ?: it.sign else if (it == Festival.NEW_YEAR && month == 1) "HELLO $year" else it.sign; drawBanner((w * 0.30f).toInt(), g + 1, s2, 0x7A3A30, 0xFFE8B0) }
        hits.add(Hit(FX_TENT, x - 30, g - 44, x + 30, g))
    }

    private fun drawPeople() {
        if (weather.wet) return
        // A rug on the sand and two friends on it.
        val gx = fireX - 62; val gy = fireY + 3
        for (dy in 0..7) for (dx in 0..44) {
            val c = when { dy == 0 || dy == 7 || dx == 0 || dx == 44 -> 0xF0D8A0; (dx + dy * 2) % 9 < 3 -> 0xC0402E; (dx - dy * 2 + 90) % 9 < 3 -> 0x2A5A78; else -> 0x9A2E28 }
            put(gx + dx - dy, gy - 3 + dy, shade(c, 0.02f))
        }
        val skin = shade(0xC89A72, 0.02f); val hair = shade(0x2A2020, 0.02f)
        fun sitter(x: Int, shirt: Int, scarf: Int?, nod: Int) {
            val sh = shade(shirt, 0.02f)
            rect(x, gy - 9, x + 5, gy - 2, sh); rect(x + 5, gy - 3, x + 10, gy - 1, shade(0x3A4058, 0.02f)); rect(x + 1, gy - 14 + nod, x + 4, gy - 10 + nod, skin)
            rect(x + 1, gy - 15 + nod, x + 4, gy - 14 + nod, if (scarf != null) shade(scarf, 0.02f) else hair); if (scarf != null) { put(x, gy - 13 + nod, shade(scarf, 0.02f)); put(x, gy - 12 + nod, shade(scarf, 0.02f)); put(x, gy - 11 + nod, shade(scarf, 0.02f)) }
            put(x + 5, gy - 12 + nod, skin)
        }
        val beat = musicPlaying && sin(t * PI * 3.8) > 0.2
        sitter(gx + 2, 0xE8E0D0, 0xC84038, if (beat) 1 else 0)
        sitter(gx + 22, 0x3A7A8A, null, if (musicPlaying && !beat) 1 else 0)
        if (musicPlaying) {
            // The oud comes out when music plays.
            val ox = gx + 8; val oy = gy - 6
            disc(ox + 1, oy, 3.4f, shade(0xB8743A, 0f)); disc(ox + 1, oy, 1.2f, shade(0x4A2A18, 0f)); line(ox - 2, oy - 2, ox - 9, oy - 6, shade(0x6A4020, 0f))
            put(ox + 3, oy - (if ((t * 8).toInt() % 2 == 0) 1 else 0), skin)
            for (k in 0..2) { val ph = (t * 0.32 + k / 3.0) % 1.0; sprite(Sprites.NOTE, ox + 4 + (sin(ph * 6 + k) * 4).toInt() + k * 5, oy - 16 - (ph * 34).toInt(), { intArrayOf(0xFFD27A, 0x9FE0FF, 0xFFA0C0)[k] }, alpha = (0.85 * (1 - ph)).toFloat()) }
            spot("oud")
        } else {
            val sip = (t % 19) < 2
            rect(gx + 29, gy - (if (sip) 12 else 7), gx + 30, gy - (if (sip) 10 else 5), 0xC05A24)
        }
        val chat = latestFx(FX_FRIENDS)
        if (chat != null && t - chat.start < 3.5) { bubble(gx + (if (chat.seed % 2 == 0) 6 else 26), gy - 27, arrayOf("YALLA", "MORE TEA", "WHAT A SKY", "LISTEN", "HABIBI")[Math.floorMod(chat.seed, 5)]); spot("friends") }
        hits.add(Hit(FX_FRIENDS, gx, gy - 16, gx + 34, gy))
    }

    // ---------- Fire ----------

    private val fw = 19
    private val fh = 24
    private val heat = FloatArray(fw * fh)
    private var heatAt = 0.0

    private fun stepFire(big: Boolean) {
        // The old demo-scene fire: every cell takes the heat below it, a little cooler and off to a side.
        for (x in 0 until fw) {
            val mid = 1f - abs(x - fw / 2) / (fw * 0.42f)
            heat[(fh - 1) * fw + x] = if (mid <= 0) 0f else min(1f, mid * 1.5f) * (0.75f + 0.25f * rnd((t * 15).toInt() * 31 + x, 720))
        }
        for (y in 0 until fh - 1) for (x in 0 until fw) {
            val r = rnd((t * 15).toInt() * 97 + y * fw + x, 721)
            val sx = (x + (if (r < 0.33f) -1 else if (r > 0.72f) 1 else 0)).coerceIn(0, fw - 1)
            val cool = (if (big) 0.022f else 0.036f) + 0.036f * rnd((t * 15).toInt() * 13 + x * 7 + y, 722)
            heat[y * fw + x] = max(0f, heat[(y + 1) * fw + sx] - cool)
        }
    }

    private fun drawFire() {
        val x = fireX; val y = fireY
        val flare = latestFx(FX_FIRE)?.let { t - it.start < 5 } ?: false
        for (k in -8..8) if (abs(k) % 3 != 1) { val st = shade(0x7A6A60, 0f); put(x + k, y + 2 - (8 - abs(k)) / 5 + 2, st); put(x + k, y + 3 - (8 - abs(k)) / 5 + 2, mix(st, 0x000000, 0.3f)) }
        val log = shade(0x5A3A26, 0f)
        for (k in -6..6) { put(x + k, y + 1 + k / 5, log); put(x + k, y + 1 - k / 5, mix(log, 0x000000, 0.25f)) }
        if (burning) {
            if (t - heatAt >= 0.06 || t < heatAt) { heatAt = t; stepFire(flare) }
            for (yy in 0 until fh) for (xx in 0 until fw) {
                val v = heat[yy * fw + xx]
                if (v < 0.16f) continue
                val c = if (v > 0.82f) 0xFFF6C8 else if (v > 0.62f) 0xFFD45A else if (v > 0.42f) 0xFF9A30 else if (v > 0.28f) 0xE85A20 else 0x9A2E18
                blend(x - fw / 2 + xx, y - fh + 2 + yy, c, if (v > 0.3f) 0.95f else 0.55f)
            }
            for (k in 0 until (if (flare) 22 else 7)) {
                val ph = (t * (0.3 + rnd(k, 723) * 0.3) + rnd(k, 724)) % 1.0
                blend((x + (rnd(k, 725) - 0.5f) * 10 + sin(ph * 7 + k) * 5 + ph * windKmh * 0.6).roundToInt(), (y - 12 - ph * (if (flare) 90 else 52)).roundToInt(), if (k % 3 == 0) 0xFFE8A0 else 0xFF9A40, (0.9 * (1 - ph)).toFloat())
            }
            if (flare) spot("campfire")
        }
        // Smoke, day and night; the kettle on its tripod.
        for (k in 0..5) { val ph = (t * 0.12 + k / 6.0) % 1.0; val r = 1f + (ph * 3).toFloat(); disc((x + sin(ph * 5 + k) * 4 + ph * (8 + windKmh)).roundToInt(), (y - 20 - ph * 60).roundToInt(), r, mix(skyHor, 0xE8E0D8, 0.5f), (0.13 * (1 - ph)).toFloat()) }
        val iron = shade(0x3A3838, 0f)
        line(x - 13, y + 3, x + 1, y - 27, iron); line(x + 13, y + 3, x - 1, y - 27, iron); for (k in 0..5) put(x, y - 27 + k, iron)
        rect(x - 3, y - 20, x + 3, y - 16, shade(0x6A7A88, 0f)); rect(x - 2, y - 21, x + 2, y - 21, shade(0x8A9AA8, 0f)); put(x + 4, y - 19, iron); put(x + 5, y - 20, iron); put(x - 4, y - 19, iron)
        hits.add(Hit(FX_FIRE, x - 10, y - 24, x + 10, y + 4))
    }

    /** Warm light on everything around, flickering, strongest at night. */
    private fun drawFireLight() {
        val fl = 0.85f + 0.1f * sin(t * 9).toFloat() + 0.05f * sin(t * 23).toFloat()
        val flare = latestFx(FX_FIRE)?.let { t - it.start < 5 } ?: false
        val rad = (if (flare) 150 else 118) * fl
        val power = 0.42f * night.coerceAtLeast(0.15f) * fl
        for (y in max(horizon + 6, fireY - 80) until min(h, fireY + 90)) for (x in max(0, fireX - 150)..min(w - 1, fireX + 150)) {
            val dx = (x - fireX).toFloat(); val dy = (y - fireY) * 1.6f
            val d = sqrt(dx * dx + dy * dy)
            if (d >= rad) continue
            val k = 1f - d / rad
            // Lights what is there instead of painting over it.
            val c = get(x, y)
            val lit = mix(c, 0xFFA850, power * k * k * 0.55f)
            val a = power * k * 1.5f
            val r = min(255, ((lit shr 16 and 255) * (1 + a)).toInt()); val g = min(255, ((lit shr 8 and 255) * (1 + a * 0.62f)).toInt()); val b = min(255, ((lit and 255) * (1 + a * 0.2f)).toInt())
            put(x, y, (r shl 16) or (g shl 8) or b)
        }
    }

    // ---------- Visitors ----------

    /** Comes to the edge of the light on quiet nights, looks, and trots off again. */
    private fun drawFennec() {
        val slot = floor(t / 80).toInt(); val e = t - slot * 80.0
        val tapped = latestFx(FX_FENNEC)
        val away = tapped != null && t - tapped.start < 12 && t - tapped.start > 0.8
        if (night < 0.4f || weather.wet || rnd(slot, 730) > 0.8f || e > 60 || away && t - tapped!!.start > 3) return
        val home = (w * 0.27).toInt(); val y = (h * 0.70f).toInt() - 8
        val into = min(1.0, min(e / 7, (60 - e) / 6))
        var x = -16 + (home + 10) * into
        if (away) x -= (t - tapped!!.start - 0.8) * 70
        val walking = into < 1 || away
        val dir = if (e > 54 || away) -1 else 1
        val ix = x.roundToInt()
        val c = shade(0xF0D09A, 0f); val d = shade(0xC89A62, 0f); val ear = shade(0xE0A890, 0f)
        fun p(dx: Int, dy: Int, col: Int) = put(ix + (if (dir > 0) dx else 12 - dx), y + dy, col)
        val step = if (walking) (t * 9).toInt() % 2 else 0
        for (dx in 2..8) for (dy in -5..-3) p(dx, dy, c)
        for (dy in -2..0) { p(3 + step, dy, d); p(8 - step, dy, d) }
        for (dx in 8..11) for (dy in -8..-5) p(dx, dy, c)
        p(12, -6, c); p(13, -6, 0x201818); p(10, -7, 0x201818)
        val tw = if (sin(t * 2.1) > 0.85) 1 else 0
        for (k in 0..4) { p(8 - k / 3, -9 - k + tw, c); p(9 - k / 3, -9 - k, ear); p(11 + k / 4, -9 - k, c); p(10 + k / 4, -9 - k, ear) }
        for (k in 0..5) { p(1 - k, -5 + (if (k > 2) 1 else 0), if (k > 3) shade(0x5A4030, 0f) else c); p(1 - k, -4, if (k > 3) shade(0x5A4030, 0f) else c) }
        if (night > 0.6f && !walking && (t % 5) < 4.8) put(ix + 10, y - 7, 0xD0FFB0)
        if (tapped != null && t - tapped.start < 0.9) bubble(ix + 10, y - 24, "YIP")
        spot("fennec")
        hits.add(Hit(FX_FENNEC, ix - 2, y - 14, ix + 14, y + 1))
    }

    private fun drawForeground() {
        // Dry grass and a stone or two at the bottom of the picture.
        for (k in 0..8) {
            val x = (rnd(k, 740) * w).toInt(); val y = (h * 0.74f + rnd(k, 741) * h * 0.24f).toInt()
            if (k % 3 == 0) { val c = shade(0x9A8068, 0.02f); disc(x, y, 3f + rnd(k, 742) * 4, c); disc(x - 1, y - 2, 2f + rnd(k, 742) * 2, mix(c, 0xFFFFFF, 0.18f)) }
            else for (j in -4..4) { val sw = sin(t * (0.8 + windKmh * 0.04) + k + j * 0.3) * (1 + windKmh * 0.05); line(x + j, y, (x + j * 2.2 + sw).roundToInt(), y - 9 - (rnd(j + 9, k) * 8).toInt(), shade(if (j % 2 == 0) 0xA89A5A else 0x8A7E4A, 0.02f)) }
        }
        // The fennec's tracks.
        for (k in 0..14) { val x = 6 + k * 7; val y = (h * 0.715f).toInt() + (sin(k * 0.6) * 5).toInt() + (k and 1) * 2; blend(x, y, 0x000000, 0.18f); blend(x + 1, y, 0x000000, 0.12f) }
        // By day a scarab rolls its ball across.
        if (night < 0.3f) {
            val e = t % 96; val x = (-10 + e * 4).toInt(); val y = (h * 0.87f).toInt() + (sin(e * 0.2) * 6).toInt()
            if (x < w + 10) { disc(x + 6, y - 2, 3f, shade(0x7A5638, 0f)); put(x + 5 + (t * 3).toInt() % 3, y - 3, shade(0x9A7650, 0f)); rect(x - 1, y - 2, x + 2, y, 0x1A2030); put(x, y - 2, 0x3A6A8A); if ((t * 6).toInt() % 2 == 0) put(x - 2, y + 1, 0x1A2030); spot("scarab") }
        }
    }

    override fun tap(x: Float, y: Float) {
        val hit = hits.lastOrNull { x >= it.x0 && x <= it.x1 && y >= it.y0 && y <= it.y1 }
        if (hit?.kind == FX_TENT) tentLamp = !tentLamp
        tapShared(x, y)
    }

    private companion object {
        const val FX_FIRE = FX_OWN
        const val FX_TENT = FX_OWN + 1
        const val FX_FRIENDS = FX_OWN + 2
        const val FX_FENNEC = FX_OWN + 3
    }
}
