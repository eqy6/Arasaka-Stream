package com.tvstream.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Icônes au trait de l'app (grille de 24). */
object Ico {
    const val HOME = "M4 11L12 4L20 11V20H15V14H9V20H4Z"
    const val SEARCH = "M5 11A6 6 0 1 0 17 11A6 6 0 1 0 5 11M20 20L15.5 15.5"
    const val SPARK = "M12 3L14 10L21 12L14 14L12 21L10 14L3 12L10 10Z"
    const val LIST = "M7 4H17V20L12 16L7 20Z"
    const val BACK = "M15 5L8 12L15 19"
    const val SETTINGS = "M4 7H11M17 7H20M11 7A3 3 0 1 0 17 7A3 3 0 1 0 11 7M4 17H7M13 17H20M7 17A3 3 0 1 0 13 17A3 3 0 1 0 7 17"
}

@Composable
fun LineIcon(path: String, color: Color, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val p = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, this.size.height / 24f, androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(p, color, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
