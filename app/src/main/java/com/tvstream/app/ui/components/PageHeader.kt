package com.tvstream.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.fillMaxHeight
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

/** Halo diffus (couleur de la dernière affiche) en haut de l'écran (téléphone), derrière l'en-tête des onglets. */
@Composable
fun TopGlow(modifier: Modifier = Modifier) {
    if (LocalIsTv.current) return
    val wide = com.tvstream.app.ui.LocalWide.current
    val halo = com.tvstream.app.ui.theme.Ambient.tint.mid
    Box(
        // tablette à l'horizontale : toute la hauteur, sinon le halo (plus large) s'arrête net au milieu de l'écran
        modifier.fillMaxWidth().then(if (wide) Modifier.fillMaxHeight() else Modifier.height(360.dp)).drawBehind {
            drawRect(Brush.radialGradient(
                0f to halo, 0.45f to halo.copy(alpha = 0.35f), 1f to Color.Transparent,
                center = Offset(size.width * 0.5f, -size.height * 0.15f), radius = size.width * if (wide) 0.6f else 0.95f,
            ))
        }
    )
}

/** En-tête d'onglet : grand titre à gauche, sous-titre en dessous. */
@Composable
fun PageHeader(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    val tv = LocalIsTv.current
    // téléphone : l'app passe sous la barre d'état, le titre reste sous l'heure / la batterie
    Column(if (tv) modifier else modifier.fillMaxWidth().statusBarsPadding().padding(top = 16.dp, bottom = 12.dp)) {
        Text(title, fontSize = if (tv) 34.sp else 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, color = TvColors.Text,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = TvColors.Text.copy(alpha = 0.7f), modifier = Modifier.padding(top = 2.dp))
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
