package dev.carapps.ambient.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A small game played in a world of its own, only while the car is parked. */
interface Arcade {
    var best: Int
    val score: Int
    /** Told the score when a run ends. */
    var onOver: ((Int) -> Unit)?
    /** A finger went down at [x], in scene pixels. */
    fun press(x: Float)
}

/**
 * Overtaking, from the driver's seat: tap the left or the right of the screen to change lanes.
 * The left lane has oncoming traffic, the right one slow lorries. Three bumps and it's over.
 */
class OvertakeGame(w: Int, h: Int) : SeatWorld(w, h), Arcade {

    override var score = 0; private set
    override var best = 0
    override var onOver: ((Int) -> Unit)? = null
    private var lives = 3
    private var over = false
    private var overAt = -9.0
    private var bumpAt = -9.0
    private var pointAt = -9.0
    private var want = RIGHT
    private var clock = 0.0 // the game's own time, so a slow frame never costs a life
    private var next = 3.0
    private var count = 0
    private var started = false

    /** Something in lane [lane] that reaches us at [at] on the [clock], closing in at [speed]. */
    private class Other(val lane: Double, val at: Double, val speed: Double, val towards: Boolean, val id: Int, var done: Boolean = false)
    private val others = ArrayList<Other>()

    override fun beforeDraw() {
        // Move the seat across, and keep the road rolling whatever the real car does.
        lane += (want - lane) * min(1.0, dt * 9)
        carSpeedKmh = if (over || !started) 0f else 90f + score
        boost = if (over) 0.0 else 7.0 + min(6.0, score * 0.12) - pace
        if (!over && started) clock += dt
        val gap = max(0.85, 1.65 - score * 0.018)
        while (next < clock + 9) {
            val left = Px.rnd(count, 1700 + best) < 0.45f
            others += Other(if (left) LEFT else RIGHT, next, if (left) 13.0 else 5.0, left, count)
            count++; next += gap * (1 + Px.rnd(count, 1701 + best) * 0.7)
        }
        for (o in others) if (!o.done && clock >= o.at) {
            o.done = true
            if (abs(o.lane - lane) < 0.5) { bumpAt = t; lives--; if (lives <= 0) { over = true; overAt = t; best = max(best, score); onOver?.invoke(score) } }
            else { score++; pointAt = t; if (score == 15) spot("overtake15") }
        }
        others.removeAll { it.at < clock - 1 }
    }

    override fun drawTraffic(from: Double, to: Double) {
        for (o in others) { val z = 0.8 + (o.at - clock) * o.speed; if (z in from..to && z < 42) drawCarAt(z, o.lane, o.towards, o.id) }
    }

    override fun drawFx() {
        super.drawFx()
        val y = horizon - 46
        for (k in 0..2) sprite(Sprites.HEART, w / 2 - 17 + k * 12, y, { if (k < lives) 0xFF5A78 else 0x50505C })
        if (t - pointAt < 0.6) TinyFont.draw(this, "+1", w / 2 - 4, y - 10 - ((t - pointAt) * 14).toInt(), 0xFFE880)
        if (t - bumpAt < 0.45) { val a = (0.45 - (t - bumpAt)).toFloat(); for (yy in 0 until h) for (x in 0 until w) blend(x, yy, 0xE03030, a * 0.5f); bubble(w / 2, horizon + 40, "CRUNCH") }
        if (!started) { bubble(w / 4, horizon + 30, "TAP LEFT"); bubble(w * 3 / 4, horizon + 30, "TAP RIGHT"); bubble(w / 2, horizon - 24, "CHANGE LANES TO OVERTAKE") }
        if (over) { bubble(w / 2, horizon - 24, if (score >= best && score > 0) "NEW BEST: $score" else "$score PASSED, BEST $best"); if (t - overAt > 0.8) bubble(w / 2, horizon - 8, "TAP TO GO AGAIN") }
    }

    override fun press(x: Float) {
        if (over) { if (t - overAt > 0.8) { over = false; lives = 3; score = 0; others.clear(); clock = 0.0; next = 2.5; count = 0; want = RIGHT }; return }
        started = true
        want = if (x < w / 2) LEFT else RIGHT
    }

    override fun tap(x: Float, y: Float) = press(x)
    override fun swipe(dx: Float) = Unit

    private companion object {
        const val LEFT = -0.48
        const val RIGHT = 0.48
    }
}
