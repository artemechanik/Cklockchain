package org.fossify.clock.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils

class TimerRingView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bounds = RectF()
    private var track = 0
    private var accent = 0
    private var fraction = 0f

    fun update(text: Int, primary: Int, remaining: Long, duration: Long) {
        track = ColorUtils.setAlphaComponent(text, 40)
        accent = primary
        fraction = if (duration > 0) (remaining.toFloat() / duration).coerceIn(0f, 1f) else 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dp = resources.displayMetrics.density
        paint.strokeWidth = 9f * dp
        val radius = minOf(width, height) / 2f - 10f * dp
        if (radius <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        bounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
        paint.color = track
        canvas.drawCircle(cx, cy, radius, paint)
        paint.color = accent
        if (fraction >= 1f) canvas.drawCircle(cx, cy, radius, paint)
        else if (fraction > 0f) canvas.drawArc(bounds, -90f, fraction * 360f, false, paint)
    }
}
