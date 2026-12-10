package com.tvstream.app.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Curseur virtuel dessiné par-dessus la WebView (piloté au D-Pad). */
class CursorView(ctx: Context) : View(ctx) {
    var cx = 0f
        private set
    var cy = 0f
        private set
    var shown = true
        set(v) { field = v; invalidate() }

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f * density
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 229, 9, 20); style = Paint.Style.STROKE; strokeWidth = 3f * density
    }
    private val path = Path()

    init {
        isFocusable = false
        isClickable = false
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (cx == 0f && cy == 0f) { cx = w / 2f; cy = h / 2f }
    }

    fun moveBy(dx: Float, dy: Float) {
        cx = (cx + dx).coerceIn(0f, width.toFloat() - 1)
        cy = (cy + dy).coerceIn(0f, height.toFloat() - 1)
        invalidate()
    }

    fun center() { cx = width / 2f; cy = height / 2f; invalidate() }

    override fun onDraw(canvas: Canvas) {
        if (!shown) return
        val s = density
        canvas.drawCircle(cx, cy, 18 * s, ring)
        path.reset()
        path.moveTo(cx, cy)
        path.lineTo(cx, cy + 22 * s)
        path.lineTo(cx + 6 * s, cy + 17 * s)
        path.lineTo(cx + 11 * s, cy + 27 * s)
        path.lineTo(cx + 15 * s, cy + 25 * s)
        path.lineTo(cx + 10 * s, cy + 15 * s)
        path.lineTo(cx + 17 * s, cy + 15 * s)
        path.close()
        canvas.drawPath(path, fill)
        canvas.drawPath(path, stroke)
    }
}
