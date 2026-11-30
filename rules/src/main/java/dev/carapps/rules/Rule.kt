package dev.carapps.rules

import dev.carapps.car.CarDecode

/** What starts a rule. */
enum class Trigger(val label: String) {
    IDLE("Screen not touched for a while"),
    IGNITION_ON("Car switched on"),
    GEAR_TO("Shifted into a gear"),
    LEAVE_PARK("Shifted out of Park"),
    ENTER_PARK("Shifted into Park"),
}

/** Extra gear condition checked when the rule fires (and again after its delay). */
enum class GearCondition(val label: String) {
    ANY("Any gear"),
    PARK("Only in Park"),
    NOT_PARK("Only out of Park"),
}

/**
 * One rule: "when [trigger] (and [condition]), open [targetPackage]".
 *
 * Rules only open apps on the head unit. They never write a car setting.
 */
data class Rule(
    val id: String,
    val enabled: Boolean = true,
    val trigger: Trigger,
    /** For [Trigger.IDLE]: seconds without a touch. */
    val idleSeconds: Int = 90,
    /** For [Trigger.GEAR_TO]. */
    val gear: CarDecode.Gear = CarDecode.Gear.D,
    val condition: GearCondition = GearCondition.ANY,
    /** Package to open. Its launcher activity is started. */
    val targetPackage: String,
    /** Wait this long after the trigger, then check the condition again before opening. */
    val delaySeconds: Int = 0,
    /** After opening, press the media Play key once. */
    val pressPlay: Boolean = false,
    /** Don't fire while one of these apps is in front (needs usage access to know). */
    val skipWhenInFront: Set<String> = emptySet(),
) {
    fun summary(appName: (String) -> String): String {
        val whenText = when (trigger) {
            Trigger.IDLE -> "After ${formatSeconds(idleSeconds)} without a touch"
            Trigger.IGNITION_ON -> "When the car switches on"
            Trigger.GEAR_TO -> "When shifted into ${gear.name}"
            Trigger.LEAVE_PARK -> "When shifted out of Park"
            Trigger.ENTER_PARK -> "When shifted into Park"
        }
        val cond = when (condition) {
            GearCondition.ANY -> ""
            GearCondition.PARK -> ", only in Park"
            GearCondition.NOT_PARK -> ", only out of Park"
        }
        val delay = if (delaySeconds > 0) ", wait ${formatSeconds(delaySeconds)}" else ""
        val play = if (pressPlay) " and press Play" else ""
        return "$whenText$cond$delay: open ${appName(targetPackage)}$play"
    }

    companion object {
        const val AMBIENT = "dev.carapps.ambient"
        const val PLAYER = "dev.carapps.player"

        fun defaults(): List<Rule> = listOf(
            Rule(
                id = "idle-ambient",
                trigger = Trigger.IDLE,
                idleSeconds = 90,
                condition = GearCondition.PARK,
                targetPackage = AMBIENT,
            ),
            Rule(
                id = "ignition-player",
                trigger = Trigger.IGNITION_ON,
                targetPackage = PLAYER,
                // Give Geely's own media app time to open first, so ours lands on top.
                delaySeconds = 6,
            ),
        )

        fun formatSeconds(s: Int): String = when {
            s < 60 -> "$s s"
            s % 60 == 0 -> "${s / 60} min"
            else -> "${s / 60} min ${s % 60} s"
        }
    }
}
