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
import androidx.compose.ui.focus.focusProperties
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.widthIn
import com.tvstream.app.ui.theme.ambientBackground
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

/** Titres du bandeau : le premier carrousel du site. */
internal fun heroItems(home: HomeData): List<MediaItem> =
    home.sections.firstOrNull { s -> s.items.count { it.poster != null } >= 3 }?.items?.filter { it.poster != null }?.take(8) ?: emptyList()

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HomeContent(entry: Entry, home: HomeData) {
    if (!com.tvstream.app.ui.LocalIsTv.current) { PhoneHomeContent(entry, home); return }
    val nav = LocalNav.current
    val ctx = LocalContext.current
    // rangées voisines gardées prêtes : descendre ou remonter ne les reconstruit pas
    val listState = com.tvstream.app.ui.components.rememberTvListState()
    val scope = rememberCoroutineScope()
    val barFocus = com.tvstream.app.ui.LocalBarFocus.current

    val items = remember(home) { heroItems(home) }
    var idx by remember(items) { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }          // focus sur « À suivre » : les titres ne bougent plus
    val startOnHero = entry.focusKey.let { it == null || it.startsWith("hero|") }      // faux au retour d'une fiche ouverte depuis une rangée
    var heroFocused by remember { mutableStateOf(startOnHero) }
    LaunchedEffect(items, paused) {
        while (items.isNotEmpty() && !paused) {
            // un film est en cours : le bandeau ne travaille plus derrière
            // descendu dans les rangées : il est caché, inutile de charger ses images
            if (PlayerActivity.current?.get() != null || listState.firstVisibleItemIndex > 0) { kotlinx.coroutines.delay(3_000); continue }
            // fiche du titre suivant préparée pendant l'affichage du titre courant → infos tout de suite
            kotlinx.coroutines.delay(5_000)
            runCatching { Repository.detail(items[(idx + 1) % items.size].url) }
            kotlinx.coroutines.delay(4_000)
            idx = (idx + 1) % items.size
        }
    }
    val item = if (items.isEmpty()) null else com.tvstream.app.ui.components.rememberReadyItem(items, idx)

    // descendu dans la page : Retour remonte à la barre d'onglets au lieu de quitter l'app
    val down by remember { androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 40 } }
    androidx.activity.compose.BackHandler(enabled = down) {
        scope.launch {
            runCatching { barFocus?.requestFocus() }
            listState.animateScrollToItem(0)
        }
    }

    // sur le bandeau, tout est déjà visible : pas de défilement automatique (la page descendait puis remontait)
    val usual = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val onHero = remember { booleanArrayOf(startOnHero) }
    val scrollSpec = remember(usual) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                if (onHero[0]) 0f else usual.calculateScrollDistance(offset, size, containerSize)
        }
    }

    val ambient = com.tvstream.app.ui.theme.rememberAmbient()
    Box(Modifier.fillMaxSize().ambientBackground()) {
        if (item != null) HeroBackdrop(item, heroFocused || !down) {
            if (listState.firstVisibleItemIndex > 0) 0f else (1f - listState.firstVisibleItemScrollOffset / 420f).coerceIn(0f, 1f)
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides scrollSpec) {
        LazyColumn(
            // la page s'efface en passant sous la barre d'onglets : couleur du fond posée dessus (un calque plein écran faisait ramer les TV)
            Modifier.fillMaxSize()
                .drawWithContent {
                    drawContent()
                    val on = if (listState.firstVisibleItemIndex > 0) 1f else (listState.firstVisibleItemScrollOffset / 200f).coerceAtMost(1f)
                    val h = 92.dp.toPx()
                    if (on > 0f) ambient.bg.value.let { c -> drawRect(Brush.verticalGradient(0f to c.copy(alpha = on), 0.7f to c.copy(alpha = on * 0.94f), 1f to c.copy(alpha = 0f), endY = h),
                        size = androidx.compose.ui.geometry.Size(size.width, h)) }
                },
            state = listState, contentPadding = PaddingValues(bottom = 48.dp)
        ) {
            if (item != null) item(key = "hero") {
                Hero(entry, item, List(minOf(3, items.size - 1)) { items[(idx + 1 + it) % items.size] }, onPause = { paused = it }) { focused ->
                    heroFocused = focused
                    onHero[0] = focused
                    // on revient d'une rangée : remonter tout en haut, d'un seul mouvement
                    if (focused && listState.canScrollBackward) scope.launch { listState.animateScrollToItem(0) }
                }
            }
            item(key = "news") { NewsRow(entry) }
            item(key = "resume") { ResumeRow(entry) }
            homeSections(entry, home)
            // raccourcis qui étaient dans l'ancien menu latéral
            item(key = "more") {
                Column(Modifier.padding(top = 18.dp)) {
                    Text("Raccourcis", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = TvColors.Text,
                        modifier = Modifier.padding(horizontal = 40.dp))
                    val rowState = rememberLazyListState()
                    val row = com.tvstream.app.ui.components.rememberRowEntry(rowState, entry.focusKey) { it.startsWith("x|") }
                    LazyRow(row.modifier, rowState, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 40.dp, vertical = 20.dp)) {
                        itemsIndexed(home.extraLinks.take(6), key = { _, l -> "x|" + l.url }) { i, l ->
                            Chip(l.title, { nav.push(Screen.Browse(l.title, l.url)) }, onFocused = { entry.focusKey = "x|" + l.url; row.focused("x|" + l.url); Repository.prefetchPage(l.url) },
                                focusRequester = row.at("x|" + l.url, i), requestInitialFocus = entry.focusKey == "x|" + l.url)
                        }
                        item(key = "web") {
                            Chip("Site en mode web", { PlayerActivity.start(ctx, Prefs.baseUrl, null, PlayerActivity.MODE_WEB) },
                                focusRequester = row.at("x|web", home.extraLinks.take(6).size), onFocused = { entry.focusKey = "x|web"; row.focused("x|web") }, requestInitialFocus = entry.focusKey == "x|web")
                        }
                    }
                }
            }
        }
        }
    }
}

/** Image du titre à la une, plein écran derrière la page ; elle s'efface quand on descend. */
@Composable
private fun HeroBackdrop(item: MediaItem, active: Boolean, visible: () -> Float) {
    val ctx = LocalContext.current
    val ambient = com.tvstream.app.ui.theme.rememberAmbient()
    val lead = com.tvstream.app.ui.components.rememberTmdbInfo(item.url)?.backdrop ?: com.tvstream.app.ui.components.rememberPoster(item)
    LaunchedEffect(lead, active) { if (active) com.tvstream.app.ui.theme.Ambient.follow(ctx, lead) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = visible(); compositingStrategy = CompositingStrategy.ModulateAlpha }) {
        com.tvstream.app.ui.components.OverFade(item, Modifier.fillMaxSize(), 800, "heroBg") { it ->
            val bg = com.tvstream.app.ui.components.rememberTmdbInfo(it.url)?.backdrop
            Box(Modifier.fillMaxSize().background(TvColors.Bg)) {
                if (bg != null) AsyncImage(bg, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                else AsyncImage(com.tvstream.app.ui.components.rememberPoster(it), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(40.dp).alpha(0.7f))
            }
        }
        // voile de la couleur de l'affiche : texte lisible à gauche et en bas
        Box(Modifier.fillMaxSize().drawBehind {
            val c = ambient.bg.value
            drawRect(Brush.horizontalGradient(0f to c.copy(alpha = 0.94f), 0.32f to c.copy(alpha = 0.66f), 0.64f to Color.Transparent))
            drawRect(Brush.verticalGradient(0.48f to Color.Transparent, 0.96f to c))
        })
    }
}

/** Bandeau « À la une » : titre, infos et boutons à gauche, les trois titres suivants à droite. */
@Composable
private fun Hero(entry: Entry, item: MediaItem, next: List<MediaItem>, onPause: (Boolean) -> Unit, onFocus: (Boolean) -> Unit) {
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    // infos (année, durée, genres, synopsis) depuis la fiche, en cache
    val detail by androidx.compose.runtime.produceState<com.tvstream.app.data.Detail?>(null, item.url) {
        value = runCatching { Repository.detail(item.url) }.getOrNull()
    }
    val top = com.tvstream.app.ui.LocalTopInset.current
    // ▲ depuis les boutons : toujours la barre d'onglets (sinon le focus partait sur les titres de droite)
    val bar = com.tvstream.app.ui.LocalBarFocus.current
    // on arrive toujours sur « Voir la fiche » (plusieurs essais : la barre peut avoir pris le focus pendant le chargement)
    val main = com.tvstream.app.ui.LocalMainTarget.current
    androidx.compose.runtime.DisposableEffect(main) { main.ready = true; onDispose { main.ready = false } }
    LaunchedEffect(Unit) {
        for (wait in longArrayOf(0, 120, 300)) {
            kotlinx.coroutines.delay(wait)
            if (entry.focusKey != null) break
            runCatching { main.fr.requestFocus() }
        }
    }
    val toBar = if (bar == null) Modifier else Modifier.focusProperties { up = bar }
    Row(Modifier.fillMaxWidth().height(404.dp).padding(start = 40.dp, end = 40.dp, top = top + 10.dp).onFocusChanged { onFocus(it.hasFocus) },
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            androidx.compose.animation.Crossfade(item to detail, animationSpec = androidx.compose.animation.core.tween(500), label = "heroText") { (it, d) ->
                HeroText(it, d)
            }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Chip("Voir la fiche", { nav.push(Screen.Detail(item.url, item.title, item.poster)) }, toBar,
                    onFocused = { entry.focusKey = "hero|open" },
                    focusRequester = main.fr, requestInitialFocus = entry.focusKey == "hero|open")
                val listed = Profiles.inList(item.url)
                Chip(if (listed) "Dans ma liste" else "Ajouter à ma liste", { Profiles.toggleList(item.url, item.title, item.poster) },
                    toBar, selected = listed, onFocused = { entry.focusKey = "hero|list" }, requestInitialFocus = entry.focusKey == "hero|list")
            }
        }
        Spacer(Modifier.width(60.dp))
        Column(Modifier.width(164.dp).onFocusChanged { onPause(it.hasFocus) }, verticalArrangement = Arrangement.spacedBy(11.dp)) {
            next.forEachIndexed { i, n ->
                com.tvstream.app.ui.components.ArtTile(n, true, { nav.push(Screen.Detail(n.url, n.title, n.poster)) },
                    (if (i == 0) toBar else Modifier).fillMaxWidth().height(84.dp), corner = 12.dp, follow = false, badges = false, onFocused = { entry.focusKey = "hero|open" })
            }
        }
    }
}

/** Logo du titre (ou son nom), note et infos, résumé. Hauteur fixe : les boutons ne bougent pas d'un titre à l'autre. */
@Composable
private fun HeroText(item: MediaItem, d: com.tvstream.app.data.Detail?) {
    val tm = com.tvstream.app.ui.components.rememberTmdbInfo(item.url)
    Column {
        Box(Modifier.height(112.dp), contentAlignment = Alignment.BottomStart) {
            if (tm?.logo != null) AsyncImage(tm.logo, item.title, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                modifier = Modifier.width(330.dp).height(108.dp))
            else Text(com.tvstream.app.data.Tmdb.cleanTitle(item.title), fontSize = 44.sp, lineHeight = 46.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp, color = TvColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        InfoLine(tm?.rating, listOfNotNull(d?.year, d?.duration, d?.genres?.take(2)?.joinToString(", ")?.ifEmpty { null }), Modifier.padding(top = 14.dp).height(22.dp))
        Text(d?.synopsis ?: item.subtitle.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = TvColors.Text,
            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp).widthIn(max = 450.dp).height(70.dp))
    }
}

/** Note puis infos courtes, sur une ligne. */
@Composable
internal fun InfoLine(rating: Double?, infos: List<String>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rating != null && rating > 0) Text("★ " + String.format(java.util.Locale.FRANCE, "%.1f", rating),
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = com.tvstream.app.ui.theme.Ambient.tint.accent)
        infos.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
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
        val rowState = rememberLazyListState()
        val row = com.tvstream.app.ui.components.rememberRowEntry(rowState, entry.focusKey) { it.startsWith("l|") }
        LazyRow(
            modifier = row.modifier, state = rowState,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = com.tvstream.app.ui.LocalDims.current.pad, vertical = if (com.tvstream.app.ui.LocalIsTv.current) 16.dp else 12.dp),
        ) {
            itemsIndexed(items, key = { _, it -> "l|" + it.url }) { i, it ->
                val key = "l|${it.url}"
                PosterCard(
                    MediaItem(it.url, it.title, it.poster),
                    onClick = { nav.push(Screen.Detail(it.url, it.title, it.poster)) },
                    focusRequester = row.at(key, i), requestInitialFocus = entry.focusKey == key,
                    onFocused = { entry.focusKey = key; row.focused(key) },
                )
            }
        }
    }
}

/** Rubriques du site, avec « Parce que tu as regardé » après la première et « Prochainement » après la deuxième. */
internal fun androidx.compose.foundation.lazy.LazyListScope.homeSections(entry: Entry, home: HomeData) {
    // « Prochainement » a sa propre rangée : pas deux fois
    val sections = home.sections.filterNot { s -> s.items.all { com.tvstream.app.data.Follow.isSoon(it.url) } }
    sections.forEachIndexed { si, section ->
        item(key = "sec$si|${section.title}") { SectionRow(entry, si, section, mosaic = si % 2 == 0) }
        if (si == 0) item(key = "because") { BecauseRows(entry) }
        if (si == minOf(1, sections.lastIndex)) item(key = "soon") { SoonRow(entry) }
    }
}

@Composable
internal fun SectionRow(entry: Entry, si: Int, section: Section, keyPrefix: String = "s", mosaic: Boolean = false, open: ((MediaItem) -> Unit)? = null) {
    val nav = LocalNav.current
    val tv = com.tvstream.app.ui.LocalIsTv.current
    // mosaïque : seulement s'il y a assez d'affiches (les listes texte restent en rangée)
    val big = tv || com.tvstream.app.ui.LocalWide.current
    val blocks = remember(section, mosaic, big) {
        if (mosaic && section.items.size >= 4 && section.items.none { it.isTextOnly }) section.items.chunked(com.tvstream.app.ui.components.mosaicSize(big)) else null
    }
    Column(Modifier.padding(top = 18.dp)) {
        Row(Modifier.padding(horizontal = com.tvstream.app.ui.LocalDims.current.pad), verticalAlignment = Alignment.CenterVertically) {
            // le carrousel du site porte le slogan du site, pas un titre de rubrique
            Text(if (section.title.contains("streaming", true)) "À l'affiche" else section.title, style = if (com.tvstream.app.ui.LocalIsTv.current) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = TvColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(12.dp))
            Text("${section.items.size}", style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim)
        }
        Spacer(Modifier.height(4.dp))
        val rowState = rememberLazyListState()
        val row = com.tvstream.app.ui.components.rememberRowEntry(rowState, entry.focusKey) { k -> k.startsWith("$keyPrefix$si|") }
        LazyRow(
            modifier = row.modifier, state = rowState,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = com.tvstream.app.ui.LocalDims.current.pad, vertical = if (com.tvstream.app.ui.LocalIsTv.current) 16.dp else 12.dp),
        ) {
            if (blocks != null) itemsIndexed(blocks, key = { _, b -> b[0].url }) { bi, block ->
                com.tvstream.app.ui.components.MosaicBlock(block, bi % 2 == 1,
                    (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 52).coerceAtMost(420).dp,
                    { "$keyPrefix$si|${it.url}" }, entry.focusKey, { entry.focusKey = it; row.focused(it) }, { nav.push(Screen.Detail(it.url, it.title, it.poster)) }, { k, left -> row.at(k, bi, left) })
            }
            else itemsIndexed(section.items, key = { _, it -> it.url }) { i, item ->
                val key = "$keyPrefix$si|${item.url}"
                PosterCard(
                    item,
                    onClick = { if (open != null) open(item) else nav.push(Screen.Detail(item.url, item.title, item.poster)) },
                    focusRequester = row.at(key, i), requestInitialFocus = entry.focusKey == key,
                    onFocused = { entry.focusKey = key; row.focused(key) },
                )
            }
            section.moreUrl?.let { more ->
                item(key = "more") {
                    val key = "s$si|more"
                    Chip("Voir tout ›", { nav.push(Screen.Browse(section.title, more)) },
                        Modifier.padding(top = 80.dp), onFocused = { entry.focusKey = key; row.focused(key); Repository.prefetchPage(more) }, focusRequester = row.at(key, -1),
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
            Text("Reprendre", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = TvColors.Text)
            if (isTv) Text("Maintiens OK pour retirer un titre", style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim,
                modifier = Modifier.padding(start = 16.dp))
        }
        val rowState = rememberLazyListState()
        val row = com.tvstream.app.ui.components.rememberRowEntry(rowState, entry.focusKey) { k -> items.any { "r|${it.meta.pageUrl}" == k } }
        LazyRow(
            modifier = row.modifier, state = rowState,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = com.tvstream.app.ui.LocalDims.current.pad, vertical = if (com.tvstream.app.ui.LocalIsTv.current) 16.dp else 12.dp),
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
                            // série, animé : la fiche est glissée sous le lecteur, Retour y ramène (épisodes, suite…)
                            if (!resumeProgress(ctx, p) || p.meta.series) nav.push(Screen.Detail(p.meta.pageUrl, p.meta.title, p.meta.poster))
                        }
                    },
                    onRemove = { asked = p },
                    focusRequester = if (key == nextKey) nextFocus else row.at(key, i),
                    requestInitialFocus = entry.focusKey == key,
                    onFocused = { entry.focusKey = key; row.focused(key) },
                )
            }
        }
    }
}
