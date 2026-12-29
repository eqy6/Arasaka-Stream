package com.tvstream.app.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import android.widget.TextView

/** Bouton « Épisode suivant » du générique ; pendant le compte à rebours, il se remplit de gauche à droite. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class NextButton(ctx: Context) : TextView(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val icon = Path()
    private var fill = 0f

    val shown get() = visibility == View.VISIBLE

    init {
        setTextColor(INK); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        setPadding((56 * d).toInt(), (14 * d).toInt(), (26 * d).toInt(), (14 * d).toInt())
        visibility = View.GONE
    }

    fun show(label: String, part: Float = 0f) {
        if (text.toString() != label) text = label
        if (part != fill) { fill = part; invalidate() }
        if (shown) return
        visibility = View.VISIBLE
        alpha = 0f; translationX = 60f
        animate().alpha(1f).translationX(0f).setDuration(260).start()
    }

    fun hide() { animate().cancel(); visibility = View.GONE }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shape.reset(); shape.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), h / 2f, h / 2f, Path.Direction.CW)
        // triangle et barre : « passer au suivant »
        val x = 27 * d; val y = h / 2f; val s = 7.5f * d
        icon.reset()
        icon.moveTo(x, y - s); icon.lineTo(x + 1.55f * s, y); icon.lineTo(x, y + s); icon.close()
        icon.addRoundRect(x + 1.7f * s, y - s, x + 2.1f * s, y + s, d, d, Path.Direction.CW)
    }

    override fun onDraw(c: Canvas) {
        c.save(); c.clipPath(shape)
        paint.color = IVORY; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        if (fill > 0f) { paint.color = FILL; c.drawRect(0f, 0f, width * fill, height.toFloat(), paint) }
        c.restore()
        paint.color = INK; c.drawPath(icon, paint)
        super.onDraw(c)
    }

    private companion object {
        const val INK = 0xFF14161B.toInt()
        const val IVORY = 0xFFF4EFE6.toInt()
        const val FILL = 0xFFD3C7B0.toInt()
    }
}
