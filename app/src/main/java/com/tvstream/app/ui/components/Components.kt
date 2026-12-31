package com.tvstream.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.tvstream.app.data.MediaItem
import com.tvstream.app.ui.theme.TvColors

/**
 * Élément focalisable à la télécommande : zoom + bordure blanche + halo.
 * `clickable` gère DPAD_CENTER / ENTER nativement.
 */
@Composable
fun TvFocusable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    focusedScale: Float = 1.08f,
    focusRequester: FocusRequester? = null,
    requestInitialFocus: Boolean = false,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) focusedScale else 1f, label = "focusScale")
    val fr = focusRequester ?: remember { FocusRequester() }
    // seulement à l'apparition de l'élément : sinon, dès que l'écran se redessinait, il reprenait le focus tout seul
    val initial = remember { requestInitialFocus }
    if (initial) LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    Box(
        modifier
            // avant le zoom : la page ne bouge pas quand la carte grossit
            .tvAnchor(LocalTvScroll.current?.takeIf { it.cards })
            .tvAnchor(LocalTvRow.current)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            // TV : ombre noire presque invisible sur fond sombre, mais coûteuse à dessiner
            .then(if (focused && !com.tvstream.app.BuildConfig.IS_TV) Modifier.shadow(16.dp, shape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
            .clip(shape)
            .border(if (focused) 3.dp else 0.dp, if (focused) com.tvstream.app.ui.theme.Ambient.tint.accent else Color.Transparent, shape)
            .focusRequester(fr)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .then(if (onLongClick != null) Modifier.onLongOk(onLongClick) else Modifier)
            .then(
                if (onLongClick != null) Modifier.combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = onLongClick, onClick = onClick)
                else Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            )
    ) { content(focused) }
}

private fun isOk(e: KeyEvent) = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter

/** Télécommande : OK maintenu. Le relâchement qui suit n'est pas pris pour un appui simple. */
@Composable
private fun Modifier.onLongOk(action: () -> Unit): Modifier {
    var held by remember { mutableStateOf(false) }
    return onPreviewKeyEvent { e ->
        if (!isOk(e)) return@onPreviewKeyEvent false
        when {
            e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { held = false; false }
            e.type == KeyEventType.KeyDown -> { if (!held) { held = true; action() }; true }
            else -> held.also { held = false }
        }
    }
}

/** Question oui / non. Sur TV, OK encore maintenu à l'ouverture est ignoré : il faut un nouvel appui. */
@Composable
fun ConfirmDialog(title: String, message: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        var ready by remember { mutableStateOf(false) }
        Column(
            Modifier.clip(RoundedCornerShape(22.dp)).background(TvColors.Surface).padding(26.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) ready = true
                    isOk(e) && !ready
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = TvColors.Text, textAlign = TextAlign.Center)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Chip(confirm, onConfirm, requestInitialFocus = true)
                Chip("Annuler", onDismiss)
            }
        }
    }
}

@Composable
fun Badge(text: String) {
    val bg = when (text.uppercase()) {
        "VF", "FRENCH", "VFF", "VFQ" -> TvColors.Vf
        "VOSTFR", "VOST" -> TvColors.Vostfr
        else -> Color(0xB3000000)
    }
    Text(
        text, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(bg).padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

val CARD_W = 150.dp
val CARD_H = 225.dp

@Composable
fun PosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = com.tvstream.app.ui.LocalDims.current.cardW,
    focusRequester: FocusRequester? = null,
    requestInitialFocus: Boolean = false,
    titleLines: Int = 2,
    onFocused: () -> Unit = {},
) {
    if (item.isTextOnly) {
        TextTile(item, onClick, modifier, focusRequester, requestInitialFocus, onFocused)
        return
    }
    val poster = rememberPoster(item)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // TV : même hauteur pour un titre sur une ou deux lignes, sinon les rangées du dessous bougeaient en allant à gauche ou à droite
    val tall = if (com.tvstream.app.ui.LocalIsTv.current) with(androidx.compose.ui.platform.LocalDensity.current) {
        Modifier.heightIn(min = width * 1.5f + 8.dp + 17.sp.toDp() * (titleLines + if (item.subtitle != null) 1 else 0)) } else Modifier
    Column(modifier.width(width).then(tall)) {
        TvFocusable(onClick, Modifier.trailerPreview(item).width(width).height(width * 1.5f), focusRequester = focusRequester,
            requestInitialFocus = requestInitialFocus, onFocused = { onFocused(); com.tvstream.app.ui.theme.Ambient.follow(ctx, poster) }) {
            AsyncImage(poster, item.title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(TvColors.SurfaceHi))
            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                item.badges.take(3).forEach { Badge(it) }
            }
            @Suppress("UNUSED_VARIABLE") val v = com.tvstream.app.data.Profiles.version
            if (com.tvstream.app.data.Profiles.isFilmSeen(item.url)) {
                Box(Modifier.fillMaxSize().padding(6.dp), contentAlignment = Alignment.BottomEnd) { SeenBadge() }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            maxLines = titleLines, overflow = TextOverflow.Ellipsis, color = TvColors.Text)
        item.subtitle?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Affiche d'un titre : celle de TMDB (nette) dès qu'elle est connue. Tant que TMDB n'a pas répondu
 * la première fois, cadre vide plutôt que l'image du site (sinon elle s'affichait puis changeait).
 */
@Composable
fun rememberPoster(item: MediaItem): String? {
    val known = remember(item.url) { com.tvstream.app.data.Tmdb.cachedPosterState(item.url) }
    var p by remember(item.url) { mutableStateOf(if (known == null) null else known.ifEmpty { item.poster }) }
    if (p.isNullOrEmpty()) LaunchedEffect(item.url) {
        // ni TMDB ni affiche enregistrée : celle de la fiche du site
        p = (if (known == null) com.tvstream.app.data.Tmdb.poster(item) else null) ?: item.poster?.ifEmpty { null }
            ?: if (item.url.startsWith("http")) com.tvstream.app.data.Repository.poster(item.url) else null
    }
    return p
}

/**
 * Fondu où le nouveau contenu apparaît PAR-DESSUS l'ancien, qui reste affiché jusqu'au bout.
 * (Crossfade efface les deux en même temps : à mi-chemin l'image s'assombrit, ce qui faisait clignoter.)
 */
@Composable
fun <T> OverFade(target: T, modifier: Modifier = Modifier, ms: Int = 450, label: String, content: @Composable (T) -> Unit) {
    val order = remember { intArrayOf(0) }
    androidx.compose.animation.AnimatedContent(target, modifier, transitionSpec = {
        androidx.compose.animation.ContentTransform(
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(ms)),
            androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished,
            targetContentZIndex = (++order[0]).toFloat(), sizeTransform = null)
    }, contentAlignment = Alignment.TopCenter, label = label) { content(it) }
}

/**
 * Titre affiché par un bandeau : il ne change que lorsque ses images sont prêtes (1,5 s au plus),
 * et celles du titre suivant sont préparées d'avance.
 */
@Composable
fun rememberReadyItem(items: List<MediaItem>, idx: Int): MediaItem {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var shown by remember(items) { mutableStateOf(items[idx % items.size]) }
    suspend fun prepare(it: MediaItem) {
        val info = runCatching { com.tvstream.app.data.Tmdb.forDetail(com.tvstream.app.data.Repository.detail(it.url)) }.getOrNull()
        val poster = com.tvstream.app.data.Tmdb.poster(it) ?: it.poster
        listOfNotNull(poster, info?.backdrop).forEach { u ->
            coil.Coil.imageLoader(ctx).execute(coil.request.ImageRequest.Builder(ctx).data(u).build())
        }
    }
    LaunchedEffect(items, idx) {
        val it = items[idx % items.size]
        if (it != shown) kotlinx.coroutines.withTimeoutOrNull(1500) { prepare(it) }
        shown = it
    }
    // seulement le suivant : préparer tout le bandeau d'un coup faisait ramer l'accueil à l'ouverture
    LaunchedEffect(items, idx) {
        kotlinx.coroutines.delay(2500)
        runCatching { prepare(items[(idx + 1) % items.size]) }
    }
    return shown
}

/** Infos TMDB d'un titre du site (fiche en cache), null tant qu'elles ne sont pas là. */
@Composable
fun rememberTmdbInfo(url: String): com.tvstream.app.data.Tmdb.Info? {
    val info by androidx.compose.runtime.produceState(com.tvstream.app.data.Tmdb.knownInfo(url), url) {
        value = com.tvstream.app.data.Tmdb.knownInfo(url) ?: runCatching { com.tvstream.app.data.Tmdb.forDetail(com.tvstream.app.data.Repository.detail(url)) }.getOrNull()
    }
    return info
}

@Composable
fun SeenBadge() = Text(
    "✓ Vu", color = Color.White, style = MaterialTheme.typography.labelSmall,
    modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFF16A34A)).padding(horizontal = 6.dp, vertical = 2.dp)
)

/** Tuile des listes texte ("Derniers épisodes ajoutés" / "Saison complète") avec affiche chargée à la demande. */
@Composable
fun TextTile(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    requestInitialFocus: Boolean = false,
    onFocused: () -> Unit = {},
) {
    var poster by remember(item.url) { mutableStateOf<String?>(null) }
    LaunchedEffect(item.url) { poster = com.tvstream.app.data.Repository.poster(item.url) }
    TvFocusable(onClick, modifier.width(com.tvstream.app.ui.LocalDims.current.tileW).height(120.dp), focusedScale = 1.05f, focusRequester = focusRequester,
        requestInitialFocus = requestInitialFocus, onFocused = onFocused) { focused ->
        Row(Modifier.fillMaxSize().background(if (focused) TvColors.SurfaceHi else TvColors.Surface)) {
            AsyncImage(poster, item.title, contentScale = ContentScale.Crop,
                modifier = Modifier.width(80.dp).fillMaxHeight().background(TvColors.Bg))
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, color = TvColors.Text)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { item.badges.forEach { Badge(it) } }
            }
        }
    }
}

/** Carte « Reprendre » : affiche + barre de progression. Retirer : ✕ au doigt, OK maintenu à la télécommande. */
@Composable
fun ResumeCard(
    item: MediaItem,
    progress: Float,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    focusRequester: FocusRequester? = null,
    requestInitialFocus: Boolean = false,
    onFocused: () -> Unit = {},
) {
    val cw = if (com.tvstream.app.ui.LocalIsTv.current) 208.dp else 248.dp
    val image = rememberWide(item)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.width(cw)) {
        TvFocusable(onClick, Modifier.width(cw).height(cw * 0.5625f), RoundedCornerShape(14.dp), 1.05f, focusRequester = focusRequester,
            requestInitialFocus = requestInitialFocus, onFocused = { onFocused(); com.tvstream.app.ui.theme.Ambient.follow(ctx, image) }, onLongClick = onRemove) {
            AsyncImage(image, item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(TvColors.SurfaceHi))
            // zone de 44 dp, facile à toucher, autour d'une petite croix
            if (!com.tvstream.app.ui.LocalIsTv.current) Box(Modifier.align(Alignment.TopEnd).size(44.dp).clickable(onClickLabel = "Retirer de Reprendre", onClick = onRemove),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(26.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xB3000000)), contentAlignment = Alignment.Center) {
                    Text("✕", style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
                Box(Modifier.fillMaxWidth().height(6.dp).background(Color(0x88000000)))
                Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(6.dp).background(com.tvstream.app.ui.theme.Ambient.tint.accent))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, color = TvColors.Text)
        item.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

private val SPACES = Regex("""[\s ]+""")

/** Bouton / puce texte focalisable. */
@Composable
fun Chip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    dot: Boolean = false,
    focusRequester: FocusRequester? = null,
    requestInitialFocus: Boolean = false,
    onFocused: () -> Unit = {},
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    avatar: Int? = null,
    fill: Boolean = false,
) {
    TvFocusable(onClick, modifier, shape = RoundedCornerShape(22.dp), focusedScale = 1.1f,
        focusRequester = focusRequester, requestInitialFocus = requestInitialFocus, onFocused = onFocused) { focused ->
        Row(
            Modifier
                .background(
                    when {
                        focused -> TvColors.Ivory
                        selected -> com.tvstream.app.ui.theme.Ambient.tint.accent
                        else -> Color.White.copy(alpha = 0.14f)
                    }
                )
                .then(if (fill) Modifier.fillMaxWidth() else Modifier)
                .padding(padding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (fill) Arrangement.Center else Arrangement.Start,
        ) {
            if (avatar != null) {
                Avatar(avatar, 24.dp, Modifier.clip(RoundedCornerShape(6.dp)))
                Spacer(Modifier.width(10.dp))
            }
            if (dot) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(if (selected) TvColors.Ink else com.tvstream.app.ui.theme.Ambient.tint.accent))
                Spacer(Modifier.width(8.dp))
            }
            // espaces / retours à la ligne du site (sinon le texte « remplit » le bouton et n'est plus centré)
            val clean = remember(text) { text.replace(SPACES, " ").trim() }
            Text(
                clean, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = if (fill) TextAlign.Center else null,
                color = if (focused || selected) TvColors.Ink else TvColors.Text
            )
        }
    }
}

@Composable
fun Loading() = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    CircularProgressIndicator(color = com.tvstream.app.ui.theme.Ambient.tint.accent)
}

@Composable
fun ErrorView(message: String, actions: List<Pair<String, () -> Unit>>, title: String = "Oups") {
    Column(
        Modifier.fillMaxSize().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, style = MaterialTheme.typography.headlineLarge, color = TvColors.Text)
        Spacer(Modifier.height(12.dp))
        Text(message, style = MaterialTheme.typography.bodyLarge, color = TvColors.TextDim, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(0.7f))
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            actions.forEachIndexed { i, (label, action) -> Chip(label, action, requestInitialFocus = i == 0) }
        }
    }
}
