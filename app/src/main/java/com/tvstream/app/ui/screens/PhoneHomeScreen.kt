package com.tvstream.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tvstream.app.data.Detail
import com.tvstream.app.data.HomeData
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Repository
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.LocalDims
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.ArasakaWordmark
import com.tvstream.app.ui.components.Avatar
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.theme.TvColors

/** Accueil téléphone : en-tête (logo + avatar), bandeau « À la une » vertical, puis les rangées. */
@Composable
internal fun PhoneHomeContent(entry: Entry, home: HomeData) {
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    LazyColumn(
        Modifier.fillMaxSize(), state = rememberLazyListState(),
        contentPadding = PaddingValues(bottom = 32.dp + LocalDims.current.bottomInset),
    ) {
        item(key = "phero") {
            PhoneHero(home) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArasakaWordmark(Modifier.width(170.dp).height(30.dp))
                Spacer(Modifier.weight(1f))
                Profiles.current?.let { p ->
                    Avatar(p.avatar, 38.dp, Modifier.clip(CircleShape).clickable { nav.resetTo(Screen.Profiles) })
                }
            }
            // raccourcis (sur TV ils sont dans le menu de gauche)
            val shortcuts = buildList {
                home.films?.let { add("🎬 Films" to { nav.push(Screen.Browse("Films", it.url)) }) }
                home.series?.let { add("📺 Séries" to { nav.push(Screen.Browse("Séries", it.url)) }) }
                if (home.genres.isNotEmpty()) add("🎭 Genres" to { nav.push(Screen.Genres(home.genres)) })
                home.extraLinks.take(3).forEach { l -> add(l.title to { nav.push(Screen.Browse(l.title, l.url)) }) }
            }
            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            ) {
                items(shortcuts.size) { i ->
                    val (label, action) = shortcuts[i]
                    Chip(label, action, padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            }
        }
        item(key = "resume") { ResumeRow(entry) }
        itemsIndexed(home.sections, key = { i, s -> "psec$i|${s.title}" }) { si, section ->
            SectionRow(entry, si, section)
        }
    }
}

/** Bandeau vertical : affiche en grand, défile seul toutes les 7 s, balayage gauche/droite au doigt. */
@Composable
private fun PhoneHero(home: HomeData, top: @Composable () -> Unit) {
    val nav = LocalNav.current
    val items = remember(home) {
        home.sections.firstOrNull { s -> s.items.count { it.poster != null } >= 3 }?.items?.filter { it.poster != null }?.take(8) ?: emptyList()
    }
    if (items.isEmpty()) return
    var idx by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }   // relance le minuteur après un balayage
    LaunchedEffect(items, tick) {
        while (true) {
            // un film est en cours : le bandeau ne travaille plus derrière
            if (com.tvstream.app.player.PlayerActivity.current?.get() != null) { kotlinx.coroutines.delay(3_000); continue }
            kotlinx.coroutines.delay(4_000)
            runCatching { Repository.detail(items[(idx + 1) % items.size].url) }   // titre suivant prêt d'avance
            kotlinx.coroutines.delay(3_000); idx = (idx + 1) % items.size
        }
    }
    val item = com.tvstream.app.ui.components.rememberReadyItem(items, idx)
    val detail by produceState<Detail?>(null, item.url) { value = runCatching { Repository.detail(item.url) }.getOrNull() }

    Box(
        Modifier.fillMaxWidth().pointerInput(items) {
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = {
                    if (total < -80) { idx = (idx + 1) % items.size; tick++ }
                    else if (total > 80) { idx = (idx - 1 + items.size) % items.size; tick++ }
                },
            ) { _, dx -> total += dx }
        }
    ) {
        // fond : affiche floutée derrière tout le haut (logo, raccourcis, bandeau), fondue en douceur vers le bas
        // (le masque est autour du fondu et chaque fond est opaque : rien ne saute quand l'ancien est retiré)
        com.tvstream.app.ui.components.OverFade(item, Modifier.matchParentSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // masque progressif (courbe douce, pas une coupure linéaire)
                        drawRect(
                            Brush.verticalGradient(
                                0f to Color.Black, 0.45f to Color.Black, 0.62f to Color.Black.copy(alpha = 0.82f),
                                0.75f to Color.Black.copy(alpha = 0.55f), 0.86f to Color.Black.copy(alpha = 0.26f),
                                0.94f to Color.Black.copy(alpha = 0.08f), 1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }, 600, "phoneHeroBg") { it ->
            Box(Modifier.fillMaxSize().background(TvColors.Bg)) {
                // image de fond TMDB (légèrement floutée derrière l'affiche) ; sinon l'affiche très floutée
                val bg = com.tvstream.app.ui.components.rememberTmdbInfo(it.url)?.backdrop
                if (bg != null) AsyncImage(bg, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(6.dp, BlurredEdgeTreatment.Unbounded).alpha(0.6f))
                else AsyncImage(com.tvstream.app.ui.components.rememberPoster(it), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(40.dp, BlurredEdgeTreatment.Unbounded).alpha(0.6f))
                // haut assombri pour la lisibilité du logo
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to TvColors.Bg.copy(alpha = 0.55f), 0.25f to Color.Transparent)))
            }
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            top()
            Column(Modifier.fillMaxWidth().padding(top = 10.dp, start = 16.dp, end = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(greeting(), style = MaterialTheme.typography.titleMedium, color = TvColors.TextDim)
            // affiche, titre et infos changent ensemble (sinon le titre suivant apparaît sur l'ancienne affiche)
            // pleine largeur + centré : pendant le fondu, l'ancienne et la nouvelle affiche sont superposées
            // (sinon la boîte du fondu prend la largeur du plus long titre et aligne à gauche → décalage puis saut)
            com.tvstream.app.ui.components.OverFade(item, Modifier.fillMaxWidth(), 450, "phoneHeroPoster") { it ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    AsyncImage(com.tvstream.app.ui.components.rememberPoster(it), it.title, contentScale = ContentScale.Crop,
                        modifier = Modifier.padding(top = 10.dp).width(200.dp).height(300.dp)
                            .shadow(28.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
                            .background(TvColors.Surface)
                            .clickable { nav.push(Screen.Detail(it.url, it.title, it.poster)) })
                }
            }
            // texte : remplacé d'un coup (deux titres superposés seraient illisibles)
            Text(item.title, style = MaterialTheme.typography.headlineSmall, color = TvColors.Text, maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            val meta = listOfNotNull(detail?.year, detail?.duration, detail?.genres?.take(2)?.joinToString(" / ")?.ifEmpty { null }).joinToString("  •  ")
            Text(meta, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip("▶  Voir", { nav.push(Screen.Detail(item.url, item.title, item.poster)) })
                val listed = Profiles.inList(item.url)
                Chip(if (listed) "✓ Ma liste" else "+ Ma liste", { Profiles.toggleList(item.url, item.title, item.poster) }, selected = listed)
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.indices.forEach { i ->
                    Box(Modifier.height(5.dp).width(if (i == idx % items.size) 18.dp else 5.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (i == idx % items.size) TvColors.Accent else TvColors.TextDim.copy(alpha = 0.5f)))
                }
            }
            }
        }
    }
}
