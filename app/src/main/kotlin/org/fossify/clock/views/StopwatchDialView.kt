package org.fossify.clock.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.cos
import kotlin.math.sin

/** Visualizes seconds within the current minute; Stopwatch remains the time source. */
class StopwatchDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcBounds = RectF()
    private var tickColor = Color.WHITE
    private var accentColor = Color.WHITE
    private var elapsedMillis = 0L

    fun setPalette(text: Int, accent: Int) {
        tickColor = text
        accentColor = accent
        invalidate()
    }

    fun setElapsedTime(millis: Long) {
        elapsedMillis = millis.coerceAtLeast(0L)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val dp = resources.displayMetrics.density
        val radius = minOf(cx, cy) - 7f * dp
        if (radius <= 0f) return
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        for (tick in 0 until 60) {
            val major = tick % 5 == 0
            val radians = Math.toRadians(tick * 6.0 - 90.0)
            val x = cos(radians).toFloat()
            val y = sin(radians).toFloat()
            val outer = radius - 4f * dp
            val inner = outer - (if (major) 11f else 6f) * dp
            paint.color = ColorUtils.setAlphaComponent(tickColor, if (major) 235 else 128)
            paint.strokeWidth = (if (major) 2f else 1.25f) * dp
            canvas.drawLine(cx + x * inner, cy + y * inner, cx + x * outer, cy + y * outer, paint)
        }
        if (elapsedMillis == 0L) return
        val sweep = (elapsedMillis % 60000L) / 60000f * 360f
        paint.color = accentColor
        paint.strokeWidth = 4f * dp
        paint.strokeCap = Paint.Cap.ROUND
        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(arcBounds, -90f, sweep, false, paint)
        val radians = Math.toRadians(sweep.toDouble() - 90.0)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx + cos(radians).toFloat() * radius, cy + sin(radians).toFloat() * radius, 5f * dp, paint)
    }
}
