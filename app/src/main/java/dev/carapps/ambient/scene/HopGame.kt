package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A small game for when the car is parked: the Cityray drives by itself, and a tap anywhere
 * makes it hop over speed bumps, potholes, sleeping cats and crates. Three knocks and it's over.
 * Only the wheels count, so near misses are misses.
 */
class HopGame(w: Int, h: Int) : RoadTripScene(w, h), Arcade {

    override var score = 0; private set
    var lives = 3; private set
    var over = false; private set
    override var best = 0
    override var onOver: ((Int) -> Unit)? = null

    private class Thing(val kind: Int, val at: Double, var done: Boolean = false, var hit: Boolean = false)
    private val things = ArrayList<Thing>()
    private var nextAt = Double.NaN
    private var count = 0
    private var up = 0.0
    private var speedUp = 0.0
    private var bumpAt = -9.0
    private var pointAt = -9.0
    private var overAt = -9.0
    private var ready = true

    override val carLift get() = up
    private fun speed() = min(185.0, 92.0 + score * 1.5)

    override fun drawOnRoad() {
        // The road rolls at the game's speed, whatever the real car says.
        boost = if (over) 0.0 else speed() / V_ROAD - pace
        if (nextAt.isNaN()) nextAt = dist + w + 60
        if (up > 0 || speedUp > 0) { up += speedUp * dt; speedUp -= GRAVITY * dt; if (up <= 0) { up = 0.0; speedUp = 0.0 } }
        while (nextAt < dist + w + 200) {
            things += Thing(if (count < 4) 0 else (rnd(count, 1100 + best) * KINDS).toInt().coerceAtMost(KINDS - 1), nextAt)
            count++
            nextAt += speed() * (1.75 + rnd(count, 1101 + best) * 1.5)
        }
        val base = carFloor - 3
        for (o in things) {
            val x = (o.at - dist).roundToInt()
            if (x in -60..w + 60) drawThing(o, x, base)
            if (!over && !o.done) {
                val wide = WIDE[o.kind]; val tall = TALL[o.kind]
                if (up < tall) for (wx in Sprites.CAR_WHEELS) { val c = carLeft + wx; if (c + 4 > x && c - 4 < x + wide) { o.done = true; o.hit = true; bumpAt = t; lives--; if (lives <= 0) { over = true; overAt = t; best = max(best, score); onOver?.invoke(score) }; break } }
                if (!o.done && x + wide < carLeft + 8) { o.done = true; score++; pointAt = t; if (score == 10) spot("hop10"); if (score == 50) spot("hop50") }
            }
        }
        things.removeAll { it.at < dist - 120 }
        if (t - bumpAt < 0.5) { up = max(up, abs(sin((t - bumpAt) * 4 * PI)) * 4 * (1 - (t - bumpAt) / 0.5)) }
    }

    /** Obstacles stay readable at night. */
    private fun lit(c: Int) = mix(shade(c, 0f), c, 0.45f * night)

    private fun drawThing(o: Thing, x: Int, y: Int) {
        when (o.kind) {
            0 -> for (dx in 0..15) { val hh = (sin(dx / 15.0 * PI) * 4).roundToInt(); for (k in 0..hh) put(x + dx, y - k, lit(if (dx / 4 % 2 == 0) 0xF0C840 else 0xF4F4F0)) }
            1 -> for (dy in 0..3) for (dx in 0..17) { val q = (dx - 8.5) * (dx - 8.5) / 72 + (dy - 1.5) * (dy - 1.5) / 4; if (q <= 1) put(x + dx, y - 1 + dy, if (dy == 0) lit(0x15151C) else lit(0x22222C)) }
            2 -> { val fur = lit(0xE8A050); val woke = o.hit || abs(x - carLeft - 70) < 30; rect(x, y - 3, x + 9, y, fur); rect(x + 2, y - 4, x + 7, y - 4, fur); rect(x + 7, y - 6, x + 11, y - 2, fur); put(x + 7, y - 7, fur); put(x + 11, y - 7, fur); put(x + 8, y - 4, 0x201818); put(x + 10, y - 4, 0x201818); if (woke) bubble(x + 6, y - 18, if (o.hit) "MEOW!" else "?") else TinyFont.draw(this, "Z", x + 12, y - 12 - ((t * 4) % 5).toInt(), 0xFFFFFF, 0.8f) }
            3 -> { val wd = lit(0xA8743E); val dk = lit(0x7A5028); for (k in 0..11) rect(x, y - k, x + 13, y - k, if (k % 4 == 3) dk else wd); for (k in 0..3) { val mx = x + 2 + k * 3; disc(mx, y - 13, 2f, lit(0x3A8A44)); put(mx, y - 14, lit(0x9AD070)) } }
            else -> { for (k in 0..10) { val hw = (10 - k) / 3 + 1; rect(x + 4 - hw, y - k, x + 4 + hw, y - k, lit(if (k in 4..6) 0xF4F4F0 else 0xF07830)) }; rect(x - 1, y, x + 9, y, lit(0xD86020)) }
        }
        if (o.hit && t - bumpAt < 0.6) bubble(carLeft + 34, carBaseTop - 14, "OUCH")
    }

    override fun drawFx() {
        super.drawFx()
        // Hearts by the road, a plus one when something is cleared.
        for (k in 0..2) sprite(Sprites.HEART, 10 + k * 11, (h * 0.665f).toInt() + 3, { if (k < lives) 0xFF5A78 else 0x50505C })
        if (t - pointAt < 0.8) TinyFont.draw(this, "+1", carLeft + 30, carBaseTop - 14 - ((t - pointAt) * 16).toInt(), 0xFFE880)
        if (ready && score == 0 && !over) bubble(w / 2, (h * 0.42f).toInt(), "TAP TO HOP")
        if (over) { bubble(w / 2, (h * 0.42f).toInt(), if (score >= best && score > 0) "NEW BEST: $score" else "$score BUMPS, BEST $best"); if (t - overAt > 0.8) bubble(w / 2, (h * 0.42f).toInt() + 18, "TAP TO GO AGAIN") }
    }

    /** Hop, or start over when the run has ended. */
    override fun press(x: Float) {
        ready = false
        if (over) { if (t - overAt > 0.8) { over = false; lives = 3; score = 0; things.clear(); nextAt = dist + w + 40; count = 0 }; return }
        if (up <= 1.0) { up = 1.1; speedUp = JUMP }
    }

    override fun tap(x: Float, y: Float) = press(x)
    override fun swipe(dx: Float) = press(0f)

    private companion object {
        const val GRAVITY = 262.0
        const val JUMP = 146.0
        const val KINDS = 5
        val WIDE = intArrayOf(15, 17, 11, 13, 8)
        val TALL = doubleArrayOf(3.5, 1.5, 6.0, 12.0, 9.0)
    }
}
