package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Egypt from above, with a tiny Cityray crawling round the [GrandTour] as the real car drives.
 * At night the Nile lights up like it does from orbit. Your saved places are pinned on it.
 * Tap a town or a pin for its name.
 */
class MapWorld(w: Int, h: Int) : PixelWorld(w, h, (h * 0.29f).toInt(), (h * 0.30f).toInt()) {

    var tourKm = 0.0
    /** Where the real car is, when the phone shares it. */
    var hereLat = Double.NaN
    var hereLon = Double.NaN
    /** The saved places: name, latitude, longitude. */
    var pins: List<Triple<String, Double, Double>> = emptyList()

    override val moves get() = false

    // ---------- Projection ----------

    private val sx = w / 13.3
    private val sy = sx * 1.148
    private val y32 = (h * 0.315).toInt()
    private fun px(lon: Double) = (lon - 24.35) * sx
    private fun py(lat: Double) = y32 + (31.9 - lat) * sy

    // ---------- Shapes, as lon, lat pairs ----------

    private val medCoast = doubleArrayOf(24.0, 32.05, 24.6, 31.95, 25.15, 31.57, 25.9, 31.62, 26.5, 31.5, 27.24, 31.38, 27.85, 31.22, 28.45, 31.05, 28.95, 30.86, 29.5, 30.97, 29.9, 31.2,
        30.07, 31.33, 30.37, 31.47, 31.0, 31.6, 31.5, 31.45, 31.84, 31.54, 32.3, 31.28, 33.0, 31.15, 33.3, 31.12, 33.8, 31.14, 34.22, 31.32, 34.45, 31.55, 34.65, 31.85, 34.8, 32.2, 34.98, 32.8, 35.1, 33.1, 35.5, 33.9, 35.95, 34.6, 35.75, 35.5, 35.9, 36.2, 36.2, 36.6, 35.5, 36.6, 34.6, 36.75, 33.9, 36.25,
        32.8, 36.05, 32.0, 36.5, 30.7, 36.85, 30.4, 36.25, 29.5, 36.15, 28.3, 36.7, 27.4, 37.0, 27.2, 40.0, 23.0, 40.0)
    /** The big islands: centre, then half width and height in degrees. */
    private val islands = doubleArrayOf(33.1, 35.05, 0.85, 0.27, 33.95, 35.45, 0.5, 0.1, 25.2, 35.12, 1.1, 0.17, 27.95, 36.2, 0.2, 0.32, 27.1, 35.55, 0.12, 0.28)
    private val redSea = doubleArrayOf(32.55, 29.97, 32.35, 29.6, 32.65, 29.11, 33.1, 28.36, 33.5, 27.85, 33.68, 27.4, 33.83, 27.2, 33.97, 26.73, 34.28, 26.1, 34.9, 25.07, 35.5, 23.95, 35.62, 23.4,
        35.75, 22.9, 36.65, 22.22, 36.95, 21.9, 37.2, 20.0, 37.4, 18.5, 38.6, 16.0, 43.0, 16.0, 39.0, 22.0, 38.05, 24.1, 37.25, 25.05, 36.45, 26.2, 35.7, 27.35, 34.62, 28.02, 34.8, 28.5, 34.95, 29.3, 34.98, 29.53,
        34.86, 29.47, 34.66, 28.97, 34.52, 28.5, 34.45, 28.1, 34.3, 27.87, 34.22, 27.72, 33.6, 28.23, 33.18, 28.9, 32.7, 29.59, 32.6, 29.97)
    private val nile = doubleArrayOf(32.9, 24.09, 32.93, 24.48, 32.87, 24.98, 32.55, 25.29, 32.64, 25.7, 32.75, 26.16, 32.24, 26.05, 31.7, 26.55, 31.18, 27.18, 30.75, 28.1, 31.1, 29.07, 31.24, 30.04, 31.12, 30.19)
    private val rosetta = doubleArrayOf(31.12, 30.19, 30.82, 30.6, 30.75, 30.95, 30.52, 31.2, 30.38, 31.47)
    private val damietta = doubleArrayOf(31.12, 30.19, 31.2, 30.47, 31.25, 30.75, 31.42, 31.05, 31.78, 31.38, 31.84, 31.54)
    private val nasser = doubleArrayOf(32.9, 24.0, 32.8, 23.6, 32.95, 23.1, 32.35, 22.75, 31.65, 22.35, 31.3, 21.9, 31.0, 21.4)
    private val canal = doubleArrayOf(32.55, 29.95, 32.5, 30.25, 32.3, 30.6, 32.32, 30.9, 32.3, 31.27)
    private val delta = doubleArrayOf(31.18, 30.05, 30.6, 30.45, 29.95, 31.02, 30.2, 31.25, 31.0, 31.5, 31.75, 31.4, 32.05, 31.1, 32.15, 30.7, 31.6, 30.45)
    private val oases = doubleArrayOf(25.52, 29.2, 28.87, 28.35, 27.97, 27.06, 29.0, 25.5, 30.55, 25.44, 30.84, 29.35)

    private fun near(l: DoubleArray, lon: Double, lat: Double): Double {
        var best = 99.0
        for (i in 2 until l.size step 2) {
            val ax = l[i - 2]; val ay = l[i - 1]; val bx = l[i] - ax; val by = l[i + 1] - ay
            val q = (((lon - ax) * bx + (lat - ay) * by) / (bx * bx + by * by)).coerceIn(0.0, 1.0)
            best = min(best, hypot(lon - ax - bx * q, lat - ay - by * q))
        }
        return best
    }
    private fun inside(l: DoubleArray, lon: Double, lat: Double): Boolean {
        var c = false; var j = l.size - 2
        for (i in l.indices step 2) { if (l[i + 1] > lat != l[j + 1] > lat && lon < (l[j] - l[i]) * (lat - l[i + 1]) / (l[j + 1] - l[i + 1]) + l[i]) c = !c; j = i }
        return c
    }

    /** The land in full daylight, and 0..255 for how much of a pixel's light is town lights at night. */
    private val base = IntArray(w * h)
    private val lamps = ArrayList<IntArray>()
    private val water = BooleanArray(w * h)

    init { paint() }

    private fun paint() {
        for (y in 0 until h) for (x in 0 until w) {
            val lon = 24.35 + (x + 0.5) / sx; val lat = 31.9 - (y - y32 + 0.5) / sy
            val wob = (rnd((x / 3) * 71 + y / 3, 1000) - 0.5) * 0.06
            val med = lat > 30.7 && inside(medCoast, lon, lat - wob) && (0 until islands.size step 4).none { hypot((lon - islands[it]) / islands[it + 2], (lat - islands[it + 1]) / islands[it + 3]) < 1 + wob * 3 }
            val red = !med && inside(redSea, lon + wob, lat)
            val i = y * w + x
            val dn = if (med || red) 99.0 else min(near(nile, lon, lat), 9.0)
            val green = !med && !red && (dn < 0.10 + wob || inside(delta, lon + wob, lat) || hypot((lon - 30.75) / 1.2, lat - 29.32) < 0.24 + wob)
            val river = !med && !red && (dn < 0.028 || near(rosetta, lon, lat) < 0.024 || near(damietta, lon, lat) < 0.024 || near(nasser, lon, lat) < 0.085 + wob * 0.8 || near(canal, lon, lat) < 0.022 ||
                hypot((lon - 30.6) / 2.2, lat - 29.47) < 0.06 || hypot((lon - 32.0) / 1.7, lat - 31.28) < 0.09 || hypot((lon - 30.85) / 2.6, lat - 31.47) < 0.05 || hypot((lon - 33.15) / 4.2, lat - 31.13) < 0.045 || hypot(lon - 32.42, lat - 30.32) < 0.06)
            water[i] = med || red || river
            var c: Int
            if (med || red) {
                var shore = near(if (med) medCoast else redSea, lon, lat)
                if (med) for (k in islands.indices step 4) shore = min(shore, (hypot((lon - islands[k]) / islands[k + 2], (lat - islands[k + 1]) / islands[k + 3]) - 1) * 0.3)
                c = mix(0x5AC8C8, 0x1E6AA0, (shore / 0.35).toFloat().coerceIn(0f, 1f)); c = mix(c, 0x164E84, ((shore - 0.35) / 1.6).toFloat().coerceIn(0f, 1f))
                if (rnd(x * 13 + y * 977, 1001) < 0.03f) c = mix(c, 0xFFFFFF, 0.08f)
            } else if (river) c = 0x3A94C0
            else if (green) c = if (rnd((x / 2) * 37 + (y / 2) * 91, 1002) < 0.35f) 0x5E9A48 else if (rnd(x * 5 + y * 77, 1003) < 0.2f) 0x86B858 else 0x6EA850
            else {
                c = mix(0xE8C88C, 0xDDB478, rnd((x / 6) * 17 + (y / 5) * 131, 1004) * 0.7f)
                // Dunes of the Great Sand Sea, combed by the wind; the White Desert; dark Qattara.
                if (hypot((lon - 26.2) / 1.75, (lat - 26.6) / 2.5) < 1 + wob * 4) { val r = sin((lon * 9 + lat * 1.6 + sin(lat * 6) * 0.25) * 4); if (r > 0.45) c = mix(c, 0xF6DCA4, 0.7f) else if (r < -0.6) c = mix(c, 0xC89C62, 0.45f) }
                if (hypot(lon - 28.2, lat - 27.4) < 0.33 + wob) c = mix(c, 0xFFFCF0, 0.75f)
                if (hypot((lon - 27.3) / 1.7, lat - 29.85) < 0.36 + wob) c = mix(c, 0xB08E60, 0.7f)
                // Mountains: the Red Sea hills and southern Sinai, lit from the north-west.
                val hillsW = if (lon > 31.8) (1 - abs(near(redSea, lon, lat) - 0.55) / 0.55).coerceAtLeast(0.0) else 0.0
                val sinai = if (lon in 33.0..34.9 && lat in 27.9..29.4) (1 - hypot(lon - 33.95, (lat - 28.55) * 0.9) / 0.75).coerceAtLeast(0.0) * 1.3 else 0.0
                val m = max(hillsW, sinai)
                if (m > 0.12) { val a = rnd((x / 4) * 7 + (y / 4) * 311, 1005) + rnd((x / 2) * 29 + (y / 2) * 53, 1006) * 0.6; c = mix(c, if (a > 0.95) 0xD8A880 else if (a < 0.5) 0x8A5E48 else 0xB07C5C, (m * 1.1).toFloat().coerceAtMost(0.85f)) }
                for (k in oases.indices step 2) if (hypot(lon - oases[k], (lat - oases[k + 1])) < 0.11 + wob) c = if (rnd(x + y * 7, 1007) < 0.3f) 0x4E8A40 else 0x6EA850
                // The neighbours fade away behind a dashed border.
                val east = 34.22 + (31.32 - lat).coerceIn(0.0, 1.82) * 0.374
                val out = max(max(25 - lon, 22 - lat), if (lat < 36) lon - east else 0.0)
                if (out > 0) c = mix(c, 0xC8B090, (0.15f + out.toFloat() * 0.5f).coerceAtMost(0.6f))
                if (lat > 32.2) c = mix(c, 0x9AA872, ((lat - 32.2) / 1.6).toFloat().coerceIn(0f, 0.7f))
                val edge = min(min(if (lat in 22.0..31.7) abs(lon - 25) else 9.0, if (lon > 25) abs(lat - 22) else 9.0), if (lat in 29.5..31.32) abs(lon - east) else 9.0)
                if (edge < 0.5 / sx && (x + y) / 3 % 2 == 0) c = mix(c, 0x6A4A34, 0.55f)
            }
            // A dark edge where land meets sea.
            base[i] = c
            // Town lights: thick along the river and in the delta, a few on the coasts and in the oases.
            if (!water[i]) {
                var p = if (inside(delta, lon, lat)) 0.16f else if (dn < 0.10) 0.36f else 0.0006f
                for (s2 in GrandTour.stops) { val d = hypot(lon - s2.lon, lat - s2.lat); if (d < 0.14) p = max(p, 0.55f) }
                val cairo = hypot(lon - 31.25, lat - 30.05); if (cairo < 0.26) p = 0.85f
                if (rnd(x * 733 + y * 13, 1008) < p) lamps += intArrayOf(i, if (cairo < 0.26) 0xFFE8B0 else if (rnd(x + y * 9, 1009) < 0.2f) 0xFFF4D8 else 0xFFC060)
            }
        }
        for (y in 1 until h - 1) for (x in 1 until w - 1) { val i = y * w + x; if (!water[i] && (water[i + 1] && water[i - w] || water[i - 1] && water[i + w])) base[i] = mix(base[i], 0xFFFFFF, 0.25f) }
    }

    private val shown = IntArray(w * h)
    private var shownKey = -1L

    override fun drawWorld() {
        val key = (hour * 100).toLong() * 100 + weather.ordinal
        if (key != shownKey) {
            shownKey = key
            val l = mix(tint, 0xFFFFFF, 0.25f * (1 - night)); val g = mul(0x8A90A0, tint)
            for (i in base.indices) { var c = mul(base[i], l); if (night > 0) c = mix(c, if (water[i]) 0x081028 else 0x10142C, night * 0.62f); if (weather.grey > 0) c = mix(c, g, weather.grey * 0.35f); if (weather.dust > 0) c = mix(c, mul(0xD8B070, tint), 0.4f); shown[i] = c or OPAQUE }
        }
        System.arraycopy(shown, 0, pixels, 0, shown.size)
        drawSeaGlints()
        if (night > 0.2f) for (k in lamps.indices) { val l = lamps[k]; val x = l[0] % w; val y = l[0] / w; val a = night * (if ((k + (t * 1.5).toInt()) % 17 == 0) 0.45f else 0.85f) * (1 - cover * 0.3f); blend(x, y, l[1], a); if (k % 3 == 0) { blend(x + 1, y, l[1], a * 0.25f); blend(x - 1, y, l[1], a * 0.25f); blend(x, y + 1, l[1], a * 0.25f) } }
        drawLandmarks()
        drawRoute()
        drawPins()
        drawAir()
        drawTitle()
    }

    private fun drawSeaGlints() {
        for (k in 0 until 60) {
            val x = (rnd(k, 1010) * w).toInt(); val y = (rnd(k, 1011) * h * 0.8f).toInt(); if (!water[y * w + x] || !water[min(h - 1, y + 2) * w + x]) continue
            val ph = (t * 0.25 + rnd(k, 1012)) % 1.0; val dx = (sin(t * 0.2 + k) * 4).toInt(); for (j in 0..3) blend(x + dx + j, y, if (night > 0.5f) 0xA8C0F0 else 0xFFFFFF, (0.35 * sin(ph * PI)).toFloat())
        }
        // Boats: a sail off Alexandria, a tanker on its way to the canal, a dolphin in the Red Sea.
        fun sail(x: Int, y: Int, c: Int) { for (j in 0..5) for (q in 0..j / 2) put(x + q, y - 6 + j, mul(c, mix(tint, 0xFFFFFF, 0.4f))); rect(x - 2, y, x + 4, y, mul(0x8A5030, mix(tint, 0xFFFFFF, 0.3f))) }
        sail((px(28.3) + sin(t * 0.03) * 22).roundToInt(), (py(31.62) + sin(t * 0.7)).roundToInt(), 0xFFFFFF)
        sail((px(26.0) + sin(t * 0.023 + 2) * 18).roundToInt(), (py(31.95) + sin(t * 0.6 + 1)).roundToInt(), 0xF0A060)
        val e = (t % 420) / 420; val tx = (px(32.33) + 30 * (1 - min(1.0, e * 2.4)) ).roundToInt(); val ty = if (e < 0.417) py(31.7) else py(31.3) + (e - 0.417) / 0.583 * (py(29.95) - py(31.3))
        val hull = mul(0x9A3A30, mix(tint, 0xFFFFFF, 0.3f))
        if (e < 0.417) { rect(tx - 5, ty.toInt(), tx + 5, ty.toInt() + 1, hull); rect(tx - 4, ty.toInt() - 2, tx + 2, ty.toInt() - 1, mul(0x4A8AC0, mix(tint, 0xFFFFFF, 0.3f))); rect(tx + 3, ty.toInt() - 4, tx + 4, ty.toInt() - 1, mul(0xF0F0F0, mix(tint, 0xFFFFFF, 0.3f))) }
        else { rect(tx, ty.toInt() - 4, tx + 1, ty.toInt() + 4, hull); rect(tx, ty.toInt() - 3, tx + 1, ty.toInt() + 1, mul(0x4A8AC0, mix(tint, 0xFFFFFF, 0.3f))) }
        val j = t % 17; if (j < 2.2) { val dx = px(36.0) - j * 6; val dy = py(25.0) - sin(j / 2.2 * PI) * 8; for (q in -3..3) put((dx + q).roundToInt(), (dy + abs(q) * 0.6 - q * cos(j / 2.2 * PI) * 0.8).roundToInt(), mul(0xA8C0D0, mix(tint, 0xFFFFFF, 0.4f))) }
    }

    // ---------- Little pictures of what is where ----------

    private fun c(v: Int) = mix(mul(v, mix(tint, 0xFFFFFF, 0.35f)), 0x10142C, night * 0.2f)

    private fun drawLandmarks() {
        fun at(lon: Double, lat: Double, f: (Int, Int) -> Unit) = f(px(lon).roundToInt(), py(lat).roundToInt())
        at(30.85, 29.85) { x, y -> for (n in 0..2) { val hh = 8 - n * 2; val bx = x - 6 + n * 8 - n; for (k in 0..hh) for (dx in -(hh - k)..(hh - k)) put(bx + dx, y - k, c(if (dx > 0) 0xB08850 else 0xF0D090)) } }
        at(29.75, 31.32) { x, y -> for (k in 0..11) rect(x - (if (k < 4) 2 else 1), y - k, x + (if (k < 4) 2 else 1), y - k, c(if (k / 3 % 2 == 0) 0xF4F0E4 else 0xD04A40)); put(x, y - 12, 0xFFE880); if (night > 0.3f) { val a = t * 0.7; for (q in 2..13) blend((x + cos(a) * q).roundToInt(), (y - 12 + sin(a) * q * 0.5).roundToInt(), 0xFFF0B0, 0.4f * night) } }
        at(32.95, 25.78) { x, y -> for (k in 0..4) { rect(x + k * 3, y - 6, x + k * 3 + 1, y, c(0xE0B878)); }; rect(x - 1, y - 8, x + 15, y - 7, c(0xF0CC90)) }
        at(31.28, 22.55) { x, y -> rect(x - 7, y - 8, x + 7, y, c(0xC89058)); for (k in 0..3) { rect(x - 6 + k * 4, y - 6, x - 5 + k * 4, y - 1, c(0xE8BC80)); put(x - 6 + k * 4, y - 7, c(0xE8BC80)) }; rect(x, y - 3, x, y, c(0x4A3020)) }
        at(34.12, 28.42) { x, y -> for (k in 0..8) for (dx in -(8 - k)..(8 - k)) put(x + dx, y - k, c(if (dx > 0) 0x8A5A44 else 0xC08A68)); rect(x - 2, y - 11, x - 2, y - 9, c(0xF4ECD8)) }
        at(33.62, 27.05) { x, y -> put(x, y - 5, c(0xF05848)); for (dx in -3..3) put(x + dx, y - 4 + abs(dx) / 2, c(if (dx % 2 == 0) 0xF05848 else 0xF8F0E0)); for (k in 0..3) put(x, y - 3 + k, c(0x8A6A48)) }
        at(28.25, 27.55) { x, y -> for (n in 0..1) { rect(x + n * 7, y - 2, x + 1 + n * 7, y, c(0xE8E0D0)); rect(x - 1 + n * 7, y - 4 - n, x + 2 + n * 7, y - 3, c(0xFFFFFF)) } }
        for (o in 0 until oases.size - 2 step 2) at(oases[o], oases[o + 1]) { x, y -> for (n in 0..1) { val bx = x - 4 + n * 7; for (k in 0..4) put(bx, y - k, c(0x7A5638)); for (d in -2..2) put(bx + d, y - 5 + abs(d) / 2, c(0x3E8A3A)) } }
        // A camel train working its way between the oases.
        val f = (t % 600) / 600; val cx = px(26.0 + f * 2.2); val cy = py(28.0 - f * 1.4)
        for (n in 0..3) { val x = (cx - n * 6).roundToInt(); val y = cy.roundToInt() - (if (((t * 3).toInt() + n) % 2 == 0) 1 else 0) - n * 0; val col = c(0x8A5A30); rect(x, y - 2, x + 3, y - 2, col); put(x + 1, y - 3, col); put(x + 4, y - 3, col); put(x + 4, y - 4, col); put(x, y - 1, col); put(x + 3, y - 1, col); put(x, y, col); put(x + 3, y, col) }
        // A felucca on the Nile.
        val nf = 0.5 + 0.5 * sin(t * 0.012); val ny = 27.18 + (28.1 - 27.18) * nf; val nx = 31.18 + (30.75 - 31.18) * nf
        val fx0 = px(nx).roundToInt(); val fy = py(ny).roundToInt(); for (j in 0..5) for (q in 0..(5 - j) / 2) put(fx0 + q, fy - 1 - j, c(0xFFF8E8)); rect(fx0 - 2, fy, fx0 + 3, fy, c(0x7A4A2A))
    }

    // ---------- The tour ----------

    private fun drawRoute() {
        val pos = GrandTour.at(tourKm)
        for (i in 1 until GrandTour.stops.size) {
            var d = 0.0
            val l = GrandTour.line(i)
            var len = 0.0; for (k in 2 until l.size step 2) len += hypot(px(l[k]) - px(l[k - 2]), py(l[k + 1]) - py(l[k - 1]))
            while (d <= len) {
                val f = d / len; val p = GrandTour.point(i, f); val x = px(p[0]).roundToInt(); val y = py(p[1]).roundToInt()
                val driven = i < pos.to || i == pos.to && f <= pos.done
                if (driven) { blend(x, y + 1, 0x000000, 0.25f); put(x, y, if (night > 0.5f) 0xFF8A50 else 0xD8402E) } else if ((d / 3).toInt() % 2 == 0) blend(x, y, if (night > 0.5f) 0xFFFFFF else 0x5A3A28, if (i == pos.to) 0.75f else 0.35f)
                d += 1.0
            }
        }
        for (i in 1 until GrandTour.stops.size) {
            val s2 = GrandTour.stops[i]; val x = px(s2.lon).roundToInt(); val y = py(s2.lat).roundToInt()
            val been = i < pos.to || pos.laps > 0
            rect(x - 1, y - 1, x + 1, y + 1, 0x2A1A18); put(x, y, if (been) 0xFFD040 else 0xFFFFFF); if (been) { put(x - 1, y, 0xFFD040); put(x + 1, y, 0xFFD040); put(x, y - 1, 0xFFD040); put(x, y + 1, 0xFFD040) }
            sights += Sight(s2.name, x, y, 10)
        }
        label(GrandTour.stops[pos.to], pos.to, true)
        // The car: a small white Cityray, nose the way it goes.
        val p = GrandTour.point(pos.to, pos.done); val x = px(p[0]).roundToInt(); val y = py(p[1]).roundToInt() - 1; val dir = p[2].toInt()
        val drive = !carSpeedKmh.isNaN() && carSpeedKmh > 2; val bob = if (drive && (t * 6).toInt() % 2 == 0) 1 else 0
        val shades = Paints.shades(carPaint)
        for (dx in -9..9) blend(x + dx, y + 2, 0x000000, 0.35f)
        fun q(dx: Int, dy: Int, col: Int) = put(x + dir * dx, y + dy - bob, col)
        for (dx in -8..8) { q(dx, -1, shades[2]); q(dx, -2, shades[1]); if (dx in -8..7) q(dx, -3, shades[0]); if (dx in -6..3) q(dx, -6, 0x24262E); if (dx in -7..5) { q(dx, -5, if (dx == -1 || dx < -5) 0x24262E else 0x5A7088); q(dx, -4, if (dx == -1 || dx < -6) 0x24262E else 0x3A4A60) } }
        q(8, -3, 0xFFF0B0); q(-8, -3, 0xE03030); q(9, -2, shades[2])
        for (wx in intArrayOf(-5, 5)) for (dy in -1..1) for (dx in -1..1) q(wx + dx, dy + bob, if (dx == 0 && dy == 0) 0xC8CCD4 else 0x181820)
        if (night > 0.35f) for (k in 1..12) for (dy in -k / 4..k / 4) blend(x + dir * (9 + k), y - 2 + dy, 0xFFE8A0, 0.4f * (1 - k / 13f))
        if (musicPlaying) { val ph = (t * 0.6) % 1.0; sprite(Sprites.NOTE, x + 4, y - 14 - (ph * 10).toInt(), { 0xFFE080 }, alpha = (1 - ph).toFloat()) }
        hits.add(Hit(FX_CAR, x - 10, y - 8, x + 10, y + 3))
        val tapE = latestFx(FX_CAR); if (tapE != null && t - tapE.start < 2.5) bubble(x.coerceIn(20, w - 20), y - 20, if (tapE.seed % 2 == 0) "بيب!" else "فرووووم")
        for (s2 in sights) if (asked(s2.name)) bubble(s2.x.coerceIn(28, w - 28), s2.y - 15, s2.name)
        pos.let { if (it.laps > 0) spot("lap") }
    }

    private fun label(s2: GrandTour.Stop, i: Int, next: Boolean) {
        val x = px(s2.lon).roundToInt(); val y = py(s2.lat).roundToInt(); val tw = TinyFont.width(s2.name)
        val lx = (x - tw / 2).coerceIn(3, w - tw - 4); val ly = if (i % 2 == 0) y + 5 else y - 11
        rect(lx - 2, ly - 1, lx + tw + 1, ly + 5, 0x2E7A52); TinyFont.draw(this, s2.name, lx, ly, 0xFFFFFF)
        if (next) { val r = 4 + ((t * 4) % 5).toInt(); for (a in 0 until 16) blend((x + cos(a * PI / 8) * r).roundToInt(), (y + sin(a * PI / 8) * r).roundToInt(), 0xFFFFFF, 0.6f * (1 - (r - 4) / 5f)) }
    }

    private fun drawPins() {
        for ((name, lat, lon) in pins) {
            val x = px(lon).roundToInt(); val y = py(lat).roundToInt(); if (x !in 3..w - 4 || y !in 10..h - 10) continue
            val hop = if (sin(t * 2 + x) > 0.96) 1 else 0
            for (k in 0..3) put(x, y - k, 0x3A2A28); disc(x, y - 6 - hop, 2.4f, 0xF0405A); put(x - 1, y - 7 - hop, 0xFFC0C8)
            sights += Sight(name.uppercase(), x, y - 5, 7)
        }
        if (!hereLat.isNaN() && !hereLon.isNaN()) {
            val x = px(hereLon).roundToInt(); val y = py(hereLat).roundToInt(); val r = 3 + (t * 5) % 7
            for (a in 0 until 20) blend((x + cos(a * PI / 10) * r).roundToInt(), (y + sin(a * PI / 10) * r).roundToInt(), 0x60B0FF, (0.8 * (1 - (r - 3) / 7)).toFloat()); disc(x, y, 2f, 0x2A80FF); put(x, y, 0xFFFFFF)
            sights += Sight("YOU ARE HERE", x, y, 7)
        }
    }

    /** Clouds with their shadows on the ground, a plane, a flock of storks on migration, rain where it rains. */
    private fun drawAir() {
        val n = (cover * 11).roundToInt() + 2
        for (k in 0 until n) {
            val sp = 1.2 + rnd(k, 1020) * 1.6; val x = (((rnd(k, 1021) * (w + 160) + t * sp) % (w + 160)) - 80).roundToInt(); val y = (rnd(k, 1022) * h * 0.78f).toInt(); val r = 9 + rnd(k, 1023) * 12
            val col = if (weather.wet) mix(mul(0xB0B8C8, tint), 0xFFFFFF, 0.1f) else mix(mul(0xFFFFFF, tint), 0xFFFFFF, 0.15f)
            // Five puffs make one cloud, flat underneath, with one shadow far below it.
            fun puff(dx: Int, dy: Int): Boolean { for (j in -2..2) { val q = dx - j * r * 0.55f; val rr = r * (0.58f - abs(j) * 0.13f); if (q * q + dy * dy <= rr * rr) return true }; return false }
            val m = (r * 1.7f).toInt()
            for (dy in -m / 2..m / 2) for (dx in -m..m) if (dy < r * 0.28f && puff(dx, dy)) {
                blend(x + dx + 9, y + dy + 17, 0x000000, 0.13f)
                blend(x + dx, y + dy, if (!puff(dx + 1, dy - 3)) mix(col, 0xFFFFFF, 0.5f * (1 - night)) else if (dy > r * 0.1f) mix(col, tint, 0.3f) else col, 0.72f)
            }
            if (weather.wet) for (q in 0 until 14) { val fy = y + 4 + ((rnd(q, k + 1024) * 26 + t * 30) % 26).toInt(); for (z in 0..2) blend(x - 12 + (rnd(q, k + 1025) * 26).toInt() - z / 2, fy + z, 0x9AC0F0, 0.5f) }
            if (weather.lightning && rnd((t * 2).toInt(), k + 1026) < 0.04f) disc(x, y, r * 0.8f, 0xFFFFFF, 0.6f)
        }
        val e = t % 90; if (e < 40) {
            val x = (-10 + e * 9.6).roundToInt(); val y = (h * 0.60 - e * 6.2).roundToInt(); val col = if (night > 0.5f) 0xB8C0D0 else 0xF8F8FC
            fun plane(px0: Int, py0: Int, cc: Int, a: Float) { for (k in -5..5) blend(px0 + k, py0 - (k * 0.65).roundToInt(), cc, a); for (k in 1..5) { blend(px0 - k + 1, py0 - k + 1, cc, a); blend(px0 + k / 3 + 1, py0 + k, cc, a) }; blend(px0 - 5, py0 + 1, cc, a); blend(px0 - 4, py0 + 5, cc, a) }
            plane(x + 10, y + 18, 0x000000, 0.2f); plane(x, y, col, 1f); if (night > 0.4f && (t * 2).toInt() % 2 == 0) put(x, y, 0xFF4040)
            for (k in 6..34) blend(x - k, y + (k * 0.65).roundToInt(), 0xFFFFFF, 0.3f * (1 - k / 35f))
        }
        if (month in 2..5 || month in 8..11) { val m = (t + 45) % 120; if (m < 60) for (k in 0 until 9) { val dir = if (month < 7) -1 else 1; val bx = px(33.2) + sin(m * 0.2 + k * 0.5) * 5 + (k - 4) * 4; val by = (if (dir < 0) h * 0.72 - m * 6 else h * 0.3 + m * 6) + abs(k - 4) * 3 * -dir; val up = ((t * 5 + k).toInt() and 1); put(bx.roundToInt(), by.roundToInt(), c(0xFFFFFF)); put(bx.roundToInt() - 1, by.roundToInt() - up, c(0x202020)); put(bx.roundToInt() + 1, by.roundToInt() - up, c(0x202020)) }; spot("storks") }
    }

    /** The cartouche at the bottom: how far, and what's next. */
    private fun drawTitle() {
        val pos = GrandTour.at(tourKm)
        val bw = 250; val bh = 47; val x0 = (w - bw) / 2; val y0 = (h * 0.885f).toInt()
        val dark = night > 0.5f; val paper = if (dark) 0x2A2C48 else c(0xF4E4BC); val ink = if (dark) 0xE8DCC0 else c(0x4A3020); val edge = c(0xC89A58)
        for (y in 0..bh) for (x in 0..bw) { if ((x < 3 || x > bw - 3) && (y < 3 || y > bh - 3) && (min(x, bw - x) + min(y, bh - y)) < 3) continue; put(x0 + x, y0 + y, if (x == 0 || y == 0 || x == bw || y == bh) edge else if (rnd(x / 3 * 31 + y / 3, 1030) < 0.06f) mix(paper, edge, 0.35f) else paper) }
        val a = "GRAND TOUR OF EGYPT" + (if (pos.laps > 0) "   ROUND ${pos.laps + 1}" else "")
        TinyFont.draw(this, a, x0 + (bw - 36 - TinyFont.width(a)) / 2, y0 + 7, ink)
        val b = "NEXT ${pos.next.name}  ${kotlin.math.ceil(pos.left).toInt()} KM"
        TinyFont.draw(this, b, x0 + (bw - 36 - TinyFont.width(b)) / 2, y0 + 18, if (dark) 0xFFB070 else c(0xB03A28))
        val barX = x0 + 14; val barW = bw - 64
        rect(barX, y0 + 29, barX + barW, y0 + 32, mix(paper, ink, 0.25f)); rect(barX, y0 + 29, barX + (barW * pos.km / GrandTour.totalKm).toInt(), y0 + 32, c(0xD8402E))
        val d = "${floor(pos.km).toInt()} OF ${GrandTour.totalKm} KM"; TinyFont.draw(this, d, x0 + (bw - 36 - TinyFont.width(d)) / 2, y0 + 37, ink)
        // A compass that always finds north.
        val cx = x0 + bw - 24; val cy = y0 + bh / 2 + 2; val wob = sin(t * 0.8) * 0.12
        for (k in 0 until 44) { val an = k * 2 * PI / 44; put((cx + cos(an) * 16).roundToInt(), (cy + sin(an) * 16).roundToInt(), edge) }
        for (k in -11..11) { val col = if (k > 0) c(0xD8402E) else ink; val x = cx + sin(wob) * k; val y = cy - cos(wob) * k; put(x.roundToInt(), y.roundToInt(), col); if (abs(k) < 7) { put(x.roundToInt() + 1, y.roundToInt(), col); put(x.roundToInt() - 1, y.roundToInt(), col) } }
        TinyFont.draw(this, "N", cx - 1, cy - 22 + 0, ink)
    }

    /** The car on its tour. */
    override fun focus() = GrandTour.at(tourKm).let { pos -> GrandTour.point(pos.to, pos.done).let { px(it[0]).roundToInt() to py(it[1]).roundToInt() } }

    override fun onCar(x: Float, y: Float) = false

    override fun tap(x: Float, y: Float) {
        val hit = hits.lastOrNull { x >= it.x0 && x <= it.x1 && y >= it.y0 && y <= it.y1 }
        if (hit != null) { addFx(hit.kind, x.toDouble(), y.toDouble()); return }
        askSight(x.toDouble(), y.toDouble())
    }

    private companion object { const val FX_CAR = FX_OWN }
}
