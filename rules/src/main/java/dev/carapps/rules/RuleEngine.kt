package dev.carapps.rules

import dev.carapps.car.CarDecode

/**
 * Decides which rules fire. Pure logic, no Android calls, so it is unit-tested on the JVM.
 * The service feeds it touches, car events and a clock tick, and carries out what it returns.
 *
 * Times are milliseconds on a monotonic clock (SystemClock.elapsedRealtime in the app).
 */
class RuleEngine(
    rules: List<Rule>,
    now: Long,
    /**
     * False on a phone (no ECARX API). Then an unknown gear counts as Park, so the idle rule
     * can be tried on a phone. On the car an unknown gear never counts as Park.
     */
    private val carPresent: Boolean,
    /** Car events seen before this time may be the car switching on (head unit just booted). */
    private val bootGraceUntil: Long = 0L,
) {
    var rules: List<Rule> = rules
        set(value) {
            field = value
            idleFired.retainAll(value.map { it.id }.toSet())
        }

    var gear: CarDecode.Gear = CarDecode.Gear.UNKNOWN
        private set
    var ignition: CarDecode.Ignition? = null
        private set
    var lastTouch: Long = now
        private set

    /** Idle rules that already fired since the last touch. */
    private val idleFired = mutableSetOf<String>()
    private val lastFired = mutableMapOf<String, Long>()

    fun onTouch(now: Long) {
        lastTouch = now
        idleFired.clear()
    }

    fun idleMillis(now: Long): Long = now - lastTouch

    /** A gear reading. Returns rules to fire. Repeated identical readings return nothing. */
    fun onGear(g: CarDecode.Gear, now: Long): List<Rule> {
        val prev = gear
        if (g == prev) return emptyList()
        gear = g
        // The first reading after start is not a shift.
        if (prev == CarDecode.Gear.UNKNOWN || g == CarDecode.Gear.UNKNOWN) return emptyList()
        val wasP = prev == CarDecode.Gear.P
        val isP = g == CarDecode.Gear.P
        return pick(now) { r ->
            when (r.trigger) {
                Trigger.GEAR_TO -> r.gear == g
                Trigger.LEAVE_PARK -> wasP && !isP
                Trigger.ENTER_PARK -> !wasP && isP
                else -> false
            }
        }
    }

    /** An ignition reading. Fires IGNITION_ON on off -> on, or on the first "on" right after boot. */
    fun onIgnition(i: CarDecode.Ignition, now: Long): List<Rule> {
        val prev = ignition
        if (i == prev) return emptyList()
        ignition = i
        if (i == CarDecode.Ignition.OTHER) return emptyList()
        val switchedOn = i.isOn && when {
            prev == null -> now <= bootGraceUntil
            prev == CarDecode.Ignition.OTHER -> false
            else -> !prev.isOn
        }
        if (!switchedOn) return emptyList()
        return pick(now) { it.trigger == Trigger.IGNITION_ON }
    }

    /**
     * Called about once a second. [foreground] is the app in front, or null if unknown.
     * Returns idle rules whose time has come.
     */
    fun tick(now: Long, foreground: String?): List<Rule> {
        val idle = now - lastTouch
        val due = rules.filter {
            it.enabled && it.trigger == Trigger.IDLE && it.id !in idleFired && idle >= it.idleSeconds * 1000L
        }
        if (due.isEmpty()) return emptyList()
        val out = mutableListOf<Rule>()
        for (r in due) {
            if (!conditionHolds(r)) continue
            // Already showing: count it as done for this idle period.
            if (foreground == r.targetPackage) { idleFired += r.id; continue }
            if (foreground != null && foreground in r.skipWhenInFront) continue
            if (inCooldown(r, now)) continue
            idleFired += r.id
            lastFired[r.id] = now
            out += r
        }
        return out
    }

    /** True if [r]'s gear condition holds right now. Also used again after a rule's delay. */
    fun conditionHolds(r: Rule): Boolean {
        val parked = gear == CarDecode.Gear.P || (!carPresent && gear == CarDecode.Gear.UNKNOWN)
        return when (r.condition) {
            GearCondition.ANY -> true
            GearCondition.PARK -> parked
            GearCondition.NOT_PARK -> !parked && gear != CarDecode.Gear.UNKNOWN
        }
    }

    /** Should a delayed rule still run? Checks the condition and the app in front. */
    fun stillValid(r: Rule, foreground: String?): Boolean =
        r.enabled && conditionHolds(r) && (foreground == null || foreground !in r.skipWhenInFront)

    private fun pick(now: Long, match: (Rule) -> Boolean): List<Rule> =
        rules.filter { it.enabled && match(it) && conditionHolds(it) && !inCooldown(it, now) }
            .onEach { lastFired[it.id] = now }

    private fun inCooldown(r: Rule, now: Long): Boolean {
        val last = lastFired[r.id] ?: return false
        return now - last < COOLDOWN_MS
    }

    companion object {
        /** A rule never fires twice within this time, so a flickering signal can't loop apps. */
        const val COOLDOWN_MS = 10_000L
    }
}
