package com.tvstream.app.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Page affichée derrière la barre, gardée pour être vue à travers le verre. */
class Backdrop(val layer: GraphicsLayer) { var origin by mutableStateOf(Offset.Zero) }

@Composable
fun rememberBackdrop(): Backdrop { val l = rememberGraphicsLayer(); return remember(l) { Backdrop(l) } }

fun Modifier.recordBackdrop(b: Backdrop) = onGloballyPositioned { b.origin = it.positionInRoot() }.drawWithContent {
    b.layer.record { drawRect(TvColors.Bg); this@drawWithContent.drawContent() }
    drawLayer(b.layer)
}

private const val SHAPE = """
float sd(float2 p, float2 b, float r) { float2 q = abs(p) - b + r; return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r; }
float2 nrm(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    float2 g = (q.x > 0.0 && q.y > 0.0) ? normalize(q) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    return g * float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
}
// courbure du verre : nulle au milieu, forte tout au bord
float bend(float d, float band) { float t = clamp(1.0 + d / band, 0.0, 1.0); return 1.0 - sqrt(max(0.0, 1.0 - t * t)); }
"""

/** Corps de la barre : flou léger, bords qui dévient l'image, teinte sombre et liseré de lumière. */
private const val BAR = "uniform shader content; uniform float2 c; uniform float2 b; uniform float px;" + SHAPE + """
half4 main(float2 xy) {
    float2 p = xy - c; float d = sd(p, b, b.y);
    float a = 1.0 - smoothstep(-0.7, 0.7, d);
    if (a <= 0.0) return half4(0.0);
    float2 n = nrm(p, b, b.y);
    float k = bend(d, 20.0 * px);
    float3 col = content.eval(xy - n * k * 26.0 * px).rgb;
    col = mix(col * 0.72, float3(0.24, 0.24, 0.255), 0.56);
    float edge = smoothstep(-1.6 * px, -0.2 * px, d);
    col += edge * (0.10 + 0.26 * abs(dot(n, normalize(float2(0.45, 0.9)))));
    col += 0.05 * k;
    return half4(half3(clamp(col, 0.0, 1.0)), 1.0) * a;
}
"""

/** Loupe : posée (press = 0) c'est une pastille sombre ; sous le doigt elle devient une goutte de verre transparente. */
private const val LENS = "uniform shader content; uniform float2 c; uniform float2 b; uniform float px; uniform float press;" + SHAPE + """
half4 main(float2 xy) {
    float2 p = xy - c; float r = min(b.x, b.y); float d = sd(p, b, r);
    float a = 1.0 - smoothstep(-0.7, 0.7, d);
    if (a <= 0.0) return half4(0.0);
    float2 n = nrm(p, b, r);
    float k = bend(d, 15.0 * px) * press;
    float2 s = c + p / (1.0 + 0.13 * press);
    float2 o = n * k * 22.0 * px;
    float3 col = float3(content.eval(s - o * 0.80).r, content.eval(s - o).g, content.eval(s - o * 1.25).b);
    col += press * 0.07;
    float edge = smoothstep(-1.7 * px, -0.5 * px, d);
    col += edge * press * (0.32 + 0.5 * abs(dot(n, normalize(float2(0.5, 0.85)))));
    return half4(half3(clamp(col, 0.0, 1.0)), 1.0) * a;
}
"""

@RequiresApi(33)
private class GlassShaders {
    private val bar = RuntimeShader(BAR)
    private val lens = RuntimeShader(LENS)

    fun bar(c: Offset, half: Size, px: Float) = bar.run {
        setFloatUniform("c", c.x, c.y); setFloatUniform("b", half.width, half.height); setFloatUniform("px", px)
        RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(this, "content"),
            RenderEffect.createBlurEffect(3.5f * px, 3.5f * px, Shader.TileMode.CLAMP)).asComposeRenderEffect()
    }

    fun lens(c: Offset, half: Size, px: Float, press: Float) = lens.run {
        setFloatUniform("c", c.x, c.y); setFloatUniform("b", half.width, half.height); setFloatUniform("px", px); setFloatUniform("press", press)
        RenderEffect.createRuntimeShaderEffect(this, "content").asComposeRenderEffect()
    }
}

private val BAR_H = 66.dp
private val BLEED = 20.dp      // la loupe dépasse de la barre

/** Déborde de [m] tout autour sans prendre de place. */
private fun Modifier.bleed(m: Dp) = layout { measurable, c ->
    val e = m.roundToPx(); val w = c.maxWidth; val h = c.maxHeight
    val pl = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w + 2 * e, h + 2 * e))
    layout(w, h) { pl.place(-e, -e) }
}

/**
 * Barre du bas en verre liquide : on voit la page à travers. Appuyer fait gonfler une loupe sous le doigt,
 * la glisser choisit l'onglet. Avant Android 13, même barre sans déformation.
 */
@Composable
fun LiquidGlassBar(tabs: List<NavTab>, selected: Int, onSelect: (Int) -> Unit, backdrop: Backdrop?, glow: Color, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val pos = remember { Animatable(selected + 0.5f) }        // centre de la loupe, en onglets
    val press = remember { Animatable(0f) }
    var held by remember { mutableStateOf(false) }
    val sel by rememberUpdatedState(selected)
    val choose by rememberUpdatedState(onSelect)
    val glide = remember { spring<Float>(dampingRatio = 0.68f, stiffness = 420f) }
    LaunchedEffect(selected, held) { if (!held) pos.animateTo(selected + 0.5f, glide) }
    LaunchedEffect(held) {
        if (held) press.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 700f))
        else { kotlinx.coroutines.delay(130); press.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 260f)) }   // le temps d'arriver sur l'onglet
    }
    val n = tabs.size
    Box(
        modifier.fillMaxWidth().height(BAR_H).pointerInput(n) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                held = true
                fun at(x: Float) = (x / size.width * n).coerceIn(0.5f, n - 0.5f)
                var x = down.position.x
                scope.launch { pos.animateTo(at(x), glide) }
                var ok = true
                while (true) {
                    val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    if (e == null) { ok = false; break }
                    if (!e.pressed) { ok = !e.isConsumed; e.consume(); break }
                    if (e.position.x != x) {
                        x = e.position.x
                        scope.launch { pos.animateTo(at(x), spring(dampingRatio = 0.8f, stiffness = 1100f)) }
                    }
                    e.consume()
                }
                held = false
                val i = (x / size.width * n).toInt().coerceIn(0, n - 1)
                if (ok && i != sel) choose(i)
            }
        }.shadow(14.dp, RoundedCornerShape(50), ambientColor = Color.Black, spotColor = Color.Black),
    ) {}
    // dessin séparé du Box tactile : l'ombre découpe son contenu, la loupe doit pouvoir dépasser
    Box(modifier.fillMaxWidth().height(BAR_H)) {
        if (backdrop != null && android.os.Build.VERSION.SDK_INT >= 33) Glass(tabs, selected, choose, backdrop, glow, pos, press)
        else {
            Box(Modifier.fillMaxSize().background(Color(0xF0303034), RoundedCornerShape(50)).drawBehind {
                val w = size.width / n; val m = 4.dp.toPx(); val h = size.height - 2 * m
                drawRoundRect(Color.Black.copy(alpha = 0.45f), Offset((pos.value - 0.5f) * w + m, m), Size(w - 2 * m, h), CornerRadius(h / 2))
            })
            Tabs(tabs, selected, choose) { if (it == selected) glow else Color.White.copy(alpha = 0.92f) }
        }
    }
}

@RequiresApi(33)
@Composable
private fun Glass(tabs: List<NavTab>, selected: Int, onSelect: (Int) -> Unit, backdrop: Backdrop, glow: Color,
                  pos: Animatable<Float, *>, press: Animatable<Float, *>) {
    val shaders = remember { GlassShaders() }
    val body = rememberGraphicsLayer()
    val tinted = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    // onglets en couleur : jamais montrés directement, seulement à travers la loupe
    Box(Modifier.fillMaxSize().clearAndSetSemantics {}.drawWithContent { tinted.record { this@drawWithContent.drawContent() } }) { Tabs(tabs, -1, null) { glow } }
    Box(Modifier.fillMaxSize().bleed(BLEED).onGloballyPositioned { origin = it.positionInRoot() }.drawBehind {
        val e = BLEED.toPx()
        body.renderEffect = shaders.bar(center, Size(size.width / 2 - e, size.height / 2 - e), density)
        body.record { translate(backdrop.origin.x - origin.x, backdrop.origin.y - origin.y) { drawLayer(backdrop.layer) } }
        drawLayer(body)
    })
    Tabs(tabs, selected, onSelect) { Color.White.copy(alpha = 0.92f) }
    Box(Modifier.fillMaxSize().bleed(BLEED).graphicsLayer {
        val e = BLEED.toPx()
        val w = (size.width - 2 * e) / tabs.size; val h = size.height - 2 * e
        val g = press.value
        // vite = plus longue et plus plate, comme une goutte
        val fast = (abs(pos.velocity as Float) / 14f).coerceIn(0f, 1f) * g.coerceIn(0f, 1f)
        val rest = 4 * density
        val hw = (w / 2 - rest * 0.4f) + g * (w * 0.20f + 3 * density) + fast * w * 0.16f
        val hh = (h / 2 - rest) + g * (rest + 6 * density) - fast * 5 * density
        renderEffect = shaders.lens(Offset(e + pos.value * w, size.height / 2), Size(hw, hh), density, g.coerceIn(0f, 1f))
    }.drawBehind {
        // au repos la pastille reste dans la barre : inutile de redessiner la page dessous
        if (press.value > 0.001f) {
            drawRect(TvColors.Bg)
            translate(backdrop.origin.x - origin.x, backdrop.origin.y - origin.y) { drawLayer(backdrop.layer) }
        }
        drawLayer(body)
        drawRect(Color.Black.copy(alpha = 0.5f * (1f - press.value.coerceIn(0f, 1f))))      // pastille au repos, sous l'onglet en couleur
        translate(BLEED.toPx(), BLEED.toPx()) { drawLayer(tinted) }
    })
}

@Composable
private fun Tabs(tabs: List<NavTab>, selected: Int, onSelect: ((Int) -> Unit)?, color: (Int) -> Color) {
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        tabs.forEachIndexed { i, t ->
            Column(
                Modifier.weight(1f).fillMaxHeight().padding(horizontal = 7.dp).then(if (onSelect == null) Modifier else Modifier.semantics(mergeDescendants = true) {
                    role = Role.Tab; this.selected = i == selected; onClick { onSelect(i); true }
                }),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                LineIcon(t.icon, color(i), 22.dp)
                BasicText(t.label, maxLines = 1, softWrap = false, style = TextStyle(fontWeight = FontWeight.SemiBold, color = color(i), textAlign = TextAlign.Center),
                    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp, stepSize = 0.25.sp))
            }
        }
    }
}
