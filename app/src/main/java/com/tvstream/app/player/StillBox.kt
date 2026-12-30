package com.tvstream.app.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** « Tu regardes encore ? » : après plusieurs épisodes enchaînés sans toucher à rien. */
@SuppressLint("ViewConstructor", "SetTextI18n")
class StillBox(ctx: Context, private val tv: Boolean, private val onGo: () -> Unit, private val onStop: () -> Unit) : LinearLayout(ctx) {
    private val d = resources.displayMetrics.density
    private val sub = label(15f, 0xB3F4EFE6.toInt(), false)
    private val go = button("Continuer") { onGo() }
    private val stop = button("Arrêter") { onStop() }
    private var onGoSide = true

    val shown get() = visibility == View.VISIBLE

    init {
        orientation = VERTICAL
        background = GradientDrawable().apply { setColor(0xF214161B.toInt()); cornerRadius = 26 * d }
        val p = (24 * d).toInt(); setPadding(p, p, p, p)
        clipChildren = false; clipToPadding = false      // bouton choisi un peu plus grand : pas rogné
        isClickable = true          // un appui à côté des boutons ne traverse pas jusqu'à la vidéo
        addView(Eyes(ctx), LayoutParams((52 * d).toInt(), (22 * d).toInt()))
        addView(label(22f, IVORY, true).apply { text = "Tu regardes encore ?" }, wrap(14))
        addView(sub, wrap(4))
        addView(LinearLayout(ctx).apply {
            clipChildren = false
            addView(go); addView(stop, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = (12 * d).toInt() })
        }, wrap(18))
        visibility = View.GONE
        paint()
    }

    fun show(episode: String) {
        if (shown) return
        sub.text = "À suivre : $episode"
        onGoSide = true; paint()
        visibility = View.VISIBLE
        alpha = 0f; translationY = 30 * d
        animate().alpha(1f).translationY(0f).setDuration(320).start()
    }

    fun hide() { animate().cancel(); visibility = View.GONE }

    /** Télécommande : ◀ ▶ changent de bouton, OK valide. */
    fun move(right: Boolean) { onGoSide = !right; paint() }
    fun ok() { if (onGoSide) onGo() else onStop() }

    private fun wrap(top: Int) = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (top * d).toInt() }

    private fun label(size: Float, color: Int, bold: Boolean) = TextView(context).apply {
        textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(name: String, action: () -> Unit) = label(17f, IVORY, true).apply {
        text = name
        setPadding((24 * d).toInt(), (12 * d).toInt(), (24 * d).toInt(), (12 * d).toInt())
        setOnClickListener { action() }
    }

    private fun paint() {
        for ((b, on) in listOf(go to onGoSide, stop to !onGoSide)) {
            b.background = GradientDrawable().apply { setColor(if (on) IVORY else 0x24FFFFFF); cornerRadius = 26 * d }
            b.setTextColor(if (on) INK else IVORY)
            val s = if (on && tv) 1.06f else 1f
            b.animate().scaleX(s).scaleY(s).setDuration(140).start()
        }
    }

    /** Deux yeux qui se ferment doucement, comme quelqu'un qui s'endort. */
    private class Eyes(ctx: Context) : View(ctx) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val eye = Path()

        override fun onDraw(c: Canvas) {
            // 4 s : ouverts, paupières qui tombent, fermés un instant, puis rouverts
            val t = (SystemClock.uptimeMillis() % 4000) / 4000f
            val open = when { t < 0.45f -> 1f; t < 0.75f -> 1f - (t - 0.45f) / 0.3f; t < 0.88f -> 0f; else -> (t - 0.88f) / 0.12f }.coerceIn(0.06f, 1f)
            val r = height / 2f
            for (cx in floatArrayOf(r * 1.1f, width - r * 1.1f)) {
                c.save()
                eye.reset(); eye.addOval(cx - r, r - r * open, cx + r, r + r * open, Path.Direction.CW)
                c.clipPath(eye)
                fill.color = IVORY; c.drawPath(eye, fill)
                if (open > 0.15f) { fill.color = INK; c.drawCircle(cx, r, r * 0.45f, fill) }
                c.restore()
            }
            if (isShown) postInvalidateOnAnimation()
        }
    }

    private companion object {
        const val INK = 0xFF14161B.toInt()
        const val IVORY = 0xFFF4EFE6.toInt()
    }
}