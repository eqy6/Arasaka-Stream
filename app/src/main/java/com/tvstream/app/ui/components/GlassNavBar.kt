package com.tvstream.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvstream.app.ui.theme.TvColors

data class NavTab(val label: String, val icon: String)

/**
 * Barre de navigation « liquid glass » (téléphone).
 * La bulle de sélection se déplace avec deux ressorts : le bord avant est rapide, le bord arrière plus lent,
 * donc elle s'étire comme un liquide puis se rétracte avec un léger rebond (et s'aplatit un peu en s'étirant).
 */
@Composable
fun GlassNavBar(tabs: List<NavTab>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(34.dp)
    var previous by remember { mutableIntStateOf(selected) }
    val movingRight = selected >= previous
    LaunchedEffect(selected) { kotlinx.coroutines.delay(450); previous = selected }

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(70.dp)
            .shadow(30.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            // verre dépoli : base sombre translucide + reflet vertical
            .background(Color(0xC2131720))
            .background(Brush.verticalGradient(listOf(Color(0x2EFFFFFF), Color(0x08FFFFFF), Color(0x14FFFFFF))))
            .border(1.dp, Brush.verticalGradient(listOf(Color(0x80FFFFFF), Color(0x14FFFFFF), Color(0x33FFFFFF))), shape)
    ) {
        val tabW = maxWidth / tabs.size
        val fast = spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.55f, stiffness = 700f)
        val slow = spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.62f, stiffness = 170f)
        val left by animateDpAsState(tabW * selected, if (movingRight) slow else fast, label = "liquidLeft")
        val right by animateDpAsState(tabW * (selected + 1), if (movingRight) fast else slow, label = "liquidRight")
        val width = right - left
        val stretch = ((width - tabW) / tabW).coerceIn(0f, 1.5f)
        val squash by animateFloatAsState(1f - 0.18f * stretch.coerceAtMost(1f), spring(stiffness = Spring.StiffnessMedium), label = "squash")

        // bulle liquide
        Box(
            Modifier
                .offset(x = left)
                .width(width)
                .fillMaxHeight()
                .padding(horizontal = 3.dp, vertical = 7.dp)
                .graphicsLayer { scaleY = squash }
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(TvColors.Accent.copy(alpha = 0.85f), TvColors.Accent.copy(alpha = 0.55f))))
                .background(Brush.verticalGradient(0f to Color(0x66FFFFFF), 0.45f to Color.Transparent))   // reflet du verre
                .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(28.dp))
        )

        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, t ->
                val sel = i == selected
                val lift by animateFloatAsState(if (sel) 1.04f else 1f, spring(dampingRatio = 0.5f), label = "lift")
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(remember { MutableInteractionSource() }, indication = null) { onSelect(i) }
                        .graphicsLayer { scaleX = lift; scaleY = lift }
                        .padding(horizontal = 8.dp),   // le texte reste dans la bulle (marge 3 dp + 5 dp)
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(t.icon, fontSize = 20.sp, color = if (sel) Color.White else TvColors.TextDim)
                    // taille du texte adaptée à la largeur de l'onglet (« Recherche », « Réglages » ne débordent plus)
                    androidx.compose.foundation.text.BasicText(
                        t.label, maxLines = 1, softWrap = false,
                        style = androidx.compose.ui.text.TextStyle(
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) Color.White else TvColors.TextDim,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        ),
                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp, stepSize = 0.25.sp),
                    )
                }
            }
        }
    }
}
