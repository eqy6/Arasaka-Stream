package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import com.tvstream.app.ui.components.Avatar
import com.tvstream.app.ui.components.TvFocusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.HomeData
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Profiles
import com.tvstream.app.ui.components.ResumeCard
import com.tvstream.app.ui.fmtTime
import com.tvstream.app.ui.resumeProgress
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Repository
import com.tvstream.app.data.Section
import com.tvstream.app.player.PlayerActivity
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.Load
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.components.ErrorView
import com.tvstream.app.ui.components.Loading
import com.tvstream.app.ui.components.PosterCard
import com.tvstream.app.ui.rememberLoad
import com.tvstream.app.ui.theme.TvColors

@Composable
fun HomeScreen(entry: Entry) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val (state, retry) = rememberLoad(entry, "home|${Prefs.baseUrl}|${Prefs.version}") { Repository.home() }

    when (state) {
        Load.Loading -> Loading()
        is Load.Error -> ErrorView(
            state.message,
            listOf(
                "Réessayer" to retry,
                "Paramètres" to { nav.push(Screen.Settings) },
                "Ouvrir en mode web" to {
                    if (Prefs.baseUrl.isNotEmpty()) PlayerActivity.start(ctx, Prefs.baseUrl, null, PlayerActivity.MODE_WEB)
                },
            )
        )
        is Load.Ok -> HomeContent(entry, state.data)
    }
}

private data class RailItem(val key: String, val label: String, val icon: String?, val avatar: Int? = null, val action: () -> Unit)

@Composable
private fun HomeContent(entry: Entry, home: HomeData) {
    if (!com.tvstream.app.ui.LocalIsTv.current) { PhoneHomeContent(entry, home); return }
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val listState = rememberLazyListState()
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val profile = Profiles.current

    val heroScope = rememberCoroutineScope()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState, contentPadding = PaddingValues(bottom = 48.dp)
        ) {
            item(key = "hero") {
                Hero(entry, home) {
                    // après le défilement automatique du focus (qui s'arrête au bouton), remonter tout en haut
                    heroScope.launch {
                        kotlinx.coroutines.delay(180)
                        listState.animateScrollToItem(0)
                    }
                }
            }
            item(key = "resume") { ResumeRow(entry) }
            itemsIndexed(home.sections, key = { i, s -> "sec$i|${s.title}" }) { si, section ->
                SectionRow(entry, si, section)
            }
            // raccourcis qui étaient dans l'ancien menu latéral
            item(key = "more") {
                val ctx2 = LocalContext.current
                Column(Modifier.padding(top = 18.dp)) {
                    Text("Raccourcis", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = TvColors.Text,
                        modifier = Modifier.padding(horizontal = 40.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 40.dp, vertical = 20.dp)) {
                        itemsIndexed(home.extraLinks.take(6), key = { _, l -> "x|" + l.url }) { _, l ->
                            Chip(l.title, { nav.push(Screen.Browse(l.title, l.url)) }, onFocused = { entry.focusKey = "x|" + l.url; Repository.prefetchPage(l.url) },
                                requestInitialFocus = entry.focusKey == "x|" + l.url)
                        }
                        item(key = "web") {
                            Chip("🌐  Site en mode web", { PlayerActivity.start(ctx2, Prefs.baseUrl, null, PlayerActivity.MODE_WEB) },
                                onFocused = { entry.focusKey = "x|web" }, requestInitialFocus = entry.focusKey == "x|web")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bandeau « À la une » : défile tout seul parmi les titres du carrousel (fondu toutes les 9 s). Affiche entière à droite + fond flouté, infos de la fiche.
 */
@Composable
private fun Hero(entry: Entry, home: HomeData, onTop: () -> Unit = {}) {
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val items = remember(home) {
        home.sections.firstOrNull { s -> s.items.count { it.poster != null } >= 3 }?.items?.filter { it.poster != null }?.take(8)
            ?: emptyList()
    }
    if (items.isEmpty()) return
    var idx by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    // défile en continu (les boutons agissent toujours sur le titre affiché)
    LaunchedEffect(items) {
        while (true) {
            // un film est en cours : le bandeau ne travaille plus derrière
            if (com.tvstream.app.player.PlayerActivity.current?.get() != null) { kotlinx.coroutines.delay(3_000); continue }
            // fiche du titre suivant préparée pendant l'affichage du titre courant → infos tout de suite
            kotlinx.coroutines.delay(5_000)
            runCatching { Repository.detail(items[(idx + 1) % items.size].url) }
            kotlinx.coroutines.delay(4_000)
            idx = (idx + 1) % items.size
        }
    }
    val item = com.tvstream.app.ui.components.rememberReadyItem(items, idx)
    // infos (année, durée, genres, synopsis) depuis la fiche, en cache
    val detail by androidx.compose.runtime.produceState<com.tvstream.app.data.Detail?>(null, item.url) {
        value = runCatching { Repository.detail(item.url) }.getOrNull()
    }
    val hasResume = Profiles.progressList().isNotEmpty()

    val top = com.tvstream.app.ui.LocalTopInset.current
    Box(Modifier.fillMaxWidth().height(top + 330.dp).onFocusChanged {
        focused = it.hasFocus
        if (it.hasFocus) onTop()          // bandeau entièrement visible quand on est dessus
    }) {
        // fond (style PS4) : affiche floutée sur toute la largeur, assombrie à gauche et en bas
        com.tvstream.app.ui.components.OverFade(item, Modifier.fillMaxSize(), 800, "heroBg") { it ->
            Box(Modifier.fillMaxSize().background(TvColors.Bg)) {
                // image de fond TMDB nette ; sinon affiche floutée
                val bg = com.tvstream.app.ui.components.rememberTmdbInfo(it.url)?.backdrop
                if (bg != null) AsyncImage(bg, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.7f))
                else AsyncImage(com.tvstream.app.ui.components.rememberPoster(it), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(40.dp).alpha(0.62f))
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to TvColors.Bg.copy(alpha = 0.92f), 0.68f to Color.Transparent)))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Transparent, 1f to TvColors.Bg)))
            }
        }
        Row(Modifier.fillMaxSize().padding(start = 40.dp, top = top + 10.dp, end = 40.dp)) {
            // affiche entière à gauche
            com.tvstream.app.ui.components.OverFade(item, Modifier, 550, "heroPoster") { it ->
                AsyncImage(com.tvstream.app.ui.components.rememberPoster(it), it.title, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(150.dp).height(225.dp).shadow(22.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
                        .background(TvColors.SurfaceHi))
            }
            Spacer(Modifier.width(30.dp))
            Column(Modifier.weight(1f)) {
                Text("À LA UNE", style = MaterialTheme.typography.labelSmall, color = TvColors.Accent, modifier = Modifier.padding(top = 4.dp))
                androidx.compose.animation.Crossfade(item to detail, animationSpec = androidx.compose.animation.core.tween(600), label = "heroText") { (it, d) ->
                    Column {
                        Text(it.title, style = MaterialTheme.typography.headlineLarge.copy(fontSize = androidx.compose.ui.unit.TextUnit(32f, androidx.compose.ui.unit.TextUnitType.Sp)),
                            fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp))
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            it.badges.take(3).forEach { b -> com.tvstream.app.ui.components.Badge(b) }
                            val meta = listOfNotNull(d?.year, d?.duration, d?.genres?.take(3)?.joinToString(" · ")?.ifEmpty { null }).joinToString("  ·  ")
                            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyLarge, color = TvColors.TextDim, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = if (it.badges.isEmpty()) 0.dp else 6.dp))
                        }
                        Text(d?.synopsis ?: it.subtitle.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = TvColors.Text.copy(alpha = 0.85f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp).fillMaxWidth(0.85f).height(48.dp))
                    }
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Chip("Voir la fiche", { nav.push(Screen.Detail(item.url, item.title, item.poster)) },
                        onFocused = { entry.focusKey = "hero|open" },
                        requestInitialFocus = entry.focusKey == "hero|open" || entry.focusKey == null)
                    val listed = Profiles.inList(item.url)
                    Chip(if (listed) "Dans ma liste" else "+ Ma liste", { Profiles.toggleList(item.url, item.title, item.poster) },
                        selected = listed, onFocused = { entry.focusKey = "hero|list" }, requestInitialFocus = entry.focusKey == "hero|list")
                }
                // points de position
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items.indices.forEach { i ->
                        Box(Modifier.height(6.dp).width(if (i == idx % items.size) 18.dp else 6.dp).clip(RoundedCornerShape(3.dp))
                            .background(if (i == idx % items.size) Color.White else Color.White.copy(alpha = 0.3f)))
                    }
                }
            }
        }
    }
}

internal fun greeting(): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val hello = if (h in 5..17) "Bonjour" else "Bonsoir"
    return Profiles.current?.let { "$hello ${it.name} 👋" } ?: hello
}

/** « La liste de <nom> » : titres ajoutés par le profil. */
@Composable
internal fun WatchListRow(entry: Entry) {
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val items = Profiles.watchList()
    if (items.isEmpty()) return
    Column(Modifier.padding(top = 4.dp)) {
        Text(Profiles.listName(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            color = TvColors.Text, modifier = Modifier.padding(horizontal = com.tvstream.app.ui.LocalDims.current.pad))
        LazyRow(
            state = rememberLazyListState(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(horizontal = com.tvstream.app.ui.LocalDims.current.pad, vertical = if (com.tvstream.app.ui.LocalIsTv.current) 26.dp else 12.dp),
        ) {
            itemsIndexed(items, key = { _, it -> "l|" + it.url }) { _, it ->
                val key = "l|${it.url}"
                PosterCard(
                    MediaItem(it.url, it.title, it.poster),
                    onClick = { nav.push(Screen.Detail(it.url, it.title, it.poster)) },
                    requestInitialFocus = entry.focusKey == key,
                    onFocused = { entry.focusKey = key },
                )
            }
        }
    }
}

@Composable
internal fun SectionRow(entry: Entry, si: Int, section: Section, keyPrefix: String = "s") {
    val nav = LocalNav.current
    Column(Modifier.padding(top = 18.dp)) {
        Row(Modifier.padding(horizontal = com.tvstream.app.ui.LocalDims.current.pad), verticalAlignment = Alignment.CenterVertically) {
            Text(section.title, style = if (com.tvstream.app.ui.LocalIsTv.current) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = TvColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(12.dp))
            Text("${section.items.size}", style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim)
        }
        Spacer(Modifier.height(4.dp))
        LazyRow(
            state = rememberLazyListState(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(horizontal = com.tvstream.app.ui.LocalDims.current.pad, vertical = if (com.tvstream.app.ui.LocalIsTv.current) 26.dp else 12.dp),
        ) {
            itemsIndexed(section.items, key = { _, it -> it.url }) { i, item ->
                val key = "$keyPrefix$si|${item.url}"
                PosterCard(
                    item,
                    onClick = { nav.push(Screen.Detail(item.url, item.title, item.poster)) },
                    requestInitialFocus = entry.focusKey == key,
                    onFocused = { entry.focusKey = key },
                )
            }
            section.moreUrl?.let { more ->
                item(key = "more") {
                    val key = "s$si|more"
                    Chip("Voir tout ›", { nav.push(Screen.Browse(section.title, more)) },
                        Modifier.padding(top = 80.dp), onFocused = { entry.focusKey = key; Repository.prefetchPage(more) },
                        requestInitialFocus = entry.focusKey == key)
                }
            }
        }
    }
}

/** « Reprendre » : séries / films commencés par le profil courant. */
@Composable
internal fun ResumeRow(entry: Entry) {
    val isTv = com.tvstream.app.ui.LocalIsTv.current
    val ctx = LocalContext.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val items = Profiles.progressList().take(20)
    if (items.isEmpty()) return
    var asked by remember { mutableStateOf<com.tvstream.app.data.Progress?>(null) }     // titre à retirer, à confirmer
    var nextKey by remember { mutableStateOf<String?>(null) }                            // carte voisine, sélectionnée ensuite
    val nextFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(nextKey) {
        if (nextKey != null) { kotlinx.coroutines.delay(150); runCatching { nextFocus.requestFocus() }; nextKey = null }
    }
    asked?.let { p ->
        com.tvstream.app.ui.components.ConfirmDialog(
            "Retirer « ${p.meta.title} » ?", "Le titre disparaît de « Reprendre » et sa position est oubliée.", "Retirer",
            onConfirm = {
                val i = items.indexOfFirst { it.meta.pageUrl == p.meta.pageUrl }
                asked = null
                if (isTv) nextKey = (items.getOrNull(i + 1) ?: items.getOrNull(i - 1))?.let { "r|${it.meta.pageUrl}" }
                Profiles.removeProgress(p.meta.pageUrl)
            },
            onDismiss = { asked = null })
    }
    Column(Modifier.padding(top = 4.dp)) {
        Row(Modifier.padding(horizontal = com.tvstream.app.ui.LocalDims.current.pad), verticalAlignment = Alignment.CenterVertically) {
            Text("Reprendre · ${Profiles.current?.name.orEmpty()}", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = TvColors.Text)
            if (isTv) Text("Maintiens OK pour retirer un titre", style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim,
                modifier = Modifier.padding(start = 16.dp))
        }
        LazyRow(
            state = rememberLazyListState(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(horizontal = com.tvstream.app.ui.LocalDims.current.pad, vertical = if (com.tvstream.app.ui.LocalIsTv.current) 26.dp else 12.dp),
        ) {
            itemsIndexed(items, key = { _, p -> "r|" + p.meta.pageUrl }) { i, p ->
                val key = "r|${p.meta.pageUrl}"
                val sub = when {
                    p.completed && p.meta.series -> "Épisode suivant · ${p.meta.lang.orEmpty()}"
                    p.meta.series -> "${p.meta.episode.orEmpty()} · ${p.meta.lang.orEmpty()} · ${fmtTime(p.position)}"
                    else -> "Reprendre à ${fmtTime(p.position)}"
                }
                ResumeCard(
                    MediaItem(p.meta.pageUrl, p.meta.title, p.meta.poster, emptyList(), sub),
                    progress = if (p.completed) 1f else p.fraction,
                    onClick = {
                        scope.launch {
                            if (!resumeProgress(ctx, p)) nav.push(Screen.Detail(p.meta.pageUrl, p.meta.title, p.meta.poster))
                        }
                    },
                    onRemove = { asked = p },
                    focusRequester = if (key == nextKey) nextFocus else null,
                    requestInitialFocus = entry.focusKey == key,
                    onFocused = { entry.focusKey = key },
                )
            }
        }
    }
}
