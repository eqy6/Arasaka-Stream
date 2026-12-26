package com.tvstream.app.ui.theme

import android.content.Context
import androidx.compose.animation.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.drawable.toBitmap
import coil.Coil
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Couleurs d'un écran : fond très sombre, halo, et teinte claire (focus, progression). */
data class Tint(val bg: Color, val mid: Color, val accent: Color)

/** L'affiche mise en avant donne ses couleurs à l'interface. */
object Ambient {
    val Default = Tint(Color(0xFF121110), Color(0xFF2E2A27), Color(0xFFF3DFC4))
    var tint by mutableStateOf(Default)
        private set

    private val known = ConcurrentHashMap<Any, Tint>()
    private val scope = MainScope()
    private var job: Job? = null

    /** Suit une image (adresse ou ressource de l'app) ; petit délai pour ne pas changer à chaque case quand on défile vite. */
    fun follow(ctx: Context, image: Any?) {
        job?.cancel()
        if (image == null) return
        val app = ctx.applicationContext
        job = scope.launch {
            delay(if (com.tvstream.app.BuildConfig.IS_TV) 420 else 220)
            tint = known[image] ?: read(app, image)?.also { known[image] = it } ?: return@launch
        }
    }

    private suspend fun read(ctx: Context, image: Any): Tint? = withContext(Dispatchers.Default) {
        val res = Coil.imageLoader(ctx).execute(ImageRequest.Builder(ctx).data(image).size(64).allowHardware(false).build())
        val bmp = runCatching { res.drawable?.toBitmap(32, 32) }.getOrNull() ?: return@withContext null
        val px = IntArray(32 * 32)
        bmp.getPixels(px, 0, 32, 0, 0, 32, 32)
        fromPixels(px)
    }

    private fun fromPixels(px: IntArray): Tint {
        val weight = FloatArray(BINS); val sat = FloatArray(BINS)
        val hsv = FloatArray(3)
        for (p in px) {
            android.graphics.Color.colorToHSV(p, hsv)
            val w = hsv[1] * hsv[2]
            val b = (hsv[0] / 360f * BINS).toInt().coerceIn(0, BINS - 1)
            weight[b] += w; sat[b] += w * hsv[1]
        }
        val main = weight.indices.maxBy { weight[it] }
        if (weight.sum() < px.size * 0.04f) return Default          // affiche en noir et blanc
        // teinte claire : la deuxième couleur de l'affiche si elle compte, sinon la principale
        val second = weight.indices.filter { gap(it, main) >= 3 }.maxByOrNull { weight[it] }
            ?.takeIf { weight[it] > weight[main] * 0.22f } ?: main
        val s = (sat[main] / weight[main]).coerceIn(0.25f, 0.72f)
        return Tint(hsv(main, s * 0.85f, 0.10f), hsv(main, s, 0.34f), hsv(second, 0.42f, 1f))
    }

    private const val BINS = 24
    private fun gap(a: Int, b: Int) = kotlin.math.abs(a - b).let { minOf(it, BINS - it) }
    private fun hsv(bin: Int, s: Float, v: Float) =
        Color(android.graphics.Color.HSVToColor(floatArrayOf((bin + 0.5f) * 360f / BINS, s, v)))
}

/** Couleurs animées, à lire seulement au moment du dessin (rien n'est recomposé pendant le fondu). */
class AmbientState(val bg: State<Color>, val mid: State<Color>)

@Composable
fun rememberAmbient(): AmbientState {
    // la couleur est suivie hors de la composition : lue ici, chaque changement d'affiche recomposait toute la page
    val bg = remember { Animatable(Ambient.tint.bg) }
    val mid = remember { Animatable(Ambient.tint.mid) }
    LaunchedEffect(Unit) {
        snapshotFlow { Ambient.tint }.collectLatest { t ->
            coroutineScope {
                launch { bg.animateTo(t.bg, tween(700)) }
                launch { mid.animateTo(t.mid, tween(700)) }
            }
        }
    }
    return remember { AmbientState(bg.asState(), mid.asState()) }
}

/** Fond d'écran : couleur sombre de l'affiche et halo en haut. */
@Composable
fun Modifier.ambientBackground(haloX: Float = 0.75f, halo: Boolean = true): Modifier {
    val a = rememberAmbient()
    return drawBehind {
        drawRect(a.bg.value)
        if (halo) drawRect(Brush.radialGradient(listOf(a.mid.value, Color.Transparent), Offset(size.width * haloX, 0f), maxOf(size.width, size.height) * 0.75f))
    }
}
