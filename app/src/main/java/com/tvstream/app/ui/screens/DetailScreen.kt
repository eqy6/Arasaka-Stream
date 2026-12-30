package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import com.tvstream.app.ui.components.TvLazyRow
import com.tvstream.app.ui.components.keepSides
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import com.tvstream.app.ui.components.tvAnchor
import com.tvstream.app.ui.components.tvPage
import androidx.compose.ui.draw.blur
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import com.tvstream.app.ui.theme.ambientBackground
import coil.compose.AsyncImage
import com.tvstream.app.data.Detail
import com.tvstream.app.data.Player
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Repository
import com.tvstream.app.player.PlayerActivity
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.Load
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.buildMeta
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.components.ErrorView
import com.tvstream.app.ui.components.Loading
import com.tvstream.app.ui.components.SeenBadge
import com.tvstream.app.ui.fmtTime
import com.tvstream.app.ui.playWithResume
import com.tvstream.app.ui.rememberLoad
import com.tvstream.app.ui.resumeProgress
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(entry: Entry, screen: Screen.Detail) {
    val ctx = LocalContext.current
    val (state, retry) = rememberLoad(entry, "detail|${screen.url}") { Repository.detail(screen.url) }
    when (state) {
        Load.Loading -> {
            // affiche et couleurs tout de suite (plus d'écran noir entre la liste et la fiche)
            val known = com.tvstream.app.data.Tmdb.knownInfo(screen.url)
            val poster = com.tvstream.app.data.Tmdb.cachedPosterState(screen.url)?.ifEmpty { screen.poster }
            if (com.tvstream.app.ui.LocalIsTv.current || com.tvstream.app.ui.LocalWide.current) {
                if (known?.backdrop != null) DetailBackdrop(known.backdrop, true) { 0f } else Box(Modifier.fillMaxSize().ambientBackground())
                Loading()
            } else Column(Modifier.fillMaxSize().ambientBackground(halo = false)) {
                PhoneHeader(poster, screen.title)
                Box(Modifier.fillMaxWidth().height(160.dp)) { Loading() }
            }
        }
        is Load.Error -> ErrorView(state.message, listOf(
            "Réessayer" to retry,
            "Ouvrir en mode web" to { PlayerActivity.start(ctx, screen.url, Prefs.baseUrl, PlayerActivity.MODE_WEB) },
        ))
        is Load.Ok -> DetailContent(entry, state.data)
    }
}

/** Haut de la fiche sur téléphone : l'affiche occupe tout le haut et se fond dans la couleur de la page. */
@Composable
private fun PhoneHeader(poster: String?, title: String?, bottom: @Composable () -> Unit = {
    Text(com.tvstream.app.data.Tmdb.cleanTitle(title.orEmpty()), fontSize = 32.sp, lineHeight = 35.sp, fontWeight = FontWeight.ExtraBold, color = TvColors.Text)
}) {
    val ambient = com.tvstream.app.ui.theme.rememberAmbient()
    val h = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.58f).coerceIn(340f, 540f).dp
    Box(Modifier.fillMaxWidth().height(h)) {
        DetailPoster(poster, title, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.2f to Color.Transparent))
            drawRect(Brush.verticalGradient(0.42f to Color.Transparent, 0.8f to ambient.bg.value.copy(alpha = 0.86f), 1f to ambient.bg.value))
        })
        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp)) { bottom() }
    }
}

/** Affiche de la fiche : celle de la carte (déjà en mémoire) tout de suite, la même en plus grand par-dessus quand elle arrive. */
@Composable
private fun DetailPoster(url: String?, title: String?, modifier: Modifier) {
    Box(modifier) {
        // l'image de la carte est en mémoire (petite) : affichée à la première image, sans attendre la relecture
        val ctx = LocalContext.current
        AsyncImage(
            url?.let { remember(it) { coil.request.ImageRequest.Builder(ctx).data(it).placeholderMemoryCacheKey(it).crossfade(false).build() } },
            title, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        if (url != null && "/w342/" in url)
            AsyncImage(url.replace("/w342/", "/w780/"), null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
    }
}

/** Fond de la fiche TV : image plein écran, voile de sa couleur ; elle s'assombrit quand on descend (scrolled : 0 à 1). */
@Composable
private fun DetailBackdrop(url: String, sharp: Boolean, scrolled: () -> Float) {
    val a = com.tvstream.app.ui.theme.rememberAmbient()
    Box(Modifier.fillMaxSize().drawBehind { drawRect(a.bg.value) }) {
        AsyncImage(url, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = (if (sharp) 1f else 0.55f) * (1f - 0.8f * scrolled()) }
                .then(if (sharp) Modifier else Modifier.blur(40.dp)))
        Box(Modifier.fillMaxSize().drawBehind {
            val c = a.bg.value
            drawRect(Brush.horizontalGradient(0f to c.copy(alpha = 0.95f), 0.36f to c.copy(alpha = 0.72f), 0.72f to Color.Transparent))
            drawRect(Brush.verticalGradient(0.4f to Color.Transparent, 0.95f to c))
        })
    }
}

/** Défilement de la fiche : on ne bouge que si l'élément sort de la zone confortable (la fiche s'ouvre sans sauter). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class CalmScroll(val top: Float, val bottom: Float) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset + size > containerSize - bottom -> offset + size - (containerSize - bottom)
        offset < top -> offset - top
        else -> 0f
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DetailContent(entry: Entry, d: Detail) {
    val ctx = LocalContext.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version

    val prog = Profiles.progressFor(d.url)
    val profileLang = Profiles.current?.lang ?: "VF"
    var langIdx by rememberSaveable {
        mutableIntStateOf(
            d.langs.indexOfFirst { it.lang == prog?.meta?.lang }.takeIf { it >= 0 }
                ?: d.langs.indexOfFirst { it.lang == profileLang }.takeIf { it >= 0 }   // langue par défaut du profil
                ?: 0
        )
    }
    var epIdx by rememberSaveable {
        mutableIntStateOf(
            if (prog != null && prog.meta.series && prog.meta.lang == d.langs.getOrNull(langIdx)?.lang)
                (if (prog.completed) prog.meta.episodeIndex + 1 else prog.meta.episodeIndex)
                    .takeIf { it in (d.langs.getOrNull(langIdx)?.episodes?.indices ?: IntRange.EMPTY) } ?: -1
            else -1
        )
    }
    // revenu du lecteur sur un autre épisode (terminé, ou enchaîné) : la fiche suit
    val mainFocus = remember { FocusRequester() }
    val epRow = rememberLazyListState((epIdx - 1).coerceAtLeast(0))
    val watched = prog?.takeIf { it.meta.series }?.let { "${it.meta.lang}|${it.meta.episodeIndex}|${it.completed}" }
    var followed by rememberSaveable { mutableStateOf(watched) }
    LaunchedEffect(watched) {
        if (watched == followed) return@LaunchedEffect
        followed = watched
        val p = prog ?: return@LaunchedEffect
        val li = d.langs.indexOfFirst { it.lang == p.meta.lang }.takeIf { it >= 0 } ?: return@LaunchedEffect
        val ei = (p.meta.episodeIndex + if (p.completed) 1 else 0).takeIf { it in d.langs[li].episodes.indices } ?: return@LaunchedEffect
        if (li == langIdx && ei == epIdx) return@LaunchedEffect
        langIdx = li; epIdx = ei
        kotlinx.coroutines.delay(120)
        runCatching { epRow.scrollToItem((ei - 1).coerceAtLeast(0)) }
        // TV : les lecteurs affichés ont changé, on se place sur « Épisode suivant » / « Reprendre »
        runCatching { mainFocus.requestFocus() }
    }
    var epPlayers by remember { mutableStateOf<List<Player>?>(null) }
    var epLoading by remember { mutableStateOf(false) }
    var focusPlayersTick by remember { mutableIntStateOf(0) }
    val firstPlayerFocus = remember { FocusRequester() }

    val lang = d.langs.getOrNull(langIdx)
    val episode = lang?.episodes?.getOrNull(epIdx)

    LaunchedEffect(langIdx, epIdx) {
        epPlayers = null
        val ep = episode ?: return@LaunchedEffect
        if (ep.players.isNotEmpty()) { epPlayers = ep.players; return@LaunchedEffect }
        val page = ep.pageUrl ?: return@LaunchedEffect
        epLoading = true
        try { epPlayers = Repository.detail(page).players } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        epLoading = false
    }
    // TMDB : images, note, distribution, et numéro du titre pour le lecteur Vidora (4K VO + sous-titres)
    // animés : pas de distribution (doubleurs japonais, sans intérêt ici)
    val isAnimePage = remember(d.url) { Repository.isAnime(d.url) }
    var tmDone by remember(d.url) { mutableStateOf(!com.tvstream.app.data.Tmdb.enabled || com.tvstream.app.data.Tmdb.knownInfo(d.url) != null) }
    val tm by androidx.compose.runtime.produceState(com.tvstream.app.data.Tmdb.knownInfo(d.url), d.url) {
        value = kotlinx.coroutines.withTimeoutOrNull(5000) { com.tvstream.app.data.Tmdb.forDetail(d) }; tmDone = true
    }
    // images : celles de TMDB ; tant qu'il n'a pas répondu, rien (pas de flash de l'image du site), puis repli sur le site
    // toujours l'affiche de la carte (forDetail la corrige si la carte s'était trompée de titre)
    val posterImg = com.tvstream.app.data.Tmdb.cachedPosterState(d.url).let { if (it.isNullOrEmpty()) (if (tmDone || it != null) d.poster else null) else it }
    val backImg = if (tmDone) tm?.backdrop ?: d.poster else null
    // film annoncé : rien à regarder encore (le seul « lecteur » de la page est la bande-annonce)
    val soon = remember(d.url) { com.tvstream.app.data.Follow.isSoon(d.url) }
    val waiting = soon && com.tvstream.app.data.Follow.follows(d.url)
    LaunchedEffect(d.url) { com.tvstream.app.data.Follow.read(d.url) }
    val sitePlayers = epPlayers ?: if (soon) emptyList() else if (d.langs.isNotEmpty() && episode == null) emptyList() else d.players
    // Vidora (4K, VO + sous-titres) : dans sa propre section, pas mélangé aux lecteurs du site
    // saga, OAV, film d'un animé : numéros différents de TMDB, ces lecteurs ouvriraient un autre épisode
    val special = remember(d) { soon || com.tvstream.app.data.AnimeSama.isSpecial(d) }
    val vidora = if (special) null else com.tvstream.app.data.Tmdb.vidoraPlayer(tm, d, episode)
    // Fluxora (moteur Zenix, 1080p) : VF seulement. Sa propre section, comme Vidora.
    val fluxoraVf = if (special) null else com.tvstream.app.data.Tmdb.fluxoraPlayer(tm, d, episode, "vf")
    val players = sitePlayers
    LaunchedEffect(focusPlayersTick, players.size) {
        if (focusPlayersTick > 0 && players.isNotEmpty()) runCatching { firstPlayerFocus.requestFocus() }
    }

    val isTvUi = com.tvstream.app.ui.LocalIsTv.current
    val wide = com.tvstream.app.ui.LocalWide.current      // tablette à l'horizontale : image large, comme sur TV
    /** Téléphone relié à une TV (Caster) : la lecture part sur la TV et le téléphone devient la télécommande. */
    suspend fun castOrPlay(meta: com.tvstream.app.data.WatchMeta, seek: Double) {
        if (!isTvUi && com.tvstream.app.data.Cast.target != null) {
            if (com.tvstream.app.data.Cast.play(meta, seek)) nav.push(com.tvstream.app.ui.Screen.Remote)
            else android.widget.Toast.makeText(ctx, "TV injoignable : ouvre Arasaka sur la TV (même Wi-Fi).", android.widget.Toast.LENGTH_LONG).show()
        } else com.tvstream.app.player.PlayerActivity.startWatch(ctx, meta, seek)
    }

    fun play(i: Int, p: Player) {
        val episodePage = com.tvstream.app.ui.episodePageFor(episode, p)
        val meta = buildMeta(d, lang, epIdx, episode, i, p, episodePage)
        val seek = com.tvstream.app.ui.resumeSeekFor(meta)
        scope.launch { castOrPlay(meta, seek) }
    }

    // lecteur le plus fiable sur cet appareil (vidéo qui démarre, et vite), d'après les lectures passées
    val bestPlayer = remember(players) { com.tvstream.app.data.PlayerStats.bestIndex(players.map { it.name to it.url }) }
    val filmSeen = d.langs.isEmpty() && Profiles.isFilmSeen(d.url)
    // où mène le bouton principal quand rien n'est commencé
    val targetKey = when {
        d.langs.isNotEmpty() -> "ep|${epIdx.coerceAtLeast(0)}"
        players.isNotEmpty() -> "player|${bestPlayer.coerceAtLeast(0)}"
        else -> "web"
    }
    val targetFocus = remember { FocusRequester() }
    fun wantsFocus(key: String) = entry.focusKey == key
    fun focusFor(key: String) = if (targetKey == key) targetFocus else null
    val scroll = rememberScrollState()
    val focusMgr = androidx.compose.ui.platform.LocalFocusManager.current
    var sectionY by remember { mutableIntStateOf(0) }          // téléphone : début des épisodes / lecteurs

    LaunchedEffect(tm?.backdrop, posterImg, wide) { com.tvstream.app.ui.theme.Ambient.follow(ctx, if (isTvUi || wide) tm?.backdrop ?: posterImg else posterImg) }
    val season = com.tvstream.app.data.Tmdb.seasonOf(d.title)
    val epArt by androidx.compose.runtime.produceState(emptyMap<Int, com.tvstream.app.data.Tmdb.EpisodeArt>(), tm) {
        if (!special) tm?.let { value = com.tvstream.app.data.Tmdb.episodes(it, season) }
    }

    // ---- Boutons de tête : reprendre (ou aller à la suite), liste, vu
    val actions: @Composable (more: @Composable () -> Unit) -> Unit = { moreButtons ->
        val epName = prog?.meta?.episode.orEmpty().replace(Regex("(?i)^[ée]pisode"), "l'épisode")
        // dernier épisode disponible déjà vu : rien après, on propose de le revoir
        val upToDate = prog != null && prog.completed && prog.meta.series &&
            (d.langs.firstOrNull { it.lang == prog.meta.lang } ?: d.langs.firstOrNull())?.episodes?.getOrNull(prog.meta.episodeIndex + 1) == null
        val label = when {
            soon -> if (waiting) "Tu seras prévenu" else "Me prévenir à sa sortie"
            prog == null -> if (d.langs.isNotEmpty()) "Choisir un épisode" else if (players.isNotEmpty()) "Choisir un lecteur" else "Voir les options"
            upToDate -> "Revoir $epName"
            prog.completed && prog.meta.series -> "Épisode suivant"
            prog.meta.series -> "Reprendre $epName à ${fmtTime(prog.position)}"
            prog.completed -> "Revoir"
            else -> "Reprendre à ${fmtTime(prog.position)}"
        }
        val go: () -> Unit = {
            if (soon) {
                com.tvstream.app.data.Follow.toggle(d.url, d.title, posterImg ?: d.poster)
                if (!waiting) com.tvstream.app.Alerts.ask(ctx)
            } else if (upToDate) scope.launch { castOrPlay(prog!!.meta, 0.0) }
            else if (prog != null) scope.launch { resumeProgress(ctx, prog) { m, seek -> castOrPlay(m, seek) } }
            else if (isTvUi) { if (runCatching { targetFocus.requestFocus() }.isFailure) focusMgr.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }
            else scope.launch { scroll.animateScrollTo(sectionY) }
        }
        val listed = Profiles.inList(d.url)
        val toggleList = { Profiles.toggleList(d.url, d.title, d.poster); if (!listed && d.langs.isNotEmpty()) com.tvstream.app.Alerts.ask(ctx) }
        val toggleSeen = { if (filmSeen) Profiles.unmarkFilm(d.url) else Profiles.markSeen(d.url, null, null, d.title, posterImg ?: d.poster) }
        val trailers = tm?.trailers.orEmpty()
        val openTrailer = { com.tvstream.app.player.TrailerActivity.start(ctx, trailers) }
        if (isTvUi) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Chip(label, go, focusRequester = mainFocus, requestInitialFocus = entry.focusKey == null || entry.focusKey == "main", onFocused = { entry.focusKey = "main" })
            Chip(if (listed) "Dans ma liste" else "Ajouter à ma liste", toggleList, selected = listed,
                requestInitialFocus = wantsFocus("list"), onFocused = { entry.focusKey = "list" })
            if (d.langs.isEmpty() && !soon) Chip(if (filmSeen) "Vu" else "Marquer comme vu", toggleSeen, selected = filmSeen,
                requestInitialFocus = wantsFocus("seen"), onFocused = { entry.focusKey = "seen" })
            if (trailers.isNotEmpty()) Chip("Bande-annonce", openTrailer, requestInitialFocus = wantsFocus("trailer"), onFocused = { entry.focusKey = "trailer" })
        } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp)).background(TvColors.Ivory).clickable(onClick = go), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TvColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            com.tvstream.app.ui.components.ButtonFlow {
                Chip(if (listed) "Dans ma liste" else "Ma liste", toggleList, selected = listed)
                if (d.langs.isEmpty() && !soon) Chip(if (filmSeen) "Vu" else "Marquer comme vu", toggleSeen, selected = filmSeen)
                if (trailers.isNotEmpty()) Chip("Bande-annonce", openTrailer)
                if (!soon) moreButtons()
            }
        }
    }

    // Sections communes TV / téléphone : reprendre, langue, épisodes, lecteurs, saisons, options
    val body: @Composable () -> Unit = {
        val pad = com.tvstream.app.ui.LocalDims.current.pad
        val rowPadding = PaddingValues(horizontal = pad, vertical = if (isTvUi) 14.dp else 10.dp)
        Column {
                Spacer(Modifier.height(1.dp).onGloballyPositioned { sectionY = (it.positionInRoot().y + scroll.value - 60 * density.density).toInt().coerceAtLeast(0) })
                // ---- Langue et saisons sur une seule ligne
                val langOrder = remember(d) { d.langs.indices.sortedBy { i -> if (d.langs[i].lang.startsWith("VF", true)) 0 else 1 } }
                val showLang = d.langs.size > 1 || (d.langs.size == 1 && d.langs[0].lang != "Épisodes")
                val seasonChip: @Composable (Int) -> Unit = { i ->
                    val s = d.seasons[i]; val key = "season|$i"
                    Chip(s.title, { if (s.url != d.url) nav.push(Screen.Detail(s.url, s.title, d.poster)) }, selected = s.url == d.url,
                        requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key })
                }
                // beaucoup de saisons (sagas, films, OAV…) : leur propre rangée, ouverte sur celle qu'on regarde
                val ownRow = d.seasons.size > 4
                if (showLang || (d.seasons.isNotEmpty() && !ownRow)) {
                    TvLazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = rowPadding) {
                        // VF toujours à gauche, VOSTFR ensuite
                        if (showLang) items(langOrder.size) { n ->
                            val i = langOrder[n]; val g = d.langs[i]
                            val key = "lang|$i"
                            Chip(g.lang, { langIdx = i; epIdx = -1 }, selected = i == langIdx,
                                requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key })
                        }
                        if (!ownRow) {
                            if (showLang && d.seasons.isNotEmpty()) item { Spacer(Modifier.width(16.dp)) }
                            items(d.seasons.size) { seasonChip(it) }
                        }
                    }
                }
                if (ownRow) {
                    val start = remember(d) {
                        entry.focusKey?.takeIf { it.startsWith("season|") }?.substringAfter('|')?.toIntOrNull() ?: d.seasons.indexOfFirst { it.url == d.url }
                    }.coerceIn(0, d.seasons.lastIndex)
                    TvLazyRow(state = rememberLazyListState(start), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = rowPadding) {
                        items(d.seasons.size) { seasonChip(it) }
                    }
                }
                // ---- Épisodes : vignettes
                if (lang != null && lang.episodes.isNotEmpty()) {
                    RowTitle("Épisodes", "${lang.episodes.size}")
                    TvLazyRow(state = epRow, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = rowPadding) {
                        itemsIndexed(lang.episodes, key = { i, e -> "${lang.lang}|$i|${e.name}" }) { i, ep ->
                            val key = "ep|$i"
                            val current = prog != null && !prog.completed && prog.meta.episode == ep.name && prog.meta.lang == lang.lang
                            EpisodeCard(
                                name = ep.name.replace(Regex("(?i)^[ée]pisode"), "Épisode"),
                                art = com.tvstream.app.data.Tmdb.episodeNumber(ep)?.let { epArt[it] },
                                fallback = tm?.backdrop?.replace("/w1280/", "/w300/") ?: posterImg,
                                selected = i == epIdx, seen = Profiles.isSeen(d.url, lang.lang, ep.name),
                                progress = if (current) prog?.fraction else null,
                                onClick = { epIdx = i; focusPlayersTick++ },
                                focusRequester = focusFor(key), requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key },
                            )
                        }
                    }
                }

                // ---- Lecteurs
                if (soon) {
                    RowTitle("Prochainement")
                    Text("Ce film n'est pas encore disponible." + (releaseText(tm?.release)?.let { " $it" } ?: "") + "\n" +
                        (if (waiting) (if (isTvUi) "Il s'affichera sur l'accueil dès qu'on pourra le regarder." else "Tu recevras une notification dès qu'on pourra le regarder.")
                        else if (isTvUi) "Choisis « Me prévenir à sa sortie » : il s'affichera sur l'accueil dès qu'on pourra le regarder."
                        else "Choisis « Me prévenir à sa sortie » : tu recevras une notification dès qu'on pourra le regarder."),
                        color = TvColors.Text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = pad, vertical = 8.dp))
                } else RowTitle(
                    when {
                        epLoading -> "Lecteurs · chargement…"
                        d.langs.isNotEmpty() && episode == null -> "Lecteurs (choisis un épisode)"
                        bestPlayer >= 0 -> "Lecteurs · ★ le plus fiable chez toi"
                        else -> "Lecteurs"
                    }
                )
                if (players.isEmpty()) {
                    if (!soon && !(d.langs.isNotEmpty() && episode == null)) Text("Aucun lecteur détecté automatiquement sur cette page.", color = TvColors.TextDim,
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = pad, vertical = 8.dp))
                } else {
                    TvLazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = rowPadding) {
                        itemsIndexed(players, key = { i, p -> "$i|${p.url ?: p.click?.selector}" }) { i, p ->
                            val key = "player|$i"
                            Chip(
                                "▶  ${p.name}" + if (i == bestPlayer) "  ★" else "", { play(i, p) },
                                focusRequester = focusFor(key) ?: if (i == 0) firstPlayerFocus else null,
                                requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key },
                            )
                        }
                    }
                }

                // ---- Fluxora (1080p) : VF seulement (la VOSTFR a son lecteur 4K juste dessous)
                if (fluxoraVf != null) {
                    RowTitle("1080p · VF")
                    Text("Haute qualité, doublé en français. Si le titre n'est pas encore disponible, essaie un lecteur du site.",
                        color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = pad, end = pad, top = 4.dp))
                    Row((if (isTvUi) Modifier.keepSides() else Modifier).padding(rowPadding)) {
                        val key = "fluxora_vf"
                        Chip("▶  Lire en 1080p · VF", { play(players.size + 1, fluxoraVf) },
                            requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key })
                    }
                }
                // ---- 4K VOSTFR (Vidora)
                if (vidora != null) {
                    RowTitle("4K · VOSTFR")
                    Text("Audio original. Choisis les sous-titres français dans le lecteur (icône sous-titres / ⚙ en bas à droite).",
                        color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = pad, end = pad, top = 4.dp))
                    Row((if (isTvUi) Modifier.keepSides() else Modifier).padding(rowPadding)) {
                        val key = "vidora"
                        Chip("▶  Lire en 4K · VOSTFR", { play(players.size, vidora) },
                            requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key })
                    }
                }

                // ---- Distribution
                tm?.cast?.takeIf { it.isNotEmpty() && !isAnimePage }?.let { cast ->
                    RowTitle("Distribution")
                    TvLazyRow(contentPadding = rowPadding, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(if (isTvUi) minOf(cast.size, 9) else cast.size) { i -> CastItem(cast[i], 64.dp) }
                    }
                }

                // ---- Infos et options
                val infos = d.info.filterNot { isAnimePage && it.first.lowercase().startsWith("acteur") }.take(4)
                RowTitle("Plus d'infos")
                Column(Modifier.padding(horizontal = pad, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    infos.forEach { (k, value) ->
                        Row {
                            Text(k.trim().trimEnd(':').trim(), color = TvColors.Text.copy(alpha = 0.65f), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(130.dp))
                            Text(value, color = TvColors.Text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                TvLazyRow(contentPadding = rowPadding, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Chip("Ouvrir la page en mode web", { PlayerActivity.start(ctx, d.url, Prefs.baseUrl, PlayerActivity.MODE_WEB, d.title) },
                            focusRequester = focusFor("web"), requestInitialFocus = wantsFocus("web"), onFocused = { entry.focusKey = "web" })
                    }
                    if (prog != null) item {
                        Chip("Retirer de Reprendre", { Profiles.removeProgress(d.url) }, onFocused = { entry.focusKey = "web" })
                    }
                }
        }
    }

    val infoLine = listOfNotNull(d.year, d.duration, (tm?.genres?.takeIf { it.isNotEmpty() }
        ?: d.genres.filterNot { it.lowercase() in setOf("film", "films", "series", "séries", "vf", "vostfr", "exclue") }).take(2).joinToString(", ").ifEmpty { null })
    val synopsis = d.synopsis ?: tm?.overview

    if (!isTvUi) {
        // ---- Téléphone : une seule colonne qui défile
        var picker by remember { mutableStateOf(false) }
        var more by remember { mutableStateOf(false) }
        val castButtons: @Composable () -> Unit = {
            // Caster : envoyer la lecture sur la TV (même Wi-Fi)
            val t = com.tvstream.app.data.Cast.target
            Chip(if (t == null) "Regarder sur la TV" else "Relié à la TV", { picker = true }, selected = t != null)
            if (t != null) {
                Chip("Télécommande", { nav.push(com.tvstream.app.ui.Screen.Remote) })
                Chip("Déconnecter", { com.tvstream.app.data.Cast.disconnect() })
            }
        }
        val synopsisText: @Composable () -> Unit = {
            synopsis?.let {
                Text(it, color = TvColors.Text, style = MaterialTheme.typography.bodyLarge, maxLines = if (more) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable(onClickLabel = "Lire la suite") { more = !more }.padding(vertical = 16.dp))
            }
        }
        Box(Modifier.fillMaxSize().ambientBackground(halo = false)) {
            if (wide) {
                // tablette à l'horizontale : image large derrière, texte à gauche
                val fade = { (scroll.value / (300f * density.density)).coerceIn(0f, 1f) }
                if (backImg != null) DetailBackdrop(backImg, tm?.backdrop != null, fade)
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 40.dp)) {
                    val minH = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.62f).dp
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = com.tvstream.app.ui.LocalDims.current.pad).padding(top = 64.dp).heightIn(min = minH),
                        horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            if (tm?.logo != null) AsyncImage(tm?.logo, d.title, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                                modifier = Modifier.width(380.dp).height(124.dp))
                            else Text(com.tvstream.app.data.Tmdb.cleanTitle(d.title), fontSize = 42.sp, lineHeight = 45.sp, fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.5).sp, color = TvColors.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            InfoLine(tm?.rating, listOfNotNull(if (d.langs.isNotEmpty() && !special) "Saison $season" else null) + infoLine, Modifier.padding(top = 16.dp))
                            if (!soon) QualityRow(d, Modifier.padding(top = 12.dp))
                            Box(Modifier.widthIn(max = 600.dp)) { synopsisText() }
                            Box(Modifier.widthIn(max = 520.dp).padding(bottom = 12.dp)) { actions { castButtons() } }
                        }
                        // l'affiche seulement s'il n'y a pas d'image large (sinon elle la cache)
                        if (tmDone && tm?.backdrop == null) DetailPoster(posterImg, d.title, Modifier.padding(bottom = 12.dp).width(240.dp).height(360.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.06f)))
                    }
                    body()
                }
            } else Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 32.dp + com.tvstream.app.ui.LocalDims.current.bottomInset)) {
                PhoneHeader(posterImg, d.title) {
                    Column {
                        Text(com.tvstream.app.data.Tmdb.cleanTitle(d.title), fontSize = 32.sp, lineHeight = 35.sp, fontWeight = FontWeight.ExtraBold,
                            color = TvColors.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        InfoLine(tm?.rating, infoLine, Modifier.padding(top = 8.dp))
                    }
                }
                Column(Modifier.padding(horizontal = 16.dp)) {
                    if (!soon) QualityRow(d, Modifier.padding(top = 12.dp))
                    Box(Modifier.padding(top = 16.dp)) {
                        actions { castButtons() }
                    }
                    synopsisText()
                }
                body()
            }
            Box(Modifier.statusBarsPadding().padding(12.dp).size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black.copy(alpha = 0.65f))
                .clickable(onClickLabel = "Retour") { nav.pop() }, contentAlignment = Alignment.Center) {
                com.tvstream.app.ui.components.LineIcon(com.tvstream.app.ui.components.Ico.BACK, TvColors.Text)
            }
        }
        if (picker) androidx.compose.ui.window.Dialog(onDismissRequest = { picker = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            CastPicker { picker = false }
        }
        return
    }

    // ---- TV : image plein écran, tout l'essentiel visible dès l'ouverture, le reste en descendant
    val calm = remember(density) { CalmScroll(90 * density.density, 70 * density.density) }
    Box(Modifier.fillMaxSize()) {
        val fade = { (scroll.value / (260f * density.density)).coerceIn(0f, 1f) }
        if (backImg != null) DetailBackdrop(backImg, tm?.backdrop != null, fade) else Box(Modifier.fillMaxSize().ambientBackground())
        val follow = com.tvstream.app.ui.components.rememberTvScroll(scroll, cards = true) { y, h, page -> calm.calculateScrollDistance(y, h, page) }
        com.tvstream.app.ui.components.TvScrollPage(follow, rows = calm) {
            Column(Modifier.fillMaxSize().tvPage(follow).verticalScroll(scroll).padding(bottom = 40.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, top = 34.dp)) {
                    Column(Modifier.weight(1f).heightIn(min = 340.dp)) {
                        com.tvstream.app.ui.components.ArasakaWordmark(Modifier.height(20.dp).width(124.dp))
                        Spacer(Modifier.height(22.dp))
                        Box(Modifier.height(104.dp), contentAlignment = Alignment.BottomStart) {
                            // logo du titre (TMDB) comme sur les plateformes ; sinon le titre en texte
                            if (tm?.logo != null) AsyncImage(tm?.logo, d.title, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                                modifier = Modifier.width(330.dp).height(100.dp))
                            else if (tmDone) Text(com.tvstream.app.data.Tmdb.cleanTitle(d.title), fontSize = 42.sp, lineHeight = 45.sp, fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.5).sp, color = TvColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        InfoLine(tm?.rating, listOfNotNull(if (d.langs.isNotEmpty()) "Saison $season" else null) + infoLine, Modifier.padding(top = 14.dp))
                        if (!soon) QualityRow(d, Modifier.padding(top = 10.dp))
                        synopsis?.let {
                            Text(it, color = TvColors.Text, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 10.dp).widthIn(max = 500.dp))
                        }
                        // ▲ jusqu'ici : on revoit toujours le haut de la fiche en entier
                        Box(Modifier.padding(top = 18.dp, bottom = 10.dp).tvAnchor(follow) { _, _, _ -> -scroll.value.toFloat() }) {
                            androidx.compose.runtime.CompositionLocalProvider(com.tvstream.app.ui.components.LocalTvScroll provides null) { actions {} }
                        }
                    }
                    // pas d'image large : l'affiche entière à droite
                    if (tmDone && tm?.backdrop == null) DetailPoster(posterImg, d.title,
                        Modifier.padding(top = 10.dp).width(200.dp).height(300.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)))
                }
                body()
            }
        }
    }
}

/** « 2026-12-25 » → « Sortie au cinéma le 25 décembre 2026. » */
private fun releaseText(iso: String?): String? = runCatching {
    val date = java.time.LocalDate.parse(iso!!)
    (if (date.isAfter(java.time.LocalDate.now())) "Sortie au cinéma le " else "Au cinéma depuis le ") +
        date.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.FRANCE)) + "."
}.getOrNull()

/** Vignette d'épisode : image, numéro, titre ; barre de progression, « Vu », et contour quand il est choisi. */
@Composable
private fun EpisodeCard(
    name: String, art: com.tvstream.app.data.Tmdb.EpisodeArt?, fallback: String?, selected: Boolean, seen: Boolean, progress: Float?,
    onClick: () -> Unit, focusRequester: FocusRequester?, requestInitialFocus: Boolean, onFocused: () -> Unit,
) {
    val w = if (com.tvstream.app.ui.LocalIsTv.current) 184.dp else if (com.tvstream.app.ui.LocalWide.current) 232.dp else 196.dp
    val accent = com.tvstream.app.ui.theme.Ambient.tint.accent
    Column(Modifier.width(w)) {
        com.tvstream.app.ui.components.TvFocusable(onClick, Modifier.width(w).height(w * 0.5625f), RoundedCornerShape(12.dp), 1.05f,
            focusRequester = focusRequester, requestInitialFocus = requestInitialFocus, onFocused = onFocused) {
            AsyncImage(art?.still ?: fallback, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.07f)).alpha(if (seen && !selected) 0.55f else 1f))
            if (seen) Box(Modifier.align(Alignment.TopEnd).padding(7.dp)) { SeenBadge() }
            if (progress != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = 0.55f))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(5.dp).background(accent))
            }
        }
        Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = if (selected) accent else TvColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        art?.title?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Acteur : photo ronde, nom, rôle. */
@Composable
private fun CastItem(p: com.tvstream.app.data.Tmdb.Person, size: androidx.compose.ui.unit.Dp) {
    Column(Modifier.width(size + 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AsyncImage(p.photo, p.name, contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape).background(TvColors.SurfaceHi))
        Text(p.name, color = TvColors.Text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        p.character?.let {
            Text(it, color = TvColors.TextDim, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** Qualité de la vidéo (« HDLight », « 1080p »…) et version (« TrueFrench », « VOSTFR »…) lues sur la fiche. */
@Composable
private fun QualityRow(d: com.tvstream.app.data.Detail, modifier: Modifier = Modifier, center: Boolean = false) {
    val pills = listOfNotNull(d.quality?.let { it }, d.version?.let { it })
    if (pills.isEmpty()) return
    Row(modifier, horizontalArrangement = if (center) Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(8.dp)) {
        pills.forEachIndexed { i, p ->
            Text(p, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                color = TvColors.Text,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 5.dp))
        }
    }
}

@Composable
private fun RowTitle(t: String, count: String? = null) {
    Row(Modifier.padding(start = com.tvstream.app.ui.LocalDims.current.pad, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = TvColors.Text)
        if (count != null) Text(count, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim, modifier = Modifier.padding(start = 12.dp))
    }
}
