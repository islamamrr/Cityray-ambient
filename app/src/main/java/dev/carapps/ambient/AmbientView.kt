package dev.carapps.ambient

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import dev.carapps.ambient.scene.PixelFont
import dev.carapps.ambient.scene.PixelWorld
import dev.carapps.ambient.scene.RoadTripScene
import dev.carapps.ambient.scene.Weather
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The whole ambient screen, drawn by hand on a Canvas.
 * Themes: 0 = Minimal, 1 = Gauge, 2 = Aurora, 3 = Road trip (pixel art, see [RoadTripScene]).
 */
class AmbientView(context: Context) : View(context) {

    interface Listener {
        fun onThemeChanged(theme: Int)
        fun onDimChanged(dimmed: Boolean)
        fun onPlayPause()
        fun onNext()
        fun onPrevious()
        fun onRequestAccess()
        fun onOpenSettings()
    }

    private class Palette(
        val bg: Int,
        val text: Int,
        val sub: Int,
        val accent: Int,
        val card: Int,
        val track: Int,
    )

    var listener: Listener? = null

    var themeIndex = 0
        set(v) {
            field = ((v % THEME_COUNT) + THEME_COUNT) % THEME_COUNT
            invalidate()
        }

    var dimmed = false
        set(v) {
            field = v
            invalidate()
        }

    private var nowPlaying: NowPlaying? = null
    private var hasAccess = true
    private var message: String? = null
    private var messageUntil = 0L
    private var dotsUntil = 0L
    private val startTime = System.currentTimeMillis()

    private val palettes = arrayOf(
        // Minimal
        Palette(0xFF050608.toInt(), 0xFFF2F4F8.toInt(), 0xFF7D8596.toInt(), 0xFF9FB4FF.toInt(), 0x14FFFFFF, 0xFF1A1E27.toInt()),
        // Gauge
        Palette(0xFF07090E.toInt(), 0xFFFFFFFF.toInt(), 0xFF5F6779.toInt(), 0xFFFF5A36.toInt(), 0x12FFFFFF, 0xFF161B27.toInt()),
        // Aurora
        Palette(0xFF040714.toInt(), 0xFFFFFFFF.toInt(), 0xFFB9C3E6.toInt(), 0xFF64FFDA.toInt(), 0x1FFFFFFF, 0x33FFFFFF),
        // Road trip: a dark glassy card so it reads over the scene.
        Palette(0xFF0B0E1A.toInt(), 0xFFF7F3EA.toInt(), 0xFFC9D2E6.toInt(), 0xFFFFD27A.toInt(), 0x9E0B0E1A.toInt(), 0x33FFFFFF),
    )

    /** Outside temperature from the car, shown on the Road trip theme and used for its weather. */
    var outsideTempC = Float.NaN
        set(v) {
            field = v
            scene?.outsideTempC = v
        }

    /** The car's light sensor says it is dark. Dims the Road trip scene a little. */
    var carSaysDark: Boolean? = null
        set(v) {
            field = v
            scene?.carSaysDark = v
        }

    /** The weather the Road trip scene shows, and a short note on where it came from. */
    var weather = Weather.CLEAR
        set(v) {
            field = v
            scene?.weather = v
        }
    var weatherSource = ""
    var windKmh = 10f
        set(v) {
            field = v
            scene?.windKmh = v
        }

    /** What the real car is doing, mirrored by the Road trip car. Null on a phone. */
    var car: CarWatcher.State? = null

    /** A short line under the date, such as "Asr 14:42  ·  Trip 23 km". Empty hides it. */
    var infoLine = ""
    /** UTC offset (hours) matching the wall clock, for sunrise and sunset; NaN uses the device's. */
    var sunOffsetH = Double.NaN

    /** A place the car just reached, and when (epoch ms), for the welcome sign. */
    var placeName: String? = null
    var placeAtMs = 0L

    /** Seconds since the last call to prayer, or NaN. */
    var prayerAge = Double.NaN

    /** -1 for a changing landscape, otherwise one of RoadTripScene.DESERT..HILLS. */
    var landscape = -1
        set(v) {
            field = v
            scene?.landscapeOverride = v
        }

    // Road trip: the scene is drawn small and scaled up by a whole number, without smoothing.
    private var scene: RoadTripScene? = null
    private var sceneBitmap: Bitmap? = null
    private var sceneScale = 6
    private val sceneDst = RectF()
    private val pixelPaint = Paint() // no FILTER_BITMAP_FLAG: keep the pixels crisp
    private val shadowPaint = Paint().apply { color = 0x6E10142A }

    private val thin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val condensedBold = Typeface.create("sans-serif-condensed", Typeface.BOLD)

    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val smallPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val artRect = RectF()

    // Touch targets, in screen coordinates.
    private val prevHit = RectF()
    private val playHit = RectF()
    private val nextHit = RectF()
    private val accessHit = RectF()

    private var blobShaders: Array<RadialGradient> = emptyArray()
    private var blobRadius = 0f

    private val datePattern: String by lazy {
        DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM")
    }

    private val tick = Runnable { invalidate() }

    fun setNowPlaying(np: NowPlaying?, access: Boolean) {
        nowPlaying = np
        hasAccess = access
        invalidate()
    }

    fun flashMessage(text: String, durationMs: Long = 4000L) {
        message = text
        messageUntil = System.currentTimeMillis() + durationMs
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w > 0 && h > 0) {
            // About 360 scene pixels across a portrait screen (3x on a 1080-wide screen).
            sceneScale = max(2, Math.round(min(w, h) / 360f))
            val sw = (w + sceneScale - 1) / sceneScale
            val sh = (h + sceneScale - 1) / sceneScale
            scene = RoadTripScene(sw, sh).also {
                it.outsideTempC = outsideTempC
                it.carSaysDark = carSaysDark
                it.weather = weather
                it.windKmh = windKmh
                it.landscapeOverride = landscape
                it.onBillboardTap = { listener?.onNext() }
            }
            sceneBitmap?.recycle()
            sceneBitmap = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            sceneDst.set(0f, 0f, (sw * sceneScale).toFloat(), (sh * sceneScale).toFloat())
        }
        blobRadius = max(w, h) * 0.55f
        val colors = intArrayOf(0xFF1DE9B6.toInt(), 0xFF7C4DFF.toInt(), 0xFF2979FF.toInt())
        blobShaders = Array(colors.size) { i ->
            val c = colors[i]
            RadialGradient(
                0f, 0f, blobRadius,
                intArrayOf(Color.argb(115, Color.red(c), Color.green(c), Color.blue(c)), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP,
            )
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // Layout unit: the width on a portrait screen, but never so big that things overflow.
        val u = min(w, h * 0.62f)
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()
        val p = palettes[themeIndex]

        canvas.drawColor(p.bg)
        if (themeIndex == 2) drawAuroraBackground(canvas, w, h, now)
        if (themeIndex == 3) drawRoadTripBackground(canvas, now, cal)

        // Burn-in protection: nudge everything a few pixels each minute.
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val shift = u * 0.012f
        var dx = (sin(minuteOfDay * 1.7) * shift).toFloat()
        var dy = (cos(minuteOfDay * 1.3) * shift).toFloat()
        if (themeIndex == 3) {
            // Stay on the scene's pixel grid.
            dx = Math.round(dx / sceneScale) * sceneScale.toFloat()
            dy = Math.round(dy / sceneScale) * sceneScale.toFloat()
        }

        canvas.save()
        canvas.translate(dx, dy)
        when (themeIndex) {
            0 -> drawMinimal(canvas, w, h, u, cal, p)
            1 -> drawGauge(canvas, w, h, u, cal, p)
            2 -> drawAuroraClock(canvas, w, h, u, cal, p)
            else -> drawPixelClock(canvas, w, h, u, cal, p)
        }
        drawMedia(canvas, w, h, u, p, dx, dy)
        canvas.restore()

        if (dimmed) canvas.drawColor(0xA6000000.toInt())
        drawOverlays(canvas, w, h, u, now, p)

        // Minimal only needs a redraw once a second; Gauge and Aurora run at ~30 fps.
        // Road trip moves the road one scene pixel per frame at 15 fps.
        val animating = themeIndex != 0 || now < dotsUntil || now < messageUntil
        val delay = when {
            !animating -> 1000L - (now % 1000L)
            themeIndex == 3 && now >= dotsUntil && now >= messageUntil -> 66L
            else -> 33L
        }
        removeCallbacks(tick)
        postDelayed(tick, delay)
    }

    // ---------- Themes ----------

    private fun drawMinimal(c: Canvas, w: Float, h: Float, u: Float, cal: Calendar, p: Palette) {
        val cy = h * 0.34f
        timePaint.typeface = thin
        timePaint.color = p.text
        timePaint.textSize = u * 0.32f
        c.drawText(timeText(cal), w / 2, cy, timePaint)

        datePaint.typeface = light
        datePaint.color = p.sub
        datePaint.textSize = u * 0.05f
        c.drawText(dateText(cal), w / 2, cy + u * 0.11f, datePaint)

        // A hairline that fills up over the minute.
        val lineW = u * 0.5f
        val lx = (w - lineW) / 2
        val ly = cy + u * 0.17f
        val lh = max(2f, u * 0.003f)
        fill.shader = null
        fill.color = p.track
        c.drawRect(lx, ly, lx + lineW, ly + lh, fill)
        fill.color = p.accent
        c.drawRect(lx, ly, lx + lineW * (cal.get(Calendar.SECOND) / 59f), ly + lh, fill)
    }

    private fun drawGauge(c: Canvas, w: Float, h: Float, u: Float, cal: Calendar, p: Palette) {
        val cx = w / 2
        val cy = h * 0.36f
        val r = u * 0.40f
        val start = 135f
        val sweep = 270f
        val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f

        rect.set(cx - r, cy - r, cx + r, cy + r)
        stroke.shader = null
        stroke.strokeWidth = u * 0.03f
        stroke.color = p.track
        c.drawArc(rect, start, sweep, false, stroke)
        stroke.color = p.accent
        c.drawArc(rect, start, sweep * sec / 60f, false, stroke)

        // Tachometer-style ticks and labels, counting seconds.
        val outer = r - u * 0.045f
        smallPaint.textAlign = Paint.Align.CENTER
        smallPaint.typeface = condensedBold
        smallPaint.textSize = u * 0.034f
        smallPaint.color = p.sub
        for (i in 0..60) {
            val a = Math.toRadians((start + sweep * i / 60f).toDouble())
            val ca = cos(a).toFloat()
            val sa = sin(a).toFloat()
            val major = i % 10 == 0
            val len = when {
                major -> u * 0.05f
                i % 5 == 0 -> u * 0.03f
                else -> u * 0.015f
            }
            stroke.strokeWidth = if (major) u * 0.007f else u * 0.0035f
            stroke.color = if (i <= sec) p.text else p.sub
            c.drawLine(cx + ca * outer, cy + sa * outer, cx + ca * (outer - len), cy + sa * (outer - len), stroke)
            if (major) {
                val lr = outer - u * 0.09f
                c.drawText(i.toString(), cx + ca * lr, cy + sa * lr + smallPaint.textSize * 0.35f, smallPaint)
            }
        }

        // Needle tip.
        val a = Math.toRadians((start + sweep * sec / 60f).toDouble())
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        stroke.color = p.accent
        stroke.strokeWidth = u * 0.012f
        c.drawLine(cx + ca * r * 0.8f, cy + sa * r * 0.8f, cx + ca * (r + u * 0.02f), cy + sa * (r + u * 0.02f), stroke)

        timePaint.typeface = condensedBold
        timePaint.color = p.text
        timePaint.textSize = u * 0.2f
        c.drawText(timeText(cal), cx, cy + u * 0.07f, timePaint)

        datePaint.typeface = light
        datePaint.color = p.sub
        datePaint.textSize = u * 0.036f
        c.drawText(dateText(cal), cx, cy + r * 0.84f, datePaint)
    }

    private fun drawAuroraBackground(c: Canvas, w: Float, h: Float, now: Long) {
        if (blobShaders.isEmpty()) return
        val t = (now - startTime) / 1000.0
        val xs = floatArrayOf(
            (w * (0.25 + 0.25 * sin(t * 0.071))).toFloat(),
            (w * (0.75 + 0.22 * sin(t * 0.053 + 2.0))).toFloat(),
            (w * (0.50 + 0.30 * cos(t * 0.041 + 1.0))).toFloat(),
        )
        val ys = floatArrayOf(
            (h * (0.22 + 0.14 * cos(t * 0.047))).toFloat(),
            (h * (0.48 + 0.16 * sin(t * 0.061 + 1.0))).toFloat(),
            (h * (0.80 + 0.12 * sin(t * 0.037 + 3.0))).toFloat(),
        )
        fill.color = Color.WHITE
        for (i in blobShaders.indices) {
            fill.shader = blobShaders[i]
            c.save()
            c.translate(xs[i], ys[i])
            c.drawCircle(0f, 0f, blobRadius, fill)
            c.restore()
        }
        fill.shader = null
    }

    private fun drawAuroraClock(c: Canvas, w: Float, h: Float, u: Float, cal: Calendar, p: Palette) {
        val cy = h * 0.36f
        timePaint.typeface = light
        timePaint.color = p.text
        timePaint.textSize = u * 0.30f
        c.drawText(timeText(cal), w / 2, cy, timePaint)

        datePaint.typeface = light
        datePaint.color = p.sub
        datePaint.textSize = u * 0.05f
        c.drawText(dateText(cal), w / 2, cy + u * 0.11f, datePaint)
    }

    private fun drawRoadTripBackground(c: Canvas, now: Long, cal: Calendar) {
        val sc = scene ?: return
        val bmp = sceneBitmap ?: return
        val hour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0 +
            cal.get(Calendar.SECOND) / 3600.0
        // The place's own UTC offset, not the head unit's time zone, which may be left on China.
        val offsetH = if (sunOffsetH.isNaN()) TimeZone.getDefault().getOffset(now) / 3_600_000.0 else sunOffsetH
        sc.musicPlaying = nowPlaying?.isPlaying == true
        sc.albumArt = artPixels(nowPlaying?.art)
        sc.prayerAge = prayerAge
        sc.placeName = placeName
        sc.placeAge = if (placeName == null) Double.NaN else (now - placeAtMs) / 1000.0
        val k = car
        if (k != null) {
            // In Park the scene keeps driving; in gear it follows the car and stops when it stops.
            sc.carSpeedKmh = if (k.gear == dev.carapps.car.CarDecode.Gear.P) Float.NaN else k.speedKmh
            sc.brakeOn = k.brake
            sc.lowBeam = k.lowBeam
            sc.highBeam = k.highBeam
            sc.fogLights = k.fog
            sc.reverseOn = k.reverse || k.gear == dev.carapps.car.CarDecode.Gear.R
            sc.turnLeft = k.turnLeft
            sc.turnRight = k.turnRight
            sc.wipers = k.wipers
            sc.windowFront = k.windowFront
            sc.windowRear = k.windowRear
            sc.horn = k.horn
        }
        sc.render(
            now, hour, cal.get(Calendar.DAY_OF_YEAR), offsetH, cal.get(Calendar.DAY_OF_WEEK),
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH),
        )
        bmp.setPixels(sc.pixels, 0, sc.w, 0, 0, sc.w, sc.h)
        c.drawBitmap(bmp, null, sceneDst, pixelPaint)
    }

    private var artSource: Bitmap? = null
    private var artCache: IntArray? = null

    /** The cover shrunk to the billboard's size, recomputed only when the cover changes. */
    private fun artPixels(art: Bitmap?): IntArray? {
        if (art == null || art.isRecycled) { artSource = null; artCache = null; return null }
        if (art === artSource) return artCache
        artSource = art
        artCache = runCatching {
            val n = PixelWorld.ART_SIZE
            val small = Bitmap.createScaledBitmap(art, n, n, true)
            val px = IntArray(n * n)
            small.getPixels(px, 0, n, 0, 0, n, n)
            if (small !== art) small.recycle()
            for (i in px.indices) px[i] = px[i] and 0xFFFFFF
            px
        }.getOrNull()
        return artCache
    }

    private fun drawPixelClock(c: Canvas, w: Float, h: Float, u: Float, cal: Calendar, p: Palette) {
        val s = sceneScale
        // Each font pixel is a whole number of scene pixels, so the clock sits on the same grid.
        val block = max(1, Math.round(u * 0.03f / s)) * s
        val text = timeText(cal)
        val tw = PixelFont.width(text) * block
        val x0 = ((w - tw) / 2f / s).toInt() * s.toFloat()
        val y0 = (h * 0.21f / s).toInt() * s.toFloat()
        val b = block.toFloat()
        PixelFont.forEachPixel(text) { col, row ->
            c.drawRect(x0 + col * b + 2 * s, y0 + row * b + 2 * s, x0 + col * b + b + 2 * s, y0 + row * b + b + 2 * s, shadowPaint)
        }
        fill.shader = null
        fill.color = p.text
        PixelFont.forEachPixel(text) { col, row ->
            c.drawRect(x0 + col * b, y0 + row * b, x0 + col * b + b, y0 + row * b + b, fill)
        }

        datePaint.typeface = medium
        datePaint.color = 0xEEFFFFFF.toInt()
        datePaint.textSize = u * 0.04f
        datePaint.setShadowLayer(1f, s / 2f, s / 2f, 0x99101428.toInt())
        val temp = outsideTempC
        val sb = StringBuilder(dateText(cal))
        if (!temp.isNaN()) sb.append("  ·  ").append(Math.round(temp)).append("°")
        if (weather != Weather.CLEAR || weatherSource.isNotEmpty()) sb.append("  ").append(weather.label)
        val date = sb.toString()
        c.drawText(date, w / 2, y0 + PixelFont.HEIGHT * b + u * 0.08f, datePaint)
        if (infoLine.isNotEmpty()) {
            datePaint.typeface = light
            datePaint.textSize = u * 0.033f
            datePaint.color = 0xDDFFFFFF.toInt()
            c.drawText(infoLine, w / 2, y0 + PixelFont.HEIGHT * b + u * 0.135f, datePaint)
        }
        datePaint.clearShadowLayer()
    }

    // ---------- Now playing ----------

    private fun drawMedia(c: Canvas, w: Float, h: Float, u: Float, p: Palette, dx: Float, dy: Float) {
        prevHit.setEmpty()
        playHit.setEmpty()
        nextHit.setEmpty()
        accessHit.setEmpty()
        val top = h * if (themeIndex == 3) 0.705f else 0.66f

        if (!hasAccess) {
            smallPaint.textAlign = Paint.Align.CENTER
            smallPaint.typeface = light
            smallPaint.textSize = u * 0.032f
            smallPaint.color = p.sub
            val y = top + u * 0.1f
            c.drawText("Tap here to show what's playing", w / 2, y, smallPaint)
            accessHit.set(w * 0.1f, y - u * 0.08f, w * 0.9f, y + u * 0.05f)
            accessHit.offset(dx, dy)
            return
        }
        val np = nowPlaying ?: return

        // A compact card: cover on the left, title and artist, and small controls under them.
        val cardW = u * 0.84f
        val cardH = u * 0.25f
        val left = (w - cardW) / 2
        rect.set(left, top, left + cardW, top + cardH)
        val radius = u * 0.028f
        fill.shader = null
        fill.color = p.card
        c.drawRoundRect(rect, radius, radius, fill)
        stroke.shader = null
        stroke.strokeWidth = max(1.5f, u * 0.0018f)
        stroke.color = 0x22FFFFFF
        c.drawRoundRect(rect, radius, radius, stroke)

        val pad = u * 0.03f
        val artSize = cardH - pad * 2
        artRect.set(rect.left + pad, rect.top + pad, rect.left + pad + artSize, rect.top + pad + artSize)
        val corner = u * 0.018f
        val art = np.art
        if (art != null && !art.isRecycled) {
            c.save()
            path.reset()
            path.addRoundRect(artRect, corner, corner, Path.Direction.CW)
            c.clipPath(path)
            c.drawBitmap(art, null, artRect, bitmapPaint)
            c.restore()
        } else {
            fill.color = p.track
            c.drawRoundRect(artRect, corner, corner, fill)
            smallPaint.textAlign = Paint.Align.CENTER
            smallPaint.typeface = light
            smallPaint.textSize = artSize * 0.42f
            smallPaint.color = p.accent
            c.drawText("♪", artRect.centerX(), artRect.centerY() + artSize * 0.15f, smallPaint)
        }

        val tx = artRect.right + pad
        val tw = rect.right - pad - tx
        val eqW = if (np.isPlaying) u * 0.05f else 0f
        titlePaint.typeface = medium
        titlePaint.textSize = u * 0.044f
        titlePaint.color = p.text
        c.drawText(fit(np.title, titlePaint, tw - eqW), tx, artRect.top + u * 0.045f, titlePaint)

        artistPaint.typeface = light
        artistPaint.textSize = u * 0.033f
        artistPaint.color = p.sub
        c.drawText(fit(np.artist, artistPaint, tw), tx, artRect.top + u * 0.092f, artistPaint)

        if (np.isPlaying) drawEqualizer(c, rect.right - pad - eqW * 0.8f, artRect.top + u * 0.01f, eqW * 0.8f, u * 0.035f, p)

        // Controls: small icons, but generous touch targets.
        val cy = artRect.bottom - u * 0.04f
        val s = u * 0.032f
        val gap = u * 0.12f
        val px = tx + u * 0.04f
        drawPrev(c, px, cy, s, p)
        drawPlayPause(c, px + gap, cy, s * 1.3f, np.isPlaying, p)
        drawNext(c, px + gap * 2, cy, s, p)

        val hr = u * 0.06f
        prevHit.set(px - hr, cy - hr, px + hr, cy + hr)
        playHit.set(px + gap - hr, cy - hr, px + gap + hr, cy + hr)
        nextHit.set(px + gap * 2 - hr, cy - hr, px + gap * 2 + hr, cy + hr)
        prevHit.offset(dx, dy)
        playHit.offset(dx, dy)
        nextHit.offset(dx, dy)
    }

    /** Three little bars bouncing while music plays. */
    private fun drawEqualizer(c: Canvas, x: Float, y: Float, w: Float, h: Float, p: Palette) {
        val t = (System.currentTimeMillis() % 100_000L) / 1000.0
        val bw = w / 5f
        fill.color = p.accent
        for (i in 0 until 3) {
            val f = (0.35 + 0.65 * abs(sin(t * (2.1 + i * 0.7) + i * 1.3))).toFloat()
            val bx = x + i * bw * 2
            c.drawRect(bx, y + h * (1 - f), bx + bw, y + h, fill)
        }
    }

    private fun drawPrev(c: Canvas, x: Float, y: Float, s: Float, p: Palette) {
        fill.color = p.text
        path.reset()
        path.moveTo(x + s * 0.55f, y - s * 0.6f)
        path.lineTo(x - s * 0.25f, y)
        path.lineTo(x + s * 0.55f, y + s * 0.6f)
        path.close()
        c.drawPath(path, fill)
        c.drawRect(x - s * 0.55f, y - s * 0.6f, x - s * 0.35f, y + s * 0.6f, fill)
    }

    private fun drawNext(c: Canvas, x: Float, y: Float, s: Float, p: Palette) {
        fill.color = p.text
        path.reset()
        path.moveTo(x - s * 0.55f, y - s * 0.6f)
        path.lineTo(x + s * 0.25f, y)
        path.lineTo(x - s * 0.55f, y + s * 0.6f)
        path.close()
        c.drawPath(path, fill)
        c.drawRect(x + s * 0.35f, y - s * 0.6f, x + s * 0.55f, y + s * 0.6f, fill)
    }

    private fun drawPlayPause(c: Canvas, x: Float, y: Float, r: Float, playing: Boolean, p: Palette) {
        fill.color = p.text
        c.drawCircle(x, y, r, fill)
        fill.color = p.bg
        val s = r * 0.42f
        if (playing) {
            c.drawRect(x - s * 0.75f, y - s, x - s * 0.2f, y + s, fill)
            c.drawRect(x + s * 0.2f, y - s, x + s * 0.75f, y + s, fill)
        } else {
            path.reset()
            path.moveTo(x - s * 0.6f, y - s)
            path.lineTo(x + s, y)
            path.lineTo(x - s * 0.6f, y + s)
            path.close()
            c.drawPath(path, fill)
        }
    }

    // ---------- Overlays ----------

    private fun drawOverlays(c: Canvas, w: Float, h: Float, u: Float, now: Long, p: Palette) {
        if (now < dotsUntil) {
            val y = h - u * 0.06f
            for (i in 0 until THEME_COUNT) {
                fill.color = p.text
                fill.alpha = if (i == themeIndex) 230 else 70
                c.drawCircle(w / 2 + (i - (THEME_COUNT - 1) / 2f) * u * 0.04f, y, u * 0.009f, fill)
            }
            fill.alpha = 255
            smallPaint.textAlign = Paint.Align.CENTER
            smallPaint.typeface = medium
            smallPaint.textSize = u * 0.03f
            smallPaint.color = p.sub
            c.drawText(THEME_NAMES[themeIndex], w / 2, y - u * 0.035f, smallPaint)
        }
        val msg = message
        if (msg != null && now < messageUntil) {
            smallPaint.textAlign = Paint.Align.CENTER
            smallPaint.typeface = medium
            smallPaint.textSize = u * 0.032f
            smallPaint.color = p.text
            c.drawText(fit(msg, smallPaint, w * 0.92f), w / 2, u * 0.1f, smallPaint)
        }
    }

    // ---------- Touch ----------

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean = controlTap(e.x, e.y)

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (onControl(e.x, e.y)) return false
            toggleDim()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            listener?.onOpenSettings()
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            val start = e1 ?: return false
            return themeSwipe(e2.x - start.x, e2.y - start.y)
        }
    })

    private fun controlTap(x: Float, y: Float): Boolean {
        val l = listener ?: return false
        when {
            playHit.contains(x, y) -> l.onPlayPause()
            prevHit.contains(x, y) -> l.onPrevious()
            nextHit.contains(x, y) -> l.onNext()
            accessHit.contains(x, y) -> l.onRequestAccess()
            else -> return false
        }
        return true
    }

    private fun themeSwipe(dx: Float, dy: Float): Boolean {
        if (abs(dx) > abs(dy) && abs(dx) > width * 0.12f) {
            themeIndex += if (dx < 0) 1 else -1
            listener?.onThemeChanged(themeIndex)
            dotsUntil = System.currentTimeMillis() + 2000L
            invalidate()
            return true
        }
        return false
    }

    private fun toggleDim() {
        dimmed = !dimmed
        listener?.onDimChanged(dimmed)
    }

    private fun onControl(x: Float, y: Float): Boolean =
        playHit.contains(x, y) || prevHit.contains(x, y) || nextHit.contains(x, y) || accessHit.contains(x, y)

    // Road trip handles touches itself, so taps are instant (no waiting to rule out a double
    // tap) and the scene can be played with: tap things, swipe the road for a burst of speed.
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var longPressed = false
    private val longPress = Runnable {
        longPressed = true
        listener?.onOpenSettings()
    }

    private fun roadTripTouch(e: MotionEvent): Boolean {
        val slop = width * 0.03f
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; downTime = System.currentTimeMillis()
                longPressed = false
                postDelayed(longPress, 650L)
            }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (longPressed) return true
                val dx = e.x - downX
                val dy = e.y - downY
                if (abs(dx) < slop && abs(dy) < slop) {
                    if (!controlTap(e.x, e.y)) {
                        scene?.tap(e.x / sceneScale, e.y / sceneScale)
                        invalidate()
                    }
                } else {
                    val sc = scene
                    if (sc != null && abs(dx) > abs(dy) && sc.isRoad(downY / sceneScale)) {
                        sc.swipe(dx / sceneScale)
                    } else {
                        themeSwipe(dx, dy)
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean =
        if (themeIndex == 3) roadTripTouch(event) else gestures.onTouchEvent(event) || super.onTouchEvent(event)

    // ---------- Helpers ----------

    private fun timeText(cal: Calendar): String {
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        return DateFormat.format(pattern, cal).toString()
    }

    private fun dateText(cal: Calendar): String = DateFormat.format(datePattern, cal).toString()

    private fun fit(text: String, paint: TextPaint, maxWidth: Float): String =
        TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()

    companion object {
        const val THEME_COUNT = 4
        private val THEME_NAMES = arrayOf("Minimal", "Gauge", "Aurora", "Road trip")
    }
}
