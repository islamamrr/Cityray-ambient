package dev.carapps.rules

import android.app.Activity
import android.os.Bundle
import android.widget.Toast

/**
 * Answers Android's "open the music app" requests (CATEGORY_APP_MUSIC, MUSIC_PLAYER and
 * MEDIA_PLAY_FROM_SEARCH) and passes them on to the music app chosen in Car Rules
 * (our Player by default). Shows nothing itself.
 *
 * Android has no "default music app" setting, so this only helps when something on the head unit
 * asks for "the music app" in that generic way. Geely's own media buttons open Geely's app by name,
 * which this can't change; the "car switched on" rule covers that case instead.
 */
class MusicActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = RuleStore(this).musicPackage
        val err = Apps.open(this, pkg)
        RulesLog.add(if (err == null) "Music request (${intent.action?.substringAfterLast('.')}) → ${Apps.label(this, pkg)}" else "Music request failed: $err")
        if (err != null) Toast.makeText(this, "Car Rules: $err", Toast.LENGTH_LONG).show()
        finish()
    }
}
