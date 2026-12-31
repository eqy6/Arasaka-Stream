package com.tvstream.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Tmdb
import com.tvstream.app.ui.LocalIsTv
import com.tvstream.app.ui.theme.Ambient
import com.tvstream.app.ui.theme.TvColors

/** Image large d'un titre (TMDB) ; l'affiche si elle n'existe pas ; null tant qu'on cherche. */
@Composable
fun rememberWide(item: MediaItem): String? {
    var wide by remember(item.url) { mutableStateOf(Tmdb.cachedBackdrop(item.url)) }
    val poster = rememberPoster(item)
    LaunchedEffect(item.url) { if (wide == null) wide = Tmdb.backdrop(item).orEmpty() }
    return wide?.ifEmpty { poster }
}

/** Même affiche TMDB, en plus grand (grandes tuiles). */
fun largePoster(url: String?): String? = url?.replace("/t/p/w342/", "/t/p/w780/")

/** Tuile de la mosaïque : image large avec titre, ou affiche entière (le titre est déjà dessus). */
@Composable
fun ArtTile(
    item: MediaItem,
    wide: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    corner: Dp = 14.dp,
    follow: Boolean = true,
    badges: Boolean = true,
    requestInitialFocus: Boolean = false,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    onFocused: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val image = if (wide) rememberWide(item) else rememberPoster(item).let { if (large) largePoster(it) else it }
    TvFocusable(onClick, if (follow) modifier.trailerPreview(item) else modifier, RoundedCornerShape(corner), focusedScale = if (large) 1.02f else 1.04f,
        focusRequester = focusRequester, requestInitialFocus = requestInitialFocus, onFocused = { onFocused(); if (follow) Ambient.follow(ctx, image) }) {
        AsyncImage(image, item.title, contentScale = ContentScale.Crop, alignment = if (wide) Alignment.Center else Alignment.TopCenter,
            modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.06f)))
        if (wide) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))))
            Text(item.title, color = TvColors.Text, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.BottomStart).padding(if (large) 18.dp else 11.dp))
        }
        if (badges) Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { item.badges.take(2).forEach { Badge(it) } }
        @Suppress("UNUSED_VARIABLE") val v = Profiles.version
        if (Profiles.isFilmSeen(item.url)) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { SeenBadge() }
    }
}

/** Titres par bloc de mosaïque. */
fun mosaicSize(big: Boolean) = if (big) 4 else 3

/**
 * Un bloc de mosaïque. TV et tablette à l'horizontale : grande image, affiche, deux images empilées (sens inversé un bloc sur deux).
 * Téléphone : image large puis deux affiches.
 */
@Composable
fun MosaicBlock(
    items: List<MediaItem>,
    flip: Boolean,
    width: Dp,
    keyOf: (MediaItem) -> String,
    focusKey: String?,
    onFocus: (String) -> Unit,
    onOpen: (MediaItem) -> Unit,
    entry: @Composable (key: String, leftmost: Boolean) -> androidx.compose.ui.focus.FocusRequester? = { _, _ -> null },
) {
    val leftmost = if (flip) items.getOrNull(1) ?: items[0] else items[0]
    @Composable
    fun tile(it: MediaItem, wide: Boolean, m: Modifier, large: Boolean = false) = ArtTile(
        it, wide, { onOpen(it) }, m, large, requestInitialFocus = focusKey == keyOf(it), focusRequester = entry(keyOf(it), it == leftmost), onFocused = { onFocus(keyOf(it)) })
    if (LocalIsTv.current || com.tvstream.app.ui.LocalWide.current) {
        val big: @Composable () -> Unit = { tile(items[0], true, Modifier.width(400.dp).fillMaxSize(), true) }
        Row(Modifier.height(280.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!flip) big()
            items.getOrNull(1)?.let { tile(it, false, Modifier.width(187.dp).height(280.dp)) }
            if (items.size > 2) Column(Modifier.width(246.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items.drop(2).forEach { tile(it, true, Modifier.fillMaxWidth().weight(1f)) }
            }
            if (flip) big()
        }
    } else Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tile(items[0], true, Modifier.fillMaxWidth().height(width * 0.5f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val w = (width - 12.dp) / 2
            items.drop(1).forEach { tile(it, false, Modifier.width(w).height(w * 1.4f)) }
        }
    }
}
