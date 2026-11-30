package dev.carapps.rules

import android.service.dreams.DreamService

/**
 * Optional screensaver route. If the head unit's screensaver is set to this (see README for the adb
 * commands), Android starts it when the screen times out. It opens the ambient app and then wakes
 * the screen, so the ambient app is what's left on screen. The ambient app keeps the screen on
 * itself, so the screensaver won't come back while it's open.
 *
 * This works without "draw over other apps", but it depends on the head unit's screen timeout and
 * screensaver support, which are untested on the Cityray. The overlay touch watcher is the main route.
 */
class AmbientDream : DreamService() {
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val pkg = RuleStore(this).dreamPackage
        val err = Apps.open(this, pkg)
        RulesLog.add(if (err == null) "Screensaver opened ${Apps.label(this, pkg)}" else "Screensaver could not open $pkg: $err")
        // wakeUp() ends the dream with the screen on; finish() alone may let the screen go dark.
        window?.decorView?.postDelayed({
            runCatching { DreamService::class.java.getMethod("wakeUp").invoke(this) }
                .onFailure { finish() }
        }, 400)
    }
}
