package com.tvstream.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.tvstream.app.R
import kotlin.math.roundToInt

/**
 * Logo « arasaka » sans son fond noir : recadré sur le texte ; le noir devient transparent
 * et le rouge reste exactement le même sur toutes les couleurs de fond.
 */
private val RED_ON_CLEAR = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    0f, 0f, 0f, 0f, 229f,
    0f, 0f, 0f, 0f, 9f,
    0f, 0f, 0f, 0f, 20f,
    1.1f, 0f, 0f, 0f, 0f,       // opacité = quantité de rouge
)))

@Composable
fun ArasakaWordmark(modifier: Modifier = Modifier) {
    val img: ImageBitmap = ImageBitmap.imageResource(R.drawable.arasaka_logo)
    Canvas(modifier) {
        // bande centrale du logo (le texte occupe environ 22 % de la hauteur, au milieu)
        val bandH = (img.height * 0.26f).roundToInt()
        val srcTop = ((img.height - bandH) / 2f).roundToInt()
        val srcAspect = img.width.toFloat() / bandH
        val dstW: Float; val dstH: Float
        if (size.width / size.height > srcAspect) { dstH = size.height; dstW = dstH * srcAspect }
        else { dstW = size.width; dstH = dstW / srcAspect }
        drawImage(
            image = img,
            srcOffset = IntOffset(0, srcTop),
            srcSize = IntSize(img.width, bandH),
            dstOffset = IntOffset(((size.width - dstW) / 2f).roundToInt(), ((size.height - dstH) / 2f).roundToInt()),
            dstSize = IntSize(dstW.roundToInt(), dstH.roundToInt()),
            colorFilter = RED_ON_CLEAR,
        )
    }
}
