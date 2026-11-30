package dev.carapps.ambient

import android.content.Context
import dev.carapps.car.CarSensor
import dev.carapps.car.EcarxCar

/**
 * Reads the outside temperature and the car's day / night signal for the Road trip scene.
 * Both were OBSERVED on the Cityray (see CAR_NOTES.md). On a phone it never reports anything,
 * and the scene simply runs on the clock alone.
 */
class OutsideWatcher(context: Context, private val onChange: (tempC: Float, dark: Boolean?) -> Unit) {

    private val car = EcarxCar(context)
    private var tempC = Float.NaN
    private var dark: Boolean? = null

    fun start() {
        val ids = listOf(CarSensor.OUTDOOR_TEMP.id, CarSensor.DAY_NIGHT.id)
        val ok = car.start(object : EcarxCar.Listener {
            override fun onValueChanged(sensorId: Int, value: Float) {
                if (sensorId == CarSensor.OUTDOOR_TEMP.id) setTemp(value)
            }

            override fun onEventChanged(sensorId: Int, event: Int) {
                if (sensorId == CarSensor.DAY_NIGHT.id) setDark(event)
            }
        }, ids)
        if (!ok) return
        car.latestValue(CarSensor.OUTDOOR_TEMP.id)?.let { setTemp(it) }
        car.latestEvent(CarSensor.DAY_NIGHT.id)?.let { setDark(it) }
    }

    fun stop() {
        car.stop()
    }

    private fun setTemp(v: Float) {
        // The car reports nonsense outside this range when the sensor isn't ready.
        val t = if (v in -40f..70f) v else Float.NaN
        if (t == tempC || (t.isNaN() && tempC.isNaN())) return
        tempC = t
        onChange(tempC, dark)
    }

    private fun setDark(event: Int) {
        // 0x201001 day, 0x201002 night.
        val d = when (event - CarSensor.DAY_NIGHT.id) {
            1 -> false
            2 -> true
            else -> null
        }
        if (d == dark) return
        dark = d
        onChange(tempC, dark)
    }
}
