package dev.carapps.rules

import android.content.Context
import dev.carapps.car.CarDecode
import org.json.JSONArray
import org.json.JSONObject

/** Saves rules and settings in shared preferences, as JSON. */
class RuleStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("rules", Context.MODE_PRIVATE)

    /** Master switch. When off, the background service stops. */
    var serviceOn: Boolean
        get() = prefs.getBoolean("service_on", true)
        set(v) { prefs.edit().putBoolean("service_on", v).apply() }

    /** The app that "music" intents (APP_MUSIC, play-from-search) are forwarded to. */
    var musicPackage: String
        get() = prefs.getString("music_package", Rule.PLAYER) ?: Rule.PLAYER
        set(v) { prefs.edit().putString("music_package", v).apply() }

    /** The app the screensaver (dream) opens. */
    var dreamPackage: String
        get() = prefs.getString("dream_package", Rule.AMBIENT) ?: Rule.AMBIENT
        set(v) { prefs.edit().putString("dream_package", v).apply() }

    fun load(): List<Rule> {
        val raw = prefs.getString("rules", null) ?: return Rule.defaults()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> fromJson(arr.getJSONObject(i)) }
        }.getOrElse { Rule.defaults() }
    }

    fun save(rules: List<Rule>) {
        val arr = JSONArray()
        rules.forEach { arr.put(toJson(it)) }
        prefs.edit().putString("rules", arr.toString()).apply()
    }

    fun registerListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(l)

    fun unregisterListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(l)

    private fun toJson(r: Rule) = JSONObject().apply {
        put("id", r.id)
        put("enabled", r.enabled)
        put("trigger", r.trigger.name)
        put("idleSeconds", r.idleSeconds)
        put("gear", r.gear.name)
        put("condition", r.condition.name)
        put("target", r.targetPackage)
        put("delaySeconds", r.delaySeconds)
        put("pressPlay", r.pressPlay)
        put("skip", JSONArray(r.skipWhenInFront.toList()))
    }

    private fun fromJson(o: JSONObject): Rule? = runCatching {
        val skip = o.optJSONArray("skip")
        Rule(
            id = o.getString("id"),
            enabled = o.optBoolean("enabled", true),
            trigger = Trigger.valueOf(o.getString("trigger")),
            idleSeconds = o.optInt("idleSeconds", 90),
            gear = runCatching { CarDecode.Gear.valueOf(o.optString("gear", "D")) }.getOrDefault(CarDecode.Gear.D),
            condition = runCatching { GearCondition.valueOf(o.optString("condition", "ANY")) }
                .getOrDefault(GearCondition.ANY),
            targetPackage = o.getString("target"),
            delaySeconds = o.optInt("delaySeconds", 0),
            pressPlay = o.optBoolean("pressPlay", false),
            skipWhenInFront = if (skip == null) emptySet() else (0 until skip.length()).map { skip.getString(it) }.toSet(),
        )
    }.getOrNull()
}
