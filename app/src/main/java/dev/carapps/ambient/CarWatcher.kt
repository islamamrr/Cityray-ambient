package dev.carapps.ambient

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import dev.carapps.car.CarDecode
import dev.carapps.car.CarSensor
import dev.carapps.car.EcarxCar
import dev.carapps.car.EcarxCatalog
import dev.carapps.car.EcarxSignals
import dev.carapps.car.Zone

/**
 * Everything the Road trip scene mirrors from the real car: outside temperature, day / night,
 * speed and gear (the sensor API, OBSERVED), plus lights, brakes, indicators, wipers, windows
 * and horn from the raw CAN signals (EcarxSignals).
 *
 * Signal names come from the head unit's own firmware (the SignalId_ fields), matched without
 * caring about case. Lights, brake and indicators were OBSERVED on the Cityray (CAR_NOTES.md).
 * Horn, wipers and windows are GUESSES from names in the Geely system apps; how they decode is
 * guessed too, so every raw value is kept in [diagnostics] for the settings screen. On a phone
 * nothing connects and the scene simply runs on its own.
 */
class CarWatcher(private val context: Context, private val onChange: (State) -> Unit) {

    data class State(
        val tempC: Float = Float.NaN,
        val dark: Boolean? = null,
        val speedKmh: Float = Float.NaN,
        val gear: CarDecode.Gear = CarDecode.Gear.UNKNOWN,
        val lowBeam: Boolean? = null,
        val highBeam: Boolean = false,
        val fog: Boolean = false,
        val brake: Boolean = false,
        val reverse: Boolean = false,
        val turnLeft: Boolean = false,
        val turnRight: Boolean = false,
        val wipers: Int = 0,
        val windowFront: Float = 0f,
        val windowRear: Float = 0f,
        val horn: Boolean = false,
        /** The car's total distance in km, or NaN if the car doesn't share it. */
        val odometerKm: Double = Double.NaN,
        /** Position from the car's own GPS (telematics unit), when it shares one. NaN otherwise. */
        val lat: Double = Double.NaN,
        val lon: Double = Double.NaN,
    )

    private val car = EcarxCar(context)
    private val signals = EcarxSignals(context)
    private val main = Handler(Looper.getMainLooper())
    private var worker: HandlerThread? = null
    private var bg: Handler? = null
    /** Slow, risky calls (body-module functions, the hunt) get their own thread, so they can never stall the signal reads. */
    private var slowThread: HandlerThread? = null
    private var slow: Handler? = null
    private var lastPollMs = 0L
    private var funcsOff = false
    private val funcVals = java.util.concurrent.ConcurrentHashMap<String, Float>()
    private var running = false
    private var tries = 0

    var state = State()
        private set

    /** Signal name -> id, for the signals this car has. */
    private val found = LinkedHashMap<String, Int>()
    private val raw = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** One line per signal with its latest raw value, for the settings screen. */
    fun diagnostics(): String {
        val head = when {
            !running -> "Not running."
            signals.isConnected -> "Car signals connected (${signals.route}). Found ${found.size} of ${WANTED.size}, last read " +
                (if (lastPollMs == 0L) "never" else "${(System.currentTimeMillis() - lastPollMs) / 1000} s ago") + "." +
                (signals.lastError?.let { " Last error: ${it.take(80)}" } ?: "") + (if (funcsOff) " Body-module functions switched off (too slow)." else "")
            else -> "Car signals not connected" + (signals.lastError?.let { ": $it" } ?: ".")
        }
        val s = state
        val sensors = "Speed ${fmt(s.speedKmh)} km/h, gear ${s.gear}, outside ${fmt(s.tempC)}°"
        val decoded = "Shown in the scene: " + listOf(
            "lights " + when { s.highBeam -> "high"; s.lowBeam == true -> "dipped"; s.lowBeam == false -> "off"; else -> "?" },
            "brake " + (if (s.brake) "on" else "off"),
            "indicator " + when { s.turnLeft -> "left"; s.turnRight -> "right"; else -> "off" },
            "wipers " + s.wipers,
            "driver window ${Math.round(s.windowFront * 100)}%",
            "rear window ${Math.round(s.windowRear * 100)}%",
            "horn " + (if (s.horn) "on" else "off"),
        ).joinToString(", ")
        return (listOf(head, sensors, decoded, "") + FUNCS.keys.map { n -> "$n = " + (raw[n] ?: "no answer") } + WANTED.map { n -> "$n = " + (raw[n] ?: if (n in found) "?" else "not on this car") })
            .joinToString("\n")
    }

    fun start() {
        if (running) return
        running = true
        val ok = car.start(object : EcarxCar.Listener {
            override fun onValueChanged(sensorId: Int, value: Float) {
                when (sensorId) {
                    CarSensor.OUTDOOR_TEMP.id -> update(state.copy(tempC = if (value in -40f..70f) value else Float.NaN))
                    CarSensor.SPEED.id -> update(state.copy(speedKmh = if (value in 0f..300f) value else Float.NaN))
                }
            }

            override fun onEventChanged(sensorId: Int, event: Int) {
                when (sensorId) {
                    CarSensor.DAY_NIGHT.id -> update(state.copy(dark = when (event - CarSensor.DAY_NIGHT.id) { 1 -> false; 2 -> true; else -> null }))
                    CarSensor.GEAR.id -> update(state.copy(gear = CarDecode.gear(event)))
                }
            }
        }, listOf(CarSensor.OUTDOOR_TEMP.id, CarSensor.DAY_NIGHT.id, CarSensor.SPEED.id, CarSensor.GEAR.id))
        if (!ok) return
        var s = state
        car.latestValue(CarSensor.OUTDOOR_TEMP.id)?.let { if (it in -40f..70f) s = s.copy(tempC = it) }
        car.latestValue(CarSensor.SPEED.id)?.let { if (it in 0f..300f) s = s.copy(speedKmh = it) }
        car.latestEvent(CarSensor.DAY_NIGHT.id)?.let { e ->
            s = s.copy(dark = when (e - CarSensor.DAY_NIGHT.id) { 1 -> false; 2 -> true; else -> null })
        }
        car.latestEvent(CarSensor.GEAR.id)?.let { s = s.copy(gear = CarDecode.gear(it)) }
        update(s)

        val t = HandlerThread("car-signals").also { it.start() }
        worker = t
        bg = Handler(t.looper)
        val st = HandlerThread("car-slow").also { it.start() }
        slowThread = st
        slow = Handler(st.looper)
        tries = 0
        bg?.post(connect)
    }

    fun stop() {
        running = false
        bg?.removeCallbacksAndMessages(null)
        slow?.removeCallbacksAndMessages(null)
        runCatching { signals.disconnect() }
        worker?.quitSafely()
        worker = null
        bg = null
        slowThread?.quitSafely()
        slowThread = null
        slow = null
        car.stop()
    }

    private val connect: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            if (!signals.connect(car)) {
                // ECARX's proxy connects a moment later; try a few times, then every minute.
                tries++
                bg?.postDelayed(this, if (tries < 10) 1500L else 60_000L)
                return
            }
            found.clear()
            // The car's own GPS position, if the head unit hears it: SPA names it PosnLat / PosnLgt.
            gpsIds.clear()
            for ((n, id) in signals.ids) if (GPS.containsMatchIn(n) && !NOISE.containsMatchIn(n)) gpsIds[n] = id
            val byLower = signals.ids.entries.associate { it.key.lowercase() to it }
            for (name in WANTED) {
                val hit = byLower[name.lowercase()] ?: continue
                found[name] = hit.value
            }
            // Some named ids aren't in the car; one bad id makes the service refuse the whole list.
            val usable = signals.usable(found.values)
            found.entries.retainAll { it.value in usable }
            val gpsUsable = signals.usable(gpsIds.values)
            gpsIds.entries.retainAll { it.value in gpsUsable }
            signals.subscribe(found.values) { _, _ -> bg?.post(poll) }
            bg?.post(poll)
            slow?.removeCallbacks(funcs)
            slow?.post(funcs)
        }
    }

    /** Reads every found signal. Runs on change and twice a second, so a missed event doesn't stick. */
    private val poll: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            bg?.removeCallbacks(this)
            if (!signals.isConnected) {
                // The car's signal service went away: connect again rather than read nothing forever.
                tries = 0
                bg?.post(connect)
                return
            }
            val v = HashMap<String, Float>()
            for ((name, id) in found) {
                val n = signals.number(id) ?: continue
                v[name] = n.toFloat()
                raw[name] = n.toString()
            }
            for ((name, id) in gpsIds) {
                val n = signals.number(id) ?: continue
                gpsRaw[name] = n.toDouble()
            }
            v.putAll(funcVals)
            lastPollMs = System.currentTimeMillis()
            main.post { if (running) update(decode(v)) }
            bg?.postDelayed(this, 500L)
        }
    }

    /** The body module's own functions, a second route to wipers and windows. Every 2 s on the slow thread; off for good if a call is slow. */
    private val funcs: Runnable = object : Runnable {
        override fun run() {
            if (!running || funcsOff) return
            for ((name, idZone) in FUNCS) {
                val t0 = System.currentTimeMillis()
                val n = runCatching { car.functionValue(idZone.first, idZone.second) }.getOrNull()
                if (System.currentTimeMillis() - t0 > 800) { funcsOff = true; funcVals.clear(); return }
                if (n == null) { funcVals.remove(name); continue }
                funcVals[name] = n.toFloat()
                raw[name] = "0x" + Integer.toHexString(n) + " ($n)"
            }
            slow?.postDelayed(this, 2000L)
        }
    }

    // ---------- Hunt: which signals move while the check screen is open ----------

    private val huntStart = HashMap<String, Float>()
    private val huntSeen = LinkedHashMap<String, MutableList<String>>()
    private var hunting = false

    /** Starts watching every window, horn, wiper and light signal, to see which ones move. */
    fun startHunt() {
        huntStart.clear(); synchronized(huntSeen) { huntSeen.clear() }
        passes = 0; cursor = 0
        hunting = true
        slow?.post(hunt)
    }

    fun stopHunt() {
        hunting = false
        slow?.removeCallbacks(hunt)
    }

    /** Signals that changed since [startHunt], each with the values it went through. */
    fun huntReport(): String {
        if (!signals.isConnected) return "Car signals not connected."
        if (huntSeen.isEmpty()) return "Nothing has changed yet. Watching ${huntIds ?: 0} signals and ${huntFunctions ?: 0} functions, ${passes} full rounds so far" + (if (slowFns >= 5) " (functions skipped, too slow)" else "") + ". Move a window, honk, use the wipers or the lights."
        // Likely ones (windows, horn, wipers, lights, doors) first, then everything else.
        val rows = synchronized(huntSeen) { huntSeen.entries.map { it.key to it.value.toList() } }
        return "Round ${passes + 1}. " + rows.size + " changed.\n" + rows.sortedBy { if (HUNT.containsMatchIn(it.first)) 0 else 1 }.take(60)
            .joinToString("\n") { (n, vals) -> "$n: " + vals.takeLast(8).joinToString(" > ") }
    }

    /** One thing the hunt watches: a raw signal, or a body-module function in a zone. */
    private class Probe(val name: String, val signal: Int, val fn: Int = 0, val zone: Int = Zone.NONE)

    private var probes: List<Probe>? = null
    private var likely: List<Probe> = emptyList()
    private var cursor = 0
    private var passes = 0
    private var slowFns = 0

    /**
     * Reads the watch list a slice at a time (about 0.3 s of work, then a short rest), so a slow
     * function call can't freeze the whole check. Likely signals come first, functions last.
     */
    private val hunt: Runnable = object : Runnable {
        override fun run() {
            if (!running || !hunting || !signals.isConnected) return
            val list = probes ?: buildProbes().also { probes = it; cursor = 0 }
            // Likely signals (windows, horn, wipers, lights) every time, as 0.7 did; the rest a slice at a time.
            for (p in likely) signals.number(p.signal)?.toFloat()?.let { note(p.name, it) }
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < 300 && list.isNotEmpty()) {
                if (cursor >= list.size) { cursor = 0; passes++ }
                val p = list[cursor++]
                if (p.fn != 0) {
                    if (slowFns >= 5) continue
                    val c0 = System.currentTimeMillis()
                    val n = runCatching { car.functionValue(p.fn, p.zone) }.getOrNull()
                    if (System.currentTimeMillis() - c0 > 250) slowFns++
                    if (n != null && n != 0xff) note(p.name, n.toFloat())
                } else {
                    val v = signals.number(p.signal)?.toFloat() ?: continue
                    note(p.name, v)
                }
            }
            slow?.postDelayed(this, 100L)
        }
    }

    private fun buildProbes(): List<Probe> {
        // Only signals that answered once: asking the service for ids the car lacks, over and
        // over, is what broke all signal reads in 0.7.3.
        val sigs = signals.ids.filter { (n, id) -> !NOISE.containsMatchIn(n) && signals.number(id) != null }
            .map { (n, id) -> Probe(n, id) }
            .sortedBy { if (HUNT.containsMatchIn(it.name)) 0 else 1 }
        huntIds = sigs.size
        likely = sigs.filter { HUNT.containsMatchIn(it.name) }
        val fns = runCatching {
            EcarxCatalog.get(context).functions.filter { car.functionStatus(it.id) == "active" || car.functionStatus(it.id, Zone.DRIVER) == "active" }
        }.getOrDefault(emptyList())
        huntFunctions = fns.size
        return sigs + fns.flatMap { f ->
            listOf(Probe("fn ${f.name}", 0, f.id, Zone.NONE), Probe("fn ${f.name} (driver)", 0, f.id, Zone.DRIVER))
        }
    }

    private var huntFunctions: Int? = null
    private var huntIds: Int? = null

    private fun note(name: String, v: Float) {
        val first = huntStart.getOrPut(name) { v }
        synchronized(huntSeen) { noteLocked(name, v, first) }
    }

    private fun noteLocked(name: String, v: Float, first: Float) {
        val list = huntSeen[name]
        if (list == null) {
            if (v != first) huntSeen[name] = mutableListOf(fmtRaw(first), fmtRaw(v))
        } else if (list.last() != fmtRaw(v)) list.add(fmtRaw(v))
    }

    private fun fmtRaw(v: Float) = if (v == Math.round(v).toFloat()) Math.round(v).toString() else String.format(java.util.Locale.US, "%.1f", v)

    private fun decode(v: Map<String, Float>): State {
        fun on(name: String) = (v[name] ?: 0f) >= 0.5f
        val wipeActive = on("WipgInfoWiprActv")
        val wipeSpeed = (v["WipgInfoWipgSpdInfo"] ?: 0f).toInt()
        // BCM_FUNC_WIPER: 0 off, then 0x21010101 auto, ..02 low, ..03 high, ..04 intermittent.
        val gear = (v["BCM_FUNC_WIPER"]?.toInt() ?: 0) - 0x21010100
        val wipers = when {
            gear == 3 -> 2
            gear in 1..4 -> 1
            !wipeActive && wipeSpeed <= 0 -> 0
            wipeSpeed >= 3 -> 2
            else -> 1
        }
        val odo = v["TotDstTrvld"]?.toDouble()?.takeIf { it > 0 } ?: state.odometerKm
        return state.copy(
            lowBeam = if ("ExtrLtgStsLoBeam" in v) on("ExtrLtgStsLoBeam") else null,
            highBeam = on("ExtrLtgStsHiBeam"),
            fog = on("ExtrLtgStsFrntFog"),
            brake = on("ExtrLtgStsStopLi"),
            reverse = on("ExtrLtgStsReverseLi"),
            turnLeft = on("ExtrLtgStsTurnIndrLe"),
            turnRight = on("ExtrLtgStsTurnIndrRi"),
            wipers = wipers,
            windowFront = if (v.containsKey("WinPosnStsAtDrvr")) window(v["WinPosnStsAtDrvr"]) else windowPct(v["BCM_FUNC_WINDOW_CURRENT_POS driver"]) ?: 0f,
            windowRear = if (v.containsKey("WinPosnStsAtReLe")) window(v["WinPosnStsAtReLe"]) else windowPct(v["BCM_FUNC_WINDOW_CURRENT_POS rear left"]) ?: 0f,
            horn = on("ActvOfHorn"),
            odometerKm = odo,
            lat = pickCoord("Lat", -90.0..90.0),
            lon = pickCoord("Lgt|Lon", -180.0..180.0),
            // The sensor API's speed wins; the raw signal fills in when it is missing.
            speedKmh = if (state.speedKmh.isNaN()) v["VehSpdLgtA"]?.takeIf { it in 0f..300f } ?: Float.NaN else state.speedKmh,
        )
    }

    /**
     * Window position, SPA style (Volvo's platform, which Geely shares): 0 unknown, 1 fully
     * closed, 2 to 25 open in steps of 4%, 26 fully open, above that reserved. Islam saw the old
     * guess (steps of 10%) show half open as fully open and fully open as closed, which fits
     * this scale. The raw value is in the car-signals check to confirm.
     */
    private fun window(raw: Float?): Float {
        val r = (raw ?: return 0f).toInt()
        return when {
            r <= 1 -> 0f
            r >= 26 -> 1f
            else -> ((r - 1) * 0.04f).coerceIn(0f, 1f)
        }
    }

    private val gpsIds = LinkedHashMap<String, Int>()
    private val gpsRaw = LinkedHashMap<String, Double>()

    /** GPS signals the car names, with their latest values, for the Places screen. */
    fun gpsDiagnostics(): String = if (!signals.isConnected) "Car signals not connected."
    else if (gpsIds.isEmpty()) "The car names no position signals."
    else gpsIds.keys.joinToString("\n") { n -> "$n = " + (gpsRaw[n]?.toString() ?: "?") }

    /**
     * A coordinate from the car's position signals. Some cars send degrees, others raw units
     * (for example milliarcseconds), so try the common scales and keep the first in range that
     * isn't zero.
     */
    private fun pickCoord(pattern: String, range: ClosedFloatingPointRange<Double>): Double {
        val re = Regex("Posn($pattern)", RegexOption.IGNORE_CASE)
        val v = gpsRaw.entries.firstOrNull { re.containsMatchIn(it.key) && it.value != 0.0 }?.value ?: return Double.NaN
        for (scale in doubleArrayOf(1.0, 1e-6, 1e-7, 1.0 / 3_600_000.0, 1.0 / 3600.0)) {
            val d = v * scale
            if (d in range && kotlin.math.abs(d) > 0.5) return d
        }
        return Double.NaN
    }

    /** BCM_FUNC_WINDOW_CURRENT_POS: 0 closed to 100 open. Null when the car doesn't answer. */
    private fun windowPct(raw: Float?): Float? = raw?.takeIf { it in 0f..100f }?.let { it / 100f }

    private fun update(s: State) {
        if (s == state) return
        state = s
        onChange(s)
    }

    private fun fmt(f: Float) = if (f.isNaN()) "?" else String.format(java.util.Locale.US, "%.1f", f)

    companion object {
        private val HUNT = Regex("Win|Horn|Wip|ExtrLtg|Sunroof|Roof|Door|Trunk|Hood|Lamp|Light", RegexOption.IGNORE_CASE)

        private val GPS = Regex("Posn(Lat|Lgt|Lon|Alti|Dir|Spd)|Satlt|Gnss|Gps", RegexOption.IGNORE_CASE)
        private val NOISE = Regex("(Chks|Cntr|Crc|Timeout|Qf)$|^TiAndDate|AmbTRaw|CmptmtT|EngFuCns|AsyObjType")

        /** Body-module functions read alongside the raw signals: name -> (id, zone). */
        private val FUNCS = mapOf(
            "BCM_FUNC_WIPER" to (0x21010100 to Zone.NONE),
            "BCM_FUNC_WINDOW_CURRENT_POS driver" to (0x21030600 to Zone.DRIVER),
            "BCM_FUNC_WINDOW_CURRENT_POS rear left" to (0x21030600 to Zone.REAR_LEFT),
        )

        val WANTED = listOf(
            "ExtrLtgStsLoBeam", "ExtrLtgStsHiBeam", "ExtrLtgStsFrntFog", "ExtrLtgStsStopLi",
            "ExtrLtgStsReverseLi", "ExtrLtgStsTurnIndrLe", "ExtrLtgStsTurnIndrRi",
            "WipgInfoWiprActv", "WipgInfoWipgSpdInfo",
            "WinPosnStsAtDrvr", "WinPosnStsAtReLe", "WinPosnStsAtPass", "WinPosnStsAtReRi",
            "ActvOfHorn", "TotDstTrvld", "VehSpdLgtA",
        )
    }
}
