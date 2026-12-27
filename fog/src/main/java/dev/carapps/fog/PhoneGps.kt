package dev.carapps.fog

import android.content.Context
import android.location.Location
import java.util.UUID

/**
 * The phone's positions, for everything in the app that wants them: the fog while it records,
 * and Sekka's places. All share one Bluetooth listener, which runs while anyone needs it.
 * Everything here is called on the main thread.
 */
object PhoneGps {

    /** These must match the ids in the phone app's Link.kt. */
    private val UUID_SEKKA: UUID = UUID.fromString("6c1f3b52-8a4e-4c1b-9f3e-2d7a5e0c9b41")
    private val UUID_FOG_APP: UUID = UUID.fromString("b7d0a3e6-41c9-4f27-8d5a-93e1c6f2084d")

    private val users = LinkedHashSet<(Location) -> Unit>()
    private var link: PhoneLink? = null

    internal val state: PhoneLink.State? get() = link?.state

    /** Sends every position to [onFix] until [stop] is called with the same function. */
    fun start(context: Context, onFix: (Location) -> Unit) {
        users += onFix
        if (link != null) return
        // The separate Fog of War app listens on its own id, so it and Sekka can both run.
        val service = if (Handover.isSeparateApp(context)) UUID_FOG_APP else UUID_SEKKA
        link = PhoneLink(service) { loc -> users.toList().forEach { it(loc) } }.also { it.start() }
    }

    fun stop(onFix: (Location) -> Unit) {
        users -= onFix
        if (users.isNotEmpty()) return
        link?.stop()
        link = null
    }

    fun diagnostics(): String = link?.diagnostics() ?: "Phone link: not started"
}
