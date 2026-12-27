package dev.carapps.ambient.scene

import kotlin.math.floor
import kotlin.math.hypot

/**
 * A round trip of all Egypt, driven with the car's real kilometres: every kilometre on the
 * odometer is one (or more, see the settings) on this route. Distances are the approximate
 * road distances; the points in between only bend the line on the map.
 */
object GrandTour {
    class Stop(val name: String, val lon: Double, val lat: Double, val legKm: Int, val land: Int, val via: DoubleArray = doubleArrayOf())

    // Each stop is reached by a leg of legKm through the landscape land. The list starts and ends in Cairo.
    val stops = arrayOf(
        Stop("CAIRO", 31.24, 30.04, 0, RoadTripScene.CITY),
        Stop("TANTA", 31.00, 30.79, 94, RoadTripScene.DELTA),
        Stop("RASHID", 30.42, 31.38, 112, RoadTripScene.DELTA),
        Stop("ALEXANDRIA", 29.92, 31.18, 65, RoadTripScene.COAST),
        Stop("ALAMEIN", 28.95, 30.82, 106, RoadTripScene.COAST),
        Stop("MATROUH", 27.24, 31.33, 185, RoadTripScene.COAST, doubleArrayOf(28.1, 31.05)),
        Stop("SIWA", 25.52, 29.20, 305, RoadTripScene.DESERT, doubleArrayOf(27.0, 30.3)),
        Stop("BAHARIYA", 28.87, 28.35, 400, RoadTripScene.DESERT, doubleArrayOf(27.2, 28.9)),
        Stop("FARAFRA", 27.97, 27.06, 185, RoadTripScene.WHITE_DESERT, doubleArrayOf(28.5, 27.7)),
        Stop("DAKHLA", 29.00, 25.50, 310, RoadTripScene.WHITE_DESERT, doubleArrayOf(27.9, 26.2)),
        Stop("KHARGA", 30.55, 25.44, 190, RoadTripScene.DESERT),
        Stop("LUXOR", 32.64, 25.70, 270, RoadTripScene.DESERT, doubleArrayOf(31.6, 25.2)),
        Stop("ASWAN", 32.90, 24.09, 215, RoadTripScene.NILE, doubleArrayOf(32.8, 25.0)),
        Stop("ABU SIMBEL", 31.63, 22.35, 290, RoadTripScene.DESERT, doubleArrayOf(32.0, 23.3)),
        Stop("EDFU", 32.87, 24.98, 400, RoadTripScene.NILE, doubleArrayOf(32.2, 23.4)),
        Stop("MARSA ALAM", 34.86, 25.07, 230, RoadTripScene.HILLS),
        Stop("QUSEIR", 34.24, 26.10, 135, RoadTripScene.COAST),
        Stop("HURGHADA", 33.78, 27.25, 140, RoadTripScene.COAST),
        Stop("AIN SOKHNA", 32.30, 29.60, 340, RoadTripScene.COAST, doubleArrayOf(33.05, 28.36, 32.6, 29.11)),
        Stop("SUEZ", 32.52, 29.97, 55, RoadTripScene.CANAL),
        Stop("SHARM", 34.28, 27.95, 340, RoadTripScene.HILLS, doubleArrayOf(32.8, 29.5, 33.3, 28.9, 33.7, 28.3)),
        Stop("DAHAB", 34.48, 28.50, 95, RoadTripScene.HILLS),
        Stop("ST CATHERINE", 33.95, 28.56, 135, RoadTripScene.HILLS),
        Stop("NUWEIBA", 34.62, 29.00, 120, RoadTripScene.HILLS),
        Stop("TABA", 34.85, 29.46, 70, RoadTripScene.COAST),
        Stop("ISMAILIA", 32.27, 30.60, 330, RoadTripScene.CANAL, doubleArrayOf(33.7, 29.9, 32.8, 30.2)),
        Stop("PORT SAID", 32.28, 31.24, 80, RoadTripScene.CANAL),
        Stop("DAMIETTA", 31.81, 31.42, 65, RoadTripScene.COAST),
        Stop("MANSOURA", 31.38, 31.04, 65, RoadTripScene.DELTA),
        Stop("CAIRO", 31.24, 30.04, 130, RoadTripScene.OLD_CAIRO, doubleArrayOf(31.2, 30.5)),
    )

    val totalKm = stops.sumOf { it.legKm }

    /** Where the tour stands: driving to stops[to], [left] km to go, [done] 0..1 of the leg, after [laps] full rounds. */
    class Position(val to: Int, val left: Double, val done: Double, val laps: Int, val km: Double) {
        val next get() = stops[to]
        val from get() = stops[to - 1]
    }

    fun at(km: Double): Position {
        val laps = floor(km / totalKm).toInt()
        var d = km - laps * totalKm
        for (i in 1 until stops.size) {
            if (d < stops[i].legKm || i == stops.size - 1) return Position(i, stops[i].legKm - d, (d / stops[i].legKm).coerceIn(0.0, 1.0), laps, km - laps * totalKm)
            d -= stops[i].legKm
        }
        error("unreachable")
    }

    /** Stop indexes reached when going from [fromKm] to [toKm]. */
    fun reached(fromKm: Double, toKm: Double): List<Int> {
        val out = ArrayList<Int>()
        if (toKm <= fromKm || toKm - fromKm > totalKm) return out
        var edge = floor(fromKm / totalKm) * totalKm
        while (edge <= toKm) {
            for (i in 1 until stops.size) { edge += stops[i].legKm; if (edge > fromKm && edge <= toKm) out += i }
        }
        return out
    }

    /** The bends of leg [i], as lon, lat pairs from the stop before to the stop itself. */
    fun line(i: Int): DoubleArray = doubleArrayOf(stops[i - 1].lon, stops[i - 1].lat) + stops[i].via + doubleArrayOf(stops[i].lon, stops[i].lat)

    /** The point [f] (0..1) along leg [i]: lon, lat, and 1 or -1 for heading east or west. */
    fun point(i: Int, f: Double): DoubleArray {
        val l = line(i)
        var total = 0.0
        for (k in 2 until l.size step 2) total += hypot(l[k] - l[k - 2], l[k + 1] - l[k - 1])
        var d = f * total
        for (k in 2 until l.size step 2) {
            val seg = hypot(l[k] - l[k - 2], l[k + 1] - l[k - 1])
            if (d <= seg || k == l.size - 2) {
                val q = if (seg == 0.0) 0.0 else (d / seg).coerceIn(0.0, 1.0)
                return doubleArrayOf(l[k - 2] + (l[k] - l[k - 2]) * q, l[k - 1] + (l[k + 1] - l[k - 1]) * q, if (l[k] >= l[k - 2]) 1.0 else -1.0)
            }
            d -= seg
        }
        return doubleArrayOf(l[0], l[1], 1.0)
    }
}
