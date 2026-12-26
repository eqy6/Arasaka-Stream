package com.tvstream.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tvstream.app.ui.components.Ico
import com.tvstream.app.ui.components.LineIcon
import com.tvstream.app.ui.theme.Appearance
import com.tvstream.app.ui.theme.TvColors

/** Réglages, Apparence : style et couleur de la barre du bas. Le changement se voit tout de suite sur la vraie barre. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceSettings() {
    val glass = Appearance.style == Appearance.GLASS
    Text("Barre du bas", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = TvColors.Text)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StyleCard("Verre liquide", glass, Modifier.weight(1f), { Appearance.style = Appearance.GLASS }) {
            MiniBar(Brush.verticalGradient(listOf(Color(0xB0606064), Color(0xB038383C))), Color.White.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.5f),
                Appearance.glow.run { glow ?: bar }, Color.White)
        }
        StyleCard("Couleur", !glass, Modifier.weight(1f), { Appearance.style = Appearance.COLOR }) {
            Appearance.color.let { c -> MiniBar(Brush.verticalGradient(listOf(c.bar, c.bar)), Color.Transparent, c.bubble, c.onBubble, c.content) }
        }
    }
    val now = if (glass) Appearance.glow else Appearance.color
    Row(Modifier.padding(top = 8.dp)) {
        Text(if (glass) "Couleur de l'onglet choisi" else "Couleur de la barre", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = TvColors.Text, modifier = Modifier.weight(1f))
        Text(now.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TvColors.Accent)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Appearance.colors.filter { !glass || it.glow != null }.forEach { c ->
            val on = c == now
            Box(Modifier.size(48.dp).clip(CircleShape).border(2.5.dp, if (on) TvColors.Text else Color.Transparent, CircleShape)
                .clickable(role = Role.RadioButton) { if (glass) Appearance.glow = c else Appearance.color = c }
                .semantics { contentDescription = c.name; selected = on }
                .padding(6.dp).clip(CircleShape).background(if (glass) c.glow ?: c.bar else c.bar).border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape))
        }
    }
    if (glass) Text(if (Appearance.realGlass) "Garde le doigt sur la barre et glisse pour changer d'onglet." else "Le verre qui déforme l'image demande Android 13. Ici, la barre est simplifiée.",
        style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.75f))
}

@Composable
private fun StyleCard(name: String, on: Boolean, modifier: Modifier, onClick: () -> Unit, preview: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.clip(shape).background(Color.White.copy(alpha = if (on) 0.14f else 0.07f)).border(2.dp, if (on) TvColors.Text else Color.Transparent, shape)
        .clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF3B1D5E), Color(0xFFB3263B), Color(0xFFF0A04B)))), contentAlignment = Alignment.Center) { preview() }
        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = TvColors.Text, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun MiniBar(bar: Brush, rim: Color, pill: Color, onPill: Color, content: Color) {
    Row(Modifier.height(34.dp).clip(CircleShape).background(bar).border(1.dp, rim, CircleShape).padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(Ico.HOME, Ico.SEARCH, Ico.LIST).forEachIndexed { i, ic ->
            Box(Modifier.width(38.dp).fillMaxHeight().clip(CircleShape).background(if (i == 0) pill else Color.Transparent), contentAlignment = Alignment.Center) {
                LineIcon(ic, if (i == 0) onPill else content, 16.dp)
            }
        }
    }
}
