package dev.carapps.fogapp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Read-only access to the cleared roads (fog.bin) for the Ambient app on the same head unit,
 * so nothing is lost when Fog of War moves into it. Any other app is refused.
 */
class HandoverProvider : ContentProvider() {

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        val caller = callingPackage
        if (caller != AMBIENT || ctx.packageManager.checkSignatures(caller, ctx.packageName) != PackageManager.SIGNATURE_MATCH)
            throw SecurityException("Only the Ambient app may read this")
        if (mode != "r") throw SecurityException("Read only")
        return ParcelFileDescriptor.open(File(ctx.filesDir, "fog.bin"), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "application/octet-stream"
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        private const val AMBIENT = "dev.carapps.ambient"
    }
}
