package dev.carapps.fog

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.osmdroid.config.Configuration
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import java.io.File
import java.util.Locale

/**
 * The map. Parked, it's a normal map: pan, zoom, see how much you've explored, and use the
 * buttons. Driving (any gear but P, or moving), it follows the car and ignores touches on the
 * map itself. Only the big buttons at the side stay, to zoom and to look at the whole map for a
 * moment, and one big chip says whether this road is new.
 */
class MainActivity : Activity() {

    private lateinit var map: MapView
    private lateinit var gate: TouchGate
    private lateinit var area: TextView
    private lateinit var detail: TextView
    private lateinit var status: TextView
    private lateinit var controls: LinearLayout
    private lateinit var chip: TextView
    private lateinit var lookButton: TextView
    private lateinit var mapNote: TextView
    private lateinit var recordButton: TextView
    private val main = Handler(Looper.getMainLooper())
    private var following = true
    private var mode: Fog.Mode? = null
    private var dialog: AlertDialog? = null
    private var inView: Double? = null

    private val dp: Float get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WebTrust.install()
        setupTiles()
        Fog.init(this)
        setContentView(buildUi())
        placeCamera()
        if (Settings.recording(this)) startRecording(ask = true)
    }

    // ---- Map tiles ----------------------------------------------------------------------

    /**
     * osmdroid keeps every tile it downloads in a cache in the app's own storage, so places
     * you've looked at once still show with no signal. How long a tile counts as fresh comes
     * from the map server, as its usage policy asks.
     */
    private fun setupTiles() {
        val cfg = Configuration.getInstance()
        cfg.load(this, getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        cfg.setUserAgentValue(packageName)
        cfg.setOsmdroidBasePath(File(noBackupFilesDir, "osmdroid"))
        cfg.setOsmdroidTileCache(File(noBackupFilesDir, "osmdroid/tiles"))
        cfg.setTileFileSystemCacheMaxBytes(700L * 1024 * 1024)
        cfg.setTileFileSystemCacheTrimBytes(500L * 1024 * 1024)
    }

    private fun buildUi(): View {
        map = MapView(this).apply {
            setTileSource(OSM_TILES)
            setTilesScaledToDpi(true)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setHorizontalMapRepetitionEnabled(false)
            setVerticalMapRepetitionEnabled(false)
            setScrollableAreaLimitLatitude(85.0, -85.0, 0)
            setMinZoomLevel(3.0)
            setMaxZoomLevel(19.0)
            overlayManager.tilesOverlay.setColorFilter(NIGHT)
            // These go through the night filter too, which flips them: on screen this is a slate
            // blue, lighter than the fog, so cleared roads show even before the map has loaded.
            overlayManager.tilesOverlay.setLoadingBackgroundColor(Color.rgb(200, 200, 200))
            overlayManager.tilesOverlay.setLoadingLineColor(Color.rgb(192, 192, 192))
            overlays.add(FogOverlay(Fog.seen, Fog.store))
            overlays.add(CarOverlay(dp))
            addMapListener(DelayedMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean { refreshInView(); return false }
                override fun onZoom(event: ZoomEvent?): Boolean { refreshInView(); return false }
            }, 300))
        }
        gate = TouchGate(this) { following = false }.apply { addView(map, MATCH_PARENT, MATCH_PARENT) }

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.rgb(10, 12, 18))
        root.addView(gate, MATCH_PARENT, MATCH_PARENT)

        // Top card: the score.
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.argb(215, 12, 15, 24), 22f)
            setPadding(px(26), px(18), px(26), px(20))
        }
        val title = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(text("FOG OF WAR", 15f, CarOverlay.AMBER, bold = true).apply { letterSpacing = 0.25f },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        // Inside Sekka this is a side room, so it needs a way out, also while driving.
        if (!Handover.isSeparateApp(this)) title.addView(button("Back") { finish() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        card.addView(title)
        area = text("", 40f, Color.WHITE, bold = true)
        detail = text("", 20f, Color.rgb(190, 198, 214))
        status = text("", 16f, Color.rgb(130, 140, 160))
        card.addView(area)
        card.addView(detail)
        card.addView(status)
        mapNote = text("", 18f, CarOverlay.AMBER, bold = true).apply {
            setPadding(0, px(8), 0, 0)
            visibility = View.GONE
        }
        card.addView(mapNote)
        card.setOnClickListener { if (Fog.mode == Fog.Mode.PARKED) openMapCheck() }
        root.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP).apply {
            setMargins(px(24), px(24), px(24), 0)
        })

        // Bottom: buttons while parked.
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(button("Follow me") { follow() })
        controls.addView(button("Show all") { showAll() })
        recordButton = button("") { toggleRecording() }
        controls.addView(recordButton)
        controls.addView(button("Map check") { openMapCheck() })
        controls.addView(button("Reset", danger = true) { confirmReset() })
        root.addView(controls, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(px(16), 0, px(16), px(56))
        })

        // Bottom: one glanceable chip while driving.
        chip = text("", 30f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(px(40), px(22), px(40), px(22))
            letterSpacing = 0.12f
        }
        root.addView(chip, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            setMargins(0, 0, 0, px(60))
        })

        // Side: the only buttons that also work while driving, so they are few and big.
        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun addSide(v: TextView) = side.addView(v, LinearLayout.LayoutParams(px(104), px(88)).apply { setMargins(0, px(8), 0, px(8)) })
        addSide(button("+") { map.controller.zoomIn() }.apply { textSize = 34f })
        addSide(button("−") { map.controller.zoomOut() }.apply { textSize = 34f })
        lookButton = button("Show all") { if (following) lookAround() else follow() }
        addSide(lookButton)
        root.addView(side, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            setMargins(0, 0, px(20), 0)
        })

        root.addView(text("© OpenStreetMap contributors", 12f, Color.argb(170, 200, 205, 215)).apply {
            setPadding(px(10), px(4), px(10), px(6))
        }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
        return root
    }

    private fun placeCamera() {
        val saved = Settings.camera(this)
        val fix = Fog.lastFix
        when {
            fix != null -> { map.controller.setZoom(16.0); map.controller.setCenter(GeoPoint(fix.latitude, fix.longitude)) }
            saved != null -> { map.controller.setZoom(saved[2]); map.controller.setCenter(GeoPoint(saved[0], saved[1])); following = false }
            else -> { map.controller.setZoom(3.0); map.controller.setCenter(GeoPoint(20.0, 0.0)) }
        }
    }

    // ---- Live updates -------------------------------------------------------------------

    private var lastFollowed: android.location.Location? = null

    private val onFog: () -> Unit = { refresh() }

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            main.postDelayed(this, 1000)
        }
    }

    private fun refresh() {
        val m = Fog.mode
        if (m != mode) applyMode(m)

        val fix = Fog.lastFix
        if (following && fix != null && fix !== lastFollowed) {
            lastFollowed = fix
            map.controller.animateTo(GeoPoint(fix.latitude, fix.longitude))
        }

        val store = Fog.seen
        area.text = String.format(Locale.US, "%s km² explored", km2(store.areaKm2()))
        val parts = ArrayList<String>()
        if (Fog.driveCells > 0) parts += "This drive +" + km2(store.cellsToKm2(Fog.driveCells, Fog.driveLat)) + " km²"
        if (m == Fog.Mode.PARKED) inView?.let { parts += String.format(Locale.US, "This view %.1f%% explored", it * 100) }
        if (parts.isEmpty()) parts += if (store.cellCount == 0L) "Drive anywhere to lift the fog" else "Drive somewhere new"
        detail.text = parts.joinToString("   ·   ")
        status.text = statusLine()

        if (m == Fog.Mode.DRIVING) {
            val fresh = Fog.onNewGround
            chip.text = if (fresh) "NEW GROUND" else "Known road"
            chip.setTextColor(if (fresh) Color.rgb(20, 14, 4) else Color.rgb(200, 206, 220))
            chip.background = rounded(if (fresh) CarOverlay.AMBER else Color.argb(215, 22, 26, 38), 40f)
        }
        lookButton.text = if (following) "Show all" else "Follow me"
        recordButton.text = if (Fog.recording) "Recording ●" else "Recording off"
        watchTiles()
        map.invalidate()
    }

    // ---- Is the map loading? ------------------------------------------------------------

    private var missingSince = 0L
    private var lastCheckAt = 0L

    /** When map pictures stay missing for a while, finds out why and says so on the card. */
    private fun watchTiles() {
        val now = SystemClock.elapsedRealtime()
        if (map.overlayManager.tilesOverlay.tileStates.notFound == 0) {
            missingSince = 0L
            mapNote.visibility = View.GONE
            return
        }
        if (missingSince == 0L) missingSince = now
        if (now - missingSince < 8_000 || (lastCheckAt != 0L && now - lastCheckAt < 60_000)) return
        lastCheckAt = now
        MapCheck.run(this) { r ->
            if (missingSince == 0L || isDestroyed) return@run
            mapNote.text = if (r.ok) "Map is loading…" else "No map: " + r.verdict.replaceFirstChar { it.lowercase() }
            mapNote.visibility = View.VISIBLE
        }
    }

    private fun openMapCheck() {
        val d = AlertDialog.Builder(this)
            .setTitle("Checking the map…")
            .setMessage("This takes up to a minute.")
            .setPositiveButton("Close", null)
            .show()
        dialog = d
        fun start() {
            if (!d.isShowing) return
            val started = MapCheck.run(this) { r ->
                if (!d.isShowing) return@run
                val t = map.overlayManager.tilesOverlay.tileStates
                d.setTitle(r.verdict)
                d.setMessage(
                    r.details + "\n\nMap pieces on screen: ${t.total}, loaded ${t.upToDate + t.expired}, " +
                        "stretched ${t.scaled}, missing ${t.notFound}\n\nApp: $packageName " +
                        packageManager.getPackageInfo(packageName, 0).versionName +
                        (if (Settings.handedOver(this)) "\nRoads from the old Fog of War app: brought over" else "")
                )
            }
            // The card's own check may be running; wait for it to finish.
            if (!started) main.postDelayed({ start() }, 1000)
        }
        start()
    }

    private fun statusLine(): String {
        return when {
            !Settings.recording(this) -> "Recording off"
            Fog.hasFreshFix -> if (Fog.lastFix?.provider == PhoneLink.PROVIDER) "Recording from your phone" else "Recording"
            else -> when (PhoneGps.state) {
                PhoneLink.State.CONNECTED -> "Phone connected, waiting for its GPS…"
                PhoneLink.State.BLUETOOTH_OFF -> "Bluetooth is off"
                PhoneLink.State.NO_BLUETOOTH -> "This screen's Bluetooth can't be used by apps"
                PhoneLink.State.FAILED -> "Bluetooth problem, trying again…"
                else -> "Waiting for the Ambient GPS app on your phone…"
            }
        }
    }

    private fun applyMode(m: Fog.Mode) {
        mode = m
        val driving = m == Fog.Mode.DRIVING
        gate.blocked = driving
        controls.visibility = if (driving) View.GONE else View.VISIBLE
        chip.visibility = if (driving) View.VISIBLE else View.GONE
        lookButton.visibility = chip.visibility
        main.removeCallbacks(backToCar)
        if (driving) {
            dialog?.dismiss()
            following = true
            lastFollowed = null
            if (map.zoomLevelDouble < 14.0 || map.zoomLevelDouble > 17.5) map.controller.setZoom(DRIVE_ZOOM)
        }
    }

    private fun refreshInView() {
        val bb = map.boundingBox
        inView = if (map.zoomLevelDouble >= 9.0) Fog.seen.fractionIn(bb.latNorth, bb.latSouth, bb.lonWest, bb.lonEast) else null
        refresh()
    }

    // ---- Buttons ------------------------------------------------------------------------

    /** While driving: the whole map for a moment, then back to the car by itself. */
    private fun lookAround() {
        showAll()
        main.postDelayed(backToCar, LOOK_MS)
        refresh()
    }

    private val backToCar = Runnable { follow() }

    private fun follow() {
        main.removeCallbacks(backToCar)
        following = true
        lastFollowed = null
        val fix = Fog.lastFix ?: return
        map.controller.animateTo(GeoPoint(fix.latitude, fix.longitude), 16.0, 600L)
    }

    private fun showAll() {
        val b = Fog.seen.bounds() ?: return
        following = false
        map.zoomToBoundingBox(BoundingBox(b[0], b[3], b[1], b[2]), true, px(90))
    }

    private fun toggleRecording() {
        if (Settings.recording(this)) {
            Settings.setRecording(this, false)
            RecorderService.stop(this)
        } else {
            Settings.setRecording(this, true)
            startRecording(ask = true)
        }
        main.postDelayed({ refresh() }, 200)
    }

    private fun confirmReset() {
        if (Fog.mode != Fog.Mode.PARKED) return
        dialog = AlertDialog.Builder(this)
            .setTitle("Bring back all the fog?")
            .setMessage("This erases every road you have revealed. It can't be undone.")
            .setPositiveButton("Erase") { _, _ -> Fog.reset() }
            .setNegativeButton("Keep my map", null)
            .show()
    }

    // ---- Permissions and recording ------------------------------------------------------

    private fun hasLocation() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun startRecording(ask: Boolean) {
        runCatching { RecorderService.start(this) }
        // Only a fallback, for a device with its own GPS. Recording from the phone doesn't wait for it.
        if (ask && !hasLocation()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION && Settings.recording(this)) startRecording(ask = false)
        refresh()
    }

    // ---- Lifecycle ----------------------------------------------------------------------

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        map.onResume()
        Fog.useCar()
        Fog.listen(onFog)
        if (Settings.recording(this) && !Fog.recording) startRecording(ask = false)
        mode = null
        refreshInView()
        main.post(tick)
    }

    override fun onPause() {
        main.removeCallbacks(tick)
        main.removeCallbacks(backToCar)
        Fog.unlisten(onFog)
        Fog.releaseCar()
        Fog.save()
        val c = map.mapCenter
        Settings.setCamera(this, c.latitude, c.longitude, map.zoomLevelDouble)
        map.onPause()
        dialog?.dismiss()
        super.onPause()
    }

    override fun onDestroy() {
        map.onDetach()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        }
    }

    // ---- Small view helpers -------------------------------------------------------------

    private fun px(v: Int) = (v * dp).toInt()

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * dp
    }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = sp
        setTextColor(color)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun button(label: String, danger: Boolean = false, onClick: () -> Unit) =
        text(label, 20f, if (danger) Color.rgb(255, 140, 130) else Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = px(72)
            setPadding(px(22), 0, px(22), 0)
            background = rounded(Color.argb(225, 24, 29, 42), 18f)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(px(6), 0, px(6), 0) }
        }

    /** Wraps the map. Notices the first touch (to stop following) and swallows all touches while driving. */
    private class TouchGate(context: Context, private val onTouch: () -> Unit) : FrameLayout(context) {
        var blocked = false

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            if (blocked) return true
            if (e.actionMasked == MotionEvent.ACTION_MOVE || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) onTouch()
            return false
        }

        @Suppress("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean = blocked
    }

    companion object {
        private const val REQ_LOCATION = 1
        private const val DRIVE_ZOOM = 16.0
        private const val LOOK_MS = 15_000L

        private fun km2(v: Double): String = when {
            v < 10 -> String.format(Locale.US, "%.2f", v)
            v < 1000 -> String.format(Locale.US, "%.1f", v)
            else -> String.format(Locale.US, "%,.0f", v)
        }

        /**
         * OpenStreetMap's own tiles. They need no API key (CARTO's started to in September 2026),
         * but their policy asks for a clear app name, no bulk downloads and visible attribution:
         * https://operations.osmfoundation.org/policies/tiles/
         */
        val OSM_TILES = XYTileSource(
            "OpenStreetMap", 0, 19, 256, ".png",
            arrayOf("https://tile.openstreetmap.org/"),
            "© OpenStreetMap contributors",
            TileSourcePolicy(
                2,
                TileSourcePolicy.FLAG_NO_BULK or TileSourcePolicy.FLAG_NO_PREVENTIVE or
                    TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL or TileSourcePolicy.FLAG_USER_AGENT_NORMALIZED,
            ),
        )

        /**
         * Turns the light map dark: flips brightness and keeps only a hint of each colour. The map
         * colours streets by their type, which would compete with the driven ones.
         */
        val NIGHT = nightFilter(chroma = 0.22f, contrast = 1.15f)

        private fun nightFilter(chroma: Float, contrast: Float): ColorMatrixColorFilter {
            val luma = floatArrayOf(0.30f, 0.59f, 0.11f)
            val lift = floatArrayOf(12f, 15f, 24f)
            val m = FloatArray(20)
            for (row in 0..2) {
                for (col in 0..2) m[row * 5 + col] = (if (row == col) chroma else 0f) - (chroma + contrast) * luma[col]
                m[row * 5 + 4] = 255f * contrast + lift[row]
            }
            m[18] = 1f
            return ColorMatrixColorFilter(m)
        }
    }
}
