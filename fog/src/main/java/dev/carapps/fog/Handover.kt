package dev.carapps.fog

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.DataInputStream

/**
 * Brings over the roads cleared in the separate Fog of War app, once, when this library runs
 * inside another app. That app only answers Ambient (see HandoverProvider in :fogapp).
 */
internal object Handover {
    private const val SOURCE_APP = "dev.carapps.fog"
    private val SOURCE: Uri = Uri.parse("content://dev.carapps.fog.handover/fog.bin")

    /** The old app's roads, or null when there is nothing to bring over. */
    fun take(context: Context): FogStore? {
        if (context.packageName == SOURCE_APP || Settings.handedOver(context)) return null
        return try {
            val old = FogStore()
            context.contentResolver.openInputStream(SOURCE)?.use { old.read(DataInputStream(it.buffered())) } ?: return null
            old
        } catch (e: Exception) {
            // Not installed, too old to hand over, or nothing recorded yet. Tried again next start.
            Log.i("Fog", "No roads to bring over: ${e.javaClass.simpleName}")
            null
        }
    }
}
