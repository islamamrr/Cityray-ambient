package dev.carapps.ambient.scene

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/**
 * The release notes as a road. The car drives from one big screen to the next; each plays
 * something new, live. The further you go, the older the news. Swipe to drive, tap the screen to
 * go in, tap a dot on the little map to jump there.
 */
class NewsWorld(w: Int, h: Int, private val found: (String) -> Boolean) : RoadTripScene(w, h) {

    /** Every stop on the road in order, with the release it belongs to. */
    class On(val release: News.Release, val stop: News.Stop)
    val road = News.releases.flatMap { r -> r.stops.map { On(r, it) } }

    /** The stop the car is at or driving to. */
    var at = 0; private set
    val here get() = road[at]
    fun open(o: On) = o.stop.secret == null || found(o.stop.secret)

    /** Told which stop was tapped. */
    var onGo: ((News.Stop) -> Unit)? = null
    /** Told when somebody swipes back past the first stop or on past the last. */
    var onLeave: (() -> Unit)? = null

    private var pos = -GAP * 0.8
    private var speed = 0.0
    private var shakeAt = -9.0
    override val carLeft get() = w / 2 - Sprites.CAR_W / 2

    /** Drives [by] stops along: 1 is onwards, -1 is back. */
    fun drive(by: Int) { val n = at + by; if (n !in road.indices) onLeave?.invoke() else at = n }
    fun jump(to: Int) { at = to.coerceIn(road.indices); pos = at * GAP.toDouble(); speed = 0.0 }

    init { landscapeOverride = road[0].release.landscape; cutTo(landscapeOverride) }

    // ---------- What the screens play ----------

    private class Reel(val index: Int, val world: PixelWorld?, val frame: IntArray = IntArray(SW * SH), var ready: Boolean = false)
    @Volatile private var reel: Reel? = null
    @Volatile private var loading = -1

    private fun load(i: Int) {
        if (loading == i || reel?.index == i) return
        loading = i
        val show = road[i].stop.show
        // Some worlds take most of a second to build.
        Thread({
            val made = runCatching {
                when (show) {
                    is News.Show.World -> show.place.make(w, h)
                    is News.Show.Landscape -> RoadTripScene(w, h).also { it.landscapeOverride = show.index; it.cutTo(show.index) }
                    is News.Show.Day -> RoadTripScene(w, h).also { it.landscapeOverride = show.landscape; it.cutTo(show.landscape); it.forceFestival = show.festival }
                    is News.Show.Sky -> RoadTripScene(w, h).also { it.landscapeOverride = show.landscape; it.cutTo(show.landscape); it.weather = show.weather }
                    is News.Show.Egg -> RoadTripScene(w, h).also { val l = EGG_LAND[show.index]; if (l >= 0) { it.landscapeOverride = l; it.cutTo(l) } }
                    is News.Show.Game -> if (show.index == 1) SeatWorld(w, h) else RoadTripScene(w, h)
                    News.Show.Stickers -> RoadTripScene(w, h).also { it.landscapeOverride = CITY; it.cutTo(CITY) }
                    is News.Show.Open -> null
                }
            }.getOrNull()
            if (loading == i) { reel = Reel(i, made); loading = -1 }
        }, "news-$i").start()
    }

    /** Has the car pulled up, and does the screen in front of it play? */
    internal val arrived get() = speed == 0.0 && pos == at * GAP.toDouble()
    internal val ready get() = reel?.let { it.index == at && it.ready } == true

    private var eggAt = -99.0

    private fun play(r: Reel) {
        val m = r.world
        if (m == null) { r.ready = true; return }
        val stop = road[r.index].stop
        val hr = if (stop.hour.isNaN()) hour else stop.hour
        m.latitude = latitude; m.longitude = longitude; m.carPaint = carPaint; m.sticker = sticker; m.passenger = passenger; m.musicPlaying = musicPlaying
        if (stop.show === News.Show.Stickers) m.sticker = Sticker.entries[1 + floor(t / 1.6).toInt() % (Sticker.entries.size - 1)]
        if (m is MapWorld) m.tourKm = (t * 60) % 5457
        (stop.show as? News.Show.Egg)?.let { if (r.ready && (eggAt < 0 || t - eggAt > 25 || t < eggAt)) { eggAt = t; (m as RoadTripScene).summonEgg(it.index) } }
        m.render(lastMs, hr, LocalDate.of(year, month, dayOfMonth).dayOfYear, 2.0, weekday, year, month, dayOfMonth)
        val (cx, cy) = m.focus()
        val x0 = (cx - SW / 2).coerceIn(0, max(0, w - SW)); val y0 = (cy - SH / 2).coerceIn(0, max(0, h - SH))
        for (y in 0 until SH) System.arraycopy(m.pixels, (y0 + y) * w + x0, r.frame, y * SW, SW)
        r.ready = true
    }

    // ---------- The road ----------

    override fun drawOnRoad() {
        // Drive to where we were asked to go. The scenery rolls by at the same speed.
        val far = at * GAP - pos
        val want = (far * 2.4).coerceIn(-430.0, 430.0)
        speed += (want - speed).coerceIn(-900 * dt, 900 * dt)
        if (abs(far) < 0.8 && abs(speed) < 12) { pos = at * GAP.toDouble(); speed = 0.0 }
        pos += speed * dt
        boost = speed / V_ROAD - pace
        reverseOn = speed < -6; brakeOn = abs(want) < abs(speed) - 4
        lowBeam = night > 0.35f || weather.fog > 0f
        val near = (pos / GAP).roundToInt().coerceIn(road.indices)
        val land = road[near].release.landscape
        if (land != landscapeOverride) { landscapeOverride = land; cutTo(land) }
        if (abs(far) < GAP * 0.55) load(at)
        reel?.let { if (abs(it.index * GAP - pos) < GAP * 0.8) play(it) }

        for (i in road.indices) {
            val x = (w / 2 + i * GAP - pos).roundToInt()
            if (i == 0 || road[i].release !== road[i - 1].release) drawGate(road[i].release, x - GAP / 2)
            if (x in -SW..w + SW) drawScreen(i, x)
        }
        drawPaperBoy()
    }

    /** A sign over the road wherever a new version begins. */
    private fun drawGate(r: News.Release, x: Int) {
        if (x < -70 || x > w + 70) return
        val g = roadTop + 1; val post = shade(0x5A6470, 0f); val lit = shade(0x8E98A4, 0f)
        for (dx in intArrayOf(-52, 50)) { rect(x + dx, g - 108, x + dx + 3, g, post); rect(x + dx, g - 108, x + dx, g, lit) }
        rect(x - 60, g - 126, x + 60, g - 92, shade(0xF4F0E4, 0f)); rect(x - 58, g - 124, x + 58, g - 94, shade(0x1F6E4A, 0f))
        val ink = if (night > 0.3f) 0xFFFFFF else shade(0xFFFFFF, 0f)
        TinyFont.draw(this, r.name, x - TinyFont.width(r.name) * 3 / 2, g - 121, ink, scale = 3)
        TinyFont.draw(this, r.date, x - TinyFont.width(r.date) / 2, g - 101, ink)
    }

    private fun drawScreen(i: Int, cx: Int) {
        val o = road[i]; val shown = open(o); val g = roadTop + 1
        val sway = if (i == at && t - shakeAt < 0.5) (sin((t - shakeAt) * 40) * 3).roundToInt() else 0
        val x0 = cx - SW / 2 + sway; val y0 = g - 26 - SH
        val steel = shade(0x4A525E, 0f); val hi = shade(0x7C8694, 0f)
        for (dx in intArrayOf(-62, 58)) { rect(cx + dx, g - 26, cx + dx + 5, g, steel); rect(cx + dx, g - 26, cx + dx + 1, g, hi) }
        if (night > 0.3f) for (q in 1..4) for (y in intArrayOf(y0 - q * 3, y0 + SH + q * 3)) for (x in x0 - 4..x0 + SW + 4) blend(x, y, 0xBFD8FF, 0.05f * night)
        rect(x0 - 5, y0 - 5, x0 + SW + 4, y0 + SH + 4, 0x15171E); rect(x0 - 5, y0 - 5, x0 + SW + 4, y0 - 5, hi); rect(x0 - 5, y0 + SH + 4, x0 + SW + 4, y0 + SH + 4, steel)
        val r = reel?.takeIf { it.index == i && it.ready }
        when {
            !shown -> curtain(x0, y0, i)
            r == null -> for (y in 0 until SH) for (x in 0 until SW) put(x0 + x, y0 + y, mix(0x20242E, 0x565E6E, rnd(x / 2 + y / 2 * 131 + (t * 12).toInt() * 17, 2300)))
            r.world == null -> (o.stop.show as? News.Show.Open)?.let { s -> s.picture(this, x0, y0, SW, SH, t % 3600) }
            else -> for (y in 0 until SH) for (x in 0 until SW) put(x0 + x, y0 + y, r.frame[y * SW + x])
        }
        // A light runs round the frame of the one we are at.
        if (i == at && speed == 0.0) for (k in 0..3) { val q = ((t * 90 + k * (SW + SH) / 2) % (2 * (SW + SH))).toInt(); val (lx, ly) = when { q < SW -> x0 + q to y0 - 3; q < SW + SH -> x0 + SW + 2 to y0 + q - SW; q < 2 * SW + SH -> x0 + 2 * SW + SH - q to y0 + SH + 2; else -> x0 - 3 to y0 + 2 * (SW + SH) - q }; rect(lx - 1, ly, lx + 1, ly, 0xFFE9A0) }
        if (i == at) hit(FX_SCREEN, x0, y0, x0 + SW, y0 + SH)
        if (i == at && shown && speed == 0.0 && sin(t * 2.2) > -0.5) { val a = x0 + SW - 13; val b = y0 + SH - 12; rect(a - 2, b - 2, a + 9, b + 7, 0x15171E); for (k in 0..3) rect(a + 1 + k, b - 1 + k + 0, a + 1 + k, b + 6 - k, 0xFFFFFF) }
    }

    /** What isn't found yet waits behind patchwork. */
    private fun curtain(x0: Int, y0: Int, i: Int) {
        val cols = intArrayOf(0xB03A48, 0x8E2E52, 0xC85A3A, 0x7A2E4A)
        for (x in 0 until SW) { val fold = sin(x * 0.42 + sin(t * 0.9 + x * 0.03) * 0.8); for (y in 0 until SH) { val c = cols[Math.floorMod(x / 25 + y / 31 + i, 4)]; put(x0 + x, y0 + y, if (y < 5) 0xD8A848 else mix(mix(c, 0x000000, 0.28f), mix(c, 0xFFFFFF, 0.12f), (fold * 0.5 + 0.5).toFloat())) } }
        val bob = (sin(t * 2.0) * 2).roundToInt()
        TinyFont.draw(this, "?", x0 + SW / 2 - 14, y0 + SH / 2 - 24 + bob, 0x3A1420, scale = 10); TinyFont.draw(this, "?", x0 + SW / 2 - 16, y0 + SH / 2 - 26 + bob, 0xFFE9B0, scale = 10)
    }

    /** He rides the other way, along the verge, a few times an hour, and every time somebody waits a little. */
    private fun drawPaperBoy() {
        val e = t % 38.0; if (e > 11) return
        // His lamp and bright shirt keep him easy to spot at night.
        fun lit(c: Int) = mix(shade(c, 0f), c, 0.45f)
        val x = (w + 20 - e * (w + 60) / 11).roundToInt(); val y = roadBottom - 12
        sprite(Sprites.BICYCLE, x, y, { ch -> if (ch == 'O') 0x20202A else if (ch == 'P') lit(0xE05A3A) else lit(0x3A6AA8) }, flip = true)
        rect(x + 7, y + 1, x + 12, y + 5, lit(0xF4F0E4)); rect(x + 8, y + 2, x + 11, y + 2, lit(0x505058)); rect(x + 8, y + 4, x + 10, y + 4, lit(0x505058)); rect(x + 2, y - 3, x + 5, y - 1, lit(0xA87850)); rect(x + 1, y - 4, x + 5, y - 3, lit(0x6A5A40))
        if (night > 0.2f) { for (yy in -6..6) for (xx in -12..0) { val d = xx * xx / 5 + yy * yy; if (d < 30) blend(x + xx, y + 5 + yy, 0xFFE0A0, 0.28f * night * (1 - d / 30f)) }; rect(x - 1, y + 4, x, y + 5, 0xFFF0B0) }
        hit(FX_BOY, x - 8, y - 12, x + 20, y + 16)
        val f = latestFx(FX_BOY); if (f != null && t - f.start < 3) { bubble((x + 6).coerceIn(34, w - 34), y - 18, "EXTRA! EXTRA!"); spot("paperboy"); val q = t - f.start; if (q < 1.2) { val px = (f.x + q * 60).roundToInt(); val py = (f.y - q * 90 + 70 * q * q).roundToInt(); rect(px - 3, py - 2, px + 3, py + 2, 0xF8F4E8); rect(px - 2, py - 1, px + 2, py - 1, 0x606068); rect(px - 2, py + 1, px + 1, py + 1, 0x606068) } }
    }

    override fun drawFx() {
        super.drawFx()
        drawLittleMap()
    }

    /** Under the road: all the stops as dots, with a flag for each version. */
    private fun drawLittleMap() {
        val y = (h * 0.80f).toInt(); val p = pos / GAP
        val step = 22; val x0 = w / 2 - p * step
        for (x in 0 until w step 3) { val u = (x - x0) / step; if (u >= 0 && u <= road.size - 1) rect(x, y, x + 1, y, 0x6E7688) }
        for (i in road.indices) {
            val x = (x0 + i * step).roundToInt(); if (x < -40 || x > w + 40) continue
            val o = road[i]
            if (i == 0 || o.release !== road[i - 1].release) { rect(x, y - 21, x, y - 4, 0xC8CEDA); val tw = TinyFont.width(o.release.name); rect(x, y - 23, x + tw + 4, y - 14, 0x2E8A5E); TinyFont.draw(this, o.release.name, x + 3, y - 21, 0xFFFFFF) }
            if (open(o)) disc(x, y, if (i == at) 4.2f else 3f, if (i == at) 0xFFC83C else 0xE8ECF4) else { disc(x, y, 4.4f, if (i == at) 0xFFC83C else 0x8E3A52); TinyFont.draw(this, "?", x - 1, y - 2, if (i == at) 0x402010 else 0xFFFFFF) }
            hit(FX_DOT + i, x - 7, y - 9, x + 7, y + 10)
        }
        // The car, a few pixels long.
        val cx = w / 2; rect(cx - 5, y + 11, cx + 5, y + 13, 0xF4F6FA); rect(cx - 3, y + 9, cx + 2, y + 10, 0x9AA8BC); rect(cx - 4, y + 14, cx - 2, y + 15, 0x50545E); rect(cx + 2, y + 14, cx + 4, y + 15, 0x50545E)
    }

    override fun tap(x: Float, y: Float) {
        val h1 = hits.lastOrNull { x >= it.x0 && x <= it.x1 && y >= it.y0 && y <= it.y1 }
        when {
            h1 == null -> {}
            h1.kind >= FX_DOT -> { at = (h1.kind - FX_DOT).coerceIn(road.indices); if (abs(at * GAP - pos) > GAP * 3) pos = (at - 2.0 * sign(at * GAP - pos)) * GAP; return }
            h1.kind == FX_SCREEN -> { if (open(here)) onGo?.invoke(here.stop) else shakeAt = t; return }
        }
        tapShared(x, y)
    }

    override fun swipe(dx: Float) = drive(if (dx < 0) 1 else -1)

    private companion object {
        const val GAP = 480
        const val SW = 212
        const val SH = 126
        const val FX_SCREEN = FX_OWN + 60
        const val FX_BOY = FX_OWN + 61
        const val FX_DOT = 5000
    }
}
