package com.tvstream.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tvstream.app.ui.LocalIsTv
import com.tvstream.app.ui.theme.TvColors

/** Groupe de réglages : titre puis lignes. */
@Composable
fun SettingGroup(title: String?, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = TvColors.Text,
            modifier = Modifier.padding(bottom = 2.dp))
        content()
    }
}

/** Fond d'une ligne ; opaque quand elle est sélectionnée (sinon son ombre se voit à travers). */
fun rowColor(focused: Boolean): Color =
    if (focused) Color.White.copy(alpha = 0.16f).compositeOver(com.tvstream.app.ui.theme.Ambient.tint.mid) else Color.White.copy(alpha = 0.08f)

/** Ligne de réglage : nom, explication, et à droite un interrupteur, une valeur ou rien. */
@Composable
fun SettingRow(title: String, desc: String? = null, on: Boolean? = null, value: String? = null, onClick: () -> Unit) {
    val state = when (on) { true -> "Activé"; false -> "Désactivé"; null -> value.orEmpty() }
    TvFocusable(onClick, Modifier.fillMaxWidth().semantics { stateDescription = state }, RoundedCornerShape(16.dp),
        focusedScale = if (LocalIsTv.current) 1.015f else 1f) { focused ->
        Row(Modifier.fillMaxWidth().background(rowColor(focused)).heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = TvColors.Text)
                if (desc != null) Text(desc, style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.7f))
            }
            if (on != null) { Spacer(Modifier.width(16.dp)); Toggle(on) }
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TvColors.Accent,
                modifier = Modifier.padding(start = 16.dp))
        }
    }
}

@Composable
private fun Toggle(on: Boolean) {
    val x by animateDpAsState(if (on) 21.dp else 3.dp, label = "toggle")
    Box(Modifier.size(44.dp, 26.dp).clip(CircleShape).background(if (on) TvColors.Accent else Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.offset(x = x).size(20.dp).clip(CircleShape).background(if (on) TvColors.Ink else TvColors.Text))
    }
}
