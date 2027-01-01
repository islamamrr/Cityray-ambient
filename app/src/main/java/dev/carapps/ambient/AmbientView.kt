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
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import dev.carapps.ambient.scene.CampWorld
import dev.carapps.ambient.scene.Speech
import dev.carapps.ambient.scene.Cargo
import dev.carapps.ambient.scene.Festival
import dev.carapps.ambient.scene.Arcade
import dev.carapps.ambient.scene.BalloonWorld
import dev.carapps.ambient.scene.BazaarWorld
import dev.carapps.ambient.scene.CornicheWorld
import dev.carapps.ambient.scene.TrainWorld
import dev.carapps.ambient.scene.FerryWorld
import dev.carapps.ambient.scene.HopGame
import dev.carapps.ambient.scene.Look
import dev.carapps.ambient.scene.MapWorld
import dev.carapps.ambient.scene.MoonWorld
import dev.carapps.ambient.scene.News
import dev.carapps.ambient.scene.NewsWorld
import dev.carapps.ambient.scene.OvertakeGame
import dev.carapps.ambient.scene.Passenger
import dev.carapps.ambient.scene.PixelFont
import dev.carapps.ambient.scene.PixelWorld
import dev.carapps.ambient.scene.ReefWorld
import dev.carapps.ambient.scene.RoadTripScene
import dev.carapps.ambient.scene.RoofWorld
import dev.carapps.ambient.scene.SeatWorld
import dev.carapps.ambient.scene.Sticker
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
 * Themes: 0 = Minimal, 1 = Gauge, 2 = Aurora, and from [FIRST_WORLD] on the pixel worlds: the
 * road trip, a Cairo rooftop, a desert camp, the Red Sea, the moon and a map of Egypt.
 */
class AmbientView(context: Context) : View(context) {

    init { if (Speech.render == null) Speech.render = ::arabicPixels }

    /** Draws one line of Arabic with the system font at [Speech.SIZE] pixels, as sharp on/off pixels. */
    private fun arabicPixels(text: String): Speech.Mask? {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = Speech.SIZE; typeface = Typeface.DEFAULT_BOLD; color = Color.BLACK; textLocale = java.util.Locale("ar", "EG") }
        val fm = p.fontMetricsInt
        val w = kotlin.math.ceil(p.measureText(text)).toInt() + 2
        val h = fm.descent - fm.ascent + 2
        if (w <= 2 || h <= 0) return null
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).drawText(text, 1f, -fm.ascent.toFloat() + 1, p)
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); b.recycle()
        val on = BooleanArray(w * h) { (px[it] ushr 24) > 110 }
        // Trim empty rows, so the bubble hugs the letters.
        val rows = (0 until h).filter { y -> (0 until w).any { on[y * w + it] } }
        if (rows.isEmpty()) return null
        val y0 = rows.first(); val y1 = rows.last(); val hh = y1 - y0 + 1
        return Speech.Mask(w, hh, BooleanArray(w * hh) { on[(y0 + it / w) * w + it % w] })
    }

    interface Listener {
        fun onThemeChanged(theme: Int)
        fun onDimChanged(dimmed: Boolean)
        fun onPlayPause()
        fun onNext()
        fun onPrevious()
        fun onRequestAccess()
        fun onOpenSettings()
        /** Something rare was on screen; [key] is one of the Spotter's. */
        fun onSpotted(key: String)
        /** The car was rubbed: how much dust is left on it, 0..1. */
        fun onCarWiped(dust: Float)
        fun onGameOver(kind: Int, score: Int)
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

    /** Themes that swiping passes over. The one on show always counts as shown. */
    var hiddenThemes: Set<Int> = emptySet()

    private fun nextTheme(step: Int): Int {
        var i = themeIndex
        repeat(THEME_COUNT) {
            i = Math.floorMod(i + step, THEME_COUNT)
            if (i !in hiddenThemes) return i
        }
        return themeIndex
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
        // The worlds: a dark glassy card so it reads over the scene.
        Palette(0xFF0B0E1A.toInt(), 0xFFF7F3EA.toInt(), 0xFFC9D2E6.toInt(), 0xFFFFD27A.toInt(), 0x9E0B0E1A.toInt(), 0x33FFFFFF),
    )

    // ---------- What the worlds are told ----------

    /** Outside temperature, shown under the clock and used for the breath of the exhaust. */
    var outsideTempC = Float.NaN
    /** The car's light sensor says it is dark. Dims the scene a little. */
    var carSaysDark: Boolean? = null
    /** The weather the worlds show, and a short note on where it came from. */
    var weather = Weather.CLEAR
    var weatherSource = ""
    var windKmh = 10f

    /** What the real car is doing, mirrored by the drawn one. Null on a phone. */
    var car: CarWatcher.State? = null

    /** A short line under the date, such as "Asr 14:42  ·  Trip 23 km". Empty hides it. */
    var infoLine = ""
    /** UTC offset (hours) matching the wall clock, for sunrise and sunset; NaN uses the device's. */
    var sunOffsetH = Double.NaN
    /** Where the sky is computed for. */
    var skyLat = 30.04
    var skyLon = 31.24

    /** A place the car just reached, and when (epoch ms), for the welcome sign. */
    var placeName: String? = null
    var placeAtMs = 0L

    /** Seconds since the last call to prayer, and since today's Maghrib, or NaN. */
    var prayerAge = Double.NaN
    var maghribAge = Double.NaN

    /** -1 for a changing landscape, otherwise one of RoadTripScene.LANDSCAPE_NAMES. */
    var landscape = -1
    /** Kilometres on the grand tour, and whether the road trip's landscape follows it. */
    var tourKm = 0.0
    var roadFollowsTour = false
    /** Where the real car is, if the phone shares it, and the saved places for the map. */
    var hereLat = Double.NaN
    var hereLon = Double.NaN
    var pins: List<Triple<String, Double, Double>> = emptyList()

    var look = Look.NORMAL
    var carPaint = 0
    var cargo = Cargo.NONE
    var sticker = Sticker.NONE
    var passenger = Passenger.NONE
    var carDust = 0f
    /** The sign for a special day of your own today, or null. */
    var personalSign: String? = null

    // ---------- Showing another moment for a while ----------

    /** A moment, a weather or a festival shown for [seconds] instead of the real one. */
    class Demo(
        val label: String, val seconds: Int = 45,
        /** Wall-clock start (in the device's time zone), and how much faster than real time it runs. */
        val atMs: Long = 0L, val speed: Double = 1.0,
        val weather: Weather? = null, val festival: Festival? = null, val landscape: Int = -1,
        val lat: Double = Double.NaN, val lon: Double = Double.NaN, val maghribAge: Double = Double.NaN,
        /** Run once the right world is up. */
        val start: (PixelWorld) -> Unit = {},
    )

    private var demo: Demo? = null
    private var demoAt = 0L
    private var demoStarted = false

    fun show(d: Demo) {
        demo = d; demoAt = System.currentTimeMillis(); demoStarted = false
        if (d.landscape >= 0) (worlds[ROAD] as? RoadTripScene)?.cutTo(d.landscape)
        flashMessage(d.label, 3500)
    }

    /** A whole day in half a minute, starting from now. */
    fun playDay() = show(Demo("One day in 40 seconds", seconds = 40, atMs = System.currentTimeMillis(), speed = 2160.0))

    /** The moment on screen: now, or the demo's. */
    private fun shownTime(now: Long): Long {
        val d = demo ?: return now
        return (if (d.atMs != 0L) d.atMs else demoAt) + ((now - demoAt) * d.speed).toLong()
    }

    // ---------- The pixel worlds ----------

    // Drawn small and scaled up by a whole number, without smoothing. A world is built the first
    // time it is shown, off the main thread, and kept.
    private val worlds = arrayOfNulls<PixelWorld>(THEME_COUNT)
    private val building = BooleanArray(THEME_COUNT)
    private var game: PixelWorld? = null // an Arcade, or the road of news
    private var sceneBitmap: Bitmap? = null
    private var sceneScale = 6
    private var sceneW = 0
    private var sceneH = 0

    private val inWorld get() = themeIndex >= FIRST_WORLD || game != null
    private val world: PixelWorld? get() = game ?: worlds[themeIndex]

    private fun worldFor(theme: Int): PixelWorld? {
        worlds[theme]?.let { return it }
        if (building[theme] || sceneW == 0) return null
        building[theme] = true
        val sw = sceneW; val sh = sceneH
        Thread({
            val made = runCatching {
                when (theme) {
                    ROAD -> RoadTripScene(sw, sh)
                    ROOF -> RoofWorld(sw, sh)
                    BAZAAR -> BazaarWorld(sw, sh)
                    TRAIN -> TrainWorld(sw, sh)
                    BALLOON -> BalloonWorld(sw, sh)
                    CORNICHE -> CornicheWorld(sw, sh)
                    CAMP -> CampWorld(sw, sh)
                    FERRY -> FerryWorld(sw, sh)
                    REEF -> ReefWorld(sw, sh)
                    MOON -> MoonWorld(sw, sh)
                    SEAT -> SeatWorld(sw, sh)
                    else -> MapWorld(sw, sh)
                }
            }.getOrNull()
            post {
                building[theme] = false
                if (made != null && sw == sceneW && sh == sceneH) { connect(made); worlds[theme] = made }
                invalidate()
            }
        }, "world-$theme").start()
        return null
    }

    private fun connect(w: PixelWorld) {
        w.onBillboardTap = { listener?.onNext() }
        // What a demo shows doesn't count.
        w.onSpotted = { if (demo == null) listener?.onSpotted(it) }
        w.onCarWiped = { carDust = it; listener?.onCarWiped(it) }
        if (w is RoofWorld) w.onRadio = { listener?.onPlayPause() }
    }

    /** Which landscape the road trip shows now, or -1. */
    fun currentLandscape(): Int = worlds[ROAD]?.currentLandscape() ?: -1

    /** Starts game [kind] (see [GAME_NAMES]). */
    fun startGame(kind: Int, best: Int) {
        if (sceneW == 0) return
        val g = if (kind == 1) OvertakeGame(sceneW, sceneH) else HopGame(sceneW, sceneH)
        connect(g)
        (g as Arcade).best = best
        g.onOver = { sc -> listener?.onGameOver(kind, sc) }
        game = g
        invalidate()
    }

    /** Opens the road of news; [found] says which secrets are out, [onGo] gets the screen that was tapped. */
    fun startNews(found: (String) -> Boolean, onGo: (News.Stop) -> Unit): NewsWorld? {
        if (sceneW == 0) return null
        demo = null
        val n = NewsWorld(sceneW, sceneH, found)
        connect(n)
        n.onGo = onGo
        n.onLeave = { stopGame() }
        game = n
        invalidate()
        return n
    }

    /** Is the world on screen built yet? */
    internal fun currentWorldReady() = world != null

    fun stopGame() { game = null; invalidate() }
    val playing get() = game != null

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
    private val clockHit = RectF()

    private var blobShaders: Array<RadialGradient> = emptyArray()
    private var blobRadius = 0f

    private val datePattern: String by lazy {
        DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM")
    }

    private val tick = Runnable { invalidate() }

    fun setNowPlaying(np: NowPlaying?, access: Boolean) {
        nowPlaying = np
        hasAccess = access
        val key = if (np == null) "" else np.title + "|" + np.artist
        if (key != songKey) { songKey = key; if (key.isNotEmpty()) songSerial++ }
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
            sceneW = sw; sceneH = sh
            worlds.fill(null); game = null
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
        demo?.let { if (now - demoAt > it.seconds * 1000L) demo = null }
        val cal = Calendar.getInstance().apply { timeInMillis = shownTime(now) }
        val inWorld = inWorld
        val p = if (inWorld) worldPalette() else palettes[themeIndex]

        canvas.drawColor(p.bg)
        if (inWorld) drawWorldBackground(canvas, now, cal) else if (themeIndex == 2) drawAuroraBackground(canvas, w, h, now)

        // Burn-in protection: nudge everything a few pixels each minute.
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val shift = u * 0.012f
        var dx = (sin(minuteOfDay * 1.7) * shift).toFloat()
        var dy = (cos(minuteOfDay * 1.3) * shift).toFloat()
        if (inWorld) {
            // Stay on the scene's pixel grid.
            dx = Math.round(dx / sceneScale) * sceneScale.toFloat()
            dy = Math.round(dy / sceneScale) * sceneScale.toFloat()
        }

        canvas.save()
        canvas.translate(dx, dy)
        when {
            inWorld -> drawPixelClock(canvas, w, h, u, cal, p)
            themeIndex == 0 -> drawMinimal(canvas, w, h, u, cal, p)
            themeIndex == 1 -> drawGauge(canvas, w, h, u, cal, p)
            else -> drawAuroraClock(canvas, w, h, u, cal, p)
        }
        drawMedia(canvas, w, h, u, p, dx, dy)
        canvas.restore()

        if (dimmed) canvas.drawColor(0xA6000000.toInt())
        drawOverlays(canvas, w, h, u, now, p)

        // Minimal only needs a redraw once a second; Gauge and Aurora run at ~30 fps.
        // The worlds move the road one scene pixel per frame at 15 fps; the game runs at 30.
        val animating = inWorld || themeIndex != 0 || now < dotsUntil || now < messageUntil
        val delay = when {
            !animating -> 1000L - (now % 1000L)
            inWorld && game == null && now >= dotsUntil -> 66L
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

    private fun worldPalette(): Palette {
        val base = palettes[3]
        if (look == Look.NORMAL) return base
        val c = look.text or 0xFF000000.toInt()
        return Palette(base.bg, c, (c and 0xFFFFFF) or 0xCC000000.toInt(), c, base.card, base.track)
    }

    private fun drawWorldBackground(c: Canvas, now: Long, cal: Calendar) {
        val sc = game ?: worldFor(themeIndex) ?: return
        val bmp = sceneBitmap ?: return
        val d = demo
        val hour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0 +
            cal.get(Calendar.SECOND) / 3600.0
        // The place's own UTC offset, not the head unit's time zone, which may be left on China.
        val real = if (sunOffsetH.isNaN()) TimeZone.getDefault().getOffset(now) / 3_600_000.0 else sunOffsetH
        val month = cal.get(Calendar.MONTH) + 1
        // Other dates are given in Egypt's own time: UTC+2, and +3 from May to October.
        val offsetH = if (d == null || d.atMs == 0L) real else 2.0 + summer(month)
        // The sky's own moment, in true UTC: the wall clock on screen minus that offset.
        val wall = cal.timeInMillis + TimeZone.getDefault().getOffset(cal.timeInMillis)
        sc.skyMs = wall - (offsetH * 3_600_000).toLong()

        sc.musicPlaying = nowPlaying?.isPlaying == true
        sc.songSerial = songSerial
        sc.albumArt = artPixels(nowPlaying?.art)
        sc.outsideTempC = outsideTempC
        sc.carSaysDark = carSaysDark
        sc.weather = d?.weather ?: weather
        sc.windKmh = windKmh
        sc.latitude = if (d == null || d.lat.isNaN()) skyLat else d.lat
        sc.longitude = if (d == null || d.lon.isNaN()) skyLon else d.lon
        sc.prayerAge = if (d != null && !d.maghribAge.isNaN()) d.maghribAge + (now - demoAt) / 1000.0 else prayerAge
        sc.maghribAge = if (d != null && !d.maghribAge.isNaN()) d.maghribAge + (now - demoAt) / 1000.0 else maghribAge
        sc.forceFestival = d?.festival
        sc.personalSign = personalSign
        sc.look = look
        sc.carPaint = carPaint
        sc.cargo = cargo
        sc.sticker = sticker
        sc.passenger = passenger
        sc.carDust = carDust
        if (sc is RoadTripScene && sc !is NewsWorld) {
            sc.landscapeOverride = if (d != null && d.landscape >= 0) d.landscape else landscape
            sc.tourKm = if (roadFollowsTour && (d == null || d.landscape < 0) && game == null) tourKm else Double.NaN
            sc.placeName = placeName
            sc.placeAge = if (placeName == null) Double.NaN else (now - placeAtMs) / 1000.0
        }
        if (sc is SeatWorld) sc.land = if (d != null && d.landscape >= 0) d.landscape else landscape
        if (sc is MapWorld) { sc.tourKm = tourKm; sc.hereLat = hereLat; sc.hereLon = hereLon; sc.pins = pins }
        val k = car
        if (k != null && game == null) {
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
        if (d != null && !demoStarted && demoReady(sc)) { demoStarted = true; d.start(sc) }
        sc.render(
            now, hour, cal.get(Calendar.DAY_OF_YEAR), offsetH, cal.get(Calendar.DAY_OF_WEEK),
            cal.get(Calendar.YEAR), month, cal.get(Calendar.DAY_OF_MONTH),
        )
        bmp.setPixels(sc.pixels, 0, sc.w, 0, 0, sc.w, sc.h)
        c.drawBitmap(bmp, null, sceneDst, pixelPaint)
    }

    private fun summer(month: Int) = if (month in 5..10) 1 else 0

    /** A demo's own event waits for the first frame drawn, so that it starts in full view. */
    private var demoFrames = 0
    private fun demoReady(sc: PixelWorld): Boolean { demoFrames++; return (sc.pixels[0] != 0 && demoFrames > 2).also { if (it) demoFrames = 0 } }

    /** Counts songs, so the worlds can greet a new one. */
    private var songSerial = 0
    private var songKey = ""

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
        (game as? NewsWorld)?.let { drawNewsText(c, w, h, u, it); return }
        val s = sceneScale
        // Each font pixel is a whole number of scene pixels, so the clock sits on the same grid.
        val block = max(1, Math.round(u * 0.03f / s)) * s
        val g = game as? Arcade
        val text = g?.score?.toString() ?: timeText(cal)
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
        clockHit.set(x0, y0, x0 + tw, y0 + PixelFont.HEIGHT * b)
        datePaint.color = if (look == Look.NORMAL) 0xEEFFFFFF.toInt() else p.text
        datePaint.textSize = u * 0.04f
        datePaint.setShadowLayer(1f, s / 2f, s / 2f, 0x99101428.toInt())
        val temp = outsideTempC
        val weather = demo?.weather ?: weather
        val sb = StringBuilder(if (g != null) "Best ${g.best}  ·  Hold to stop" else dateText(cal))
        if (g == null && !temp.isNaN()) sb.append("  ·  ").append(Math.round(temp)).append("°")
        if (g == null && (weather != Weather.CLEAR || weatherSource.isNotEmpty())) sb.append("  ").append(weather.label)
        val date = sb.toString()
        c.drawText(date, w / 2, y0 + PixelFont.HEIGHT * b + u * 0.08f, datePaint)
        if (infoLine.isNotEmpty() && g == null && demo == null) {
            datePaint.typeface = light
            datePaint.textSize = u * 0.033f
            datePaint.color = if (look == Look.NORMAL) 0xDDFFFFFF.toInt() else p.sub
            c.drawText(infoLine, w / 2, y0 + PixelFont.HEIGHT * b + u * 0.135f, datePaint)
        }
        datePaint.clearShadowLayer()
    }

    /** What the big screen in front of the car is about, where the clock usually is. */
    private fun drawNewsText(c: Canvas, w: Float, h: Float, u: Float, n: NewsWorld) {
        val o = n.here
        val shown = n.open(o)
        val ink = if (look == Look.NORMAL) 0xFFFFFFFF.toInt() else look.text or 0xFF000000.toInt()
        clockHit.setEmpty()
        fun line(text: String, y: Float, size: Float, face: Typeface, color: Int, lines: Int): Float {
            newsPaint.typeface = face; newsPaint.textSize = u * size; newsPaint.color = color
            if (lines == 1) { val wide = newsPaint.measureText(text); if (wide > w * 0.8f) newsPaint.textSize *= w * 0.8f / wide }
            newsPaint.setShadowLayer(u * 0.006f, 0f, u * 0.003f, 0xCC101428.toInt())
            val l = StaticLayout.Builder.obtain(text, 0, text.length, newsPaint, (w * 0.84f).toInt() + 1)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.08f).build()
            c.save(); c.translate(w * 0.08f, y); l.draw(c); c.restore()
            return y + l.height
        }
        var y = line("What's new in ${o.release.name}", h * 0.115f, 0.036f, medium, (ink and 0xFFFFFF) or 0xD0000000.toInt(), 1)
        y = line(if (shown) o.stop.title else "Something hidden", y + u * 0.008f, 0.085f, medium, ink, 1)
        line(if (shown) o.stop.line else o.stop.hint, y + u * 0.014f, 0.042f, medium, (ink and 0xFFFFFF) or 0xE8000000.toInt(), 3)
        line("Swipe to drive  ·  Tap the screen to go in  ·  Hold to leave", h * 0.89f, 0.034f, medium, (ink and 0xFFFFFF) or 0xD0000000.toInt(), 1)
    }

    private val newsPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    // ---------- Now playing ----------

    private fun drawMedia(c: Canvas, w: Float, h: Float, u: Float, p: Palette, dx: Float, dy: Float) {
        prevHit.setEmpty()
        playHit.setEmpty()
        nextHit.setEmpty()
        accessHit.setEmpty()
        if (game != null) return
        val top = h * if (inWorld) 0.705f else 0.66f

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
            val shown = (0 until THEME_COUNT).filter { it == themeIndex || it !in hiddenThemes }
            for ((n, i) in shown.withIndex()) {
                fill.color = p.text
                fill.alpha = if (i == themeIndex) 230 else 70
                c.drawCircle(w / 2 + (n - (shown.size - 1) / 2f) * u * 0.04f, y, u * 0.009f, fill)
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
            themeIndex = nextTheme(if (dx < 0) 1 else -1)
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

    // The worlds handle touches themselves, so taps are instant (no waiting to rule out a double
    // tap) and the scene can be played with: tap things, swipe the road for a burst of speed,
    // rub the car clean, tap the clock to watch the day go by.
    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private var rubbing = false
    private val longPress = Runnable {
        longPressed = true
        if (game != null) stopGame() else listener?.onOpenSettings()
    }

    private fun worldTouch(e: MotionEvent): Boolean {
        val slop = width * 0.03f
        val sc = world
        val x = e.x / sceneScale
        val y = e.y / sceneScale
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                longPressed = false
                rubbing = false
                postDelayed(longPress, 650L)
                // In the game every moment counts, so it hops on the way down.
                (sc as? Arcade)?.press(x)
            }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) {
                removeCallbacks(longPress)
                if (sc != null && game == null && (rubbing || sc.onCar(downX / sceneScale, downY / sceneScale))) {
                    rubbing = true
                    if (sc.onCar(x, y)) sc.rubCar(x, y)
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (longPressed || rubbing) return true
                val dx = e.x - downX
                val dy = e.y - downY
                if (sc is NewsWorld) {
                    if (abs(dx) < slop && abs(dy) < slop) sc.tap(x, y) else if (abs(dx) > abs(dy)) sc.swipe(dx / sceneScale)
                    invalidate()
                }
                if (game != null) return true
                when {
                    abs(dx) < slop && abs(dy) < slop -> if (!controlTap(e.x, e.y)) {
                        if (clockHit.contains(e.x, e.y)) { if (demo != null) demo = null else playDay() } else sc?.tap(x, y)
                        invalidate()
                    }
                    sc != null && abs(dx) > abs(dy) && sc.isRoad(downY / sceneScale) -> sc.swipe(dx / sceneScale)
                    else -> themeSwipe(dx, dy)
                }
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean =
        if (inWorld) worldTouch(event) else gestures.onTouchEvent(event) || super.onTouchEvent(event)

    // ---------- Helpers ----------

    private fun timeText(cal: Calendar): String {
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        return DateFormat.format(pattern, cal).toString()
    }

    private fun dateText(cal: Calendar): String = DateFormat.format(datePattern, cal).toString()

    private fun fit(text: String, paint: TextPaint, maxWidth: Float): String =
        TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()

    companion object {
        const val FIRST_WORLD = 3
        const val ROAD = 3
        const val SEAT = 4
        const val ROOF = 5
        const val BAZAAR = 6
        const val FERRY = 7
        const val TRAIN = 8
        const val BALLOON = 9
        const val CORNICHE = 10
        const val CAMP = 11
        const val REEF = 12
        const val MOON = 13
        const val MAP = 14
        const val THEME_COUNT = 15
        val GAME_NAMES = arrayOf("Hop the speed bumps", "Overtake from the driver's seat")
        val THEME_NAMES = arrayOf("Minimal", "Gauge", "Aurora", "Road trip", "Driver's seat", "Cairo rooftop", "Khan el-Khalili", "Nile ferry", "Delta train", "Balloon over Luxor", "Alexandria", "Desert camp", "Red Sea", "On the moon", "Map of Egypt")
    }
}
