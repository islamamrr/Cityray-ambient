package dev.carapps.ambient

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import dev.carapps.ambient.scene.*
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * Runs the real view and the real activity on Android 11 (Robolectric): draws every world, touches
 * things, and opens every row of every settings menu. Screenshots go to app/build/shots.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {
    private val out = File("build/shots").apply { mkdirs() }

    private fun shot(v: AmbientView, name: String) {
        val b = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        repeat(4) { v.draw(Canvas(b)); Thread.sleep(30) }
        File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun ready(v: AmbientView) { repeat(60) { v.draw(Canvas(Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888))); Thread.sleep(25); ShadowLooper.idleMainLooper() } }
    private fun touch(v: AmbientView, vararg p: Pair<Float, Float>) {
        val t0 = System.currentTimeMillis()
        p.forEachIndexed { i, (x, y) -> v.onTouchEvent(MotionEvent.obtain(t0, t0 + i * 16, if (i == 0) 0 else if (i == p.size - 1) 1 else 2, x, y, 0)) }
    }

    @Test fun worlds() {
        // The view builds its worlds only once it is in a window, as it is in the app.
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val v = AmbientView(a); a.setContentView(v); ShadowLooper.idleMainLooper()
        v.layout(0, 0, 1080, 1920)
        // Robolectric has no localized date patterns; Android does.
        AmbientView::class.java.getDeclaredField("datePattern\$delegate").apply { isAccessible = true }.set(v, lazyOf("EEEE, d MMMM"))
        val seen = ArrayList<String>(); var wiped = 0; var over = -1
        v.listener = object : AmbientView.Listener {
            override fun onThemeChanged(theme: Int) {}; override fun onDimChanged(dimmed: Boolean) {}; override fun onPlayPause() { println("PLAYPAUSE") }
            override fun onNext() {}; override fun onPrevious() {}; override fun onRequestAccess() {}; override fun onOpenSettings() {}
            override fun onSpotted(key: String) { seen += key }; override fun onCarWiped(dust: Float) { wiped++ }; override fun onGameOver(kind: Int, score: Int) { over = score }
        }
        val art = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { for (y in 0 until 64) for (x in 0 until 64) { val d = Math.hypot(x - 32.0, y - 40.0); setPixel(x, y, if (d < 14) 0xFFFFE0A0.toInt() else if (d < 20) 0xFFF08A50.toInt() else if (y > 44) 0xFF1E4A6A.toInt() else 0xFF7A3A6A.toInt()) } }
        v.setNowPlaying(NowPlaying(title = "Nour El Ein", artist = "Amr Diab", art = art, isPlaying = true, appLabel = "Music"), true)
        v.outsideTempC = 17f; v.infoLine = "Asr 14:42  ·  Trip 23.4 km"; v.tourKm = 900.0
        for (th in AmbientView.FIRST_WORLD until AmbientView.THEME_COUNT) { v.themeIndex = th; ready(v); shot(v, AmbientView.THEME_NAMES[th].replace(' ', '-')); assertTrue(AmbientView.THEME_NAMES[th] + " draws", v.currentWorldReady()) }
        // Every world by day and at dusk.
        val noon = java.time.LocalDate.of(2026, 12, 27).atTime(10, 30).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        for (th in AmbientView.FIRST_WORLD until AmbientView.THEME_COUNT) {
            v.themeIndex = th
            v.show(AmbientView.Demo(" ", atMs = noon, weather = Weather.CLEAR)); shot(v, "day-$th")
            v.show(AmbientView.Demo(" ", atMs = noon + 6 * 3_600_000L + 300_000L, weather = Weather.CLEAR)); shot(v, "dusk-$th")
        }
        v.show(AmbientView.Demo(" ", seconds = 0)); Thread.sleep(5)
        // Rub the car on the road trip.
        v.carDust = 0.9f
        v.themeIndex = AmbientView.ROAD; ready(v)
        touch(v, *(0..12).map { (240f + it * 12) to 1205f + (it % 2) * 12 }.toTypedArray()); println("wiped $wiped, dust ${v.carDust}"); assertTrue("rubbing cleans the car", wiped > 0)
        // Swiping passes over the worlds that are switched off.
        v.hiddenThemes = setOf(AmbientView.SEAT, AmbientView.ROOF); touch(v, 900f to 1500f, 700f to 1500f, 300f to 1500f)
        assertTrue("swiped to ${v.themeIndex}", v.themeIndex == AmbientView.BAZAAR); shot(v, "dots")
        v.hiddenThemes = emptySet(); v.themeIndex = AmbientView.ROAD
        // Tap the clock: the day plays.
        touch(v, 540f to 450f, 540f to 450f); Thread.sleep(6000); shot(v, "daylapse")
        touch(v, 540f to 450f, 540f to 450f)
        v.show(AmbientView.Demo("Luxor", 60, java.time.LocalDateTime.of(2027, 8, 2, 13, 2).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), 1.0, Weather.CLEAR, landscape = 1, lat = 25.7, lon = 32.64)); ready(v); shot(v, "eclipse")
        v.show(AmbientView.Demo("Duck", 60, landscape = 1) { (it as RoadTripScene).summonEgg(11) }); ready(v); shot(v, "duck")
        v.look = Look.NEON; shot(v, "neon"); v.look = Look.NORMAL
        v.startGame(1, 0); touch(v, 900f to 900f, 900f to 900f); repeat(200) { i -> v.draw(Canvas(Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888))); Thread.sleep(12); if (i == 150) shot(v, "overtake") }; v.stopGame()
        v.startGame(0, 3); repeat(400) { i -> v.draw(Canvas(Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888))); Thread.sleep(8); if (i % 90 == 0) touch(v, 500f to 900f, 500f to 900f); if (i == 200) shot(v, "game") }
        println("over $over  seen $seen"); assertTrue("seen something", seen.isNotEmpty()); v.stopGame(); shot(v, "after")
    }

    @Test fun activity() {
        val c = Robolectric.buildActivity(MainActivity::class.java)
        c.setup(); ShadowLooper.idleMainLooper()
        val a = c.get()
        val f = MainActivity::class.java.getDeclaredField("extras").apply { isAccessible = true }.get(a) as Extras
        fun dlg() = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        fun rows(): List<String> { val l = dlg().listView ?: return listOf("(text) " + Shadows.shadowOf(dlg()).message); return (0 until l.adapter.count).map { l.adapter.getItem(it).toString() } }
        for ((n, m) in listOf("worlds" to f::showWorlds, "car" to f::showCar, "tour" to f::showTour, "album" to f::showAlbum, "days" to f::showDays, "me" to f::showMe)) { m(); println("$n: ${Shadows.shadowOf(dlg()).title} -> ${rows()}") }
        // Every row of the top menu and of each submenu opens without a crash.
        val top = MainActivity::class.java.getDeclaredMethod("showSettings").apply { isAccessible = true }
        top.invoke(a); val n = rows().size; println("top: ${rows()}")
        for (i in 0 until n) { top.invoke(a); Shadows.shadowOf(dlg()).clickOnItem(i); ShadowLooper.idleMainLooper(); println("  $i -> ${runCatching { Shadows.shadowOf(dlg()).title }.getOrNull()} ${runCatching { rows().size }.getOrNull()}") }
        for (m in listOf(f::showWorlds, f::showCar, f::showTour, f::showAlbum, f::showDays, f::showMe)) { m(); val k = rows().size; for (i in 0 until k) { m(); Shadows.shadowOf(dlg()).clickOnItem(i); ShadowLooper.idleMainLooper() } }
        f.showMe(); for (g in 1..5) { f.showMe(); Shadows.shadowOf(dlg()).clickOnItem(g); val k = rows().size; for (i in 0 until k) { f.showMe(); Shadows.shadowOf(dlg()).clickOnItem(g); Shadows.shadowOf(dlg()).clickOnItem(i) } }
        // The world that suits the hour.
        val p = MainActivity::class.java.getDeclaredField("prefs").apply { isAccessible = true }.get(a) as android.content.SharedPreferences
        p.edit().putInt("theme", 3).putInt("world_auto", 3).putLong("world_slot", -1L).apply()
        (MainActivity::class.java.getDeclaredField("ambient").apply { isAccessible = true }.get(a) as AmbientView).themeIndex = AmbientView.MAP
        f.apply(); println("suits the hour: " + AmbientView.THEME_NAMES[p.getInt("theme", 0)]); assertTrue(p.getLong("world_slot", -1L) > 0)
        f.onDrive(100.0); f.onDrive(500.0); println("dust and tour fine"); c.pause().stop().destroy()
    }
}
