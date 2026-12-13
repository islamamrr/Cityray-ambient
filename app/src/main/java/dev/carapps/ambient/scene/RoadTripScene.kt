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
 *  - The landscape changes every 20 minutes of driving: desert with pyramids, the Nile,
 *    the coast, the city, and green hills.
 *  - The weather is set from outside (live weather, or a fixed choice): clear, clouds, fog,
 *    drizzle, rain, thunderstorms, snow or a dust storm.
 *  - Small things happen all the time, on four independent schedules: traffic on the far
 *    lane (about every half minute), life by the road (cats, cows, people waving, a dog
 *    racing the car, trains), sky events (birds, planes, balloons, shooting stars) and,
 *    every several minutes, a rare easter egg.
 *  - It reacts to touch: see [tap] and [swipe].
 */
class RoadTripScene(w: Int, h: Int) : Px(w, h) {

    // ---------- Inputs ----------

    var weather = Weather.CLEAR
    var windKmh = 10f

    /** Outside temperature in °C, or NaN when unknown. Cold days show the exhaust's breath. */
    var outsideTempC = Float.NaN

    /** The car's light sensor reports darkness (night, tunnel or garage), or null when unknown. */
    var carSaysDark: Boolean? = null

    /** Music is playing: notes float out of the car's window and it bobs to the beat. */
    var musicPlaying = false

    // ---------- The real car (all optional; unknown means the scene just drives on) ----------

    /** Speed from the car in km/h, or NaN when unknown. At 0 the Cityray stops too. */
    var carSpeedKmh = Float.NaN
    var brakeOn = false
    /** Dipped beam from the car, or null when unknown (then the lights follow the dark). */
    var lowBeam: Boolean? = null
    var highBeam = false
    var fogLights = false
    var reverseOn = false
    /** The indicator lamps as the car reports them, already blinking. */
    var turnLeft = false
    var turnRight = false
    /** 0 off, 1 slow or interval, 2 fast. */
    var wipers = 0
    /** How far the driver's and the rear-left windows are open, 0 closed to 1 fully open. */
    var windowFront = 0f
    var windowRear = 0f
    var horn = false

    /** Seconds since the last call to prayer, or NaN. The first minutes get a quiet glow. */
    var prayerAge = Double.NaN

    /**
     * A place the car just reached (from the location settings), shown on a big welcome sign by
     * the road, and seconds since it was reached. Null or NaN shows nothing.
     */
    var placeName: String? = null
    var placeAge = Double.NaN

    /** Called when the music billboard is tapped: the view skips to the next song. */
    var onBillboardTap: (() -> Unit)? = null

    /** The playing song's cover, [ART_SIZE] x [ART_SIZE] RGB, for the roadside billboard. */
    var albumArt: IntArray? = null

    /** -1 lets the landscape change every 20 minutes; otherwise one of [DESERT]..[HILLS]. */
    var landscapeOverride = -1

    /** Where the car is, for sunrise and sunset. Defaults to Cairo. */
    var latitude = 30.04
    var longitude = 31.24

    /** 0 at night, 1 in full daylight. The view uses it to style text. */
    var daylight = 1f
        private set

    // ---------- Layout, in scene pixels ----------

    private val horizon = (h * 0.530f).toInt()
    private val midBase = (h * 0.574f).toInt()
    private val roadTop = (h * 0.594f).toInt()
    private val roadBottom = (h * 0.644f).toInt()
    private val laneY = (roadTop + roadBottom) / 2
    private val carLeft = (w * 0.2f).toInt()
    private val carBaseTop = roadBottom - 3 - (Sprites.CAR_WHEEL_Y + 6)

    // ---------- Time ----------

    private var t = 0.0              // wall-clock seconds within the week, drives animation
    private var lastMs = 0L
    private var dist = Double.NaN     // road pixels travelled, drives scrolling
    private var boost = 0.0          // extra speed from swiping the road, decays
    private var pace = 1.0           // follows the real car's speed: 0 stopped, 1 cruising
    private var hornAt = -99.0
    private var hornWas = false
    private var lastWipe = -99.0
    private var s = 0.0              // dist / V_ROAD: "scroll seconds" for the layers
    private var hour = 12.0
    private var month = 1
    private var dayOfMonth = 1
    private var year = 2026
    private var weekday = 1

    // ---------- Sky state ----------

    private var night = 0f
    private var skyTop = 0
    private var skyMid = 0
    private var skyHor = 0
    private var tint = 0
    private var hazeCol = 0
    private var cover = 0f
    private var sunX = -100.0
    private var sunY = -100.0
    private var moonX = -100.0
    private var moonY = -100.0
    private val skyBuf = IntArray(w * midBase)
    private var skyKeyHour = -99.0
    private var skyKeyWeather: Weather? = null
    private var skyKeyDark: Boolean? = null

    private val cloudBoxes = ArrayList<IntArray>()

    // ---------- Touch effects ----------

    private class Fx(val kind: Int, val start: Double, val x: Double, val y: Double, val seed: Int)

    private val fx = ArrayList<Fx>()

    /** Things on screen this frame that react to a tap: kind and box in scene pixels. */
    private class Hit(val kind: Int, val x0: Int, val y0: Int, val x1: Int, val y1: Int)
    private val hits = ArrayList<Hit>()
    private fun hit(kind: Int, x0: Int, y0: Int, x1: Int, y1: Int) { hits.add(Hit(kind, x0 - 3, y0 - 3, x1 + 3, y1 + 3)) }
    private val carTapTimes = ArrayList<Double>()
    private var fxSeed = 1

    // =====================================================================
    // Frame
    // =====================================================================

    /**
     * Draws one frame.
     * @param hourOfDay local time as a fraction, 0 until 24
     * @param weekday java.util.Calendar numbering, 1 = Sunday
     */
    fun render(
        epochMs: Long, hourOfDay: Double, dayOfYear: Int, utcOffsetHours: Double,
        weekday: Int, year: Int, month: Int, dayOfMonth: Int,
    ) {
        t = (epochMs % WEEK_MS) / 1000.0
        val dt = if (lastMs == 0L) 0.0 else ((epochMs - lastMs) / 1000.0).coerceIn(0.0, 0.25)
        lastMs = epochMs
        if (dist.isNaN()) dist = t * V_ROAD
        // Follow the real car: stop when it stops, pull away gently when it moves again.
        val target = when {
            carSpeedKmh.isNaN() -> 1.0
            carSpeedKmh < 1f -> 0.0
            else -> (0.45 + carSpeedKmh / 90.0).coerceIn(0.45, 1.6)
        }
        val rate = if (target < pace) (if (brakeOn) 1.4 else 0.7) else 0.35
        pace = if (abs(target - pace) < rate * dt) target else pace + sign(target - pace) * rate * dt
        if (horn && !hornWas) hornAt = t
        hornWas = horn
        dist += dt * V_ROAD * (pace + boost)
        boost *= exp(-dt / 1.3)
        if (boost < 0.02) boost = 0.0
        s = dist / V_ROAD
        hour = hourOfDay
        this.weekday = weekday
        this.year = year
        this.month = month
        this.dayOfMonth = dayOfMonth
        cover = weather.cover

        val (sunrise, sunset) = sunTimes(dayOfYear, utcOffsetHours)
        setupSky(hourOfDay, sunrise, sunset)
        drawSkyCached()
        drawStars()
        drawSunAndMoon(hourOfDay, sunrise, sunset, epochMs)
        drawClouds()
        drawSkyEvents()
        hits.clear()
        refreshEgg()
        drawEasterEggsSky()
        drawFarLayer()
        drawFarSpecials()
        drawEasterEggsFar()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(0, midBase, 0.55f)
        drawMidLayer()
        drawMidObjects()
        drawTrain()
        drawVerge()
        drawRoadside()
        drawRoad()
        drawTraffic()
        drawCar()
        drawForeground()
        drawDog()
        drawEasterEggsGround()
        if (weather.fog > 0f || weather.dust > 0f) hazePass(midBase, roadBottom + 10, 0.22f)
        drawWeather()
        drawLightning()
        drawFx()
        if (carSaysDark == true && night > 0.3f) dimAll(0.85f)
        // Forget finished touch effects.
        fx.removeAll { t - it.start > 30 || t < it.start - 1 }
    }

    // =====================================================================
    // Touch
    // =====================================================================

    /** A tap at scene coordinates (x, y). */
    fun tap(x: Float, y: Float) {
        val cx = x.toDouble()
        val cy = y.toDouble()
        // Things that came by: the latest drawn wins, so the front one answers.
        hits.lastOrNull { x >= it.x0 && x <= it.x1 && y >= it.y0 && y <= it.y1 }?.let { h ->
            if (h.kind == FX_TAP_BILLBOARD) onBillboardTap?.invoke()
            addFx(h.kind, cx, cy)
            return
        }
        val top = carBaseTop
        if (x >= carLeft - 2 && x <= carLeft + Sprites.CAR_W + 2 && y >= top - 6 && y <= roadBottom) {
            carTapTimes.add(t)
            carTapTimes.removeAll { t - it > 2.5 }
            if (carTapTimes.size >= 5) {
                carTapTimes.clear()
                addFx(FX_ABDUCT, cx, cy)
            } else {
                addFx(FX_HOP, cx, cy)
            }
            return
        }
        if (dist2(cx, cy, sunX, sunY) < 18 * 18 && night < 0.6f) { addFx(FX_SUN, cx, cy); return }
        if (dist2(cx, cy, moonX, moonY) < 16 * 16 && night > 0.3f) { addFx(FX_MOON, cx, cy); return }
        for (b in cloudBoxes) {
            if (x >= b[0] && x <= b[2] && y >= b[1] && y <= b[3]) { addFx(FX_CLOUD_RAIN, ((b[0] + b[2]) / 2).toDouble(), b[3].toDouble()); return }
        }
        if (y < horizon - 2) {
            addFx(if (night > 0.5f) FX_STAR else FX_BIRDS, cx, cy)
            return
        }
        if (y < midBase) {
            val b = biomeAndEdge(floor(x + s * V_MID), V_MID).first
            if (b == NILE || b == COAST) addFx(FX_SPLASH, cx, cy) else addFx(FX_BIRDS, cx, cy)
            return
        }
        if (y <= roadBottom) { boost = min(8.0, boost + 2.0); return }
        if (y < roadBottom + 40) {
            // Plant a flower where the finger touched; it stays on the verge as we drive on.
            addFx(FX_FLOWER, x + s * V_FORE, min(y.toDouble(), roadBottom + 12.0))
        }
    }

    /** A horizontal swipe on the road: [dx] in scene pixels, negative = towards the left. */
    fun swipe(dx: Float) {
        boost = min(10.0, boost + abs(dx) / 25.0)
        addFx(FX_TURBO, carLeft.toDouble(), carBaseTop.toDouble())
    }

    /** True when (x, y) in scene pixels is on the road band, where swipes mean turbo. */
    fun isRoad(y: Float): Boolean = y >= roadTop - 24 && y <= roadBottom + 14

    private fun addFx(kind: Int, x: Double, y: Double) {
        fx.add(Fx(kind, t, x, y, fxSeed++))
        if (fx.size > 60) fx.removeAt(0)
    }

    private fun dist2(ax: Double, ay: Double, bx: Double, by: Double) = (ax - bx) * (ax - bx) + (ay - by) * (ay - by)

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

    private var canon = 12.0

    private fun setupSky(hr: Double, sr: Double, ss: Double) {
        val ch = canonicalHour(hr, sr, ss)
        canon = ch
        val chf = ch.toFloat()
        var i = 0
        while (i < keys.size - 2 && keys[i + 1].hr <= chf) i++
        val a = keys[i]
        val b = keys[i + 1]
        val f = ((chf - a.hr) / (b.hr - a.hr)).coerceIn(0f, 1f)
        skyTop = mix(a.top, b.top, f)
        skyMid = mix(a.mid, b.mid, f)
        skyHor = mix(a.hor, b.hor, f)
        tint = mix(a.tint, b.tint, f)
        night = a.night + (b.night - a.night) * f
        daylight = 1f - night

        val wth = weather
        if (wth.grey > 0f) {
            val grey = mul(0x767C8A, tint)
            skyTop = mix(skyTop, grey, wth.grey * 0.8f)
            skyMid = mix(skyMid, mul(0x8A909C, tint), wth.grey)
            skyHor = mix(skyHor, mul(0xA2A8B2, tint), wth.grey * 0.85f)
            tint = mix(tint, mul(0xB4B8C4, tint), wth.grey * 0.6f)
        }
        if (wth.dust > 0f) {
            val dust = mul(0xC9A26A, tint)
            skyTop = mix(skyTop, mul(0xB08A5A, tint), 0.5f)
            skyMid = mix(skyMid, dust, 0.6f)
            skyHor = mix(skyHor, mul(0xD8B47C, tint), 0.7f)
            tint = mix(tint, mul(0xE8C890, tint), 0.5f)
        }
        if (wth.fog > 0f) skyHor = mix(skyHor, mul(0xC8CED6, tint), 0.5f)
        hazeCol = if (wth.dust > 0f) mix(skyHor, mul(0xC9A26A, tint), 0.4f) else skyHor
    }

    private fun drawSkyCached() {
        val dark = carSaysDark
        if (abs(canon - skyKeyHour) > 0.01 || skyKeyWeather != weather || skyKeyDark != dark) {
            skyKeyHour = canon
            skyKeyWeather = weather
            skyKeyDark = dark
            // Sixteen bands with ordered dithering between them, the classic 8-bit gradient.
            val bands = 16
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
                for (x in 0 until w) skyBuf[row + x] = if (dith(x, y, frac)) b else a
            }
        }
        System.arraycopy(skyBuf, 0, pixels, 0, skyBuf.size)
    }

    private fun drawStars() {
        if (night < 0.05f) return
        val visible = night * (1f - cover * 0.85f) * (1f - weather.dust * 0.8f) * (1f - weather.fog * 0.6f)
        if (visible < 0.02f) return
        val skyLimit = (horizon * 0.9f).toInt()
        for (i in 0 until 170) {
            val x = (rnd(i, 11) * w).toInt()
            val y = (rnd(i, 12) * rnd(i, 19) * skyLimit * 1.1f).toInt().coerceAtMost(skyLimit)
            var b = 0.3f + rnd(i, 13) * 0.7f
            if (rnd(i, 14) < 0.35f) b *= 0.55f + 0.45f * sin(t * (0.4 + rnd(i, 15)) + i).toFloat()
            val a = visible * b
            val c = if (rnd(i, 16) < 0.3f) 0xCFE0FF else 0xFFF2DA
            blend(x, y, c, a)
            if (b > 0.88f) {
                blend(x - 1, y, c, a * 0.3f); blend(x + 1, y, c, a * 0.3f)
                blend(x, y - 1, c, a * 0.3f); blend(x, y + 1, c, a * 0.3f)
            }
        }
        // A faint Milky Way band, late at night with a clear sky.
        if (night > 0.8f && cover < 0.3f) {
            for (i in 0 until 260) {
                val f = rnd(i, 17)
                val x = (f * w).toInt()
                val y = (horizon * (0.05 + 0.5 * f) + (rnd(i, 18) - 0.5) * 30).toInt()
                blend(x, y, 0xDDE4FF, 0.18f * visible)
            }
        }
    }

    private fun drawSunAndMoon(hr: Double, sr: Double, ss: Double, epochMs: Long) {
        sunX = -100.0; sunY = -100.0; moonX = -100.0; moonY = -100.0
        val hide = (1f - weather.grey * 1.4f).coerceIn(0f, 1f)
        val sunP = (hr - sr) / (ss - sr)
        if (sunP > -0.06 && sunP < 1.06) {
            val sx = w * (0.08 + 0.84 * sunP)
            val alt = sin(PI * sunP.coerceIn(0.0, 1.0))
            val sy = horizon + 5 - alt * horizon * 0.78
            sunX = sx; sunY = sy
            val low = ((1 - alt) * (1 - alt)).toFloat()
            var core = mix(0xFFF5D6, 0xFF9E62, low)
            if (weather.dust > 0f) core = mix(core, 0xFFF0D8, 0.6f)
            val alpha = if (weather.dust > 0f) 0.75f else max(0.15f, hide)
            drawGlowDisc(sx, sy, 10.5, core, alpha, glow = 0.26f * alpha * (1f - cover * 0.5f), glowR = 15.0)
            if (fxActive(FX_SUN, 10.0)) sprite(Sprites.SHADES, sx.roundToInt() - 5, sy.roundToInt() - 3, { 0x15151C })
        }
        var nd = hr - ss
        if (nd < 0) nd += 24.0
        val nightLen = 24.0 - (ss - sr)
        val moonP = nd / nightLen
        if (moonP in -0.04..1.04 && night > 0.2f) {
            val mx = w * (0.88 - 0.76 * moonP)
            val my = horizon + 5 - sin(PI * moonP.coerceIn(0.0, 1.0)) * horizon * 0.7
            moonX = mx; moonY = my
            drawMoon(mx, my, 8.6, moonPhase(epochMs), max(0.2f, hide))
        }
    }

    private fun drawGlowDisc(cx: Double, cy: Double, r: Double, c: Int, alpha: Float, glow: Float, glowR: Double) {
        val rr = (r + glowR).toInt() + 1
        val icx = cx.roundToInt()
        val icy = cy.roundToInt()
        for (dy in -rr..rr) for (dx in -rr..rr) {
            val y = icy + dy
            if (y >= horizon) continue
            val d = sqrt((dx * dx + dy * dy).toDouble())
            if (d <= r) {
                blend(icx + dx, y, if (d > r - 1.2) mix(c, 0xFFFFFF, 0.15f) else c, alpha)
            } else if (d <= r + glowR && glow > 0f) {
                // Stepped glow rings, like an 8-bit sprite halo.
                val k = 1.0 - (d - r) / glowR
                val step = (k * 4).toInt() + 1
                blend(icx + dx, y, c, glow * step / 5f)
            }
        }
    }

    private fun drawMoon(cx: Double, cy: Double, r: Double, phase: Double, alpha: Float) {
        val icx = cx.roundToInt()
        val icy = cy.roundToInt()
        val k = cos(2 * PI * phase)
        val lit = 0xF1EBD6
        val dark = mix(skyTop, lit, 0.14f)
        val rr = r.toInt() + 9
        val maria = intArrayOf(-3, -2, 2, 2, 3, -4, -1, 4, 1, -1)
        for (dy in -rr..rr) for (dx in -rr..rr) {
            val y = icy + dy
            if (y >= horizon) continue
            val d = sqrt((dx * dx + dy * dy).toDouble())
            if (d <= r) {
                val hw = sqrt(max(0.0, r * r - dy * dy))
                val isLit = if (phase < 0.5) dx > k * hw else dx < -k * hw
                var c = if (isLit) lit else dark
                if (isLit) {
                    var m = 0
                    while (m < maria.size) {
                        val ddx = dx - maria[m]
                        val ddy = dy - maria[m + 1]
                        if (ddx * ddx + ddy * ddy <= 3) c = mix(lit, 0xB8B0A0, 0.55f)
                        m += 2
                    }
                }
                blend(icx + dx, y, c, alpha)
            } else if (d <= r + 9) {
                val illum = (1 - k) / 2
                blend(icx + dx, y, lit, (0.1 * illum * (1 - (d - r) / 9) * (1 - cover * 0.7) * alpha).toFloat())
            }
        }
        // A face, when tapped or during the wink easter egg.
        val face = fxActive(FX_MOON, 6.0) || eggActive(EGG_MOON_WINK)
        if (face) {
            val eye = 0x5A5248
            val wink = (t * 2).toInt() % 3 == 0
            put(icx - 3, icy - 2, eye); put(icx - 3, icy - 1, eye)
            if (wink) { put(icx + 2, icy - 1, eye); put(icx + 3, icy - 1, eye) } else { put(icx + 3, icy - 2, eye); put(icx + 3, icy - 1, eye) }
            put(icx - 2, icy + 3, eye); put(icx - 1, icy + 4, eye); put(icx, icy + 4, eye); put(icx + 1, icy + 4, eye); put(icx + 2, icy + 3, eye)
        }
    }

    private fun drawClouds() {
        cloudBoxes.clear()
        val whale = eggActive(EGG_WHALE_CLOUD)
        if (cover < 0.05f && !whale) return
        val v = 0.8 + windKmh * 0.05
        val cell = 104
        val off = t * v + s * 0.4
        val first = floor((off - 80) / cell).toInt()
        val last = floor((off + w + 80) / cell).toInt()
        val stormy = weather.grey
        val lit = mix(mix(mul(0xFFFFFF, tint), skyHor, 0.22f), mul(0x9098A6, tint), stormy * 0.6f)
        val midC = mix(lit, mix(mul(0xC6CCDA, tint), skyMid, 0.4f), 0.5f)
        val shade = mix(mix(mul(0xA8B0C2, tint), skyMid, 0.45f), mul(0x5E6472, tint), stormy * 0.7f)
        for (c in first..last) {
            if (rnd(c, 7) >= cover) continue
            val baseX = c * cell + rnd(c, 8) * 40 - off
            val baseY = horizon * (0.08 + rnd(c, 9) * 0.45)
            val sz = 7 + rnd(c, 10) * 9.0 + cover * 4
            val n = 3 + (rnd(c, 17) * 4).toInt()
            drawCloud(baseX, baseY, sz, n, c, lit, midC, shade)
        }
        if (whale) drawWhaleCloud(lit, shade)
    }

    private fun drawCloud(baseX: Double, baseY: Double, sz: Double, n: Int, seed: Int, lit: Int, midC: Int, shade: Int) {
        val flatY = baseY + sz * 0.45
        val minX = (baseX - sz).toInt()
        val maxX = (baseX + n * sz * 0.85 + sz).toInt()
        val minY = (baseY - sz * 1.7).toInt()
        val px = DoubleArray(n)
        val py = DoubleArray(n)
        val pr = DoubleArray(n)
        for (p in 0 until n) {
            px[p] = baseX + p * sz * 0.85
            pr[p] = sz * (0.7 + 0.5 * rnd(seed * 13 + p, 20))
            py[p] = baseY - (if (p in 1 until n - 1) pr[p] * 0.5 else 0.0)
        }
        for (y in minY..flatY.toInt()) {
            if (y < 0 || y >= horizon) continue
            for (x in minX..maxX) {
                var inside = -1
                for (p in 0 until n) {
                    val dx = x - px[p]
                    val dy = y - py[p]
                    if (dx * dx + dy * dy <= pr[p] * pr[p]) { inside = p; break }
                }
                if (inside < 0) continue
                // Lit from above: top highlight, body, shaded underside.
                val rel = (y - (py[inside] - pr[inside])) / (2 * pr[inside])
                val c = when {
                    y > flatY - 2 -> shade
                    rel < 0.35 -> lit
                    rel < 0.7 -> if (dith(x, y, ((rel - 0.35) / 0.35).toFloat())) midC else lit
                    else -> if (dith(x, y, 0.5f)) shade else midC
                }
                put(x, y, c)
            }
        }
        cloudBoxes.add(intArrayOf(minX, minY, maxX, flatY.toInt()))
    }

    // =====================================================================
    // Sky events: one every minute or so
    // =====================================================================

    private fun drawSkyEvents() {
        val slot = floor(t / SKY_SLOT).toInt()
        if (rnd(slot, 21) > 0.8f) return
        val r = rnd(slot, 22)
        val kind = when {
            night > 0.55f -> when {
                r < 0.34f -> EV_SHOOTING_STAR
                r < 0.55f -> EV_SATELLITE
                r < 0.85f -> EV_PLANE
                else -> EV_METEOR_SHOWER
            }
            night > 0.25f -> if (r < 0.5f) EV_BATS else EV_PLANE
            else -> when {
                r < 0.4f -> EV_BIRDS
                r < 0.65f -> EV_PLANE
                r < 0.82f -> EV_BALLOONS
                r < 0.92f && biomeAt(s) == COAST -> EV_PARAGLIDER
                else -> EV_KITE
            }
        }
        val dur = when (kind) {
            EV_SHOOTING_STAR -> 1.8
            EV_SATELLITE -> 60.0
            EV_PLANE -> 50.0
            EV_BIRDS -> 30.0
            EV_BALLOONS -> 55.0
            EV_BATS -> 14.0
            EV_METEOR_SHOWER -> 12.0
            EV_PARAGLIDER -> 50.0
            else -> 40.0
        }
        val start = slot * SKY_SLOT + rnd(slot, 23) * (SKY_SLOT - dur - 1)
        val e = t - start
        if (e < 0 || e > dur) return
        val p = e / dur
        val r1 = rnd(slot, 24).toDouble()
        val r2 = rnd(slot, 25).toDouble()
        when (kind) {
            EV_SHOOTING_STAR -> shootingStar(w * (0.3 + 0.6 * r1), horizon * (0.06 + 0.3 * r2), e, 1.0)
            EV_SATELLITE -> blend((-4 + (w + 8) * p).roundToInt(), (horizon * (0.08 + 0.25 * r1) + p * 12).roundToInt(), 0xE8EEFF, 0.6f * night)
            EV_PLANE -> drawPlane(p, r1, r2)
            EV_BIRDS -> drawBirds(w + 20 - (w + 80) * p, horizon * (0.3 + 0.3 * r1), e, 7, true)
            EV_BALLOONS -> {
                drawBalloon(w * (0.55 + 0.35 * r1) - p * 50, horizon - 8 - p * horizon * 0.45, (r2 * 3).toInt(), 1.0)
                if (r2 > 0.4) drawBalloon(w * (0.2 + 0.3 * r1) - p * 40, horizon - 2 - p * horizon * 0.3, (r2 * 3).toInt() + 1, 0.7)
            }
            EV_BATS -> for (i in 0 until 4) {
                val bx = w * (0.1 + 0.8 * p) + sin(e * 3 + i * 2) * 10 + i * 8
                val by = horizon * (0.55 + 0.15 * sin(e * 2.3 + i))
                val c = 0x18161E
                val up = ((e * 8 + i).toInt() % 2) == 0
                put(bx.toInt(), by.toInt(), c)
                put(bx.toInt() - 1, by.toInt() + (if (up) -1 else 1), c); put(bx.toInt() + 1, by.toInt() + (if (up) -1 else 1), c)
            }
            EV_METEOR_SHOWER -> for (i in 0 until 6) {
                val se = e - i * 1.7
                if (se in 0.0..1.8) shootingStar(w * (0.3 + 0.6 * rnd(slot * 9 + i, 26)), horizon * (0.05 + 0.3 * rnd(slot * 9 + i, 27)), se, 0.8)
            }
            EV_PARAGLIDER -> drawParaglider(w + 10 - (w + 30) * p, horizon * 0.35 + sin(e * 0.5) * 6 + p * 30)
            EV_KITE -> drawKite(w * (0.6 + 0.2 * r1) + sin(e * 0.7) * 8, horizon * 0.45 + sin(e * 1.1) * 5, e)
        }
    }

    private fun shootingStar(x0: Double, y0: Double, e: Double, strength: Double) {
        val travel = min(e, 1.2) * 110
        val fade = if (e < 1.2) 1.0 else 1 - (e - 1.2) / 0.6
        for (i in 0 until 18) {
            val d = travel - i * 1.5
            if (d < 0) break
            blend((x0 - d).roundToInt(), (y0 + d * 0.42).roundToInt(), 0xFFF6E0, (strength * fade * (1 - i / 18.0) * 0.95).toFloat())
        }
    }

    private fun drawPlane(p: Double, r1: Double, r2: Double) {
        val ltr = r2 < 0.5
        val x = if (ltr) -12 + (w + 24) * p else w + 12 - (w + 24) * p
        val y = (horizon * (0.07 + 0.18 * r1) - p * 6).roundToInt()
        val ix = x.roundToInt()
        val dir = if (ltr) 1 else -1
        if (night > 0.45f) {
            val ph = t % 1.6
            if (ph < 0.2) put(ix, y, 0xFF5050)
            if (ph in 0.8..0.9) put(ix + dir * 3, y, 0xFFFFFF)
            blend(ix + dir, y, 0xC8D0E0, 0.35f)
        } else {
            val body = mix(mul(0xE8ECF2, tint), skyMid, 0.2f)
            for (i in -4..4) put(ix + i * dir, y, body)
            put(ix - 4 * dir, y - 1, body); put(ix - 4 * dir, y - 2, body)
            put(ix, y + 1, body); put(ix - dir, y + 1, body); put(ix + dir, y - 1, body)
            for (i in 5..70) blend(ix - i * dir, y, 0xFFFFFF, (0.32 * (1 - i / 70.0) * (1 - cover)).toFloat())
        }
    }

    private fun drawBirds(cx: Double, cy: Double, e: Double, n: Int, vee: Boolean) {
        val c = mix(0x2A2A3A, skyMid, 0.3f)
        for (i in 0 until n) {
            val row = (i + 1) / 2
            val side = if (i % 2 == 0) 1 else -1
            val ox = if (vee) row * 7 else i * 9
            val oy = if (vee) row * 4 * side else ((i * 7) % 5) - 2
            val x = (cx + ox).roundToInt()
            val y = (cy + oy + sin(e * 0.8 + i) * 1.5).roundToInt()
            val up = ((e * 2.6 + i * 0.7).toInt() % 2) == 0
            put(x, y, c)
            if (up) { put(x - 1, y - 1, c); put(x - 2, y - 2, c); put(x + 1, y - 1, c); put(x + 2, y - 2, c) }
            else { put(x - 1, y, c); put(x - 2, y + 1, c); put(x + 1, y, c); put(x + 2, y + 1, c) }
        }
    }

    private fun drawBalloon(x: Double, y: Double, style: Int, scale: Double) {
        val stripes = intArrayOf(0xD9604F, 0xF0C46A, 0x5BA8A0, 0x8A6AB8)
        val ix = x.roundToInt()
        val iy = y.roundToInt()
        val rr = 7.0 * scale
        for (dy in -rr.toInt()..(rr * 1.2).toInt()) {
            val hw = if (dy < 0) sqrt(max(0.0, rr * rr - dy * dy)) else rr * (1 - dy / (rr * 1.25))
            for (dx in -hw.toInt()..hw.toInt()) {
                var c = mul(stripes[(abs(dx) / 3 + style) % 4], tint)
                if (dx > hw * 0.4) c = mix(c, 0x000000, 0.2f)
                if (dx < -hw * 0.5 && dy < 0) c = mix(c, 0xFFFFFF, 0.15f)
                put(ix + dx, iy + dy, mix(c, skyHor, 0.15f))
            }
        }
        val by = iy + (rr * 1.2).toInt() + 3
        val rope = mix(0x3A3030, skyHor, 0.3f)
        put(ix - 2, by - 2, rope); put(ix + 2, by - 2, rope); put(ix - 2, by - 1, rope); put(ix + 2, by - 1, rope)
        rect(ix - 2, by, ix + 2, by + 2, mul(0x8A5A3A, tint))
    }

    private fun drawParaglider(x: Double, y: Double) {
        val ix = x.roundToInt()
        val iy = y.roundToInt()
        val wing = mul(0xE8604A, tint)
        for (dx in -7..7) put(ix + dx, iy - (if (abs(dx) > 5) 0 else 1), wing)
        for (dx in -5..5) put(ix + dx, iy - 2, mix(wing, 0xFFFFFF, 0.2f))
        line(ix - 6, iy, ix, iy + 8, mix(0x404040, skyHor, 0.4f))
        line(ix + 6, iy, ix, iy + 8, mix(0x404040, skyHor, 0.4f))
        rect(ix - 1, iy + 8, ix, iy + 11, mul(0x30406A, tint))
    }

    private fun drawKite(x: Double, y: Double, e: Double) {
        val ix = x.roundToInt()
        val iy = y.roundToInt()
        val a = mul(0xE04A5A, tint)
        val b = mul(0xF0D060, tint)
        for (dy in -5..5) {
            val hw = 4 - abs(dy) * 4 / 5
            for (dx in -hw..hw) put(ix + dx, iy + dy, if ((dx >= 0) == (dy >= 0)) a else b)
        }
        // The string goes down to someone on the verge, off to the right.
        val sc = mix(0xF0F0F0, skyHor, 0.5f)
        for (i in 0..40) {
            val f = i / 40.0
            blend((ix + f * 30).roundToInt(), (iy + 5 + f * (midBase - iy - 5) + sin(f * 3 + e) * 2).roundToInt(), sc, 0.5f)
        }
        for (i in 1..4) put(ix + (sin(e * 3 + i) * 2).roundToInt(), iy + 5 + i * 2, if (i % 2 == 0) a else b)
    }

    // =====================================================================
    // Landscape
    // =====================================================================

    private fun biomeAt(time: Double): Int = if (landscapeOverride >= 0) landscapeOverride else biomeOfSegment(floor(time / SEGMENT_S).toLong())

    /** Which landscape is under the car right now, for the view. */
    fun currentLandscape(): Int = biomeAt(s)

    private fun biomeOfSegment(seg: Long): Int {
        // Each run of five segments visits every landscape once, in a shuffled order.
        val cycle = Math.floorDiv(seg, 5L)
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
     * scroll time wx / v. Returns the biome there and how far (in pixels) it is from the
     * nearest change of landscape, so shapes can flatten out at the seams.
     */
    private fun biomeAndEdge(wx: Double, v: Double): Pair<Int, Double> {
        if (landscapeOverride >= 0) return landscapeOverride to 1e9
        val time = wx / v
        val seg = floor(time / SEGMENT_S)
        val into = (time - seg * SEGMENT_S) * v
        val left = (SEGMENT_S - (time - seg * SEGMENT_S)) * v
        return biomeOfSegment(seg.toLong()) to min(into, left)
    }

    private fun shade(base: Int, haze: Float): Int = mix(mul(base, tint), hazeCol, haze)

    private val snowy get() = weather.snow

    private fun farHeight(biome: Int, wx: Double): Double = when (biome) {
        DESERT -> 8 + 6 * sin(wx * 0.016) + 4 * sin(wx * 0.039 + 1.3)
        NILE -> 6 + 3 * sin(wx * 0.011) + 2.4 * sin(wx * 0.027 + 2)
        HILLS -> {
            val tri = 1 - 4 * abs(((wx / 104 + 0.3) % 1.0) - 0.5)
            18 + 26 * tri.coerceAtLeast(0.0) * (0.65 + 0.35 * sin(wx * 0.0065)) + 4 * sin(wx * 0.055)
        }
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
                HILLS -> {
                    col = 0x6D7C9E
                    val slope = farHeight(HILLS, wx + 1) - farHeight(HILLS, wx)
                    face = if ((slope < 0) == lightFromRight) 1 else -1
                }
            }
            var base = shade(col, haze)
            if (biome == HILLS && face == 1 && night < 0.6f) base = mix(base, shade(0xFFF0D8, haze), 0.12f)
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
                if (biome == CITY && y > yTop && night > 0.35f && x % 3 == 0 && (y - yTop) % 4 == 2 && y < horizon) {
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

    private val prayerNow get() = !prayerAge.isNaN() && prayerAge in 0.0..PRAYER_SECONDS

    /**
     * The call to prayer: the minaret's balcony lamps glow green and soft rings spread from
     * it, fading out over the first minutes.
     */
    private fun adhan(x: Int, y: Int, seed: Int) {
        val fade = (1 - prayerAge / PRAYER_SECONDS).toFloat().coerceIn(0f, 1f)
        val glow = 0x9CF0B0
        for (dx in -1..1) put(x + dx, y, mix(get(x + dx, y), glow, 0.85f * fade))
        for (dy in -2..2) for (dx in -3..3) if (dx * dx + dy * dy <= 9) blend(x + dx, y + dy, glow, 0.15f * fade)
        for (k in 0..1) {
            val r = ((t * 6 + k * 7 + seed) % 14) + 3
            val a = 0.35f * fade * (1f - (r / 17f).toFloat())
            for (j in -4..4) {
                val th = j * 0.16
                val px = (sin(th) * r).roundToInt()
                val py = -(cos(th) * r * 0.6).roundToInt()
                blend(x + px, y + py, 0xFFFFFF, a)
            }
        }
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
                NILE, COAST -> {
                    val water = mix(shade(if (biome == NILE) 0x3E7D93 else 0x2D6C96, 0.1f), skyHor, 0.22f + weather.grey * 0.2f)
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
                    if (biome == NILE) {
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
            if (prayerNow && biome != CITY) {
                val band = when (biome) { NILE -> 0.66f; COAST -> 0.5f; HILLS -> 0.3f; else -> 0.16f }
                if (r in band..band + 0.12f) drawVillageMosque(sx, if (biome == NILE || biome == COAST) horizon - 1 else midBase - 4)
            }
            when (biome) {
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

    private fun drawPalm(x: Int, baseY: Int, hgt: Int, haze: Float, seed: Int, scale: Double) {
        val trunk = shade(0x6E5038, haze)
        val trunkLit = shade(0x8A6A48, haze)
        val leaf = shade(0x3F7A3A, haze)
        val leafLit = shade(0x5E9A48, haze)
        val lean = if (rnd(seed, 60) < 0.5f) -1 else 1
        var tx = x
        for (k in 0 until hgt) {
            if (k == hgt / 2 || k == hgt * 3 / 4 || k == hgt * 7 / 8) tx += lean
            put(tx, baseY - k, if (k % 3 == 0) trunkLit else trunk)
            if (hgt > 20) put(tx + 1, baseY - k, trunk)
        }
        val ty = baseY - hgt
        // Fronds: arcs drooping out, swaying a little with the wind.
        val sway = sin(t * (0.6 + windKmh * 0.03) + seed) * (0.6 + windKmh * 0.02)
        val len = (7 * scale + hgt * 0.15).toInt()
        for (f in 0 until 7) {
            val ang = -PI / 2 + (f - 3) * 0.55 + sway * 0.15
            var fx = tx.toDouble()
            var fy = ty.toDouble()
            for (k in 0 until len) {
                fx += cos(ang)
                fy += sin(ang) + k * 0.16
                put(fx.roundToInt(), fy.roundToInt(), if (f < 3 && night < 0.6f) leafLit else leaf)
            }
        }
        put(tx, ty, shade(0x5A3E28, haze))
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
            if (biome == HILLS || biome == NILE) {
                if (rnd(wx.toInt(), 71) < 0.18f) put(x, midBase - 1, base)
                if (rnd(wx.toInt(), 72) < 0.08f) { put(x, midBase - 1, base); put(x, midBase - 2, base) }
            }
        }
    }

    private val ramadan: Boolean
        get() {
            // Approximate first days of Ramadan (Egypt), with the month lasting 30 days.
            val starts = mapOf(2027 to (2 to 8), 2028 to (1 to 28), 2029 to (1 to 16), 2030 to (1 to 6))
            val st = starts[year] ?: return false
            val dayIdx = (month - 1) * 31 + dayOfMonth
            val startIdx = (st.first - 1) * 31 + st.second
            return dayIdx in startIdx until startIdx + 30
        }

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
                    c % 5 == 1 -> drawSign(sx, roadTop, c, biome)
                }
                HILLS -> {
                    if (r < 0.35f) drawTree(sx, roadTop, c)
                    else if (r < 0.6f) drawShrub(sx, roadTop, c, 0x3E6E36)
                    drawFencePost(sx + 22, roadTop)
                }
            }
            if (c % 9 == 4 && biome != COAST && edge > 60) drawSign(sx + 20, roadTop, c, biome)
            else if (c % 7 == 3 && musicPlaying && albumArt != null && biome != NILE && edge > 60) drawBillboard(sx + 14, roadTop)
            drawCritter(c, sx, biome, edge)
        }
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
                sprite(frame, x, y - frame.size + 1, { ch -> if (ch == 'E') (if (night > 0.5f) 0xC8F070 else 0x2A2A20) else fur })
                if (sin(t * 3 + c) > 0.3) put(x + 10, y - 5, fur)
            }
            kind == 1 -> { // someone waving as we pass
                val near = abs(x - (carLeft + 30)) < 70
                val frame = if (near && (t * 4).toInt() % 2 == 0) Sprites.PERSON_WAVE else Sprites.PERSON
                sprite(frame, x, y - frame.size + 1, person)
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
        val leaf = shade(0x3A6E3A, 0.05f)
        val leafLit = shade(0x5A8E48, 0.05f)
        val leafDark = shade(0x2A5430, 0.05f)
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
    )

    private fun drawSign(x: Int, baseY: Int, seed: Int, biome: Int) {
        val post = shade(0x8A8E96, 0.05f)
        val plate = shade(0x2E7A52, 0.05f)
        val places = places[biome.coerceIn(0, 4)]
        val text = places[(rnd(seed, 85) * places.size).toInt() % places.size] + " " + (10 + (rnd(seed, 86) * 290).toInt())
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
    // Road, traffic, our car
    // =====================================================================

    private fun drawRoad() {
        val off = s * V_ROAD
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
        if (rnd(slot, 150) > 0.75f) return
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

    private fun drawCar() {
        val music = musicPlaying
        // Bobbing: a gentle beat when music plays, a rare bump otherwise.
        var bob = if (music) (if (sin(t * PI * 2 * 1.9) > 0.2) -1 else 0) else if (rnd(floor(t * 3).toInt(), 95) < 0.03f) -1 else 0
        val hop = latestFx(FX_HOP)
        var lift = 0.0
        if (hop != null && t - hop.start < 0.6) lift = sin(PI * (t - hop.start) / 0.6) * 9
        val abduct = latestFx(FX_ABDUCT)
        var abductE = -1.0
        if (abduct != null && t - abduct.start < 10) {
            abductE = t - abduct.start
            lift = when {
                abductE < 2.5 -> 0.0
                abductE < 5.0 -> (abductE - 2.5) / 2.5 * 22
                abductE < 6.5 -> 22 + sin((abductE - 5) * 6) * 1.5
                abductE < 8.0 -> 22 * (1 - (abductE - 6.5) / 1.5)
                else -> 0.0
            }
        }
        if (lift > 0) bob = 0
        val top = carBaseTop + bob - lift.roundToInt()
        val left = carLeft
        val wheelBottom = roadBottom - 3

        // Shadow on the road, shrinking when the car is lifted.
        val shadowW = (32 - lift * 0.6).toInt().coerceAtLeast(10)
        for (dx in -shadowW..shadowW) blend(left + 33 + dx, wheelBottom + 1, 0x000000, 0.35f)

        // Headlights at night, and a flash when tapped.
        val flash = hop != null && t - hop.start < 0.8 && ((t - hop.start) * 6).toInt() % 2 == 0
        val beamsOn = lowBeam ?: (night > 0.35f || weather.fog > 0f)
        if (beamsOn || highBeam || flash) {
            val hy = top + Sprites.CAR_HEAD_Y + 1
            val dark = max(max(night, weather.fog * 0.6f), if (lowBeam == true) 0.35f else 0f)
            val strength = when {
                flash -> 0.55f
                highBeam -> 0.45f * max(dark, 0.5f)
                else -> 0.3f * dark
            }
            val reach = if (highBeam) 130 else 80
            for (dx in 1..reach) {
                val yA = hy - dx / (if (highBeam) 9 else 14)
                val yB = min(roadBottom - 1, hy + 1 + dx / 5)
                for (y in yA..yB) blend(left + Sprites.CAR_HEAD_X + dx, y, 0xFFE4A6, strength * (1f - dx / (reach + 1f)))
            }
            if (fogLights) for (dx in 1..40) for (y in wheelBottom - 3..wheelBottom) blend(left + Sprites.CAR_HEAD_X + dx, y, 0xFFF0C0, 0.18f * (1f - dx / 41f))
            if (weather.wet) for (dx in 4..60 step 2) blend(left + Sprites.CAR_HEAD_X + dx, wheelBottom - 1, 0xFFE4A6, 0.25f * night)
        }

        val carLight = mix(tint, 0xFFFFFF, 0.5f) // the hero stays readable at night
        val glass = mix(mix(skyHor, 0x1B2238, 0.6f), 0x0E1220, night * 0.4f)
        val glassHi = mix(glass, 0xFFFFFF, 0.28f)
        val head = if (beamsOn || highBeam || flash) 0xFFF6D8 else mul(0xF4F0E0, carLight)
        val tail = when {
            brakeOn -> 0xFF2020
            beamsOn -> 0xFF3A3A
            else -> mul(0xC83030, carLight)
        }
        val pal = { ch: Char ->
            when (ch) {
                'K' -> 0x1A1A24
                'X' -> mul(0xB8BCC6, carLight)
                'R' -> mul(0x24262E, carLight)
                'G' -> glass
                'g' -> glassHi
                'W' -> mul(0xF4F4F0, carLight)
                'w' -> mul(0xE2E4E4, carLight)
                's' -> mul(0xC6CACE, carLight)
                'C' -> mul(0x3A3C44, carLight)
                'T' -> tail
                't' -> mix(tail, 0x000000, 0.4f)
                'L' -> head
                'l' -> mix(head, 0xC8C8C0, 0.3f)
                'D' -> mul(0xC8CCD2, carLight)
                'H' -> mul(0x9A9EA6, carLight)
                else -> 0
            }
        }
        if (abductE in 2.0..8.0) {
            // The UFO's beam around the car.
            for (y in 0 until top + 24) {
                val spread = 6 + (y - (top - 30)).coerceAtLeast(0) / 2
                for (dx in -spread..spread) if (dith(left + 33 + dx, y, 0.5f) && y > top - 34) blend(left + 33 + dx, y, 0xB8FFD0, 0.12f)
            }
        }
        sprite(Sprites.CAR, left, top, pal)
        if (snowy) for (dx in 18..47) put(left + dx, top - 1, 0xF4F7FF)
        if (beamsOn) {
            blend(left + 4, top + 7, 0xFF3A3A, 0.45f)
            blend(left + 3, top + 7, 0xFF3A3A, 0.2f)
        }
        drawCarSignals(left, top, wheelBottom)
        // Wheels that really turn.
        val ang = -(s * V_ROAD) / Sprites.CAR_WHEEL_R
        for (wx in Sprites.CAR_WHEELS) drawWheel(left + wx, top + Sprites.CAR_WHEEL_Y, ang, carLight)

        // Breath from the exhaust on cold days.
        if (!outsideTempC.isNaN() && outsideTempC < 14f) {
            for (k in 0 until 4) {
                val ph = ((t * 0.5 + k / 4.0) % 1.0)
                blend(left + 2 - (ph * 18).toInt(), wheelBottom - 4 - (ph * 6).toInt(), 0xE8ECF2, (0.35 * (1 - ph)).toFloat())
                blend(left + 1 - (ph * 18).toInt(), wheelBottom - 4 - (ph * 6).toInt(), 0xE8ECF2, (0.2 * (1 - ph)).toFloat())
            }
        }
        // Music: notes drifting out of the driver's window.
        if (music) {
            val period = 0.7
            val base = floor(t / period).toInt()
            val colors = intArrayOf(0xFFD27A, 0x9FE0FF, 0xFFA0C0, 0xB8F0A0)
            for (k in 0 until 5) {
                val i = base - k
                val age = t - i * period
                if (age < 0 || age > 3.2) continue
                val nx = left + Sprites.CAR_WINDOW_X - (age * 9).toInt() + (sin(age * 3 + i) * 3).toInt()
                val ny = top - 4 - (age * 10).toInt()
                sprite(Sprites.NOTE, nx, ny, { colors[Math.floorMod(i, 4)] }, alpha = (1 - age / 3.2).toFloat() * 0.85f)
            }
        }
        if (hop != null && t - hop.start < 1.4) bubble(left + 40, top - 10, "BEEP!")
        else if (t - hornAt < 1.4) {
            bubble(left + 52, top - 10, "BEEP!")
            // Sound rings from the front of the car.
            val e = t - hornAt
            for (k in 0..2) {
                val r = ((e * 22 + k * 6) % 18).toInt() + 2
                for (a in -3..3) blend(left + Sprites.CAR_W + r, top + 9 + a * r / 6, 0xFFFFFF, 0.5f * (1f - r / 20f))
            }
        }
        if (abductE in 0.0..10.0) drawAbductor(left + 33, top, abductE)
    }

    /** Brake and reverse lights, indicators, wipers and open windows, as the real car reports them. */
    private fun drawCarSignals(left: Int, top: Int, wheelBottom: Int) {
        // Brake lights: bright, with a soft red glow, and a reflection on a wet or dark road.
        if (brakeOn) {
            for (dy in -3..3) for (dx in -5..2) {
                val d = sqrt((dx * dx + dy * dy).toDouble())
                if (d < 5) blend(left + 7 + dx, top + 7 + dy, 0xFF2A2A, (0.3 * (1 - d / 5)).toFloat())
            }
            if (night > 0.35f || weather.wet) for (dx in -12..4) blend(left + 6 + dx, wheelBottom + 1, 0xFF3030, 0.25f * (1f - abs(dx + 4) / 17f))
        }
        if (reverseOn) {
            put(left + 7, top + 8, 0xFFFFF2); put(left + 8, top + 8, 0xF2F2E8)
            for (dx in 1..16) for (y in wheelBottom - 3..wheelBottom) blend(left + 6 - dx, y, 0xFFFFF0, 0.15f * (1f - dx / 17f))
        }
        // Indicators. The near side is ours; the far side's lamps show as a dimmer glow.
        val amber = 0xFFA21C
        if (turnLeft) {
            put(left + 63, top + 8, amber); put(left + 64, top + 8, amber)
            put(left + 6, top + 9, amber); put(left + 7, top + 9, amber)
            blend(left + 65, top + 8, amber, 0.5f); blend(left + 5, top + 9, amber, 0.5f)
        }
        if (turnRight) {
            blend(left + 62, top + 7, amber, 0.55f); blend(left + 63, top + 7, amber, 0.35f)
            blend(left + 7, top + 6, amber, 0.55f); blend(left + 8, top + 6, amber, 0.35f)
        }
        // Windows: the glass slides down and shows the cabin, and the driver.
        val cabin = mix(0x262A36, tint, 0.15f)
        fun lower(x0: Int, x1: Int, f: Float) {
            val rows = (f * 4 + 0.3f).toInt().coerceIn(0, 4)
            for (r in 0 until rows) {
                val y = top + 2 + r
                for (x in x0..x1) {
                    if (Sprites.CAR[2 + r].getOrNull(x).let { it == 'G' || it == 'g' }) put(left + x, y, cabin)
                }
            }
            if (rows in 1..3) for (x in x0..x1) {
                if (Sprites.CAR[2 + rows].getOrNull(x).let { it == 'G' || it == 'g' }) put(left + x, top + 2 + rows, mix(cabin, 0xFFFFFF, 0.35f))
            }
        }
        if (windowRear > 0.05f) lower(16, 33, windowRear)
        if (windowFront > 0.05f) {
            lower(36, 53, windowFront)
            // The driver: hair, face and, with the window right down, an elbow on the door.
            val skin = mul(0xC89068, mix(tint, 0xFFFFFF, 0.5f))
            val hair = 0x2A2020
            val shown = (windowFront * 4 + 0.3f).toInt()
            for (r in 0 until min(shown, 4)) {
                val y = top + 2 + r
                when (r) {
                    0 -> { put(left + 41, y, hair); put(left + 42, y, hair); put(left + 43, y, hair) }
                    1 -> { put(left + 41, y, hair); put(left + 42, y, skin); put(left + 43, y, skin); put(left + 44, y, skin) }
                    2 -> { put(left + 42, y, skin); put(left + 43, y, skin); put(left + 44, y, skin) }
                    else -> { put(left + 41, y, 0x3A5A8A); put(left + 42, y, 0x3A5A8A); put(left + 43, y, skin) }
                }
            }
            if (windowFront > 0.8f) {
                for (x in 44..48) put(left + x, top + 6, if (x < 47) 0x3A5A8A else skin)
                put(left + 47, top + 5, skin)
            }
        }
        // Wipers sweep the windscreen; in the rain the drops come back between sweeps.
        if (wipers > 0) {
            val period = if (wipers >= 2) 0.7 else 1.4
            val ph = (t % period) / period
            if (ph < 0.08) lastWipe = t
            val a = (1 - cos(ph * 2 * PI)) / 2
            val ex = (46 + a * 4).roundToInt()
            val ey = (5 - a * 3).roundToInt()
            line(left + 53, top + 5, left + ex, top + ey, 0x14141A)
        }
        if (weather.wet) {
            val since = if (wipers > 0) t - lastWipe else 99.0
            val n = (min(since * 5, 12.0) * weather.rain).toInt()
            for (k in 0 until n) {
                val x = 36 + (rnd(k, 97 + floor(lastWipe).toInt()) * 18).toInt()
                val r = 2 + (rnd(k, 98) * 3).toInt()
                if (Sprites.CAR[r].getOrNull(x).let { it == 'G' || it == 'g' } && windowFront < 0.3f) blend(left + x, top + r, 0xDDE8FF, 0.5f)
            }
        }
    }

    private fun drawWheel(cx: Int, cy: Int, ang: Double, light: Int) {
        val r = Sprites.CAR_WHEEL_R
        val tire = 0x1E1E26
        val rim = mul(0xBCC0C8, light)
        val rimDark = mul(0x7A7E88, light)
        val hub = mul(0x4A4C56, light)
        val ri = r.toInt() + 1
        for (dy in -ri..ri) for (dx in -ri..ri) {
            val d = sqrt((dx * dx + dy * dy).toDouble())
            if (d > r) continue
            var c = tire
            if (d <= 4.4) {
                c = if (d > 3.4) rimDark else rim
                if (d < 3.4 && d > 1.4) {
                    // Five two-tone spokes.
                    val a = kotlin.math.atan2(dy.toDouble(), dx.toDouble()) - ang
                    if (cos(5 * a) < 0.1) c = hub
                }
                if (d <= 1.4) c = hub
            }
            put(cx + dx, cy + dy, c)
        }
    }

    private fun drawAbductor(cx: Int, carTop: Int, e: Double) {
        val hoverY = carTop - 36
        val y = when {
            e < 2.0 -> -10 + (hoverY + 10) * (e / 2.0)
            e < 8.5 -> hoverY.toDouble()
            else -> hoverY - (e - 8.5) * (e - 8.5) * 60
        }
        val x = cx + (if (e < 2) (2 - e) * 40 else 0.0) + (if (e > 8.5) (e - 8.5) * 60 else 0.0)
        val blink = (t * 6).toInt() % 2 == 0
        sprite(Sprites.SAUCER, x.roundToInt() - 7, y.roundToInt(), { ch ->
            when (ch) { 'G' -> 0x9FE8C8; 'K' -> 0x8A93A8; 'Y' -> if (blink) 0xFFE070 else 0xFF8060; else -> 0 }
        })
        if (e in 6.0..8.0) bubble(x.roundToInt() + 6, y.roundToInt() - 6, "OOPS")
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
        if (biome == CITY) for (x in 0 until w) put(x, roadBottom, shade(0x9A9AA4, 0.03f))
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
        val tuft = mix(shade(if (biome == DESERT || biome == COAST) 0x8A7A42 else 0x5A8A3E, 0.02f), 0x000000, 0.1f)
        val flowers = intArrayOf(0xE8C060, 0xE88A9A, 0xF0F0F0, 0xB090E0)
        for (x in 0 until w) {
            val wx = floor(x + off).toInt()
            val r = rnd(wx, 97)
            if (r < 0.06f) {
                val y = roadBottom + 2 + (rnd(wx, 99) * 10).toInt()
                val hh = 2 + (rnd(wx, 100) * 3).toInt()
                for (k in 0 until hh) put(x + (if (k == hh - 1 && r < 0.03f) 1 else 0), y - k, tuft)
                if (r < 0.01f && biome != DESERT && biome != CITY) put(x, y - hh, shade(flowers[(rnd(wx, 98) * 4).toInt() % 4], 0.03f))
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

    private fun updateEgg() {
        eggKind = -1
        if (forceEgg >= 0) { eggKind = forceEgg; eggStart = t - forceEggAge; return }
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

    private fun drawWhaleCloud(lit: Int, shade: Int) {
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

    // =====================================================================
    // Weather overlays
    // =====================================================================

    private fun hazePass(y0: Int, y1: Int, strength: Float) {
        val fogC = if (weather.dust > 0f) mul(0xC9A26A, tint) else mul(0xC8CED6, tint)
        val amount = max(weather.fog, weather.dust) * strength
        for (y in max(0, y0) until min(h, y1)) {
            val near = 1f - abs(y - horizon) / (horizon * 0.45f)
            val rowA = amount * near.coerceIn(0.2f, 1f)
            if (rowA <= 0.01f) continue
            for (x in 0 until w) {
                val band = 0.12f * sin(x * 0.025 + t * 0.15 + y * 0.18).toFloat()
                blend(x, y, fogC, (rowA + band * amount).coerceIn(0f, 0.9f))
            }
        }
    }

    private fun drawWeather() {
        val wth = weather
        val slant = 0.18 + windKmh * 0.012
        if (wth.rain > 0f) {
            val c = mix(0xB6C4D8, skyHor, 0.25f)
            val n = (wth.rain * 220).toInt()
            for (i in 0 until n) {
                val speed = 150 + rnd(i, 100) * 60
                val len = 4 + (wth.rain * 5).toInt()
                val y0 = ((rnd(i, 101) * roadBottom + t * speed) % (roadBottom + 10)) - 6
                val x0 = (rnd(i, 102) * (w + 60) - y0 * slant).roundToInt()
                for (k in 0 until len) blend(x0 + (k * slant).toInt(), y0.toInt() - k, c, 0.28f)
            }
        }
        // Rain falling from a cloud that was tapped.
        for (f in fx) {
            if (f.kind != FX_CLOUD_RAIN || t - f.start > 5) continue
            val c = mix(0xB6C4D8, skyHor, 0.2f)
            for (i in 0 until 40) {
                val y = f.y + ((rnd(i, f.seed) * 200 + (t - f.start) * 120) % 200)
                val x = f.x - 18 + rnd(i, f.seed + 1) * 36 - (y - f.y) * 0.2
                if (y < roadBottom) for (k in 0 until 4) blend(x.roundToInt(), y.toInt() - k, c, 0.35f)
            }
        }
        if (wth.snow) {
            for (i in 0 until 170) {
                val big = i % 4 == 0
                val y = ((rnd(i, 103) * (roadBottom + 10) + t * (10 + rnd(i, 104) * 12)) % (roadBottom + 10)).toInt()
                val x = Math.floorMod((rnd(i, 105) * w + sin(t * 0.6 + i) * 3 - t * (2 + windKmh * 0.2)).toInt(), w)
                blend(x, y, 0xF4F7FF, if (big) 0.9f else 0.6f)
                if (big) { blend(x + 1, y, 0xF4F7FF, 0.6f); blend(x, y + 1, 0xF4F7FF, 0.6f) }
            }
        }
        if (wth.dust > 0f) {
            val c = mul(0xE8C890, tint)
            for (i in 0 until 120) {
                val speed = 50 + rnd(i, 106) * 70 + windKmh
                val x = Math.floorMod((rnd(i, 107) * (w + 40) - t * speed).toInt(), w + 40) - 20
                val y = (rnd(i, 108) * roadBottom + sin(t + i) * 3).toInt()
                for (k in 0 until 3 + i % 4) blend(x + k, y, c, 0.22f)
            }
        }
    }

    private fun drawLightning() {
        if (!weather.lightning) return
        val slot = floor(t / 9.0).toInt()
        if (rnd(slot, 300) > 0.4f) return
        val start = slot * 9.0 + rnd(slot, 301) * 7
        val e = t - start
        if (e < 0 || e > 0.35) return
        val flash = e < 0.08 || e in 0.16..0.22
        if (!flash) return
        for (y in 0 until horizon) for (x in 0 until w) if (dith(x, y, 0.5f)) blend(x, y, 0xE8EEFF, 0.22f)
        // A jagged bolt, far away.
        var x = (w * (0.15 + 0.7 * rnd(slot, 302))).toInt()
        var y = (horizon * 0.15).toInt()
        var k = 0
        while (y < horizon - 4) {
            val nx = x + ((rnd(slot * 31 + k, 303) - 0.5f) * 8).toInt()
            val ny = y + 3 + (rnd(slot * 31 + k, 304) * 5).toInt()
            line(x, y, nx, ny, 0xF4F6FF, 0.9f)
            x = nx; y = ny; k++
        }
    }

    // =====================================================================
    // Touch effects and bubbles
    // =====================================================================

    private fun fxActive(kind: Int, secs: Double): Boolean = fx.any { it.kind == kind && t - it.start in 0.0..secs }

    private fun latestFx(kind: Int): Fx? = fx.lastOrNull { it.kind == kind }

    private fun drawFx() {
        for (f in fx) {
            val e = t - f.start
            when (f.kind) {
                FX_STAR -> if (e < 2.0) shootingStar(f.x, f.y, e, 1.0)
                FX_BIRDS -> if (e < 6) drawBirds(f.x + e * 30, f.y - e * 14, e, 3, false)
                FX_SPLASH -> if (e < 1.6) {
                    val jump = sin(PI * (e / 1.2).coerceAtMost(1.0)) * 14
                    if (e < 1.2) sprite(Sprites.FISH, f.x.roundToInt() - 3 + (e * 6).toInt(), (midBase - 3 - jump).roundToInt(), { ch -> if (ch == 'E') 0x101010 else 0xE88A50 }, flip = false)
                    val ring = (e * 6).toInt()
                    for (dx in -ring..ring) if (abs(dx) >= ring - 1) blend(f.x.roundToInt() + dx, midBase - 2, 0xFFFFFF, (0.6 * (1 - e / 1.6)).toFloat())
                }
                FX_TURBO -> if (e < 2.5 && boost > 0.5) {
                    // Speed lines behind the car.
                    for (i in 0 until 8) {
                        val ly = carBaseTop + 3 + i * 2
                        val len = (10 + rnd(i, f.seed) * 20 * boost / 4).toInt()
                        val lx = carLeft - 4 - (rnd(i + 9, f.seed + (t * 10).toInt()) * 10).toInt()
                        for (k in 0 until len) blend(lx - k, ly, 0xFFFFFF, 0.35f * (1f - k / len.toFloat()))
                    }
                }
            }
        }
    }

    private fun bubble(x: Int, y: Int, text: String) {
        val tw = TinyFont.width(text)
        val x0 = x - tw / 2 - 2
        rect(x0, y - 1, x0 + tw + 3, y + 5, 0xF6F4EE)
        rect(x0 + 1, y - 2, x0 + tw + 2, y - 2, 0xF6F4EE)
        rect(x0 + 1, y + 6, x0 + tw + 2, y + 6, 0xF6F4EE)
        put(x0 + 3, y + 7, 0xF6F4EE); put(x0 + 2, y + 8, 0xF6F4EE)
        TinyFont.draw(this, text, x0 + 2, y, 0x22202A)
    }

    private fun dimAll(f: Float) {
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = ((c shr 16 and 0xFF) * f).toInt()
            val g = ((c shr 8 and 0xFF) * f).toInt()
            val b = ((c and 0xFF) * f).toInt()
            pixels[i] = OPAQUE or (r shl 16) or (g shl 8) or b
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

    companion object {
        const val SEGMENT_S = 1200.0       // a new landscape every 20 minutes of driving
        const val SKY_SLOT = 55.0          // at most one sky event per slot
        const val TRAFFIC_SLOT = 24.0      // one vehicle on the far lane per slot, most of the time
        const val TRAIN_SLOT = 150.0
        const val DOG_SLOT = 170.0
        const val EGG_SLOT = 300.0
        const val PRAYER_SECONDS = 420.0    // how long the call to prayer glows         // an easter egg every several minutes
        private const val WEEK_MS = 7L * 86_400_000L

        // Scroll speeds in scene pixels per second: slow far away, steady on the road.
        const val V_FAR = 0.6
        const val V_MID = 2.6
        const val V_NEAR = 8.0
        const val V_ROAD = 16.0
        const val V_FORE = 20.0

        const val DESERT = 0
        const val NILE = 1
        const val COAST = 2
        const val CITY = 3
        const val HILLS = 4
        val LANDSCAPE_NAMES = arrayOf("Desert", "Nile", "Coast", "City", "Hills")

        private const val EV_SHOOTING_STAR = 0
        private const val EV_SATELLITE = 1
        private const val EV_PLANE = 2
        private const val EV_BIRDS = 3
        private const val EV_BALLOONS = 4
        private const val EV_BATS = 5
        private const val EV_METEOR_SHOWER = 6
        private const val EV_PARAGLIDER = 7
        private const val EV_KITE = 8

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

        private const val FX_HOP = 0
        private const val FX_ABDUCT = 1
        private const val FX_SUN = 2
        private const val FX_MOON = 3
        private const val FX_STAR = 4
        private const val FX_BIRDS = 5
        private const val FX_CLOUD_RAIN = 6
        private const val FX_SPLASH = 7
        private const val FX_FLOWER = 8
        private const val FX_TURBO = 9
        private const val FX_TAP_TRAFFIC = 10
        private const val FX_TAP_TRAIN = 11
        private const val FX_TAP_DOG = 12
        private const val FX_TAP_BILLBOARD = 13
        private const val FX_TAP_MOSQUE = 14
        private const val FX_TAP_BOAT = 15
        private const val FX_TAP_SIGN = 16

        /** For previews: forces an easter egg by number. */
        private const val EGG_DOLPHIN = 13
        private const val EGG_BREAD = 14
        private const val EGG_SANDBOARD = 15
        private const val EGG_IBEX = 16
        private const val EGG_LIGHTSHOW = 17
        private const val EGG_FIREWORKS = 18
        const val EGG_COUNT = 19

        /** Size of [albumArt], in pixels on each side. */
        const val ART_SIZE = 16
    }
}
