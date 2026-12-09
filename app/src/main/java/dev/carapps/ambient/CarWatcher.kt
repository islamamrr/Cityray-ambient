package dev.carapps.ambient

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import dev.carapps.car.CarDecode
import dev.carapps.car.CarSensor
import dev.carapps.car.EcarxCar
import dev.carapps.car.EcarxSignals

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
class CarWatcher(context: Context, private val onChange: (State) -> Unit) {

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
    )

    private val car = EcarxCar(context)
    private val signals = EcarxSignals(context)
    private val main = Handler(Looper.getMainLooper())
    private var worker: HandlerThread? = null
    private var bg: Handler? = null
    private var running = false
    private var tries = 0

    var state = State()
        private set

    /** Signal name -> id, for the signals this car has. */
    private val found = LinkedHashMap<String, Int>()
    private val raw = LinkedHashMap<String, String>()

    /** One line per signal with its latest raw value, for the settings screen. */
    fun diagnostics(): String {
        val head = when {
            !running -> "Not running."
            signals.isConnected -> "Car signals connected (${signals.route}). Found ${found.size} of ${WANTED.size}."
            else -> "Car signals not connected" + (signals.lastError?.let { ": $it" } ?: ".")
        }
        val s = state
        val sensors = "Speed ${fmt(s.speedKmh)} km/h, gear ${s.gear}, outside ${fmt(s.tempC)}°"
        return (listOf(head, sensors) + WANTED.map { n -> "$n = " + (raw[n] ?: if (n in found) "?" else "not on this car") })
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
        tries = 0
        bg?.post(connect)
    }

    fun stop() {
        running = false
        bg?.removeCallbacksAndMessages(null)
        runCatching { signals.disconnect() }
        worker?.quitSafely()
        worker = null
        bg = null
        car.stop()
    }

    private val connect = object : Runnable {
        override fun run() {
            if (!running) return
            if (!signals.connect(car)) {
                // ECARX's proxy connects a moment later; try a few times, then every minute.
                tries++
                bg?.postDelayed(this, if (tries < 10) 1500L else 60_000L)
                return
            }
            found.clear()
            val byLower = signals.ids.entries.associate { it.key.lowercase() to it }
            for (name in WANTED) {
                val hit = byLower[name.lowercase()] ?: continue
                found[name] = hit.value
            }
            // Some named ids aren't in the car; one bad id makes the service refuse the whole list.
            val usable = signals.usable(found.values)
            found.entries.retainAll { it.value in usable }
            signals.subscribe(found.values) { _, _ -> bg?.post(poll) }
            bg?.post(poll)
        }
    }

    /** Reads every found signal. Runs on change and twice a second, so a missed event doesn't stick. */
    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            bg?.removeCallbacks(this)
            val v = HashMap<String, Float>()
            for ((name, id) in found) {
                val n = signals.number(id) ?: continue
                v[name] = n.toFloat()
                raw[name] = n.toString()
            }
            main.post { if (running) update(decode(v)) }
            bg?.postDelayed(this, 500L)
        }
    }

    private fun decode(v: Map<String, Float>): State {
        fun on(name: String) = (v[name] ?: 0f) >= 0.5f
        val wipeActive = on("WipgInfoWiprActv")
        val wipeSpeed = (v["WipgInfoWipgSpdInfo"] ?: 0f).toInt()
        val wipers = when {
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
            windowFront = window(v["WinPosnStsAtDrvr"]),
            windowRear = window(v["WinPosnStsAtReLe"]),
            horn = on("ActvOfHorn"),
            odometerKm = odo,
            // The sensor API's speed wins; the raw signal fills in when it is missing.
            speedKmh = if (state.speedKmh.isNaN()) v["VehSpdLgtA"]?.takeIf { it in 0f..300f } ?: Float.NaN else state.speedKmh,
        )
    }

    /**
     * GUESS: SPA-style window position, 0 unknown, 1 fully closed, 2 to 11 opening in steps,
     * fully open at 11. A value above 11 is read as a percentage instead.
     */
    private fun window(raw: Float?): Float {
        val r = raw ?: return 0f
        return when {
            r <= 1f -> 0f
            r > 11f -> (r / 100f).coerceIn(0f, 1f)
            else -> ((r - 1f) / 10f).coerceIn(0f, 1f)
        }
    }

    private fun update(s: State) {
        if (s == state) return
        state = s
        onChange(s)
    }

    private fun fmt(f: Float) = if (f.isNaN()) "?" else String.format(java.util.Locale.US, "%.1f", f)

    companion object {
        val WANTED = listOf(
            "ExtrLtgStsLoBeam", "ExtrLtgStsHiBeam", "ExtrLtgStsFrntFog", "ExtrLtgStsStopLi",
            "ExtrLtgStsReverseLi", "ExtrLtgStsTurnIndrLe", "ExtrLtgStsTurnIndrRi",
            "WipgInfoWiprActv", "WipgInfoWipgSpdInfo",
            "WinPosnStsAtDrvr", "WinPosnStsAtReLe",
            "ActvOfHorn", "TotDstTrvld", "VehSpdLgtA",
        )
    }
}
