package dev.carapps.rules

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * Notices touches anywhere on the screen without taking them.
 *
 * It adds a 1×1 pixel, invisible overlay window with FLAG_WATCH_OUTSIDE_TOUCH. Android then sends
 * it ACTION_OUTSIDE for every touch that lands outside it, which is every touch, while the touch
 * itself still goes to the app underneath. Android hides where the touch was (x, y are 0 for other
 * apps' touches), which is fine: we only need to know that one happened.
 *
 * Needs "draw over other apps" (SYSTEM_ALERT_WINDOW).
 */
class TouchWatcher(context: Context, private val onTouch: () -> Unit) {

    private val ctx = context.applicationContext
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: View? = null

    val isAttached: Boolean get() = view != null

    fun canRun(): Boolean = Settings.canDrawOverlays(ctx)

    /** Returns false if the overlay could not be added (permission missing or refused). */
    fun start(): Boolean {
        if (view != null) return true
        if (!canRun()) return false
        val v = View(ctx)
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE || e.actionMasked == MotionEvent.ACTION_DOWN) onTouch()
            false
        }
        val lp = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            title = "CarRulesTouch"
        }
        return try {
            wm.addView(v, lp)
            view = v
            true
        } catch (t: Throwable) {
            false
        }
    }

    fun stop() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }
}
