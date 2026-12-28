package dev.carapps.fog

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.carapps.car.CarDecode
import java.io.File

/**
 * The app's shared state: the fog itself, the last GPS fix, and the car's gear and speed.
 * The recording service feeds it; the map screen watches it. Everything runs on the main thread.
 *
 * The fog lives only in the app's private storage on the head unit (files/fog.bin). It never
 * leaves the device, and backups are off in the manifest.
 */
object Fog {

    enum class Mode {
        /** In Park, or no sign of driving: the full map, buttons and panning. */
        PARKED,
        /** Moving or in gear: follow the car, nothing to tap, one big glanceable chip. */
        DRIVING,
    }

    private const val TAG = "Fog"

    /** Half the width of the driven band around the car's path. Two lanes and a pavement. */
    const val REVEAL_RADIUS_M = 25.0
    /** How far the fog lifts on each side of that band: about a block or two. */
    private const val SIGHT_M = 150.0
    /** Fixes less accurate than this are ignored, so a GPS jump can't paint a stray blob. */
    private const val MAX_ACCURACY_M = 35f
    /** Fill the gap between two fixes only when they are this close, in metres and milliseconds. */
    private const val JOIN_MAX_M = 400f
    private const val JOIN_MAX_MS = 20_000L
    /** "New ground" shows for this long after the last new cell. */
    private const val NEW_GROUND_MS = 4_000L
    /** A drive ends after this long in Park. */
    private const val DRIVE_GAP_MS = 5 * 60_000L
    private const val SAVE_EVERY_MS = 30_000L

    /** The roads driven. This is what gets saved. */
    val store = FogStore()
    /** The ground the fog has lifted from: the driven roads and what lies beside them. */
    val seen = FogStore()
    private var file: File? = null
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()
    private var car: CarWatch? = null
    private var carUsers = 0

    var lastFix: Location? = null
        private set
    private var lastFixAt = 0L
    private var lastReveal: Location? = null
    private var newGroundAt = 0L
    private var dirty = false
    private var parkedSince = 0L

    /** Cells revealed since the current drive started. */
    var driveCells = 0
        private set
    var driveLat = 0.0
        private set

    var recording = false
        internal set

    val gear: CarDecode.Gear get() = car?.gear ?: CarDecode.Gear.UNKNOWN
    val carSpeedKmh: Float? get() = car?.speedKmh
    val carConnected: Boolean get() = car?.connected == true

    /** GPS speed while the fix is fresh, in km/h. Only used to tell moving from standing. */
    private val gpsSpeedKmh: Float?
        get() = lastFix?.takeIf { it.hasSpeed() && SystemClock.elapsedRealtime() - lastFixAt < 5000 }?.let { it.speed * 3.6f }

    /**
     * Driving whenever any gear but Park is engaged, or the car (or GPS, on a phone) says
     * we are moving. Parked only when nothing says otherwise.
     */
    val mode: Mode
        get() {
            val g = gear
            if (g != CarDecode.Gear.UNKNOWN && g != CarDecode.Gear.P) return Mode.DRIVING
            val moving = (carSpeedKmh ?: 0f) > CarWatch.MOVING_KMH || (gpsSpeedKmh ?: 0f) > 10f
            return if (moving) Mode.DRIVING else Mode.PARKED
        }

    val onNewGround: Boolean get() = SystemClock.elapsedRealtime() - newGroundAt < NEW_GROUND_MS

    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "fog.bin")
        file = f
        if (f.exists() && !store.load(f)) {
            // Keep a damaged file aside instead of overwriting it on the next save.
            Log.w(TAG, "fog.bin could not be read; kept as fog.bin.damaged")
            f.renameTo(File(f.parentFile, "fog.bin.damaged"))
        }
        Handover.take(context)?.let {
            store.merge(it)
            dirty = true
            Log.i(TAG, "Roads brought over from the separate app: ${it.cellCount} cells")
            if (save()) Settings.setHandedOver(context)
        }
        seen.setWidened(store, SIGHT_M)
        car = CarWatch(context.applicationContext) { onCarChange() }
        main.postDelayed(autosave, SAVE_EVERY_MS)
    }

    /** Starts recording if it is switched on, which it is until someone turns it off. */
    fun resumeRecording(context: Context) {
        if (Settings.recording(context) && !recording) runCatching { RecorderService.start(context) }
    }

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    private fun changed() { listeners.toList().forEach { it() } }

    /** Car data is shared by the service and the screen; it runs while either needs it. */
    fun useCar() {
        if (carUsers++ == 0) car?.start()
    }

    fun releaseCar() {
        if (carUsers > 0 && --carUsers == 0) car?.stop()
    }

    private var lastMode = Mode.PARKED

    private fun onCarChange() {
        val m = mode
        if (m != lastMode) {
            val now = SystemClock.elapsedRealtime()
            if (m == Mode.PARKED) {
                parkedSince = now
                save()
            } else if (parkedSince != 0L && now - parkedSince > DRIVE_GAP_MS) {
                driveCells = 0
            }
            lastMode = m
        }
        changed()
    }

    /** True while positions are arriving; false when the phone or GPS has gone quiet. */
    val hasFreshFix: Boolean get() = lastFix != null && SystemClock.elapsedRealtime() - lastFixAt < 15_000

    fun onLocation(loc: Location) {
        // The phone repeats its last position while it has no newer one.
        if (loc.provider == lastFix?.provider && loc.time == lastFix?.time) return
        // The phone's positions win over the head unit's own while they keep coming.
        if (loc.provider != PhoneLink.PROVIDER && lastFix?.provider == PhoneLink.PROVIDER &&
            SystemClock.elapsedRealtime() - lastFixAt < 30_000) return
        if (loc.hasAccuracy() && loc.accuracy > MAX_ACCURACY_M) return
        val prev = lastFix
        val now = SystemClock.elapsedRealtime()
        val prevAt = lastFixAt
        lastFix = loc
        lastFixAt = now

        if (isMoving(loc, prev, now - prevAt)) {
            val lr = lastReveal
            val join = lr != null && lr.distanceTo(loc) < JOIN_MAX_M && loc.time - lr.time in 0..JOIN_MAX_MS
            fun reveal(s: FogStore, radiusM: Double) =
                if (join) s.revealAlong(lr!!.latitude, lr.longitude, loc.latitude, loc.longitude, radiusM)
                else s.revealAround(loc.latitude, loc.longitude, radiusM)
            val added = reveal(store, REVEAL_RADIUS_M)
            lastReveal = loc
            if (added > 0) {
                newGroundAt = now
                driveCells += reveal(seen, REVEAL_RADIUS_M + SIGHT_M)
                driveLat = loc.latitude
                dirty = true
            }
        }
        onCarChange()
    }

    /**
     * Only reveal while really moving, so GPS drift while parked can't paint a blob around
     * the car. GPS speed decides, because the car's speed reading isn't reliable; the car's
     * and the distance covered are only used when the position comes without a speed.
     */
    private fun isMoving(loc: Location, prev: Location?, sincePrevMs: Long): Boolean {
        if (loc.hasSpeed()) return loc.speed > 1f
        carSpeedKmh?.let { return it > 2f }
        return prev != null && sincePrevMs < 10_000 && prev.distanceTo(loc) > 15f
    }

    /** Forget the start of the drawn line, e.g. when recording stops, so we never bridge a gap. */
    fun breakLine() {
        lastReveal = null
    }

    fun reset() {
        store.clear()
        seen.clear()
        driveCells = 0
        lastReveal = null
        dirty = true
        save()
        changed()
    }

    /** True when everything revealed is safely in the file. */
    fun save(): Boolean {
        val f = file ?: return false
        if (!dirty) return true
        return try {
            store.save(f)
            dirty = false
            true
        } catch (e: Exception) {
            Log.w(TAG, "Saving fog failed", e)
            false
        }
    }

    private val autosave = object : Runnable {
        override fun run() {
            save()
            main.postDelayed(this, SAVE_EVERY_MS)
        }
    }
}
