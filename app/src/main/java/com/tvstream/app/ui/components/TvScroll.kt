package com.tvstream.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

/** Distance à défiler, selon la position [y] et la hauteur [h] de l'élément dans une page de hauteur [page] (en pixels). */
typealias TvAim = (y: Float, h: Float, page: Float) -> Float

/** Un pas de ressort sans rebond : part doucement, accélère, s'arrête doucement. Rend le déplacement et la nouvelle vitesse. */
internal fun springStep(remaining: Float, speed: Float, dt: Float, omega: Float = 13f): Pair<Float, Float> {
    val k = (speed - omega * remaining) * dt
    val e = exp(-omega * dt)
    return (remaining + (k - remaining) * e) to ((speed - omega * k) * e)
}

/**
 * TV : défilement d'une page (ou d'une rangée, [horizontal]) à la télécommande. Celui d'Android partait d'un coup (160 px dès la 2e image), repartait
 * de zéro à chaque appui, et faisait trembler la page à cause du zoom de la carte. Ici la page suit l'élément choisi :
 * un nouvel appui prolonge le mouvement en cours.
 * [cards] : chaque carte est suivie (grilles, fiche) ; sinon, ce sont les rangées entières (accueil, animés).
 */
class TvScroll(private val state: ScrollableState, private val scope: CoroutineScope, val cards: Boolean, val aim: TvAim, private val horizontal: Boolean = false) {
    internal var page: Modifier.Node? = null
    private var target: TvAnchorNode? = null
    private var job: Job? = null

    internal val height: Float get() = page?.takeIf { it.isAttached }?.requireLayoutCoordinates()?.size?.height?.toFloat() ?: 0f

    internal fun show(node: TvAnchorNode) {
        target = node
        if (job?.isActive != true) job = scope.launch { state.scroll { follow { scrollBy(it) } } }
    }

    private suspend fun follow(scrollBy: (Float) -> Float) {
        var speed = 0f; var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            // image en retard : on ne rattrape pas le temps perdu d'un bond
            val dt = ((now - last) / 1e9f).coerceIn(0.001f, 0.034f); last = now
            val t = target?.takeIf { it.isAttached } ?: return
            val p = page?.takeIf { it.isAttached }?.requireLayoutCoordinates() ?: return
            val c = t.requireLayoutCoordinates()
            if (!c.isAttached || !p.isAttached) return
            val at = p.localPositionOf(c, Offset.Zero)
            val left = if (horizontal) t.aim(at.x, c.size.width.toFloat(), p.size.width.toFloat())
                else t.aim(at.y, c.size.height.toFloat(), p.size.height.toFloat())
            if (abs(left) < 1f && abs(speed) < 40f) return
            val (move, v) = springStep(left, speed, dt)
            speed = v
            if (abs(scrollBy(move)) < abs(move) - 0.5f) return      // bout de la page
        }
    }
}

val LocalTvScroll = compositionLocalOf<TvScroll?> { null }
/** Rangée qui contient la carte (gauche / droite), null ailleurs et sur téléphone. */
val LocalTvRow = compositionLocalOf<TvScroll?> { null }

/** Élément (ou groupe) que la page suit quand il prend le focus. */
internal class TvAnchorNode(var scroll: TvScroll, var aim: TvAim) : Modifier.Node(), FocusEventModifierNode {
    private var had = false
    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus && !had) scroll.show(this)
        had = focusState.hasFocus
    }
}

private data class TvAnchor(val scroll: TvScroll, val aim: TvAim) : ModifierNodeElement<TvAnchorNode>() {
    override fun create() = TvAnchorNode(scroll, aim)
    override fun update(node: TvAnchorNode) { node.scroll = scroll; node.aim = aim }
}

private class TvPageNode(var scroll: TvScroll) : Modifier.Node() {
    override fun onAttach() { scroll.page = this }
    override fun onDetach() { if (scroll.page === this) scroll.page = null }
}

private data class TvPage(val scroll: TvScroll) : ModifierNodeElement<TvPageNode>() {
    override fun create() = TvPageNode(scroll)
    override fun update(node: TvPageNode) { node.scroll = scroll; scroll.page = node }
}

fun Modifier.tvAnchor(scroll: TvScroll?, aim: TvAim? = null): Modifier = if (scroll == null) this else then(TvAnchor(scroll, aim ?: scroll.aim))

/** À poser sur la page qui défile, avant verticalScroll. */
fun Modifier.tvPage(scroll: TvScroll?): Modifier = if (scroll == null) this else then(TvPage(scroll))

/** Rangée ou ligne de cartes amenée au même endroit que sur les autres applis TV : aux trois dixièmes de la page. */
val AimThird: TvAim = { y, _, page -> y - page * 0.3f }

/** null sur téléphone : le défilement au doigt n'est pas concerné. */
@Composable
fun rememberTvScroll(state: ScrollableState, cards: Boolean, horizontal: Boolean = false, aim: TvAim = AimThird): TvScroll? {
    if (!com.tvstream.app.ui.LocalIsTv.current) return null
    val scope = rememberCoroutineScope()
    return remember(state) { TvScroll(state, scope, cards, aim, horizontal) }
}

/** Page dont le défilement vertical est confié à [scroll] ; les rangées à l'intérieur gardent leur défilement ([rows] ou l'habituel). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvScrollPage(scroll: TvScroll?, rows: BringIntoViewSpec? = null, content: @Composable () -> Unit) {
    if (scroll == null) return content()
    val usual = rows ?: LocalBringIntoViewSpec.current
    val spec = remember(scroll, usual) {
        object : BringIntoViewSpec {
            // même réglage lu par la page et par ses rangées : on reconnaît la page à sa hauteur
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                if (abs(containerSize - scroll.height) < 2f) 0f else usual.calculateScrollDistance(offset, size, containerSize)
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, LocalTvScroll provides scroll, content = content)
}

/** Le défilement d'Android est coupé dans la rangée : [TvScroll] s'en charge. */
@OptIn(ExperimentalFoundationApi::class)
private val Still = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/** TV : au bout de la ligne, ◀ et ▶ ne font rien. Sans ça, la sélection sautait sur une autre ligne de la page. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.keepSides(): Modifier = focusProperties {
    @Suppress("DEPRECATION")
    exit = { if (it == FocusDirection.Left || it == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default }
}.focusGroup()

/** LazyRow dont le mouvement à la télécommande est doux : la carte choisie glisse à sa place, sans départ brusque. Au doigt, une LazyRow normale. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvLazyRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: LazyListScope.() -> Unit,
) {
    val scroll = rememberTvScroll(state, cards = true, horizontal = true)
    if (scroll == null) LazyRow(modifier, state, contentPadding, horizontalArrangement = horizontalArrangement, content = content)
    else CompositionLocalProvider(LocalBringIntoViewSpec provides Still, LocalTvRow provides scroll) {
        LazyRow(modifier.tvPage(scroll).keepSides(), state, contentPadding, horizontalArrangement = horizontalArrangement, content = content)
    }
}