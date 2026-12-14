package com.tvstream.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvstream.app.ui.LocalIsTv
import com.tvstream.app.ui.theme.TvColors

/** Halo rouge diffus en haut de l'écran (téléphone), derrière l'en-tête des onglets. */
@Composable
fun TopGlow(modifier: Modifier = Modifier) {
    if (LocalIsTv.current) return
    Box(
        modifier.fillMaxWidth().height(360.dp).drawBehind {
            drawRect(Brush.radialGradient(
                0f to TvColors.Accent.copy(alpha = 0.30f), 0.45f to TvColors.Accent.copy(alpha = 0.10f), 1f to Color.Transparent,
                center = Offset(size.width * 0.5f, -size.height * 0.15f), radius = size.width * 0.95f,
            ))
            drawRect(Brush.radialGradient(
                0f to Color(0x225B6CFF), 1f to Color.Transparent,
                center = Offset(size.width * 0.95f, size.height * 0.1f), radius = size.width * 0.6f,
            ))
        }
    )
}

/**
 * En-tête d'onglet. Téléphone : pastille d'icône en verre, grand titre centré, sous-titre.
 * TV : simple titre à gauche (comme avant).
 */
@Composable
fun PageHeader(title: String, icon: String? = null, subtitle: String? = null, modifier: Modifier = Modifier) {
    if (LocalIsTv.current) {
        // TV (style PS4) : grand titre en gras + nombre de titres en dessous
        Column(modifier) {
            Text(title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = TvColors.Text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.titleMedium, color = TvColors.TextDim, modifier = Modifier.padding(top = 4.dp))
        }
        return
    }
    // l'app passe sous la barre d'état (halo jusqu'en haut) : le titre reste sous l'heure / la batterie
    Column(modifier.fillMaxWidth().statusBarsPadding().padding(top = 18.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (icon != null) {
            Box(
                Modifier.size(58.dp).clip(RoundedCornerShape(20.dp))
                    .background(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x0FFFFFFF))))
                    .border(1.dp, Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x14FFFFFF))), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(icon, fontSize = 28.sp, color = Color.White) }
            Box(Modifier.height(12.dp))
        }
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = TvColors.Text,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Rangée de boutons qui passe à la ligne au lieu de couper ; centrée sur téléphone si demandé. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonFlow(modifier: Modifier = Modifier, center: Boolean = false, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier.then(if (center) Modifier.fillMaxWidth() else Modifier),
        horizontalArrangement = if (center) Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** Icône d'un écran de liste selon son titre. */
fun iconForTitle(title: String): String {
    val t = title.lowercase()
    return when {
        "anim" in t -> "🐉"
        "série" in t || "serie" in t -> "📺"
        "film" in t -> "🎬"
        "liste" in t -> "★"
        "recherche" in t -> "🔍"
        "épisode" in t || "episode" in t -> "🆕"
        "saison" in t -> "📦"
        else -> "🎭"
    }
}
