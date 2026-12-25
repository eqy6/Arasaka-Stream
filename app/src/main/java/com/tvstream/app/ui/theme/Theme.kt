package com.tvstream.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object TvColors {
    val Bg = Color(0xFF0E1014)
    val Surface = Color(0xFF1A1D24)
    val SurfaceHi = Color(0xFF262A33)
    /** Teinte claire de la dernière affiche mise en avant. */
    val Accent get() = Ambient.tint.accent
    val Text = Color(0xFFF2F3F5)
    val TextDim = Color(0xFF9AA0AA)
    val Ivory = Color(0xFFF6EFE6)
    val Ink = Color(0xFF191412)
    val Focus = Color(0xFFFFFFFF)
    val Vf = Color(0xFF2563EB)
    val Vostfr = Color(0xFFF59E0B)
}

private val scheme = darkColorScheme(
    primary = TvColors.Ivory,
    onPrimary = TvColors.Ink,
    background = TvColors.Bg,
    onBackground = TvColors.Text,
    surface = TvColors.Surface,
    onSurface = TvColors.Text,
    surfaceVariant = TvColors.SurfaceHi,
    onSurfaceVariant = TvColors.TextDim,
)

private val typo = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold),
)

@Composable
fun TvTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, typography = typo, content = content)
