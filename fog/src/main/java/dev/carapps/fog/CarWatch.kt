package dev.carapps.fog

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.carapps.car.CarDecode
import dev.carapps.car.CarSensor
import dev.carapps.car.EcarxCar

/**
 * Gear and speed from the car, read-only. Gear is CONFIRMED on the Cityray; speed (0x100100,
 * km/h) is OBSERVED. On a phone there is no car API, so both stay unknown and the app falls
 * back to GPS speed.
 */
class CarWatch(context: Context, private val onChange: () -> Unit) {

    private val car = EcarxCar(context)
    private val main = Handler(Looper.getMainLooper())
    private var running = false

    var gear: CarDecode.Gear = CarDecode.Gear.UNKNOWN
        private set
    /** km/h, or null when the car never answered. */
    var speedKmh: Float? = null
        private set

    val connected: Boolean get() = car.isStarted

    fun start() {
        if (running) return
        running = true
        car.start(object : EcarxCar.Listener {
            override fun onEventChanged(sensorId: Int, event: Int) {
                if (sensorId == CarSensor.GEAR.id) setGear(CarDecode.gear(event))
            }

            override fun onValueChanged(sensorId: Int, value: Float) {
                if (sensorId == CarSensor.SPEED.id) setSpeed(value)
            }
        }, listOf(CarSensor.GEAR.id, CarSensor.SPEED.id))
        main.post(poll)
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacks(poll)
        car.stop()
        gear = CarDecode.Gear.UNKNOWN
        speedKmh = null
    }

    // Sensors push about 10 times a second but may go quiet when nothing changes, so also ask.
    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            car.latestEvent(CarSensor.GEAR.id)?.let { setGear(CarDecode.gear(it)) }
            car.latestValue(CarSensor.SPEED.id)?.let { setSpeed(it) }
            main.postDelayed(this, 1000)
        }
    }

    private fun setGear(g: CarDecode.Gear) {
        if (g == gear) return
        gear = g
        onChange()
    }

    private fun setSpeed(raw: Float) {
        val v = CarDecode.number(raw)
        if (v.isNaN() || v < 0f || v > 300f) return
        val old = speedKmh
        speedKmh = v
        // Only act on changes that matter; the sensor repeats itself constantly.
        if (old == null || (old > MOVING_KMH) != (v > MOVING_KMH)) onChange()
    }

    companion object {
        const val MOVING_KMH = 3f
    }
}
