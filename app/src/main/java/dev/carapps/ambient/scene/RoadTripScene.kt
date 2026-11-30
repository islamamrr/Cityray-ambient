package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * "Road trip": a small pixel-art world that a little car drives through forever.
 *
 * Everything is drawn into [pixels], a low-resolution ARGB buffer that the view scales up
 * without filtering, so each scene pixel becomes a crisp square block. The class has no
 * Android dependencies, so it can also be rendered on a desktop JVM for previews.
 *
 * What changes, and how slowly:
 *  - The sky follows the real clock, with sunrise and sunset computed for the date
 *    (dawn pinks, day blues, golden hour, dusk, stars and a moon in its real phase).
 *  - The landscape changes every [SEGMENT_S] seconds: desert with pyramids, the Nile with
 *    palms and feluccas, the coast with a lighthouse, the city, and green hills with wind
 *    turbines. Far layers move a pixel every few seconds; only the road moves steadily.
 *  - Weather changes every half hour: clear, cloudy, now and then light rain (or snow when
 *    the car says it is near freezing). The car's outside temperature steers it.
 *  - Roughly every few minutes, one small event: birds, a plane, a hot-air balloon, a
 *    shooting star, a satellite, and very rarely something stranger.
 *
 * Everything is a pure function of the time, so nothing needs saving and two frames at the
 * same moment are identical.
 */
class RoadTripScene(val w: Int, val h: Int) {

    val pixels = IntArray(w * h)

    /** Outside temperature in °C from the car, or NaN when unknown. */
    var outsideTempC = Float.NaN

    /** The car's light sensor reports darkness (night, tunnel or garage), or null when unknown. */
    var carSaysDark: Boolean? = null

    /** Where the car is, for sunrise and sunset. Defaults to Cairo. */
    var latitude = 30.04
    var longitude = 31.24

    /** 0 at night, 1 in full daylight. Set by [render]; the view uses it to style text. */
    var daylight = 1f
        private set

    // ---------- Layout, in scene pixels ----------

    private val horizon = (h * 0.555f).toInt()
    private val midBase = (h * 0.585f).toInt()
    private val roadTop = (h * 0.600f).toInt()
    private val roadBottom = (h * 0.640f).toInt()
    private val laneY = (roadTop + roadBottom) / 2
    private val carX = (w * 0.30f).roundToInt()

    // ---------- Per-frame state ----------

    private var t = 0.0                 // seconds, drives all motion
    private var night = 0f              // 0 day .. 1 night
    private var skyTop = 0
    private var skyMid = 0
    private var skyHor = 0
    private var tint = 0                // light colour multiplied into the landscape
    private var cover = 0f              // cloud cover 0..1
    private var rain = false
    private var snow = false
    private val rowColors = IntArray(h)

    /**
     * Draws one frame.
     * @param epochMs wall-clock time
     * @param hourOfDay local time as a fraction, 0 until 24
     * @param dayOfYear 1..366, for sunrise and sunset
     * @param utcOffsetHours the local offset including summer time
     * @param weekday 1 = Sunday .. 7 = Saturday (java.util.Calendar numbering)
     */
    fun render(epochMs: Long, hourOfDay: Double, dayOfYear: Int, utcOffsetHours: Double, weekday: Int) {
        // A week of seconds keeps the doubles precise while staying continuous across restarts.
        t = (epochMs % WEEK_MS) / 1000.0

        val (sunrise, sunset) = sunTimes(dayOfYear, utcOffsetHours)
        setupSky(hourOfDay, sunrise, sunset)
        setupWeather()

        drawSky()
        drawStars()
        drawSunAndMoon(hourOfDay, sunrise, sunset, epochMs)
        drawClouds()
        drawEvents(weekday)
        drawFarLayer()
        drawMidLayer()
        drawVergeAndRoadside()
        drawRoad()
        drawCar()
        drawForeground()
        drawWeather()

        if (carSaysDark == true) dimAll(0.86f)
    }

    // =====================================================================
    // Sky
    // =====================================================================

    private class Key(val hr: Float, val top: Int, val mid: Int, val hor: Int, val tint: Int, val night: Float)

    // Canonical day: sunrise at 6.4, sunset at 18.2. Real times are mapped onto it.
    private val keys = arrayOf(
        Key(0.0f, 0x0B1026, 0x141A3C, 0x232850, 0x46527F, 1f),
        Key(4.9f, 0x0B1026, 0x141A3C, 0x232850, 0x46527F, 1f),
        Key(5.7f, 0x191E45, 0x3E3268, 0x956580, 0x766A94, 0.65f),
        Key(6.5f, 0x2D4374, 0x8774A4, 0xEFA47E, 0xE2B4A4, 0.12f),
        Key(7.6f, 0x386BA3, 0x6C9BC4, 0xB9D3DA, 0xF4EDE2, 0f),
        Key(12.0f, 0x3870AB, 0x68A0CA, 0xA6CED8, 0xFFFFFF, 0f),
        Key(16.0f, 0x406E9E, 0x78A0C2, 0xCDCFB8, 0xFFF3DE, 0f),
        Key(17.3f, 0x47588B, 0xA57C8D, 0xF1B677, 0xFFD8AA, 0f),
        Key(18.2f, 0x2B2C5B, 0x8A4E71, 0xF08B5B, 0xE9A28A, 0.15f),
        Key(19.0f, 0x171B42, 0x3C2E5D, 0x7B4B6B, 0x86769C, 0.6f),
        Key(20.0f, 0x0B1026, 0x141A3C, 0x232850, 0x46527F, 1f),
        Key(24.0f, 0x0B1026, 0x141A3C, 0x232850, 0x46527F, 1f),
    )

    private fun canonicalHour(hr: Double, sr: Double, ss: Double): Double {
        if (hr in sr..ss) return 6.4 + (hr - sr) / (ss - sr) * (18.2 - 6.4)
        var d = hr - ss
        if (d < 0) d += 24.0
        val nightLen = 24.0 - (ss - sr)
        return (18.2 + d / nightLen * 12.2) % 24.0
    }

    private fun setupSky(hr: Double, sr: Double, ss: Double) {
        val ch = canonicalHour(hr, sr, ss).toFloat()
        var i = 0
        while (i < keys.size - 2 && keys[i + 1].hr <= ch) i++
        val a = keys[i]
        val b = keys[i + 1]
        val f = ((ch - a.hr) / (b.hr - a.hr)).coerceIn(0f, 1f)
        skyTop = mix(a.top, b.top, f)
        skyMid = mix(a.mid, b.mid, f)
        skyHor = mix(a.hor, b.hor, f)
        tint = mix(a.tint, b.tint, f)
        night = a.night + (b.night - a.night) * f
        daylight = 1f - night
    }

    private fun setupWeather() {
        val block = floor(t / WEATHER_S).toInt()
        val temp = outsideTempC
        val hot = !temp.isNaN() && temp > 27f
        val cold = !temp.isNaN() && temp < 3f
        cover = rnd(block, 3) * 0.75f
        if (hot) cover *= 0.4f
        val wet = !hot && rnd(block, 4) < 0.08f
        rain = wet && !cold
        snow = wet && cold
        if (wet) {
            cover = 1f
            val grey = 0x6E7484
            skyTop = mix(skyTop, mul(grey, tint), 0.35f)
            skyMid = mix(skyMid, mul(grey, tint), 0.4f)
            skyHor = mix(skyHor, mul(0x9098A4, tint), 0.4f)
        } else if (hot) {
            // A pale, warm haze near the horizon on hot days.
            skyHor = mix(skyHor, mul(0xF3E6C8, tint), 0.25f)
        }
    }

    private fun drawSky() {
        // Ten bands with ordered dithering between them, the classic 8-bit gradient.
        val bands = 10
        val bandColors = IntArray(bands + 1) { i ->
            val f = i / bands.toFloat()
            if (f < 0.6f) mix(skyTop, skyMid, f / 0.6f) else mix(skyMid, skyHor, (f - 0.6f) / 0.4f)
        }
        for (y in 0 until midBase) {
            val f = (y / horizon.toFloat()).coerceIn(0f, 1f) * bands
            val i = min(bands - 1, f.toInt())
            val frac = f - i
            val a = bandColors[i]
            val b = bandColors[i + 1]
            val row = y * w
            for (x in 0 until w) pixels[row + x] = if (dith(x, y, frac)) b else a
        }
        for (y in 0 until h) rowColors[y] = 0
    }

    private fun drawStars() {
        if (night < 0.05f) return
        val skyLimit = (horizon * 0.88f).toInt()
        for (i in 0 until 90) {
            val x = (rnd(i, 11) * w).toInt()
            val y = (rnd(i, 12) * skyLimit).toInt()
            var b = 0.35f + rnd(i, 13) * 0.65f
            if (rnd(i, 14) < 0.35f) b *= 0.55f + 0.45f * sin(t * (0.4 + rnd(i, 15)) + i).toFloat()
            val a = night * b * (1f - cover * 0.8f)
            val c = if (rnd(i, 16) < 0.3f) 0xCFE0FF else 0xFFF2DA
            blend(x, y, c, a)
            if (b > 0.9f) {
                // A few brighter stars get a tiny cross.
                blend(x - 1, y, c, a * 0.35f); blend(x + 1, y, c, a * 0.35f)
                blend(x, y - 1, c, a * 0.35f); blend(x, y + 1, c, a * 0.35f)
            }
        }
    }

    private fun drawSunAndMoon(hr: Double, sr: Double, ss: Double, epochMs: Long) {
        val sunP = (hr - sr) / (ss - sr)
        if (sunP > -0.06 && sunP < 1.06) {
            val sx = w * (0.08 + 0.84 * sunP)
            val alt = sin(PI * sunP.coerceIn(0.0, 1.0))
            val sy = horizon + 3 - alt * horizon * 0.78
            val low = ((1 - alt) * (1 - alt)).toFloat()
            val core = mix(0xFFF5D6, 0xFF9E62, low)
            drawGlowDisc(sx, sy, 5.5, core, core, 1.0, glow = 0.28f * (1f - cover * 0.6f), glowR = 8.0)
        }
        // Moon: crosses the sky during the night, in its real phase.
        var nd = hr - ss
        if (nd < 0) nd += 24.0
        val nightLen = 24.0 - (ss - sr)
        val moonP = nd / nightLen
        if (moonP in -0.04..1.04 && night > 0.2f) {
            val mx = w * (0.88 - 0.76 * moonP)
            val my = horizon + 3 - sin(PI * moonP.coerceIn(0.0, 1.0)) * horizon * 0.7
            drawMoon(mx, my, 4.6, moonPhase(epochMs))
        }
    }

    private fun drawGlowDisc(cx: Double, cy: Double, r: Double, c: Int, edge: Int, alpha: Double, glow: Float, glowR: Double) {
        val R = (r + glowR).toInt() + 1
        val icx = cx.roundToInt()
        val icy = cy.roundToInt()
        for (dy in -R..R) for (dx in -R..R) {
            val d = sqrt((dx * dx + dy * dy).toDouble())
            val x = icx + dx
            val y = icy + dy
            if (y >= horizon) continue
            if (d <= r) {
                blend(x, y, if (d > r - 1) edge else c, alpha.toFloat())
            } else if (d <= r + glowR && glow > 0f) {
                // Stepped glow rings, like an 8-bit sprite halo.
                val k = 1.0 - (d - r) / glowR
                val step = (k * 3).toInt() + 1
                blend(x, y, c, glow * step / 4f)
            }
        }
    }

    private fun drawMoon(cx: Double, cy: Double, r: Double, phase: Double) {
        val icx = cx.roundToInt()
        val icy = cy.roundToInt()
        val k = cos(2 * PI * phase)
        val lit = 0xF1EBD6
        val dark = mix(skyTop, lit, 0.16f)
        val R = r.toInt() + 6
        for (dy in -R..R) for (dx in -R..R) {
            val y = icy + dy
            if (y >= horizon) continue
            val d = sqrt((dx * dx + dy * dy).toDouble())
            if (d <= r) {
                val hw = sqrt(max(0.0, r * r - dy * dy))
                val isLit = if (phase < 0.5) dx > k * hw else dx < -k * hw
                var c = if (isLit) lit else dark
                // Two little maria.
                if (isLit && ((dx == -1 && dy == -1) || (dx == 1 && dy == 1) || (dx == 2 && dy == -2))) c = mix(lit, 0xB8B0A0, 0.6f)
                put(icx + dx, y, c)
            } else if (d <= r + 5) {
                val illum = (1 - k) / 2
                blend(icx + dx, y, lit, (0.10 * illum * (1 - (d - r) / 5) * (1 - cover * 0.7)).toFloat())
            }
        }
    }

    private fun drawClouds() {
        if (cover < 0.05f) return
        val v = 0.55
        val cell = 64
        val off = t * v
        val first = floor((off - 40) / cell).toInt()
        val last = floor((off + w + 40) / cell).toInt()
        val lit = mix(mul(0xFFFFFF, tint), skyHor, 0.25f)
        val shade = mix(mul(0xC6CCDA, tint), skyMid, 0.45f)
        for (c in first..last) {
            if (rnd(c, 7) >= cover) continue
            val baseX = c * cell + rnd(c, 8) * 24 - off
            val baseY = horizon * (0.10 + rnd(c, 9) * 0.42)
            val s = 3.5 + rnd(c, 10) * 4.5
            val n = 3 + (rnd(c, 17) * 3).toInt()
            val flatY = baseY + s * 0.45
            val minX = (baseX - s).toInt()
            val maxX = (baseX + n * s * 0.9 + s).toInt()
            for (y in (baseY - s * 1.6).toInt()..flatY.toInt()) {
                if (y < 0 || y >= horizon) continue
                for (x in minX..maxX) {
                    var inside = false
                    for (p in 0 until n) {
                        val px = baseX + p * s * 0.9
                        val pr = s * (0.75 + 0.45 * sin(p * 1.9 + c))
                        val py = baseY - (if (p in 1 until n - 1) pr * 0.45 else 0.0)
                        val dx = x - px
                        val dy = y - py
                        if (dx * dx + dy * dy <= pr * pr) { inside = true; break }
                    }
                    if (inside) put(x, y, if (y > baseY - 1) shade else lit)
                }
            }
        }
    }

    // =====================================================================
    // Small events in the sky
    // =====================================================================

    private fun drawEvents(weekday: Int) {
        val slot = floor(t / EVENT_SLOT_S).toInt()
        // One slot in three stays empty, so the sky is often simply quiet.
        if (rnd(slot, 21) > 0.66f) return
        val nightAtSlot = night > 0.55f
        val kind = if (nightAtSlot) {
            val r = rnd(slot, 22)
            val weekend = weekday == 5 || weekday == 6 // Thursday and Friday nights
            when {
                r < 0.38f -> EV_SHOOTING_STAR
                r < 0.62f -> EV_SATELLITE
                r < 0.86f -> EV_PLANE
                r < 0.93f && weekend && biomeAt(t + 15) == CITY -> EV_FIREWORKS
                r < 0.93f -> EV_PLANE
                else -> EV_UFO
            }
        } else if (night < 0.3f) {
            val r = rnd(slot, 22)
            when {
                r < 0.40f -> EV_BIRDS
                r < 0.70f -> EV_PLANE
                else -> EV_BALLOON
            }
        } else EV_BIRDS
        val dur = when (kind) {
            EV_SHOOTING_STAR -> 1.8
            EV_SATELLITE -> 70.0
            EV_PLANE -> 90.0
            EV_BIRDS -> 45.0
            EV_BALLOON -> 140.0
            EV_UFO -> 16.0
            else -> 12.0
        }
        val start = slot * EVENT_SLOT_S + rnd(slot, 23) * (EVENT_SLOT_S - dur - 1)
        val e = t - start
        if (e < 0 || e > dur) return
        val p = e / dur
        val r1 = rnd(slot, 24).toDouble()
        val r2 = rnd(slot, 25).toDouble()
        when (kind) {
            EV_SHOOTING_STAR -> drawShootingStar(e, r1, r2)
            EV_SATELLITE -> {
                val x = (-4 + (w + 8) * p).roundToInt()
                val y = (horizon * (0.08 + 0.25 * r1) + p * 6).roundToInt()
                blend(x, y, 0xE8EEFF, 0.55f * night)
            }
            EV_PLANE -> drawPlane(p, r1, r2)
            EV_BIRDS -> drawBirds(e, p, r1)
            EV_BALLOON -> drawBalloon(p, r1, r2)
            EV_UFO -> drawUfo(e, r1)
            EV_FIREWORKS -> drawFireworks(e, slot)
        }
    }

    private fun drawShootingStar(e: Double, r1: Double, r2: Double) {
        val x0 = w * (0.3 + 0.6 * r1)
        val y0 = horizon * (0.06 + 0.3 * r2)
        val travel = min(e, 1.2) * 60
        val fade = if (e < 1.2) 1.0 else 1 - (e - 1.2) / 0.6
        for (i in 0 until 10) {
            val d = travel - i * 1.2
            if (d < 0) break
            val x = (x0 - d).roundToInt()
            val y = (y0 + d * 0.42).roundToInt()
            blend(x, y, 0xFFF6E0, (fade * (1 - i / 10.0) * 0.9).toFloat())
        }
    }

    private fun drawPlane(p: Double, r1: Double, r2: Double) {
        val ltr = r2 < 0.5
        val x = if (ltr) -8 + (w + 16) * p else w + 8 - (w + 16) * p
        val y = (horizon * (0.07 + 0.18 * r1) - p * 4).roundToInt()
        val ix = x.roundToInt()
        val dir = if (ltr) 1 else -1
        if (night > 0.45f) {
            // Only its lights: a slow red blink and a white strobe.
            val ph = (t % 1.6)
            if (ph < 0.2) put(ix, y, 0xFF5050)
            if (ph in 0.8..0.9) put(ix + dir * 2, y, 0xFFFFFF)
            blend(ix + dir, y, 0xC8D0E0, 0.35f)
        } else {
            val body = mix(mul(0xE8ECF2, tint), skyMid, 0.25f)
            for (i in -2..2) put(ix + i * dir, y, body)
            put(ix - 2 * dir, y - 1, body)
            put(ix, y + 1, body)
            // Contrail, thinning out behind it.
            for (i in 3..36) blend(ix - i * dir, y, 0xFFFFFF, (0.3 * (1 - i / 36.0) * (1 - cover)).toFloat())
        }
    }

    private fun drawBirds(e: Double, p: Double, r1: Double) {
        val c = mix(0x2A2A3A, skyMid, 0.35f)
        val cx = w + 10 - (w + 40) * p
        val cy = horizon * (0.38 + 0.25 * r1)
        val offsets = arrayOf(0 to 0, 4 to -2, 4 to 2, 8 to -4, 8 to 4)
        for ((i, o) in offsets.withIndex()) {
            val x = (cx + o.first).roundToInt()
            val y = (cy + o.second * 0.8 + sin(e * 0.8 + i) * 1.2).roundToInt()
            val up = ((e * 2.2 + i * 0.7).toInt() % 2) == 0
            put(x, y, c)
            if (up) { put(x - 1, y - 1, c); put(x + 1, y - 1, c) } else { put(x - 1, y, c); put(x + 1, y, c) }
        }
    }

    private fun drawBalloon(p: Double, r1: Double, r2: Double) {
        val x = (w * (0.55 + 0.35 * r1) - p * 28).roundToInt()
        val y = (horizon - 4 - p * horizon * 0.42).roundToInt()
        val stripes = intArrayOf(0xD9604F, 0xF0C46A, 0x5BA8A0)
        val s0 = (r2 * 3).toInt()
        val shape = intArrayOf(2, 3, 4, 4, 4, 3, 2, 1)
        for ((row, hw) in shape.withIndex()) {
            for (dx in -hw..hw) {
                val col = stripes[(abs(dx) / 2 + s0) % 3]
                var c = mul(col, tint)
                if (dx > 1) c = mix(c, 0x000000, 0.18f)
                put(x + dx, y + row, mix(c, skyHor, 0.2f))
            }
        }
        val rope = mix(0x3A3030, skyHor, 0.3f)
        put(x - 1, y + 8, rope); put(x + 1, y + 8, rope)
        put(x - 1, y + 9, mul(0x8A5A3A, tint)); put(x, y + 9, mul(0x8A5A3A, tint)); put(x + 1, y + 9, mul(0x8A5A3A, tint))
    }

    private fun drawUfo(e: Double, r1: Double) {
        val hx = w * (0.45 + 0.3 * r1)
        val hy = horizon - 14.0
        val (x, y) = when {
            e < 4 -> (w + 8 - (w + 8 - hx) * (e / 4)) to hy - 8 + 8 * (e / 4)
            e < 12 -> hx to hy + sin(e * 2) * 0.8
            else -> hx + (e - 12) * 10 to hy - (e - 12) * (e - 12) * 6
        }
        val ix = x.roundToInt()
        val iy = y.roundToInt()
        if (e in 5.0..11.0 && ((e * 3).toInt() % 4 != 0)) {
            for (dy in 1..12) for (dx in -dy / 3..dy / 3) blend(ix + dx, iy + dy, 0xB8FFD0, 0.14f)
        }
        val hull = 0x8A93A8
        for (dx in -3..3) put(ix + dx, iy, hull)
        for (dx in -1..1) put(ix + dx, iy - 1, 0x9FE8C8)
        val blink = ((e * 4).toInt() % 3)
        put(ix - 2 + blink * 2, iy, 0xFFE070)
    }

    private fun drawFireworks(e: Double, slot: Int) {
        val colors = intArrayOf(0xFF8FA0, 0xFFD27A, 0x8FE0FF, 0xC59BFF)
        for (b in 0 until 4) {
            val be = e - b * 2.6
            if (be < 0 || be > 1.8) continue
            val cx = w * (0.25 + 0.5 * rnd(slot * 7 + b, 31))
            val cy = horizon * (0.45 + 0.2 * rnd(slot * 7 + b, 32))
            val col = colors[(rnd(slot * 7 + b, 33) * 4).toInt() % 4]
            val rad = 2 + be * 4.5
            val a = (1 - be / 1.8).toFloat() * 0.8f
            for (k in 0 until 12) {
                val ang = k * PI / 6
                blend((cx + cos(ang) * rad).roundToInt(), (cy + sin(ang) * rad + be * be).roundToInt(), col, a)
            }
        }
    }

    // =====================================================================
    // Landscape
    // =====================================================================

    /** Which landscape is under the car at [epochMs]: [DESERT], [NILE], [COAST], [CITY] or [HILLS]. */
    fun landscapeAt(epochMs: Long): Int = biomeAt((epochMs % WEEK_MS) / 1000.0)

    /** Which landscape is showing at scene time [time] (on the road, under the car). */
    private fun biomeAt(time: Double): Int = biomeOfSegment(floor(time / SEGMENT_S).toLong())

    private fun biomeOfSegment(seg: Long): Int {
        // Each run of five segments visits every landscape once, in a shuffled order.
        val cycle = floorDiv(seg, 5L)
        val idx = (seg - cycle * 5).toInt()
        val order = intArrayOf(0, 1, 2, 3, 4)
        for (i in 4 downTo 1) {
            val j = (rnd(cycle.toInt(), 40 + i) * (i + 1)).toInt().coerceAtMost(i)
            val tmp = order[i]; order[i] = order[j]; order[j] = tmp
        }
        return order[idx]
    }

    /**
     * For a layer moving at [v] pixels per second, world coordinate [wx] corresponds to
     * scene time wx / v. Returns the biome there and how far (in pixels) it is from the
     * nearest change of landscape, so shapes can flatten out at the seams.
     */
    private fun biomeAndEdge(wx: Double, v: Double): Pair<Int, Double> {
        val time = wx / v
        val seg = floor(time / SEGMENT_S)
        val into = (time - seg * SEGMENT_S) * v
        val left = (SEGMENT_S - (time - seg * SEGMENT_S)) * v
        return biomeOfSegment(seg.toLong()) to min(into, left)
    }

    private fun shade(base: Int, haze: Float): Int = mix(mul(base, tint), skyHor, haze)

    private fun drawFarLayer() {
        val v = V_FAR
        val off = t * v
        val hot = !outsideTempC.isNaN() && outsideTempC > 30f
        val haze = if (hot) 0.55f else 0.42f
        for (x in 0 until w) {
            val wx = floor(x + off)
            val (biome, edge) = biomeAndEdge(wx, v)
            val fade = smooth(edge / 22.0)
            var hgt = 0.0
            var col = 0
            var top = 0
            var faceDark = false
            when (biome) {
                DESERT -> {
                    hgt = (4 + 3 * sin(wx * 0.031) + 2 * sin(wx * 0.077 + 1.3)) * fade
                    col = 0xD3A36A
                    // Pyramids, in pairs, now and then.
                    val cell = floor(wx / 130).toInt()
                    if (rnd(cell, 1) < 0.6f && edge > 50) {
                        val cx = cell * 130 + 35 + rnd(cell, 2) * 60
                        val half = 9 + floor(rnd(cell, 3) * 8.0)
                        val d = abs(wx - cx)
                        if (d < half) {
                            val ph = floor(half - d) + 1
                            if (ph > hgt) { hgt = ph; col = 0xE2BC80; faceDark = wx > cx }
                        }
                        val cx2 = cx + half * 1.5
                        val half2 = floor(half * 0.6)
                        val d2 = abs(wx - cx2)
                        if (d2 < half2) {
                            val ph = floor(half2 - d2) + 1
                            if (ph > hgt) { hgt = ph; col = 0xE2BC80; faceDark = wx > cx2 }
                        }
                    }
                }
                NILE -> { hgt = (3 + 1.6 * sin(wx * 0.021) + 1.2 * sin(wx * 0.053 + 2)) * fade; col = 0xB09878 }
                COAST -> {
                    val cell = floor(wx / 180).toInt()
                    if (rnd(cell, 5) < 0.55f) {
                        val cx = cell * 180 + 40 + rnd(cell, 6) * 100
                        val d = abs(wx - cx) / 32
                        if (d < 1) hgt = (7 * cos(d * PI / 2) + 1) * fade
                    }
                    col = 0x6E8C7C
                }
                CITY -> {
                    val cell = floor(wx / 6).toInt()
                    hgt = if (rnd(cell, 5) < 0.15f) 4.0 else 7 + rnd(cell, 6) * 20.0
                    hgt *= fade
                    col = 0x5F6D8C
                }
                HILLS -> {
                    val tri = 1 - 2 * abs(((wx / 52 + 0.3) % 1.0) - 0.5) * 2
                    hgt = (9 + 12 * tri.coerceAtLeast(0.0) * (0.65 + 0.35 * sin(wx * 0.013)) + 2 * sin(wx * 0.11)) * fade
                    col = 0x6D7C9E
                    top = 1
                }
            }
            var base = shade(col, haze)
            if (faceDark) base = mix(base, shade(0x8E6A44, haze), 0.55f)
            val yTop = horizon - hgt.toInt()
            for (y in max(0, yTop) until midBase) {
                var c = base
                if (y == yTop && night < 0.6f) c = mix(base, skyHor, 0.35f) // rim light
                if (biome == HILLS && top == 1 && hgt > 15 && y < yTop + 3) c = shade(0xE6ECF4, haze * 0.8f)
                if (biome == CITY && y > yTop && night > 0.35f && x % 2 == 0 && y % 3 == 0 && y < horizon) {
                    val lit = rnd(wx.toInt() * 131 + y, floor(t / 47 + rnd(wx.toInt(), 7) * 9).toInt()) < 0.32f
                    if (lit) c = mix(c, 0xFFD58A, 0.55f * night)
                }
                put(x, y, c)
            }
        }
    }

    private fun drawMidLayer() {
        val v = V_MID
        val off = t * v
        for (x in 0 until w) {
            val wx = floor(x + off)
            val (biome, edge) = biomeAndEdge(wx, v)
            val fade = smooth(edge / 40.0)
            when (biome) {
                DESERT -> {
                    val hgt = ((4 + 2.5 * sin(wx * 0.05) + 1.6 * sin(wx * 0.11 + 2)) * fade).toInt()
                    val base = shade(0xC98C55, 0.22f)
                    for (y in midBase - hgt until midBase) put(x, y, if (y == midBase - hgt) shade(0xE2A86A, 0.2f) else base)
                }
                NILE, COAST -> {
                    // Water from the horizon down to the near bank, reflecting the sky.
                    val water = mix(shade(if (biome == NILE) 0x3E7D93 else 0x2D6C96, 0.1f), skyHor, 0.22f)
                    val deep = mix(water, 0x000000, 0.12f)
                    val ix = wx.toInt()
                    for (y in horizon until midBase) {
                        var c = if (dith(x, y, (y - horizon) / (midBase - horizon).toFloat())) deep else water
                        // Sparse glints, two pixels wide, each lasting a couple of seconds.
                        val gl = floor(t * 0.45).toInt() + y * 3
                        if (rnd((ix shr 1) * 7 + y, gl) < 0.014f) c = mix(c, mix(0xFFFFFF, skyHor, 0.3f), 0.5f)
                        put(x, y, c)
                    }
                    if (biome == NILE) {
                        // Far bank: a thin green strip at the horizon.
                        put(x, horizon, shade(0x55783E, 0.3f))
                        put(x, horizon - 1, shade(0x55783E, 0.32f))
                    } else {
                        // Coast: a strip of sand at the front.
                        put(x, midBase - 1, shade(0xD8C08A, 0.15f))
                    }
                }
                CITY -> {
                    val cell = floor(wx / 13).toInt()
                    val inCell = wx - cell * 13
                    val bw = 9 + (rnd(cell, 11) * 4).toInt()
                    if (inCell < bw && edge > 10) {
                        val hgt = 9 + (rnd(cell, 12) * 18).toInt()
                        val base = shade(0x3A4562, 0.2f)
                        val yTop = midBase - hgt
                        for (y in yTop until midBase) {
                            var c = base
                            val wxIn = inCell.toInt()
                            if (wxIn in 1 until bw - 1 && (wxIn % 3 != 0) && (y - yTop) % 3 == 1 && y < midBase - 2) {
                                c = if (night > 0.35f) {
                                    val on = rnd(cell * 977 + wxIn * 31 + y, floor(t / 61 + rnd(cell, 13) * 11).toInt()) < 0.4f
                                    if (on) mix(base, 0xFFCF7A, 0.75f * night) else mix(base, 0x000000, 0.15f)
                                } else mix(base, skyMid, 0.25f)
                            }
                            if (y == yTop && night < 0.6f) c = mix(c, skyHor, 0.25f)
                            put(x, y, c)
                        }
                        // An antenna on some roofs.
                        if (rnd(cell, 14) < 0.3f && wxIn(inCell) == bw / 2) {
                            for (y in yTop - 4 until yTop) put(x, y, base)
                            if (night > 0.4f && (t % 2.0) < 0.3) put(x, yTop - 5, 0xFF5A5A)
                        }
                    }
                }
                HILLS -> {
                    val hgt = ((5 + 3 * sin(wx * 0.03) + 2.2 * sin(wx * 0.071 + 1)) * fade).toInt()
                    val base = shade(0x4E8A4A, 0.22f)
                    val yTop = midBase - hgt
                    for (y in yTop until midBase) put(x, y, if (y == yTop && night < 0.6f) mix(base, skyHor, 0.25f) else base)
                    // Pine trees standing on the hill.
                    val cell = floor(wx / 7).toInt()
                    if (rnd(cell, 15) < 0.4f && edge > 8) {
                        val th = 5 + (rnd(cell, 16) * 4).toInt()
                        val cx = cell * 7 + 3
                        val d = abs(wx - cx).toInt()
                        val pine = shade(0x2E5C3A, 0.2f)
                        for (k in 0 until th) {
                            val hw = (k + 1) / 3
                            if (d <= hw) put(x, yTop - th + k, pine)
                        }
                    }
                }
            }
        }
        drawMidObjects()
    }

    private fun wxIn(v: Double) = v.toInt()

    /** Sprites that sit on the mid layer: palms, boats, lighthouses, turbines, camels. */
    private fun drawMidObjects() {
        val v = V_MID
        val off = t * v
        val cell = 26
        val first = floor((off - 30) / cell).toInt()
        val last = floor((off + w + 30) / cell).toInt()
        for (c in first..last) {
            val wx = c * cell + rnd(c, 50) * 14.0
            val (biome, edge) = biomeAndEdge(wx, v)
            if (edge < 30) continue
            val sx = (wx - off).roundToInt()
            val r = rnd(c, 51)
            when (biome) {
                NILE -> {
                    if (r < 0.55f) drawPalm(sx, horizon, 6 + (rnd(c, 52) * 5).toInt(), 0.35f, c)
                    if (rnd(c, 53) < 0.35f) drawSail(sx + 9, midBase - 2, c)
                }
                COAST -> {
                    if (r < 0.12f) drawLighthouse(sx, horizon + 2)
                    else if (r < 0.45f) drawSail(sx, horizon + 3 + (rnd(c, 54) * 4).toInt(), c)
                }
                HILLS -> if (r < 0.22f) drawTurbine(sx, midBase - 6, c)
                DESERT -> if (r < 0.12f) drawCamels(sx, midBase - 4)
            }
        }
    }

    private fun drawPalm(x: Int, baseY: Int, hgt: Int, haze: Float, seed: Int) {
        val trunk = shade(0x6E5038, haze)
        val leaf = shade(0x3F7A3A, haze)
        val lean = if (rnd(seed, 60) < 0.5f) -1 else 1
        var tx = x
        for (k in 0 until hgt) {
            if (k == hgt / 2 || k == hgt * 3 / 4) tx += lean
            put(tx, baseY - k, trunk)
        }
        val ty = baseY - hgt
        // Fronds drooping out on both sides.
        val fronds = arrayOf(-1 to 0, -2 to 0, -3 to 1, -4 to 2, 1 to 0, 2 to 0, 3 to 1, 4 to 2, 0 to -1, -1 to -1, 1 to -1, -2 to 1, 2 to 1)
        for ((dx, dy) in fronds) put(tx + dx, ty + dy, leaf)
    }

    private fun drawSail(x: Int, waterY: Int, seed: Int) {
        val sail = shade(0xF2EEE2, 0.2f)
        val hull = shade(0x6A4A34, 0.2f)
        // A felucca's tall slanted sail.
        for (k in 0 until 6) for (dx in 0..k / 2) put(x + dx, waterY - 6 + k, sail)
        put(x - 1, waterY - 1, hull); for (dx in -1..3) put(x + dx, waterY, hull)
        if (night > 0.5f && rnd(seed, 61) < 0.6f) put(x + 2, waterY - 1, 0xFFD27A)
    }

    private fun drawLighthouse(x: Int, baseY: Int) {
        val white = shade(0xEDE8DE, 0.25f)
        val red = shade(0xC2584A, 0.25f)
        val rock = shade(0x4E5A58, 0.25f)
        for (dx in -3..3) put(x + dx, baseY, rock)
        for (dx in -2..2) put(x + dx, baseY - 1, rock)
        val hgt = 13
        for (k in 2..hgt) {
            val c = if ((k / 3) % 2 == 0) white else red
            val hw = if (k < hgt - 4) 1 else 1
            for (dx in -hw..hw) put(x + dx, baseY - k, c)
        }
        val lampY = baseY - hgt - 1
        val lampOn = night > 0.4f
        put(x, lampY, if (lampOn) 0xFFE9A0 else white)
        put(x - 1, lampY - 1, red); put(x, lampY - 1, red); put(x + 1, lampY - 1, red)
        if (lampOn) {
            // A beam sweeping slowly around.
            val a = t * 0.9
            val reach = abs(cos(a)) * 30
            val dir = if (cos(a) > 0) 1 else -1
            for (i in 1..reach.toInt()) {
                val fall = (1 - i / 30.0).toFloat()
                blend(x + dir * i, lampY, 0xFFF0C0, 0.45f * fall * night)
                if (i > 6) blend(x + dir * i, lampY + (if (i % 2 == 0) 1 else -1), 0xFFF0C0, 0.18f * fall * night)
            }
        }
    }

    private fun drawTurbine(x: Int, baseY: Int, seed: Int) {
        val c = shade(0xE6EAF0, 0.3f)
        val hgt = 14
        for (k in 0..hgt) put(x, baseY - k, c)
        val hy = baseY - hgt
        val a0 = t * (0.5 + rnd(seed, 62) * 0.3) + rnd(seed, 63) * 6
        for (b in 0 until 3) {
            val a = a0 + b * 2 * PI / 3
            for (k in 1..6) put(x + (cos(a) * k).roundToInt(), hy + (sin(a) * k).roundToInt(), c)
        }
        if (night > 0.4f && (t % 3.0) < 0.4) put(x, hy - 1, 0xFF5A5A)
    }

    private fun drawCamels(x: Int, baseY: Int) {
        val c = shade(0x7A5230, 0.25f)
        val camel = arrayOf(
            ".....##",
            "..##.#.",
            ".####..",
            "#####..",
            ".#..#..",
            ".#..#..",
        )
        for (n in 0 until 3) {
            val ox = x + n * 9
            for ((row, line) in camel.withIndex()) for ((col, ch) in line.withIndex()) {
                if (ch == '#') put(ox + col, baseY - 5 + row, c)
            }
        }
    }

    private fun drawVergeAndRoadside() {
        val v = V_NEAR
        val off = t * v
        for (x in 0 until w) {
            val wx = floor(x + off)
            val (biome, _) = biomeAndEdge(wx, v)
            val col = when (biome) {
                DESERT -> 0xB98A58
                NILE -> 0x5E8A40
                COAST -> 0xD6BE88
                CITY -> 0x62626E
                else -> 0x4C7C3C
            }
            val base = shade(col, 0.08f)
            for (y in midBase until roadTop) {
                val speck = rnd(wx.toInt() * 13 + y, 70) < 0.12f
                put(x, y, if (speck) mix(base, 0x000000, 0.18f) else base)
            }
            if (biome == CITY) put(x, roadTop - 1, shade(0x8C8C96, 0.08f)) // kerb
        }
        // Roadside objects, standing on the far edge of the road.
        val cell = 22
        val first = floor((off - 40) / cell).toInt()
        val last = floor((off + w + 40) / cell).toInt()
        for (c in first..last) {
            val wx = c * cell.toDouble()
            val (biome, edge) = biomeAndEdge(wx, v)
            val sx = (wx - off).roundToInt()
            val r = rnd(c, 80)
            when (biome) {
                CITY -> if (c % 2 == 0) drawLampPost(sx, roadTop) else if (r < 0.4f && edge > 20) drawTree(sx, roadTop, c)
                DESERT -> {
                    if (c % 3 == 0) drawPole(sx, roadTop, c, biome)
                    else if (r < 0.25f) drawShrub(sx, roadTop, c, 0x8A7A3E)
                }
                NILE -> if (r < 0.45f) drawPalm(sx, roadTop - 1, 15 + (rnd(c, 81) * 7).toInt(), 0.06f, c) else if (r < 0.7f) drawReeds(sx, roadTop)
                COAST -> if (r < 0.35f) drawPalm(sx, roadTop - 1, 14 + (rnd(c, 81) * 6).toInt(), 0.06f, c) else if (c % 4 == 1) drawSign(sx, roadTop)
                HILLS -> {
                    if (r < 0.35f) drawTree(sx, roadTop, c)
                    else if (r < 0.6f) drawShrub(sx, roadTop, c, 0x3E6E36)
                    drawFencePost(sx + 11, roadTop)
                }
            }
        }
        drawPoleWires(first, last, cell, off)
    }

    private fun drawLampPost(x: Int, baseY: Int) {
        val pole = shade(0x40444E, 0.06f)
        val hgt = 22
        for (k in 1..hgt) put(x, baseY - k, pole)
        for (k in 1..3) put(x + k, baseY - hgt, pole)
        val lampX = x + 3
        val lampY = baseY - hgt + 1
        val on = night > 0.35f
        put(lampX, lampY, if (on) 0xFFE2A0 else shade(0xB8BCC4, 0.06f))
        if (on) {
            // A soft cone of light down to the road.
            for (dy in 1..hgt + 5) {
                val spread = dy / 3
                for (dx in -spread..spread) {
                    val a = 0.16f * night * (1f - dy / (hgt + 6f)) * (1f - abs(dx) / (spread + 1.5f))
                    if (dith(lampX + dx, lampY + dy, 0.75f)) blend(lampX + dx, lampY + dy, 0xFFD890, a)
                }
            }
        }
    }

    private fun drawTree(x: Int, baseY: Int, seed: Int) {
        val trunk = shade(0x5A4030, 0.06f)
        val leaf = shade(0x3A6E3A, 0.06f)
        val leafLit = shade(0x5A8E48, 0.06f)
        val hgt = 4 + (rnd(seed, 82) * 3).toInt()
        for (k in 1..hgt) put(x, baseY - k, trunk)
        val r = 3.6 + rnd(seed, 83) * 1.6
        val cy = baseY - hgt - r.toInt() + 1
        for (dy in -r.toInt()..r.toInt()) for (dx in -r.toInt()..r.toInt()) {
            if (dx * dx + dy * dy <= r * r) put(x + dx, cy + dy, if (dx + dy < -1 && night < 0.6f) leafLit else leaf)
        }
    }

    private fun drawShrub(x: Int, baseY: Int, seed: Int, col: Int) {
        val c = shade(col, 0.06f)
        for (dx in -2..2) put(x + dx, baseY - 1, c)
        for (dx in -1..1) put(x + dx, baseY - 2, c)
        if (rnd(seed, 84) < 0.5f) put(x, baseY - 3, c)
    }

    private fun drawReeds(x: Int, baseY: Int) {
        val c = shade(0x6E8E3E, 0.06f)
        for (i in 0 until 4) {
            val hh = 2 + (i * 7 % 3)
            for (k in 1..hh) put(x + i * 2, baseY - k, c)
        }
    }

    private fun drawPole(x: Int, baseY: Int, seed: Int, biome: Int) {
        val c = shade(0x5A4632, 0.06f)
        for (k in 1..17) put(x, baseY - k, c)
        for (dx in -2..2) put(x + dx, baseY - 16, c)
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
            val y = roadTop - 16
            for (x in x1 + 1 until x2) {
                val f = (x - x1).toDouble() / (x2 - x1)
                put(x, (y + 16 * f * (1 - f)).roundToInt(), c)
            }
        }
    }

    private fun drawSign(x: Int, baseY: Int) {
        val post = shade(0x8A8E96, 0.06f)
        val plate = shade(0x3D7A5A, 0.06f)
        for (k in 1..6) put(x, baseY - k, post)
        for (dy in 7..10) for (dx in -3..3) put(x + dx, baseY - dy, plate)
        for (dx in -2..2) put(x + dx, baseY - 9, shade(0xE8ECE8, 0.1f))
    }

    private fun drawFencePost(x: Int, baseY: Int) {
        val c = shade(0x7A5E42, 0.06f)
        for (k in 1..3) put(x, baseY - k, c)
        for (dx in -10..0) put(x + dx, baseY - 2, mix(c, skyHor, 0.15f))
    }

    // =====================================================================
    // Road, car, foreground
    // =====================================================================

    private fun drawRoad() {
        val off = t * V_ROAD
        val asphalt = shade(0x3A3B46, 0.05f)
        val edgeLine = shade(0x9A9AA2, 0.05f)
        val dash = shade(0xD8C878, 0.05f)
        for (x in 0 until w) {
            val wx = floor(x + off).toInt()
            for (y in roadTop until roadBottom) {
                var c = asphalt
                if (y == roadTop || y == roadBottom - 1) c = edgeLine
                else if (y == laneY && Math.floorMod(wx, 12) < 6) c = dash
                else if (rnd(wx * 17 + y, 90) < 0.07f) c = mix(asphalt, 0x000000, 0.2f)
                put(x, y, c)
            }
        }
    }

    private val carBody = arrayOf(
        "......KKKKKKKKKKKKKKK.......",
        ".....KWWWWWWKWWWWWWWWK......",
        "....KWwwWWWWKWWWwWWWWWK.....",
        "...KWWWWWWWWKWWWWWWWWWWK....",
        ".KKBBBBBBBBBBBBBBBBBBBBBKKK.",
        "KRBBBBBBBBBBBBBGBBBBBBBBBBLK",
        "KBbbbbbbbbbbbbbbbbbbbbbbbbbK",
        "KbbKKKKbbbbbbbbbbbbbKKKKbbbK",
        ".KK....KKKKKKKKKKKKK....KKK.",
    )

    private fun drawCar() {
        val bump = if (rnd(floor(t * 3).toInt(), 95) < 0.04f) -1 else 0
        val bottom = roadBottom - 2
        val wheelCy = bottom - 2
        val top = wheelCy - 7 + bump
        val left = carX - 14
        val outline = 0x1B1A28
        val carLight = mix(tint, 0xFFFFFF, 0.3f) // the hero stays readable at night
        val body = mul(0xC65A4C, carLight)
        val bodyShade = mul(0x9A3E3C, carLight)
        val glass = mix(skyHor, 0x1B2238, 0.55f)
        val glassHi = mix(glass, 0xFFFFFF, 0.25f)
        val trim = mul(0xE8D8C8, carLight)
        val head = if (night > 0.4f) 0xFFF1B8 else mul(0xF0E6C8, tint)
        val tail = if (night > 0.4f) 0xFF4A4A else mul(0xB03434, tint)

        // Soft shadow under the car.
        for (dx in -13..13) blend(carX + dx, bottom + 1, 0x000000, 0.35f)

        // Headlight beam on the road at night.
        if (night > 0.35f) {
            val hy = top + 5
            for (dx in 1..38) {
                val yA = hy - dx / 10
                val yB = min(roadBottom - 1, hy + 1 + dx / 4)
                for (y in yA..yB) {
                    val a = 0.26f * night * (1f - dx / 39f)
                    blend(left + 28 + dx, y, 0xFFE4A6, a)
                }
            }
        }

        for ((row, line) in carBody.withIndex()) {
            for ((col, ch) in line.withIndex()) {
                val c = when (ch) {
                    'K' -> outline
                    'B' -> body
                    'b' -> bodyShade
                    'W' -> glass
                    'w' -> glassHi
                    'G' -> trim
                    'R' -> tail
                    'L' -> head
                    else -> continue
                }
                put(left + col, top + row, c)
            }
        }
        if (night > 0.4f) blend(left - 1, top + 5, 0xFF4A4A, 0.45f)
        // Roof rails.
        for (dx in 7..19) put(left + dx, top - 1, if (dx == 7 || dx == 19) outline else mix(outline, body, 0.3f))

        // Wheels, with a hub mark that turns.
        val spin = (floor(t * 8).toInt()) and 3
        for (cx in intArrayOf(left + 5, left + 21)) drawWheel(cx, wheelCy + bump.coerceAtLeast(0), spin)

        // Breath from the exhaust on cold mornings.
        if (!outsideTempC.isNaN() && outsideTempC < 14f) {
            for (k in 0 until 3) {
                val ph = ((t * 0.5 + k / 3.0) % 1.0)
                val px = left - 2 - (ph * 10).toInt()
                val py = bottom - 2 - (ph * 3).toInt()
                blend(px, py, 0xE8ECF2, (0.35 * (1 - ph)).toFloat())
            }
        }
    }

    private fun drawWheel(cx: Int, cy: Int, spin: Int) {
        val tire = 0x1F1E26
        val rim = mul(0xA8ACB8, mix(tint, 0xFFFFFF, 0.3f))
        for (dy in -2..2) for (dx in -2..2) {
            if (abs(dx) == 2 && abs(dy) == 2) continue
            put(cx + dx, cy + dy, tire)
        }
        put(cx, cy, rim)
        val (sx, sy) = when (spin) { 0 -> 1 to 0; 1 -> 0 to 1; 2 -> -1 to 0; else -> 0 to -1 }
        put(cx + sx, cy + sy, mix(rim, tire, 0.4f))
    }

    private fun drawForeground() {
        val off = t * V_FORE
        val (biome, _) = biomeAndEdge(floor(off + carX), V_FORE)
        val vergeCol = when (biome) {
            DESERT -> 0x8E6A44
            NILE -> 0x456A32
            COAST -> 0xA8935E
            CITY -> 0x4A4A54
            else -> 0x3C6230
        }
        val verge = shade(vergeCol, 0.04f)
        val vergeRows = 5
        for (y in roadBottom until roadBottom + vergeRows) {
            for (x in 0 until w) {
                val wx = floor(x + off).toInt()
                val speck = rnd(wx * 13 + y, 96) < 0.14f
                put(x, y, if (speck) mix(verge, 0x000000, 0.2f) else verge)
            }
        }
        val top = mix(verge, 0x000000, 0.45f)
        val deep = 0x07080D
        val start = roadBottom + vergeRows
        val span = (h - start).coerceAtLeast(1)
        for (y in start until h) {
            val f = ((y - start) / (span * 0.3f)).coerceIn(0f, 1f)
            val a = mix(top, deep, f)
            val b = mix(top, deep, min(1f, f + 0.12f))
            val row = y * w
            for (x in 0 until w) pixels[row + x] = if (dith(x, y, 0.5f)) a else b
        }
        // Tufts, pebbles and the odd flower on the near verge.
        val tuft = mix(shade(if (biome == DESERT || biome == COAST) 0x7A6A3A else 0x4E7A36, 0.02f), 0x000000, 0.1f)
        val flowers = intArrayOf(0xE8C060, 0xE88A9A, 0xF0F0F0)
        for (x in 0 until w) {
            val wx = floor(x + off).toInt()
            val r = rnd(wx, 97)
            if (r < 0.07f) {
                val y = roadBottom + 1 + (rnd(wx, 99) * 3).toInt()
                put(x, y, tuft); put(x, y - 1, tuft)
                if (r < 0.025f) put(x, y - 2, tuft)
                if (r < 0.012f && biome != DESERT && biome != CITY) put(x, y - 2, shade(flowers[(rnd(wx, 98) * 3).toInt() % 3], 0.04f))
            }
        }
    }

    private fun drawWeather() {
        if (rain) {
            val c = mix(0xB6C4D8, skyHor, 0.3f)
            for (i in 0 until 60) {
                val speed = 55 + rnd(i, 100) * 20
                val y0 = ((rnd(i, 101) * roadBottom + t * speed) % (roadBottom + 6)) - 3
                val x0 = (rnd(i, 102) * (w + 20) - y0 / 3).roundToInt()
                for (k in 0 until 3) blend(x0 - k / 3, y0.toInt() - k, c, 0.32f)
            }
        }
        if (snow) {
            for (i in 0 until 55) {
                val y = ((rnd(i, 103) * roadBottom + t * (5 + rnd(i, 104) * 4)) % roadBottom).toInt()
                val x = (rnd(i, 105) * w + sin(t * 0.6 + i) * 2 - t * 1.5).let { Math.floorMod(it.toInt(), w) }
                blend(x, y, 0xF4F7FF, 0.75f)
            }
        }
    }

    private fun dimAll(f: Float) {
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = ((c shr 16 and 0xFF) * f).toInt()
            val g = ((c shr 8 and 0xFF) * f).toInt()
            val b = ((c and 0xFF) * f).toInt()
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    // =====================================================================
    // Astronomy (good to a few minutes, plenty for a sky)
    // =====================================================================

    private fun sunTimes(dayOfYear: Int, utcOffsetHours: Double): Pair<Double, Double> {
        val decl = -23.44 * cos(2 * PI / 365 * (dayOfYear + 10)) * PI / 180
        val lat = latitude * PI / 180
        val cosH = (-0.0145 - sin(lat) * sin(decl)) / (cos(lat) * cos(decl))
        val hDeg = acos(cosH.coerceIn(-1.0, 1.0)) * 180 / PI
        val b = 2 * PI * (dayOfYear - 81) / 364
        val eot = 9.87 * sin(2 * b) - 7.53 * cos(b) - 1.5 * sin(b) // minutes
        val noon = 12 + utcOffsetHours - longitude / 15 - eot / 60
        return (noon - hDeg / 15) to (noon + hDeg / 15)
    }

    /** 0 new moon, 0.5 full moon. */
    private fun moonPhase(epochMs: Long): Double {
        val days = epochMs / 86_400_000.0 - 10_962.7618 // days since 2000-01-06 18:14 UTC
        val p = (days / 29.530588853) % 1.0
        return if (p < 0) p + 1 else p
    }

    // =====================================================================
    // Pixels and colours
    // =====================================================================

    private fun put(x: Int, y: Int, c: Int) {
        if (x < 0 || y < 0 || x >= w || y >= h) return
        pixels[y * w + x] = c or (0xFF shl 24)
    }

    private fun blend(x: Int, y: Int, c: Int, a: Float) {
        if (x < 0 || y < 0 || x >= w || y >= h || a <= 0f) return
        val i = y * w + x
        pixels[i] = mix(pixels[i], c, a) or (0xFF shl 24)
    }

    private val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    private fun dith(x: Int, y: Int, f: Float): Boolean = f * 16f > bayer[(y and 3) * 4 + (x and 3)] + 0.5f

    private fun smooth(v: Double): Double {
        val x = v.coerceIn(0.0, 1.0)
        return x * x * (3 - 2 * x)
    }

    companion object {
        const val SEGMENT_S = 1200.0       // a new landscape every 20 minutes
        const val WEATHER_S = 1800.0       // weather can change every half hour
        const val EVENT_SLOT_S = 140.0     // at most one sky event per slot
        private const val WEEK_MS = 7L * 86_400_000L

        // Scroll speeds in scene pixels per second. Slow far away, steady on the road.
        const val V_FAR = 0.35
        const val V_MID = 1.6
        const val V_NEAR = 5.0
        const val V_ROAD = 12.0
        const val V_FORE = 16.0

        const val DESERT = 0
        const val NILE = 1
        const val COAST = 2
        const val CITY = 3
        const val HILLS = 4

        private const val EV_SHOOTING_STAR = 0
        private const val EV_SATELLITE = 1
        private const val EV_PLANE = 2
        private const val EV_BIRDS = 3
        private const val EV_BALLOON = 4
        private const val EV_UFO = 5
        private const val EV_FIREWORKS = 6

        fun mix(a: Int, b: Int, f: Float): Int {
            val t = f.coerceIn(0f, 1f)
            val ar = a shr 16 and 0xFF; val ag = a shr 8 and 0xFF; val ab = a and 0xFF
            val br = b shr 16 and 0xFF; val bg = b shr 8 and 0xFF; val bb = b and 0xFF
            return (0xFF shl 24) or
                ((ar + (br - ar) * t).toInt() shl 16) or
                ((ag + (bg - ag) * t).toInt() shl 8) or
                (ab + (bb - ab) * t).toInt()
        }

        /** Multiplies a colour by a light colour, channel by channel. */
        fun mul(a: Int, light: Int): Int {
            val r = (a shr 16 and 0xFF) * (light shr 16 and 0xFF) / 255
            val g = (a shr 8 and 0xFF) * (light shr 8 and 0xFF) / 255
            val b = (a and 0xFF) * (light and 0xFF) / 255
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        private fun hash(a: Int): Int {
            var x = a * -0x61c88647
            x = x xor (x ushr 15)
            x *= 0x2c1b3c6d
            x = x xor (x ushr 12)
            x *= 0x297a2d39
            x = x xor (x ushr 15)
            return x
        }

        /** A stable pseudo-random number in 0..1 for a (value, salt) pair. */
        fun rnd(a: Int, salt: Int): Float = (hash(a * 31 + hash(salt * 1013904223)) ushr 8) / 16777216f

        private fun floorDiv(a: Long, b: Long): Long = Math.floorDiv(a, b)
    }
}
