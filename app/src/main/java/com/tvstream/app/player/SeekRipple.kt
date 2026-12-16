package com.tvstream.app.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.hypot

/**
 * Double appui (téléphone) : demi-cercle clair sur le côté, onde qui part du doigt,
 * trois flèches qui s'allument l'une après l'autre et total de secondes.
 */
class SeekRipple(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; textSize = 15f * resources.displayMetrics.scaledDensity
        typeface = android.graphics.Typeface.DEFAULT_BOLD; setShadowLayer(4f * dp, 0f, 0f, 0x80000000.toInt())
    }
    private val zone = Path()
    private val arrow = Path()
    private var side = 1
    private var label = ""
    private var tx = 0f
    private var ty = 0f
    private var t = 0f              // secondes depuis le dernier appui
    private var fadeIn = 1f
    private val anim = ValueAnimator.ofFloat(0f, TOTAL).apply {
        duration = (TOTAL * 1000).toLong(); interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; if (t >= TOTAL) visibility = GONE; invalidate() }
    }

    init { visibility = GONE }

    /** Nouvel appui en (x, y) : l'onde repart, le demi-cercle reste affiché s'il l'était déjà. */
    fun play(side: Int, seconds: Int, x: Float, y: Float) {
        fadeIn = if (visibility == VISIBLE && side == this.side) 0f else 0.12f
        this.side = side; label = "$seconds secondes"; tx = x; ty = y
        visibility = VISIBLE
        anim.cancel(); anim.start()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val show = (if (fadeIn > 0f) (t / fadeIn).coerceAtMost(1f) else 1f) * ((TOTAL - t) / 0.25f).coerceIn(0f, 1f)
        // demi-cercle : grand rond centré hors de l'écran
        val edge = w * 0.36f; val r = h * 1.1f
        zone.rewind()
        zone.addCircle(if (side > 0) w - edge + r else edge - r, h / 2, r, Path.Direction.CW)
        c.save(); c.clipPath(zone)
        paint.style = Paint.Style.FILL
        paint.color = 0xFFFFFFFF.toInt(); paint.alpha = (34 * show).toInt()
        c.drawRect(0f, 0f, w, h, paint)
        val p = (t / 0.45f).coerceAtMost(1f); val ease = 1f - (1f - p) * (1f - p)
        paint.alpha = (46 * show * (1f - p * 0.7f)).toInt()
        c.drawCircle(tx, ty, 30f * dp + ease * hypot(edge, h) * 0.9f, paint)
        c.restore()
        // flèches, puis texte dessous
        val cx = if (side > 0) w - edge * 0.46f else edge * 0.46f; val cy = h / 2
        val aw = 13f * dp; val ah = 9f * dp; val gap = 17f * dp
        for (i in 0..2) {
            val local = ((t - i * 0.13f) % 0.65f)
            val lit = if (t < i * 0.13f) 0f else (1f - kotlin.math.abs(local - 0.16f) / 0.30f).coerceIn(0f, 1f)
            paint.alpha = ((70 + 185 * lit) * show).toInt()
            val x = cx + side * ((i - 1) * gap + lit * 2f * dp)
            arrow.rewind()
            arrow.moveTo(x - side * aw / 2, cy - 14f * dp - ah); arrow.lineTo(x + side * aw / 2, cy - 14f * dp); arrow.lineTo(x - side * aw / 2, cy - 14f * dp + ah); arrow.close()
            c.drawPath(arrow, paint)
        }
        text.alpha = (255 * show).toInt()
        c.drawText(label, cx, cy + 16f * dp, text)
    }

    private companion object { const val TOTAL = 0.95f }
}
