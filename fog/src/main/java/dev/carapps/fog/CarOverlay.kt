package dev.carapps.fog

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RadialGradient
import android.graphics.Shader
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/** The car on the map: a glowing amber dot, with a pointer when GPS knows the heading. */
class CarOverlay(private val density: Float) : Overlay() {

    private val p = Point()
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 3f * density
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AMBER }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AMBER }
    private val path = Path()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val loc = Fog.lastFix ?: return
        map.projection.toPixels(GeoPoint(loc.latitude, loc.longitude), p)
        val x = p.x.toFloat()
        val y = p.y.toFloat()
        val r = 11f * density
        val glow = r * 4
        halo.shader = RadialGradient(x, y, glow, Color.argb(110, 255, 180, 60), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, glow, halo)
        if (loc.hasBearing() && (loc.hasSpeed() && loc.speed > 1.5f)) {
            c.save()
            c.rotate(loc.bearing, x, y)
            path.reset()
            path.moveTo(x, y - r * 2.6f)
            path.lineTo(x + r * 1.1f, y - r * 0.6f)
            path.lineTo(x - r * 1.1f, y - r * 0.6f)
            path.close()
            c.drawPath(path, arrow)
            c.restore()
        }
        c.drawCircle(x, y, r, dot)
        c.drawCircle(x, y, r, ring)
    }

    companion object {
        val AMBER = Color.rgb(255, 176, 46)
    }
}
