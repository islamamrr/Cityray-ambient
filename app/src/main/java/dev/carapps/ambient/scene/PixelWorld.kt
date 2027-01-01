package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What every pixel world shares: the sky that follows the real clock and weather, the white
 * Cityray that mirrors the real car, touch effects and speech bubbles.
 *
 * A world draws itself in [drawWorld]. It is drawn into a low-resolution buffer (about 360
 * pixels across a portrait screen) that the view scales up without smoothing, so every scene
 * pixel stays a crisp square.
 *
 * @param horizon where the sky meets the land
 * @param skyBottom how far down the sky is painted (land that ends higher shows it)
 */
abstract class PixelWorld(w: Int, h: Int, protected val horizon: Int, protected val skyBottom: Int) : Px(w, h) {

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
    /** Seconds since today's Maghrib, or NaN: in Ramadan the cannon fires and the streets empty. */
    var maghribAge = Double.NaN

    /** Called when the music billboard is tapped: the view skips to the next song. */
    var onBillboardTap: (() -> Unit)? = null

    /** The playing song's cover, [ART_SIZE] x [ART_SIZE] RGB, for the roadside billboard. */
    var albumArt: IntArray? = null

    /** Where the car is, for sunrise and sunset. Defaults to Cairo. */
    var latitude = 30.04
    var longitude = 31.24

    /** 0 at night, 1 in full daylight. The view uses it to style text. */
    var daylight = 1f
        protected set

    // ---------- Time ----------

    protected var t = 0.0              // wall-clock seconds within the week, drives animation
    protected var lastMs = 0L
    protected var dist = Double.NaN     // road pixels travelled, drives scrolling
    protected var boost = 0.0          // extra speed from swiping the road, decays
    protected var pace = 1.0           // follows the real car's speed: 0 stopped, 1 cruising
    protected var hornAt = -99.0
    protected var hornWas = false
    protected var lastWipe = -99.0
    protected var s = 0.0              // dist / V_ROAD: "scroll seconds" for the layers
    protected var hour = 12.0
    protected var month = 1
    protected var dayOfMonth = 1
    protected var year = 2026
    protected var weekday = 1

    // ---------- Sky state ----------

    protected var night = 0f
    protected var skyTop = 0
    protected var skyMid = 0
    protected var skyHor = 0
    protected var tint = 0
    protected var hazeCol = 0
    protected var cover = 0f
    protected var sunX = -100.0
    protected var sunY = -100.0
    protected var moonX = -100.0
    protected var moonY = -100.0
    /** A slightly different dawn and dusk every day. */
    private val duskMoods = arrayOf(
        intArrayOf(0x8A4E71, 0xF08B5B), // the classic
        intArrayOf(0xA84A6A, 0xFFA07A), // rose
        intArrayOf(0x9A6A4A, 0xFFC860), // gold
        intArrayOf(0x5E4A9A, 0xE88AC0), // violet
        intArrayOf(0x4E7A92, 0xFFB48A), // teal and peach
        intArrayOf(0x8E2E44, 0xFF6A48), // crimson
        intArrayOf(0x6A6A96, 0xF4C8A0), // quiet
    )
    protected val skyBuf = IntArray(w * skyBottom)
    protected var skyKeyHour = -99.0
    protected var skyKeyWeather: Weather? = null
    protected var skyKeyDark: Boolean? = null

    protected val cloudBoxes = ArrayList<IntArray>()

    // ---------- Touch effects ----------

    protected class Fx(val kind: Int, val start: Double, val x: Double, val y: Double, val seed: Int)

    protected val fx = ArrayList<Fx>()

    /** Things on screen this frame that react to a tap: kind and box in scene pixels. */
    protected class Hit(val kind: Int, val x0: Int, val y0: Int, val x1: Int, val y1: Int)
    protected val hits = ArrayList<Hit>()
    protected fun hit(kind: Int, x0: Int, y0: Int, x1: Int, y1: Int) { hits.add(Hit(kind, x0 - 3, y0 - 3, x1 + 3, y1 + 3)) }
    protected val carTapTimes = ArrayList<Double>()
    protected var fxSeed = 1

    protected fun addFx(kind: Int, x: Double, y: Double) {
        fx.add(Fx(kind, t, x, y, fxSeed++))
        if (fx.size > 60) fx.removeAt(0)
    }

    protected fun dist2(ax: Double, ay: Double, bx: Double, by: Double) = (ax - bx) * (ax - bx) + (ay - by) * (ay - by)

    // =====================================================================
    // Sky
    // =====================================================================

    protected class Key(val hr: Float, val top: Int, val mid: Int, val hor: Int, val tint: Int, val night: Float)

    // Canonical day: sunrise at 6.4, sunset at 18.2. Real times are mapped onto it.
    protected val keys = arrayOf(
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

    protected fun canonicalHour(hr: Double, sr: Double, ss: Double): Double {
        if (hr in sr..ss) return 6.4 + (hr - sr) / (ss - sr) * (18.2 - 6.4)
        var d = hr - ss
        if (d < 0) d += 24.0
        val nightLen = 24.0 - (ss - sr)
        return (18.2 + d / nightLen * 12.2) % 24.0
    }

    protected var canon = 12.0
    private var eclipse = 0f
    private var skyKeyEclipse = 0f

    protected fun setupSky(hr: Double, sr: Double, ss: Double) {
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
        val dusk = (1.0 - min(abs(ch - 6.3), abs(ch - 18.1)) / 1.5).coerceIn(0.0, 1.0).toFloat()
        if (dusk > 0f) {
            val m = duskMoods[(rnd(year * 400 + month * 31 + dayOfMonth, 71) * duskMoods.size).toInt() % duskMoods.size]
            skyMid = mix(skyMid, m[0], dusk * 0.6f)
            skyHor = mix(skyHor, m[1], dusk * 0.7f)
        }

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
        val ecl = Sky.sunEclipse(epoch, latitude)
        eclipse = 0f
        if (ecl != null && night < 0.5f) {
            val sep = sqrt(ecl[0] * ecl[0] + ecl[1] * ecl[1])
            eclipse = (1 - sep / 2).toFloat().coerceIn(0f, 1f)
            val f = smooth((eclipse - 0.55) / 0.45).toFloat() * 0.9f
            skyTop = mix(skyTop, 0x0E1430, f); skyMid = mix(skyMid, 0x2A3058, f); skyHor = mix(skyHor, 0xC87A5A, f * 0.8f)
            tint = mix(tint, 0x5A5E88, f)
            night = max(night, f * 0.75f)
        }
        hazeCol = if (wth.dust > 0f) mix(skyHor, mul(0xC9A26A, tint), 0.4f) else skyHor
    }

    protected fun drawSkyCached() {
        val dark = carSaysDark
        if (abs(canon - skyKeyHour) > 0.01 || skyKeyWeather != weather || skyKeyDark != dark || abs(skyKeyEclipse - eclipse) > 0.004f) {
            skyKeyEclipse = eclipse
            skyKeyHour = canon
            skyKeyWeather = weather
            skyKeyDark = dark
            // Sixteen bands with ordered dithering between them, the classic 8-bit gradient.
            val bands = 16
            val bandColors = IntArray(bands + 1) { i ->
                val f = i / bands.toFloat()
                if (f < 0.6f) mix(skyTop, skyMid, f / 0.6f) else mix(skyMid, skyHor, (f - 0.6f) / 0.4f)
            }
            for (y in 0 until skyBottom) {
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

    protected fun drawStars() {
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

    protected fun drawSunAndMoon(hr: Double, sr: Double, ss: Double, epochMs: Long) {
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
            Sky.sunEclipse(epochMs, latitude)?.let { e ->
                val mx = sx + e[0] * 10.5; val my = sy + e[1] * 10.5
                val deep = eclipse > 0.97f
                if (deep) for (dy in -26..26) for (dx in -26..26) {
                    // The corona, only in the minutes of totality.
                    val d = sqrt((dx * dx + dy * dy).toDouble()); if (d < 10 || d > 26) continue
                    val ray = 0.6 + 0.4 * sin(kotlin.math.atan2(dy.toDouble(), dx.toDouble()) * 6 + 0.6)
                    blend(sx.roundToInt() + dx, sy.roundToInt() + dy, 0xF4F0FF, (0.6 * ray * (1 - (d - 10) / 16)).toFloat())
                }
                for (dy in -11..11) for (dx in -11..11) {
                    val x = sx.roundToInt() + dx; val y = sy.roundToInt() + dy
                    val on = dx * dx + dy * dy <= 111 || deep
                    if (on && (x - mx) * (x - mx) + (y - my) * (y - my) <= 113) put(x, y, if (deep) 0x0A0C1C else mix(skyTop, 0x101428, 0.25f))
                }
                spot("eclipse")
            }
            if (fxActive(FX_SUN, 10.0)) sprite(Sprites.SHADES, sx.roundToInt() - 5, sy.roundToInt() - 3, { 0x15151C })
        }
        // The moon trails the sun by its phase: a thin crescent sets just after it, a full moon
        // rises as it sets, and some nights have no moon at all.
        val phase = moonPhase(epochMs)
        val full = (1 - cos(2 * PI * phase)) / 2
        val up = (ss - sr) * (1 - full) + (24 - (ss - sr)) * full // a full moon is up as long as the night
        val moonP = ((hr - (sr + ss) / 2 - phase * 24 + up / 2 + 48) % 24) / up
        if (moonP < 1.03 && phase in 0.03..0.97) {
            val mx = w * (0.1 + 0.8 * moonP)
            val my = horizon + 5 - sin(PI * moonP.coerceIn(0.0, 1.0)) * horizon * 0.7
            if (night > 0.2f) {
                moonX = mx; moonY = my
                drawMoon(mx, my, 8.6, phase, max(0.2f, hide))
                val shadow = Sky.moonEclipse(epochMs)
                if (shadow > 0) {
                    for (dy in -8..8) for (dx in -8..8) if (dx * dx + dy * dy <= 74 && (dx + 8) / 16.0 <= shadow) blend(mx.roundToInt() + dx, my.roundToInt() + dy, 0x9A3A28, 0.75f)
                    spot("redmoon")
                }
            } else if (hide > 0.6f && abs(mx - sunX) > 30) drawDayMoon(mx.roundToInt(), my.roundToInt(), phase)
        }
    }

    /** A pale moon in the blue, only its lit side. */
    private fun drawDayMoon(cx: Int, cy: Int, phase: Double) {
        val k = cos(2 * PI * phase)
        for (dy in -8..8) for (dx in -8..8) {
            if (dx * dx + dy * dy > 74 || cy + dy >= horizon) continue
            val hw = sqrt(74.0 - dy * dy)
            if (if (phase < 0.5) dx > k * hw else dx < -k * hw) blend(cx + dx, cy + dy, 0xFFFFFF, 0.42f)
        }
    }

    // ---------- Things in the sky with a name: tap them to hear it ----------

    protected class Sight(val name: String, val x: Int, val y: Int, val r: Int)
    protected val sights = ArrayList<Sight>()
    private var askedSight = ""
    private var askedAt = -99.0
    protected fun asked(name: String) = askedSight == name && t - askedAt in 0.0..6.0

    /** The planets and constellations that are really up, where they really are along the sky. */
    private fun drawRealSky() {
        val visible = (night - 0.35f) / 0.65f * (1f - cover) * (1f - weather.dust) * (1f - weather.fog)
        if (visible < 0.05f) return
        val noon = (sunrise + sunset) / 2
        for (p in Sky.planets) {
            val transit = noon + Sky.elongation(p, epoch) / 15
            val f = ((hour - transit + 6 + 48) % 24) / 12
            if (f > 1) continue
            val x = (w * (0.08 + 0.84 * f)).roundToInt(); val y = (horizon - 2 - sin(PI * f) * horizon * (0.62 + 0.1 * p.bright)).roundToInt()
            val a = visible * p.bright * (0.92f + 0.08f * sin(t * 2 + x).toFloat())
            put(x, y, mix(get(x, y), p.color, min(1f, a * 1.2f)))
            blend(x - 1, y, p.color, a * 0.6f); blend(x + 1, y, p.color, a * 0.6f); blend(x, y - 1, p.color, a * 0.6f); blend(x, y + 1, p.color, a * 0.6f)
            if (p.bright > 0.85f) for (k in 2..3) { blend(x - k, y, p.color, a * 0.22f); blend(x + k, y, p.color, a * 0.22f); blend(x, y - k, p.color, a * 0.22f); blend(x, y + k, p.color, a * 0.22f) }
            sights += Sight(p.name, x, y, 7)
            if (asked(p.name)) { bubble(x.coerceIn(24, w - 24), y - 13, p.name); spot("planet") }
        }
        val sunRa = (month * 30.4 + dayOfMonth - 30.4 - 80) / 365.25 * 24
        for (c in Sky.constellations) {
            val f = ((hour - noon - c.ra + sunRa + 6 + 96) % 24) / 12
            if (f > 1) continue
            val cx = (w * (0.06 + 0.88 * f)).roundToInt(); val cy = (horizon - 16 - sin(PI * f) * horizon * c.high).roundToInt()
            val on = asked(c.name)
            if (on) {
                for (k in 0 until c.lines.size step 2) {
                    val a = c.lines[k] * 3; val b = c.lines[k + 1] * 3
                    line(cx + c.stars[a], cy + c.stars[a + 1], cx + c.stars[b], cy + c.stars[b + 1], 0x9AB8FF, 0.45f * visible)
                }
                bubble(cx.coerceIn(44, w - 44), cy - 27, c.name); spot("constellation")
            }
            for (k in c.stars.indices step 3) {
                val x = cx + c.stars[k]; val y = cy + c.stars[k + 1]
                if (y >= horizon - 4) continue
                val a = visible * c.stars[k + 2] / 10f * (if (on) 1f else 0.85f)
                blend(x, y, 0xF4F6FF, a)
                if (c.stars[k + 2] >= 9 || on) { blend(x - 1, y, 0xDCE6FF, a * 0.3f); blend(x + 1, y, 0xDCE6FF, a * 0.3f); blend(x, y - 1, 0xDCE6FF, a * 0.3f); blend(x, y + 1, 0xDCE6FF, a * 0.3f) }
            }
            sights += Sight(c.name, cx, cy, 17)
        }
    }

    private var wetAt = -9999.0
    /** For previews: how strong the rainbow is, whatever the weather was. */
    var forceRainbow = 0f

    private fun drawRainbow() {
        if (weather.wet) wetAt = t
        val since = t - wetAt
        var a = when {
            weather == Weather.DRIZZLE -> 0.14f
            weather.wet -> 0f
            since in 0.0..1200.0 -> 0.26f * (1f - (since / 1200).toFloat())
            else -> 0f
        }
        a = max(a, forceRainbow) * (1f - night * 2).coerceIn(0f, 1f)
        if (a < 0.01f || sunX < 0) return
        val alt = ((horizon - sunY) / (horizon * 0.78)).coerceIn(0.0, 1.0)
        if (alt > 0.85) return // a high sun makes no rainbow
        SkyShow.rainbow(this, (w - sunX).roundToInt(), (horizon + alt * 90).roundToInt(), 118, horizon + 2, a)
        spot("rainbow")
    }

    /** What the special days put in the sky: fireworks at night, the display team on 6 October. */
    private fun drawFestivalSky() {
        val f = festival ?: return
        if (night > 0.6f) {
            val midnight = f == Festival.NEW_YEAR && (month == 12 && hour > 23.9 || month == 1 && hour < 0.75)
            val every = when {
                midnight -> 0.45
                f == Festival.NEW_YEAR || f == Festival.PERSONAL || f == Festival.EID_FITR && hour > 18 -> 7.0
                f == Festival.OCTOBER && hour in 19.0..22.0 -> 2.5
                else -> 0.0
            }
            // Bursts of a minute or so, then quiet; midnight is one long show.
            if (every > 0 && (midnight || (t / 60).toInt() % 4 == 0 || forceFestival != null)) SkyShow.fireworks(this, t, horizon, every, 0.85f * (1f - cover * 0.5f))
            if (midnight) spot("newyear")
        } else if (f == Festival.OCTOBER && night < 0.2f) {
            val e = t % 210.0
            if (e < 16) { SkyShow.jets(this, e / 16, (horizon * 0.42).toInt(), t, mix(tint, 0xFFFFFF, 0.4f)); spot("jets") }
        }
    }

    protected fun drawGlowDisc(cx: Double, cy: Double, r: Double, c: Int, alpha: Float, glow: Float, glowR: Double) {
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

    protected fun drawMoon(cx: Double, cy: Double, r: Double, phase: Double, alpha: Float) {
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
                blend(icx + dx, y, c, if (isLit) alpha else alpha * night * night)
            } else if (d <= r + 9) {
                val illum = (1 - k) / 2
                blend(icx + dx, y, lit, (0.1 * illum * (1 - (d - r) / 9) * (1 - cover * 0.7) * alpha).toFloat())
            }
        }
        // A face, when tapped or during the wink easter egg.
        val face = fxActive(FX_MOON, 6.0) || moonFace
        if (face) {
            val eye = 0x5A5248
            val wink = (t * 2).toInt() % 3 == 0
            put(icx - 3, icy - 2, eye); put(icx - 3, icy - 1, eye)
            if (wink) { put(icx + 2, icy - 1, eye); put(icx + 3, icy - 1, eye) } else { put(icx + 3, icy - 2, eye); put(icx + 3, icy - 1, eye) }
            put(icx - 2, icy + 3, eye); put(icx - 1, icy + 4, eye); put(icx, icy + 4, eye); put(icx + 1, icy + 4, eye); put(icx + 2, icy + 3, eye)
        }
    }

    protected fun drawClouds() {
        cloudBoxes.clear()
        val whale = cloudWhale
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
        if (whale) drawExtraCloud(lit, shade)
    }

    protected fun drawCloud(baseX: Double, baseY: Double, sz: Double, n: Int, seed: Int, lit: Int, midC: Int, shade: Int) {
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

    protected fun drawSkyEvents() {
        if (summonedSky >= 0) {
            val e = t - summonedSkyAt
            if (e in 0.0..60.0) { skyEvent(summonedSky, e, 7); return }
            summonedSky = -1
        }
        val slot = floor(t / SKY_SLOT).toInt()
        val shower = night > 0.55f && Sky.shower(month, dayOfMonth) != null
        if (rnd(slot, 21) > 0.8f && !shower) return
        val r = rnd(slot, 22)
        val kind = when {
            shower -> EV_METEOR_SHOWER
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
                r < 0.92f && bySea -> EV_PARAGLIDER
                else -> EV_KITE
            }
        }
        val dur = skyLength(kind)
        val start = slot * SKY_SLOT + rnd(slot, 23) * (SKY_SLOT - dur - 1)
        val e = t - start
        if (e < 0 || e > dur) return
        skyEvent(kind, e, slot, shower)
    }

    private fun skyLength(kind: Int) = when (kind) {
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

    private var summonedSky = -1
    private var summonedSkyAt = 0.0

    /** Sends one of the EV_ sky events across right now. */
    fun summonSky(kind: Int) { summonedSky = kind; summonedSkyAt = t }

    private fun skyEvent(kind: Int, e: Double, slot: Int, shower: Boolean = false) {
        val dur = skyLength(kind)
        if (e > dur) return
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
            EV_METEOR_SHOWER -> { spot(if (shower) "meteors" else "shootingstar"); for (i in 0 until 6) {
                val se = e - i * 1.7
                if (se in 0.0..1.8) shootingStar(w * (0.3 + 0.6 * rnd(slot * 9 + i, 26)), horizon * (0.05 + 0.3 * rnd(slot * 9 + i, 27)), se, 0.8)
            } }
            EV_PARAGLIDER -> drawParaglider(w + 10 - (w + 30) * p, horizon * 0.35 + sin(e * 0.5) * 6 + p * 30)
            EV_KITE -> drawKite(w * (0.6 + 0.2 * r1) + sin(e * 0.7) * 8, horizon * 0.45 + sin(e * 1.1) * 5, e)
        }
    }

    protected fun shootingStar(x0: Double, y0: Double, e: Double, strength: Double) {
        val travel = min(e, 1.2) * 110
        val fade = if (e < 1.2) 1.0 else 1 - (e - 1.2) / 0.6
        for (i in 0 until 18) {
            val d = travel - i * 1.5
            if (d < 0) break
            blend((x0 - d).roundToInt(), (y0 + d * 0.42).roundToInt(), 0xFFF6E0, (strength * fade * (1 - i / 18.0) * 0.95).toFloat())
        }
    }

    protected fun drawPlane(p: Double, r1: Double, r2: Double) {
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

    protected fun drawBirds(cx: Double, cy: Double, e: Double, n: Int, vee: Boolean) {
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

    protected fun drawBalloon(x: Double, y: Double, style: Int, scale: Double) {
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

    protected fun drawParaglider(x: Double, y: Double) {
        val ix = x.roundToInt()
        val iy = y.roundToInt()
        val wing = mul(0xE8604A, tint)
        for (dx in -7..7) put(ix + dx, iy - (if (abs(dx) > 5) 0 else 1), wing)
        for (dx in -5..5) put(ix + dx, iy - 2, mix(wing, 0xFFFFFF, 0.2f))
        line(ix - 6, iy, ix, iy + 8, mix(0x404040, skyHor, 0.4f))
        line(ix + 6, iy, ix, iy + 8, mix(0x404040, skyHor, 0.4f))
        rect(ix - 1, iy + 8, ix, iy + 11, mul(0x30406A, tint))
    }

    protected fun drawKite(x: Double, y: Double, e: Double) {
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
            blend((ix + f * 30).roundToInt(), (iy + 5 + f * (skyBottom - iy - 5) + sin(f * 3 + e) * 2).roundToInt(), sc, 0.5f)
        }
        for (i in 1..4) put(ix + (sin(e * 3 + i) * 2).roundToInt(), iy + 5 + i * 2, if (i % 2 == 0) a else b)
    }

    protected fun shade(base: Int, haze: Float): Int = mix(mul(base, tint), hazeCol, haze)

    protected val snowy get() = weather.snow

    protected val prayerNow get() = !prayerAge.isNaN() && prayerAge in 0.0..PRAYER_SECONDS

    /**
     * The call to prayer: the minaret's balcony lamps glow green and soft rings spread from
     * it, fading out over the first minutes.
     */
    protected fun adhan(x: Int, y: Int, seed: Int) {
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

    protected fun drawCar() {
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
        lift += carLift
        if (lift > 0) bob = 0
        val top = carBaseTop + bob - lift.roundToInt()
        val left = carLeft
        val wheelBottom = carFloor - 3

        // Shadow on the road, shrinking when the car is lifted.
        val shadowW = (32 - lift * 0.6).toInt().coerceAtLeast(10)
        if (castsShadow) for (dx in -shadowW..shadowW) blend(left + 33 + dx, wheelBottom + 1, 0x000000, 0.35f)

        // Headlights at night, and a flash when tapped.
        val flash = hop != null && t - hop.start < 0.8 && ((t - hop.start) * 6).toInt() % 2 == 0
        val beamsOn = lowBeam ?: (moves && (night > 0.35f || weather.fog > 0f))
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
                val yB = min(carFloor - 1, hy + 1 + dx / 5)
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
        val paint = Paints.shades(carPaint)
        val pal = { ch: Char ->
            when (ch) {
                'K' -> 0x1A1A24
                'X' -> mul(0xB8BCC6, carLight)
                'R' -> mul(0x24262E, carLight)
                'G' -> glass
                'g' -> glassHi
                'W' -> mul(paint[0], carLight)
                'w' -> mul(paint[1], carLight)
                's' -> mul(paint[2], carLight)
                'C' -> mul(0x3A3C44, carLight)
                'T' -> tail
                't' -> mix(tail, 0x000000, 0.4f)
                'L' -> head
                'l' -> mix(head, 0xC8C8C0, 0.3f)
                'D' -> mul(mix(paint[2], 0x000000, 0.06f), carLight)
                'H' -> mul(mix(paint[2], 0x000000, 0.25f), carLight)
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
        drawCargo(left, top, carLight)
        sprite(Sprites.CAR, left, top, pal)
        if (sticker != Sticker.NONE) for (r in Sprites.CAR.indices) { val line = Sprites.CAR[r]; for (i in line.indices) { val ch = line[i]; if (ch == 'W' || ch == 'w' || ch == 's') { val c = sticker.at(i, r, t); if (c != 0) put(left + i, top + r, mul(if (ch == 'W') c else mix(c, 0x000000, 0.12f), carLight)) } } }
        if (carDust > 0.04f) {
            // Road dust: thickest low down and behind the wheels, thin on the glass.
            val dustC = mul(0xB8976A, carLight)
            for (r in Sprites.CAR.indices) {
                val line = Sprites.CAR[r]
                val low = 0.35f + 0.65f * r / Sprites.CAR.size
                for (i in line.indices) {
                    val ch = line[i]
                    if (ch == '.' || ch == 'K' || ch == 'L' || ch == 'l' || ch == 'T') continue
                    val f = carDust * low * (if (ch == 'G' || ch == 'g') 0.5f else 1f)
                    if (rnd(i * 41 + r, 66) < f) blend(left + i, top + r, dustC, 0.35f + 0.35f * carDust)
                }
            }
        }
        drawPassenger(left, top, carLight)
        if (snowy) for (dx in 18..47) put(left + dx, top - 1, 0xF4F7FF)
        if (beamsOn) {
            blend(left + 4, top + 7, 0xFF3A3A, 0.45f)
            blend(left + 3, top + 7, 0xFF3A3A, 0.2f)
        }
        drawCarSignals(left, top, wheelBottom)
        // Wheels that really turn.
        val ang = -(dist) / Sprites.CAR_WHEEL_R
        for (wx in Sprites.CAR_WHEELS) drawWheel(left + wx, top + Sprites.CAR_WHEEL_Y, ang, carLight)

        // Spray from the tyres on a wet road, dust on a dry sandy one.
        if (pace > 0.3 && lift == 0.0 && (weather.wet || dustyRoad)) {
            val c = if (weather.wet) mix(0xDCE6F2, skyHor, 0.3f) else mul(0xD8B888, carLight)
            for (wx in Sprites.CAR_WHEELS) for (k in 0 until 7) {
                val ph = (t * 2.2 + k / 7.0 + wx) % 1.0
                val a = (if (weather.wet) 0.5 else 0.3) * (1 - ph) * min(1.0, pace)
                blend(left + wx - 6 - (ph * 13).toInt(), wheelBottom - (sin(ph * PI) * (3 + rnd(k, 67) * 4)).toInt(), c, a.toFloat())
            }
        }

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
        if (hop != null && t - hop.start < 1.4) bubble(left + 40, top - 10, "بيب!")
        else if (t - hornAt < 1.4) {
            bubble(left + 52, top - 10, "بيب!")
            // Sound rings from the front of the car.
            val e = t - hornAt
            for (k in 0..2) {
                val r = ((e * 22 + k * 6) % 18).toInt() + 2
                for (a in -3..3) blend(left + Sprites.CAR_W + r, top + 9 + a * r / 6, 0xFFFFFF, 0.5f * (1f - r / 20f))
            }
        }
        if (t - songAt in 0.0..2.0) {
            // A new song: a burst of notes.
            val e = t - songAt
            for (k in 0 until 8) {
                val a = -PI * (0.1 + 0.8 * k / 7)
                val r = 8 + e * 26
                sprite(Sprites.NOTE, left + 36 + (cos(a) * r * 1.3).toInt(), top - 4 + (sin(a) * r).toInt(), { intArrayOf(0xFFD27A, 0x9FE0FF, 0xFFA0C0, 0xB8F0A0)[k % 4] }, alpha = (1 - e / 2).toFloat())
            }
        }
        if (abductE in 0.0..10.0) drawAbductor(left + 33, top, abductE)
    }

    /** Brake and reverse lights, indicators, wipers and open windows, as the real car reports them. */
    protected fun drawCarSignals(left: Int, top: Int, wheelBottom: Int) {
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

    /** Whatever is strapped to the roof rails. (left, top) is the car sprite's corner. */
    protected fun drawCargo(left: Int, top: Int, light: Int) {
        val y = top - 1
        fun c(v: Int) = mul(v, light)
        fun box(x: Int, w: Int, hh: Int, col: Int) {
            rect(left + x, y - hh + 1, left + x + w - 1, y, c(col))
            rect(left + x, y - hh + 1, left + x + w - 1, y - hh + 1, c(mix(col, 0xFFFFFF, 0.25f)))
            rect(left + x + w - 1, y - hh + 1, left + x + w - 1, y, c(mix(col, 0x000000, 0.2f)))
        }
        val sway = if (sin(t * 6) > 0.6) 1 else 0
        when (cargo) {
            Cargo.NONE -> Unit
            Cargo.SUITCASES -> {
                box(22, 11, 6, 0x9A5A3A); box(33, 9, 4, 0x3E6A8A); box(42, 5, 5, 0xC8A050)
                put(left + 27, y - 6, c(0x4A2A1A)); put(left + 28, y - 6, c(0x4A2A1A))
                for (x in intArrayOf(24, 30, 36, 40)) for (k in 0..3) put(left + x, y - k, c(0x4A3424))
            }
            Cargo.SURFBOARD -> {
                rect(left + 14, y - 1, left + 52, y - 1, c(0xF4F0E0)); rect(left + 17, y, left + 49, y, c(0xE8604A))
                rect(left + 16, y - 2, left + 50, y - 2, c(0x4AB0C0)); put(left + 53, y - 2, c(0xF4F0E0)); put(left + 17, y - 3, c(0x2A3A4A))
            }
            Cargo.TENT -> {
                box(20, 26, 3, 0x4A5A4A)
                // Open and lit when parked for the night, folded on the move.
                if (pace < 0.05) for (k in 0..9) {
                    val g = if (night > 0.4f) mix(c(0xD8B878), 0xFFD890, 0.6f) else c(0xD8C49A)
                    rect(left + 21 + k, y - 3 - k, left + 45 - k, y - 3 - k, g)
                    put(left + 21 + k, y - 3 - k, c(0x6A7A5A)); put(left + 45 - k, y - 3 - k, c(0x6A7A5A))
                }
            }
            Cargo.LANTERN -> {
                val glow = if (night > 0.3f) 0xFFD060 else c(0xE8B040)
                val gold = c(0xB8862E)
                rect(left + 31, y - 1, left + 37, y, gold)
                for (k in 0..6) { val hw = if (k in 1..5) 4 else 3; for (dx in -hw..hw) put(left + 34 + dx, y - 2 - k, if (dx == -hw || dx == hw || dx == 0) gold else if ((dx + k) % 3 == 0) c(0xD8483A) else if ((dx + k) % 3 == 1) c(0x3AA070) else glow) }
                for (k in 0..3) for (dx in -(3 - k)..(3 - k)) put(left + 34 + dx, y - 9 - k, gold)
                put(left + 34, y - 13, gold); put(left + 33, y - 14, gold); put(left + 35, y - 14, gold); put(left + 34, y - 15, gold)
                if (night > 0.3f) for (dy in -11..11) for (dx in -11..11) { val d2 = dx * dx + dy * dy; if (d2 in 20..120) blend(left + 34 + dx, y - 6 + dy, 0xFFD060, 0.12f * (1f - d2 / 121f) * night) }
            }
            Cargo.TREE -> {
                // Lying down, tied on, tip to the back.
                for (i in 0..34) {
                    val hw = 1 + i / 9 + (if (i % 4 == 0) 1 else 0)
                    for (dy in -hw..hw) if (y - 4 + dy <= y) put(left + 14 + i, y - 4 + dy, c(if ((i + dy) % 3 == 0) 0x3E8A4A else 0x2A6A3A))
                    if (i % 6 == 3) put(left + 14 + i, y - 4 + (i / 6) % 3 - 1, if ((t * 2 + i).toInt() % 2 == 0) 0xFFD860 else 0xFF6060)
                }
                rect(left + 49, y - 5, left + 52, y - 4, c(0x6A4A30)); put(left + 12, y - 4, 0xFFE070); put(left + 13, y - 5, 0xFFE070); put(left + 13, y - 3, 0xFFE070)
            }
            Cargo.GIFTS -> {
                box(21, 9, 7, 0xD84A5A); box(31, 7, 5, 0x3A8AC8); box(39, 8, 6, 0x4AA868)
                for (k in 0..6) put(left + 25, y - k, c(0xFFE8A0)); for (k in 0..4) put(left + 34, y - k, c(0xF8F8F8)); for (k in 0..5) put(left + 43, y - k, c(0xFFD060))
                put(left + 24, y - 7, c(0xFFE8A0)); put(left + 26, y - 7, c(0xFFE8A0)); put(left + 42, y - 6, c(0xFFD060)); put(left + 44, y - 6, c(0xFFD060))
            }
            Cargo.WATERMELONS -> {
                rect(left + 19, y, left + 47, y, c(0x7A5A3A)); put(left + 19, y - 1, c(0x7A5A3A)); put(left + 47, y - 1, c(0x7A5A3A))
                fun melon(x: Int, my: Int) { for (dy in -2..2) for (dx in -3..3) if (dx * dx * 4 + dy * dy * 9 <= 38) put(x + dx, my + dy, c(if ((dx + 6) % 2 == 0) 0x2E7A3A else 0x5AAA50)) }
                for (k in 0..3) melon(left + 23 + k * 7, y - 3)
                for (k in 0..2) melon(left + 26 + k * 7, y - 7 + (if (k == 1) sway else 0))
            }
            Cargo.PALM -> {
                // Crates woven from palm ribs, full of mangoes.
                for (k in 0..1) {
                    val x0 = left + 20 + k * 14
                    for (yy in 0..5) for (dx in 0..12) if (yy % 2 == 0 || dx % 4 == 0) put(x0 + dx, y - yy, c(0xC8A060)) else put(x0 + dx, y - yy, c(0x7A5A34))
                    for (dx in 1..11) put(x0 + dx, y - 6 - (if (dx % 3 == 1) 1 else 0), c(if (dx % 4 < 2) 0xF0A030 else 0xE8C040))
                }
            }
            Cargo.BICYCLE -> {
                val tyre = c(0x24242C)
                for (cx in intArrayOf(left + 25, left + 41)) for (a in 0 until 16) put(cx + (cos(a * PI / 8) * 4.4).roundToInt(), y - 5 + (sin(a * PI / 8) * 4.4).roundToInt(), tyre)
                val f = c(0xE0483A)
                line(left + 25, y - 5, left + 32, y - 5, f); line(left + 32, y - 5, left + 38, y - 10, f); line(left + 30, y - 10, left + 38, y - 10, f)
                line(left + 25, y - 5, left + 30, y - 10, f); line(left + 30, y - 10, left + 32, y - 5, f); line(left + 41, y - 5, left + 38, y - 11, f)
                rect(left + 28, y - 11, left + 31, y - 11, tyre); rect(left + 37, y - 12, left + 40, y - 12, tyre)
            }
        }
        if (festival == Festival.PERSONAL || festival == Festival.EID_FITR) {
            // Balloons tied to the tailgate.
            val cols = intArrayOf(0xF0586A, 0xFFC84A, 0x58B0E8, 0x7AD08A)
            for (k in 0 until 4) {
                val bx = left + 2 - k * 4 - (pace * 5).toInt() + (sin(t * 1.7 + k) * 1.6).roundToInt()
                val by = top - 9 - (k * 5) % 9 + (cos(t * 1.3 + k) * 1.4).roundToInt()
                line(left + 12, top + 4, bx, by + 4, mix(skyHor, 0xFFFFFF, 0.4f), 0.5f)
                for (dy in -3..3) for (dx in -2..2) if (dx * dx * 9 + dy * dy * 4 <= 38) put(bx + dx, by + dy, c(cols[k]))
                put(bx - 1, by - 1, mix(c(cols[k]), 0xFFFFFF, 0.6f))
            }
        }
    }

    /** Company in the car. */
    protected fun drawPassenger(left: Int, top: Int, light: Int) {
        when (passenger) {
            Passenger.NONE -> Unit
            Passenger.DOG -> {
                val fur = mul(0xC89050, light); val ear = mul(0x8A5A30, light)
                val b = if (sin(t * 3) > 0.7) 1 else 0
                val x = left + 27; val y = top + 1 - b
                rect(x, y, x + 5, y + 4, fur); rect(x + 5, y + 2, x + 8, y + 4, fur)
                put(x + 8, y + 2, 0x201818); put(x + 4, y + 1, 0x201818)
                // Ears and tongue fly in the wind.
                val flap = if (pace > 0.2 && (t * 7).toInt() % 2 == 0) -1 else 0
                rect(x - 2, y + 1 + flap, x, y + 2 + flap, ear); put(x - 3, y + 1 + flap, ear)
                put(x + 6, y + 5, 0xF07888); if (pace > 0.2) put(x + 5, y + 5, 0xF07888)
            }
            Passenger.CAT -> {
                val fur = mul(0xE8A860, light)
                val x = left + 19; val y = top + 2
                rect(x, y + 1, x + 7, y + 3, fur); put(x + 6, y, fur); put(x + 8, y, fur); rect(x + 6, y + 1, x + 8, y + 2, fur)
                val blink = (t % 4.3) < 0.2
                if (!blink) { put(x + 6, y + 1, 0xD8F070); put(x + 8, y + 1, 0x204020); put(x + 8, y + 1, 0x204020) }
                val tail = if (sin(t * 1.4) > 0) 0 else 1
                put(x - 1, y + 3 - tail, fur); put(x - 2, y + 2 - tail, fur)
            }
            Passenger.DUCK -> {
                val x = left + 52; val y = top + 4 + (if (pace > 0.1 && sin(t * 5) > 0.5) -1 else 0)
                rect(x - 2, y, x + 1, y + 1, 0xFFD63A); put(x, y - 1, 0xFFD63A); put(x + 1, y - 1, 0xFFD63A); put(x + 2, y - 1, 0xF08030)
            }
        }
    }

    protected fun drawWheel(cx: Int, cy: Int, ang: Double, light: Int) {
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

    protected fun drawAbductor(cx: Int, carTop: Int, e: Double) {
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
        if (e in 6.0..8.0) bubble(x.roundToInt() + 6, y.roundToInt() - 6, "يا لهوي")
    }

    // =====================================================================
    // Weather overlays
    // =====================================================================

    protected fun hazePass(y0: Int, y1: Int, strength: Float) {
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

    protected fun drawWeather() {
        val wth = weather
        val slant = 0.18 + windKmh * 0.012
        if (wth.rain > 0f) {
            val c = mix(0xB6C4D8, skyHor, 0.25f)
            val n = (wth.rain * 220).toInt()
            for (i in 0 until n) {
                val speed = 150 + rnd(i, 100) * 60
                val len = 4 + (wth.rain * 5).toInt()
                val y0 = ((rnd(i, 101) * carFloor + t * speed) % (carFloor + 10)) - 6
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
                if (y < carFloor) for (k in 0 until 4) blend(x.roundToInt(), y.toInt() - k, c, 0.35f)
            }
        }
        if (wth.snow) {
            for (i in 0 until 170) {
                val big = i % 4 == 0
                val y = ((rnd(i, 103) * (carFloor + 10) + t * (10 + rnd(i, 104) * 12)) % (carFloor + 10)).toInt()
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
                val y = (rnd(i, 108) * carFloor + sin(t + i) * 3).toInt()
                for (k in 0 until 3 + i % 4) blend(x + k, y, c, 0.22f)
            }
        }
    }

    protected fun drawLightning() {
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

    // ---------- Props more than one world uses ----------

    /** Wind-carved chalk: mushrooms, fins and the famous chicken. [size] is its height. */
    protected fun drawChalkRock(x: Int, baseY: Int, size: Int, seed: Int, haze: Float) {
        val lit = shade(0xFFFCF2, haze); val body = shade(0xEFE6D4, haze); val dark = shade(0xA89C94, haze)
        val sunLeft = sunX < x
        val kind = (rnd(seed, 257) * 3).toInt()
        for (k in 0..size) {
            val f = k / size.toFloat()
            var hw = when (kind) {
                0 -> if (f < 0.5f) 0.16f + 0.16f * (0.5f - f) else 0.2f + 0.42f * sin(((f - 0.5f) / 0.5f * PI).coerceIn(0.0, PI)).toFloat()
                1 -> 0.42f * (1 - f * 0.75f) + 0.05f * sin(f * 12.0).toFloat()
                else -> if (f < 0.35f) 0.2f else if (f < 0.75f) 0.42f else 0.16f
            } * size
            if (hw < 1f) hw = 1f
            val shift = if (kind == 2 && f >= 0.75f) (size * 0.22f).toInt() else 0
            for (dx in -hw.toInt()..hw.toInt()) {
                val side = dx / hw
                val c = when {
                    (if (sunLeft) side < -0.3f else side > 0.3f) && night < 0.6f -> lit
                    (if (sunLeft) side > 0.45f else side < -0.45f) -> dark
                    k % 4 == 0 -> mix(body, dark, 0.25f)
                    else -> body
                }
                put(x + dx + shift, baseY - k, c)
            }
        }
        for (dx in -size / 2..size / 2) blend(x + dx + 2, baseY + 1, 0x000000, 0.12f)
    }

    protected fun drawFanous(x: Int, y: Int, size: Int) {
        // A tin and coloured-glass lantern: ring, dome, waisted body, foot.
        val gold = shade(0xC8923A, 0.05f)
        val glass = intArrayOf(0xE8483E, 0x3AA87A, 0x3A88D0, 0xFFB030)
        val on = night > 0.3f
        val flick = 0.85f + 0.15f * sin(t * 7 + x).toFloat()
        if (on) for (dy in -size..size) for (dx in -size..size) { val d = sqrt((dx * dx + dy * dy).toDouble()); if (d < size) blend(x + dx, y - size / 2 + dy, 0xFFC860, (0.22 * night * (1 - d / size)).toFloat() * flick) }
        for (k in 0..size) {
            val f = k / size.toFloat()
            val hw = (size * (when { f < 0.12f -> 0.3f; f < 0.6f -> 0.26f + 0.16f * (f - 0.12f); f < 0.68f -> 0.36f; else -> 0.34f * (1 - (f - 0.68f) / 0.34f) })).roundToInt()
            for (dx in -hw..hw) {
                val c = when {
                    f < 0.12f || f in 0.6f..0.68f || dx == -hw || dx == hw || dx == 0 -> gold
                    f > 0.68f -> gold
                    else -> { val g = glass[Math.floorMod((dx + 9) / 2 + k / 3, 4)]; if (on) mix(g, 0xFFF0B0, 0.35f * flick) else shade(g, 0.05f) }
                }
                put(x + dx, y - k, c)
            }
        }
        put(x, y - size - 1, gold); put(x - 1, y - size - 2, gold); put(x + 1, y - size - 2, gold); put(x, y - size - 3, gold)
    }

    protected fun drawBanner(x: Int, baseY: Int, text: String, plateCol: Int, inkCol: Int) {
        val tw = TinyFont.width(text)
        val post = shade(0x6A5644, 0.05f)
        for (k in 1..26) { put(x, baseY - k, post); put(x + tw + 6, baseY - k, post) }
        val c = shade(plateCol, 0.05f)
        for (dx in 1..tw + 5) {
            val sag = (sin(dx / (tw + 6.0) * PI) * 1.6 + sin(t * 1.8 + dx * 0.15) * 0.6).roundToInt()
            for (dy in 0..8) put(x + dx, baseY - 26 + dy + sag, if (dy == 0 || dy == 8) mix(c, 0xFFFFFF, 0.3f) else c)
        }
        val ink = if (night > 0.35f) inkCol else shade(inkCol, 0.03f)
        TinyFont.draw(this, text, x + 4, baseY - 23 + 1, ink)
    }

    protected fun drawPalm(x: Int, baseY: Int, hgt: Int, haze: Float, seed: Int, scale: Double) {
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

    protected fun drawSheep(x: Int, y: Int, n: Int, seed: Int) {
        for (i in 0 until n) {
            val sx = x + i * 11; val hop = if (sin(t * 2.4 + i * 1.7 + seed) > 0.93) 2 else 0
            val wool = shade(if ((seed + i) % 4 == 0) 0x6A5A50 else 0xF2ECDE, 0.05f); val face = shade(0x3A3230, 0.05f)
            rect(sx, y - 5 - hop, sx + 6, y - 2 - hop, wool); rect(sx + 1, y - 6 - hop, sx + 5, y - 6 - hop, wool)
            put(sx + 1, y - 1 - hop, face); put(sx + 5, y - 1 - hop, face); put(sx + 1, y - hop, face); put(sx + 5, y - hop, face)
            rect(sx + 7, y - 6 - hop, sx + 8, y - 4 - hop, face); put(sx + 6, y - 6 - hop, face)
        }
        if (sin(t * 0.7 + seed) > 0.93) bubble(x + 10, y - 16, "ماااء")
    }

    protected fun drawLitTree(x: Int, y: Int, seed: Int) {
        val cols = intArrayOf(0xFF6060, 0x60FF90, 0xFFD060, 0x60B0FF)
        rect(x - 1, y - 2, x, y, shade(0x5A4030, 0.05f))
        for (k in 0..21) {
            val hw = (k % 7) / 2 + k / 4 + 1
            for (dx in -hw..hw) {
                var c = shade(if (dx < 0) 0x2E6A3E else 0x245434, 0.05f)
                val h2 = rnd(dx * 17 + k * 5, seed)
                if (h2 < 0.16f) { val on = Math.floorMod((t * 1.4).toInt() + dx + k, 3) != 0; c = if (on) cols[(dx + k * 3) and 3] else mix(c, cols[(dx + k * 3) and 3], 0.4f) }
                put(x + dx, y - 24 + k, c)
            }
        }
        put(x, y - 25, 0xFFE880); put(x, y - 26, 0xFFE880); put(x - 1, y - 25, 0xFFE880); put(x + 1, y - 25, 0xFFE880); put(x, y - 27, 0xFFE880)
        if (night > 0.3f) for (dy in -4..4) for (dx in -4..4) if (dx * dx + dy * dy < 18) blend(x + dx, y - 25 + dy, 0xFFE880, 0.18f * night)
    }

    // =====================================================================
    // Touch effects and bubbles
    // =====================================================================

    protected fun fxActive(kind: Int, secs: Double): Boolean = fx.any { it.kind == kind && t - it.start in 0.0..secs }

    protected fun latestFx(kind: Int): Fx? = fx.lastOrNull { it.kind == kind }

    protected open fun drawFx() {
        for (f in fx) {
            val e = t - f.start
            when (f.kind) {
                FX_STAR -> if (e < 2.0) shootingStar(f.x, f.y, e, 1.0)
                FX_BIRDS -> if (e < 6) drawBirds(f.x + e * 30, f.y - e * 14, e, 3, false)
                FX_SPLASH -> if (e < 1.6) {
                    val jump = sin(PI * (e / 1.2).coerceAtMost(1.0)) * 14
                    if (e < 1.2) sprite(Sprites.FISH, f.x.roundToInt() - 3 + (e * 6).toInt(), (skyBottom - 3 - jump).roundToInt(), { ch -> if (ch == 'E') 0x101010 else 0xE88A50 }, flip = false)
                    val ring = (e * 6).toInt()
                    for (dx in -ring..ring) if (abs(dx) >= ring - 1) blend(f.x.roundToInt() + dx, skyBottom - 2, 0xFFFFFF, (0.6 * (1 - e / 1.6)).toFloat())
                }
                FX_SUDS -> if (e < 1.4) for (k in 0 until 7) {
                    val a = rnd(k, f.seed) * 2 * PI
                    val r = 2 + e * 7 * rnd(k, f.seed + 1)
                    val x = (f.x + cos(a) * r).roundToInt(); val y = (f.y + sin(a) * r * 0.6 - e * 4).roundToInt()
                    val al = (0.9 * (1 - e / 1.4)).toFloat()
                    blend(x, y, 0xFFFFFF, al); if (k % 2 == 0) { blend(x + 1, y, 0xDFF0FF, al); blend(x, y + 1, 0xDFF0FF, al) }
                }
                FX_SHINE -> if (e < 2.2) for (k in 0 until 6) {
                    val ph = (e * 1.6 + k * 0.4) % 1.0
                    val x = carLeft + 8 + (rnd(k, f.seed) * 50).toInt(); val y = carBaseTop + (rnd(k, f.seed + 2) * 12).toInt()
                    val r = (sin(ph * PI) * 3).toInt()
                    for (j in -r..r) { blend(x + j, y, 0xFFFFFF, 0.9f); blend(x, y + j, 0xFFFFFF, 0.9f) }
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

    protected fun bubble(x: Int, y: Int, text0: String) {
        val m = if (Speech.isArabic(text0)) Speech.mask(text0) else null
        if (m != null) { arabicBubble(x, y, m); return }
        val text = if (Speech.isArabic(text0)) "..." else text0
        val tw = TinyFont.width(text)
        val x0 = x - tw / 2 - 2
        rect(x0, y - 1, x0 + tw + 3, y + 5, 0xF6F4EE)
        rect(x0 + 1, y - 2, x0 + tw + 2, y - 2, 0xF6F4EE)
        rect(x0 + 1, y + 6, x0 + tw + 2, y + 6, 0xF6F4EE)
        put(x0 + 3, y + 7, 0xF6F4EE); put(x0 + 2, y + 8, 0xF6F4EE)
        TinyFont.draw(this, text, x0 + 2, y, 0x22202A)
    }

    /** A bubble for a line in Arabic letters: as wide as it needs, ending where a Latin one ends. */
    private fun arabicBubble(x: Int, y: Int, m: Speech.Mask) {
        val x0 = x - m.w / 2 - 2
        val top = y + 5 - m.h
        val paper = 0xF6F4EE
        rect(x0, top - 1, x0 + m.w + 3, y + 5, paper)
        rect(x0 + 1, top - 2, x0 + m.w + 2, top - 2, paper)
        rect(x0 + 1, y + 6, x0 + m.w + 2, y + 6, paper)
        // The tail on the right, where an Arabic line starts.
        put(x0 + m.w, y + 7, paper); put(x0 + m.w + 1, y + 8, paper)
        for (j in 0 until m.h) for (i in 0 until m.w) if (m.on[j * m.w + i]) put(x0 + 2 + i, top + j, 0x22202A)
    }

    protected fun dimAll(f: Float) {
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

    protected fun sunTimes(dayOfYear: Int, utcOffsetHours: Double): Pair<Double, Double> {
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
    protected fun moonPhase(epochMs: Long): Double {
        val days = epochMs / 86_400_000.0 - 10_962.7618 // days since 2000-01-06 18:14 UTC
        val p = (days / 29.530588853) % 1.0
        return if (p < 0) p + 1 else p
    }
    // ---------- Your car's extras ----------

    /** How dusty the car is, 0 clean to 1. It gathers with real kilometres; rain or a rub cleans it. */
    var carDust = 0f
    /** Called with the new dustiness when the car is rubbed clean by hand. */
    var onCarWiped: ((Float) -> Unit)? = null
    var carPaint = 0
    var sticker = Sticker.NONE
    var cargo = Cargo.NONE
    var passenger = Passenger.NONE

    /** What the frame is repainted with at the end. */
    var look = Look.NORMAL

    /** For previews: dress up for this festival whatever the date. */
    var forceFestival: Festival? = null
    /** Your own special day, from the settings: what its sign says today, or null. */
    var personalSign: String? = null
    protected var festival: Festival? = null
    private var festivalKey = -1

    /** Told when something rare is on screen: a key from [Spotter]. */
    var onSpotted: ((String) -> Unit)? = null
    private val spottedNow = HashSet<String>()
    protected fun spot(key: String) { if (spottedNow.add(key)) onSpotted?.invoke(key) }

    /** Song changes make a little splash of notes; the view counts them up. */
    var songSerial = 0
        set(v) { if (v != field && field != 0) songAt = t; field = v }
    protected var songAt = -99.0

    // ---------- Where the car stands; each world decides ----------

    protected open val carLeft: Int get() = (w * 0.2f).toInt()
    /** The lower edge of the ground the car drives on. */
    protected open val carFloor: Int get() = h * 644 / 1000
    protected val carBaseTop: Int get() = carFloor - 3 - (Sprites.CAR_WHEEL_Y + 6)

    /** The middle of what is worth seeing, for a small picture of this world. */
    internal open fun focus(): Pair<Int, Int> = carLeft + Sprites.CAR_W / 2 to carFloor - 44

    // ---------- What a world can change about the shared parts ----------

    protected open val castsShadow = true
    /** Extra height of the car above the road. */
    protected open val carLift: Double get() = 0.0
    protected open val bySea = false
    protected open val dustyRoad = false
    protected open val moonFace = false
    protected open val cloudWhale = false
    protected open fun drawExtraCloud(lit: Int, shade: Int) {}
    /** Does the pace of this world follow the car? Still places don't move. */
    protected open val moves = true

    protected var dt = 0.0
    protected var epoch = 0L
    /** The moment whose sky is shown, when it isn't now (the day in half a minute, a coming eclipse); 0 for now. */
    var skyMs = 0L
    protected var sunrise = 6.0
    protected var sunset = 18.0

    protected abstract fun drawWorld()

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
        dt = if (lastMs == 0L) 0.0 else ((epochMs - lastMs) / 1000.0).coerceIn(0.0, 0.25)
        lastMs = epochMs
        epoch = if (skyMs != 0L) skyMs else epochMs
        if (dist.isNaN()) { dist = t * V_ROAD; if (!moves) pace = 0.0 }
        // Follow the real car: stop when it stops, pull away gently when it moves again.
        val target = when {
            !moves -> 0.0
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
        val key = year * 400 + month * 31 + dayOfMonth
        if (key != festivalKey) { festivalKey = key; festival = Seasons.on(year, month, dayOfMonth); spottedNow.clear() }
        if (forceFestival != null) festival = forceFestival
        if (festival == null && personalSign != null) festival = Festival.PERSONAL
        cover = weather.cover
        val (sr, ss) = sunTimes(dayOfYear, utcOffsetHours)
        sunrise = sr; sunset = ss
        setupSky(hourOfDay, sr, ss)
        hits.clear()
        sights.clear()
        drawWorld()
        drawFx()
        if (carSaysDark == true && night > 0.3f) dimAll(0.85f)
        // Forget finished touch effects.
        fx.removeAll { t - it.start > 30 || t < it.start - 1 }
        look.apply(this)
    }

    /** The whole sky: gradient, stars, sun and moon, clouds and whatever flies by. */
    protected fun drawSky() {
        drawSkyCached()
        drawStars()
        drawRealSky()
        drawSunAndMoon(hour, sunrise, sunset, epoch)
        drawRainbow()
        drawClouds()
        drawFestivalSky()
        drawSkyEvents()
    }

    // =====================================================================
    // Touch
    // =====================================================================

    /** A tap at scene coordinates (x, y). */
    open fun tap(x: Float, y: Float) { tapShared(x, y) }

    /** The parts of a tap every world answers: things that came by, the car, the sky. */
    protected fun tapShared(x: Float, y: Float): Boolean {
        val cx = x.toDouble()
        val cy = y.toDouble()
        // The latest drawn wins, so the front one answers.
        hits.lastOrNull { x >= it.x0 && x <= it.x1 && y >= it.y0 && y <= it.y1 }?.let { h ->
            if (h.kind == FX_TAP_BILLBOARD) onBillboardTap?.invoke()
            addFx(h.kind, cx, cy)
            return true
        }
        if (onCar(x, y)) {
            carTapTimes.add(t)
            carTapTimes.removeAll { t - it > 2.5 }
            if (carTapTimes.size >= 5) {
                carTapTimes.clear()
                addFx(FX_ABDUCT, cx, cy)
                spot("abducted")
            } else {
                addFx(FX_HOP, cx, cy)
            }
            return true
        }
        if (askSight(cx, cy)) return true
        if (dist2(cx, cy, sunX, sunY) < 18 * 18 && night < 0.6f) { addFx(FX_SUN, cx, cy); spot("sunglasses"); return true }
        if (dist2(cx, cy, moonX, moonY) < 16 * 16 && night > 0.3f) { addFx(FX_MOON, cx, cy); return true }
        for (b in cloudBoxes) {
            if (x >= b[0] && x <= b[2] && y >= b[1] && y <= b[3]) { addFx(FX_CLOUD_RAIN, ((b[0] + b[2]) / 2).toDouble(), b[3].toDouble()); return true }
        }
        if (y < horizon - 2) { addFx(if (night > 0.5f) FX_STAR else FX_BIRDS, cx, cy); return true }
        return false
    }

    /** Names the nearest [sights] to a tap, if one is close enough. */
    protected fun askSight(cx: Double, cy: Double): Boolean {
        val near = sights.minByOrNull { dist2(cx, cy, it.x.toDouble(), it.y.toDouble()) } ?: return false
        if (dist2(cx, cy, near.x.toDouble(), near.y.toDouble()) >= near.r * near.r) return false
        askedSight = near.name; askedAt = t
        return true
    }

    /** Is (x, y) in scene pixels on the car? */
    open fun onCar(x: Float, y: Float) =
        x >= carLeft - 2 && x <= carLeft + Sprites.CAR_W + 2 && y >= carBaseTop - 6 && y <= carFloor

    /** A finger rubbing over the car: wipes the dust off, with suds. */
    fun rubCar(x: Float, y: Float) {
        val e = latestFx(FX_SUDS)
        if (e == null || t - e.start > 0.12) addFx(FX_SUDS, x.toDouble(), y.toDouble())
        if (carDust > 0f) { carDust = max(0f, carDust - 0.05f); onCarWiped?.invoke(carDust); if (carDust == 0f) { addFx(FX_SHINE, x.toDouble(), y.toDouble()); spot("carwash") } }
    }

    /** A horizontal swipe on the road: [dx] in scene pixels, negative = towards the left. */
    open fun swipe(dx: Float) {
        boost = min(10.0, boost + abs(dx) / 25.0)
        addFx(FX_TURBO, carLeft.toDouble(), carBaseTop.toDouble())
    }

    /** True when [y] in scene pixels is where swipes mean turbo. */
    open fun isRoad(y: Float): Boolean = false

    /** Which landscape is showing, or -1 in worlds without any. */
    open fun currentLandscape(): Int = -1

    companion object {
        const val PRAYER_SECONDS = 420.0    // how long the call to prayer glows
        const val SKY_SLOT = 55.0           // at most one sky event per slot
        const val V_ROAD = 16.0             // road speed, scene pixels per second
        /** Size of [albumArt], in pixels on each side. */
        const val ART_SIZE = 16
        internal const val WEEK_MS = 7L * 86_400_000L

        /** The sky events by number, for the settings. */
        val SKY_NAMES = arrayOf("A shooting star", "A satellite", "A plane", "Migrating birds", "Hot-air balloons", "Bats at dusk", "A meteor shower", "A paraglider", "A kite")

        internal const val EV_SHOOTING_STAR = 0
        internal const val EV_SATELLITE = 1
        internal const val EV_PLANE = 2
        internal const val EV_BIRDS = 3
        internal const val EV_BALLOONS = 4
        internal const val EV_BATS = 5
        internal const val EV_METEOR_SHOWER = 6
        internal const val EV_PARAGLIDER = 7
        internal const val EV_KITE = 8

        internal const val FX_HOP = 0
        internal const val FX_ABDUCT = 1
        internal const val FX_SUN = 2
        internal const val FX_MOON = 3
        internal const val FX_STAR = 4
        internal const val FX_BIRDS = 5
        internal const val FX_CLOUD_RAIN = 6
        internal const val FX_SPLASH = 7
        internal const val FX_FLOWER = 8
        internal const val FX_TURBO = 9
        internal const val FX_TAP_TRAFFIC = 10
        internal const val FX_TAP_TRAIN = 11
        internal const val FX_TAP_DOG = 12
        internal const val FX_TAP_BILLBOARD = 13
        internal const val FX_TAP_MOSQUE = 14
        internal const val FX_TAP_BOAT = 15
        internal const val FX_TAP_SIGN = 16
        internal const val FX_SUDS = 17
        internal const val FX_SHINE = 18
        /** Worlds number their own effects from here. */
        internal const val FX_OWN = 40
    }
}
