package com.tvstream.app.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.tvstream.app.data.Prefs

/** Couleur de la barre du bas. [glow] : la même en plus clair, pour l'onglet choisi sur le verre (null = pas proposée). */
data class BarColor(val id: String, val name: String, val bar: Color, val glow: Color?) {
    private val light = bar.luminance() > 0.35f
    val content get() = if (light) TvColors.Ink else TvColors.Ivory
    val bubble get() = if (light) TvColors.Ink else TvColors.Ivory
    val onBubble get() = if (light) bar else TvColors.Ink
}

/** Apparence choisie dans les réglages (téléphone et tablette). */
object Appearance {
    const val GLASS = "glass"
    const val COLOR = "color"

    val colors = listOf(
        BarColor("white", "Blanc", TvColors.Ivory, Color.White),
        BarColor("black", "Noir", Color(0xFF17171A), null),
        BarColor("gray", "Gris", Color(0xFF4A4C52), null),
        BarColor("red", "Rouge", Color(0xFFC30D17), Color(0xFFFF7B78)),
        BarColor("orange", "Orange", Color(0xFFFF9A4D), Color(0xFFFFA95F)),
        BarColor("gold", "Jaune", Color(0xFFFFD04A), Color(0xFFFFD43B)),
        BarColor("green", "Vert", Color(0xFF7FDCA0), Color(0xFF7DF0A6)),
        BarColor("cyan", "Turquoise", Color(0xFF6CD9DC), Color(0xFF6FE9EE)),
        BarColor("blue", "Bleu", Color(0xFF2456C7), Color(0xFF86B7FF)),
        BarColor("violet", "Violet", Color(0xFF6A3FC4), Color(0xFFC3A4FF)),
        BarColor("pink", "Rose", Color(0xFFFFA3C4), Color(0xFFFF9CC4)),
    )

    private val styleState by lazy { mutableStateOf(Prefs.getString("bar_style") ?: GLASS) }
    private val colorState by lazy { mutableStateOf(find(Prefs.getString("bar_color"), "white")) }
    private val glowState by lazy { mutableStateOf(find(Prefs.getString("bar_glow"), "gold")) }
    private fun find(id: String?, def: String) = colors.firstOrNull { it.id == id } ?: colors.first { it.id == def }

    var style: String
        get() = styleState.value
        set(v) { styleState.value = v; Prefs.putString("bar_style", v) }
    var color: BarColor
        get() = colorState.value
        set(v) { colorState.value = v; Prefs.putString("bar_color", v.id) }
    var glow: BarColor
        get() = glowState.value
        set(v) { glowState.value = v; Prefs.putString("bar_glow", v.id) }

    /** Verre qui déforme l'image : effets d'Android 13 et plus. */
    val realGlass = android.os.Build.VERSION.SDK_INT >= 33
}
