package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.tvstream.app.ui.components.Badge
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
        Load.Loading -> if (!com.tvstream.app.ui.LocalIsTv.current) {
            // téléphone : affiche et titre tout de suite (plus d'écran noir entre la liste et la fiche)
            Column(Modifier.fillMaxSize()) {
                PhoneHeader(com.tvstream.app.data.Tmdb.knownInfo(screen.url)?.backdrop, null,
                    com.tvstream.app.data.Tmdb.cachedPosterState(screen.url)?.ifEmpty { screen.poster }, screen.title)
                Box(Modifier.fillMaxWidth().height(160.dp)) { Loading() }
            }
        } else Box(Modifier.fillMaxSize()) {
            // pendant le chargement : pas l'image du site (elle était remplacée par celle de TMDB juste après)
            if (!com.tvstream.app.data.Tmdb.enabled) screen.poster?.let { Backdrop(it) }
            Loading()
        }
        is Load.Error -> ErrorView(state.message, listOf(
            "Réessayer" to retry,
            "Ouvrir en mode web" to { PlayerActivity.start(ctx, screen.url, Prefs.baseUrl, PlayerActivity.MODE_WEB) },
        ))
        is Load.Ok -> DetailContent(entry, state.data)
    }
}

/** Haut de la fiche sur téléphone : image de fond, affiche, titre. */
@Composable
private fun PhoneHeader(backdrop: String?, blurred: String?, poster: String?, title: String?) {
    Box(Modifier.fillMaxWidth().height(400.dp)) {
        if (backdrop != null) AsyncImage(backdrop, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.6f))
        else if (blurred != null) AsyncImage(blurred, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(34.dp).alpha(0.5f))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to TvColors.Bg.copy(alpha = 0.2f), 0.55f to Color.Transparent, 1f to TvColors.Bg)))
        DetailPoster(poster, title, Modifier.align(Alignment.Center).statusBarsPadding().padding(top = 30.dp).width(210.dp).height(315.dp)
            .shadow(30.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(TvColors.SurfaceHi))
    }
    Text(title.orEmpty(), style = MaterialTheme.typography.headlineSmall, color = TvColors.Text, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
}

/** Affiche de la fiche : celle de la carte (déjà en mémoire) tout de suite, la même en plus grand par-dessus quand elle arrive. */
@Composable
private fun DetailPoster(url: String?, title: String?, modifier: Modifier) {
    Box(modifier) {
        // l'image de la carte est en mémoire (petite) : affichée à la première image, sans attendre la relecture
        val ctx = LocalContext.current
        AsyncImage(
            url?.let { remember(it) { coil.request.ImageRequest.Builder(ctx).data(it).placeholderMemoryCacheKey(it).crossfade(false).build() } },
            title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (url != null && "/w342/" in url)
            AsyncImage(url.replace("/w342/", "/w500/"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun Backdrop(url: String, sharp: Boolean = false) {
    // image de fond TMDB nette ; sinon (style PS4) affiche floutée, assombrie à gauche et vers le bas
    if (sharp) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.55f))
    else AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(40.dp).alpha(0.5f))
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to TvColors.Bg.copy(alpha = 0.95f), 1f to TvColors.Bg.copy(alpha = 0.35f))))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 0.9f to TvColors.Bg)))
}

@Composable
private fun DetailContent(entry: Entry, d: Detail) {
    val ctx = LocalContext.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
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
    val sitePlayers = epPlayers ?: if (d.langs.isNotEmpty() && episode == null) emptyList() else d.players
    // Vidora (4K, VO + sous-titres) : dans sa propre section, pas mélangé aux lecteurs du site
    val vidora = com.tvstream.app.data.Tmdb.vidoraPlayer(tm, d, episode)
    // Fluxora (moteur Zenix, 1080p) : VF en priorité, VOSTFR en complément. Sa propre section, comme Vidora.
    val fluxoraVf = com.tvstream.app.data.Tmdb.fluxoraPlayer(tm, d, episode, "vf")
    val fluxoraVo = com.tvstream.app.data.Tmdb.fluxoraPlayer(tm, d, episode, "vo")
    val players = sitePlayers
    LaunchedEffect(focusPlayersTick, players.size) {
        if (focusPlayersTick > 0 && players.isNotEmpty()) runCatching { firstPlayerFocus.requestFocus() }
    }

    val isTvUi = com.tvstream.app.ui.LocalIsTv.current
    /** Téléphone relié à une TV (Caster) : la lecture part sur la TV et le téléphone devient la télécommande. */
    suspend fun castOrPlay(meta: com.tvstream.app.data.WatchMeta, seek: Double) {
        if (!isTvUi && com.tvstream.app.data.Cast.target != null) {
            if (com.tvstream.app.data.Cast.play(meta, seek)) nav.push(com.tvstream.app.ui.Screen.Remote)
            else android.widget.Toast.makeText(ctx, "TV injoignable : ouvre Arasaka sur la TV (même Wi-Fi).", android.widget.Toast.LENGTH_LONG).show()
        } else com.tvstream.app.player.PlayerActivity.startWatch(ctx, meta, seek)
    }

    fun play(i: Int, p: Player) {
        val episodePage = episode?.pageUrl?.takeIf { episode.players.isEmpty() }
        val meta = buildMeta(d, lang, epIdx, episode, i, p, episodePage)
        val seek = com.tvstream.app.ui.resumeSeekFor(meta)
        scope.launch { castOrPlay(meta, seek) }
    }

    // lecteur le plus fiable sur cet appareil (vidéo qui démarre, et vite), d'après les lectures passées
    val bestPlayer = remember(players) { com.tvstream.app.data.PlayerStats.bestIndex(players.map { it.name to it.url }) }
    val filmSeen = d.langs.isEmpty() && Profiles.isFilmSeen(d.url)
    val initialTarget = when {
        entry.focusKey != null -> null
        prog != null -> "resume"
        d.langs.isNotEmpty() -> if (epIdx >= 0) "ep|$epIdx" else "ep|0"
        players.isNotEmpty() -> "player|${bestPlayer.coerceAtLeast(0)}"
        else -> "web"
    }
    // TV : la fiche s'ouvre sur son en-tête (affiche, résumé) ; ▼ ou OK mène ensuite au bouton conseillé
    val targetFocus = remember { FocusRequester() }
    fun wantsFocus(key: String) = entry.focusKey == key || (!isTvUi && initialTarget == key)
    fun focusFor(key: String) = if (initialTarget == key) targetFocus else null

    // Sections communes TV / téléphone : reprendre, langue, épisodes, lecteurs, saisons, options
    val body: @Composable () -> Unit = {
        Column {
                // ---- Reprendre
                if (prog != null) {
                    RowTitle("Continuer")
                    val label = when {
                        prog.completed && prog.meta.series -> "▶  Épisode suivant (${prog.meta.lang})"
                        prog.meta.series -> "▶  Reprendre ${prog.meta.episode} · ${prog.meta.lang} · ${fmtTime(prog.position)}"
                        else -> "▶  Reprendre à ${fmtTime(prog.position)}"
                    } + (prog.meta.playerName?.let { "  ·  $it" } ?: "")
                    Row(Modifier.padding(rowPadding), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Chip(label, { scope.launch { resumeProgress(ctx, prog) { m, seek -> castOrPlay(m, seek) } } },
                            focusRequester = focusFor("resume"), requestInitialFocus = wantsFocus("resume"), onFocused = { entry.focusKey = "resume" })
                        Chip("Retirer", { Profiles.removeProgress(d.url) })
                    }
                }

                // ---- Langue
                if (d.langs.size > 1 || (d.langs.size == 1 && d.langs[0].lang != "Épisodes")) {
                    RowTitle("Langue")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = rowPadding) {
                        itemsIndexed(d.langs) { i, g ->
                            val key = "lang|$i"
                            Chip(
                                "${g.lang}  (${g.episodes.size})", { langIdx = i; epIdx = -1 }, selected = i == langIdx,
                                requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key },
                            )
                        }
                    }
                }

                // ---- Épisodes (✓ = vu, ● = en cours)
                if (lang != null && lang.episodes.isNotEmpty()) {
                    RowTitle(if (episode != null) "Épisodes · sélection : ${episode.name}" else "Épisodes")
                    LazyRow(state = rememberLazyListState((epIdx - 1).coerceAtLeast(0)), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = rowPadding) {
                        itemsIndexed(lang.episodes, key = { i, e -> "${lang.lang}|$i|${e.name}" }) { i, ep ->
                            val key = "ep|$i"
                            val seen = Profiles.isSeen(d.url, lang.lang, ep.name)
                            val inProgress = prog != null && !prog.completed && prog.meta.episode == ep.name && prog.meta.lang == lang.lang
                            val name = ep.name.replace(Regex("(?i)^[ée]pisode"), "Épisode")
                            Chip(
                                (if (seen) "✓ " else "") + name,
                                { epIdx = i; focusPlayersTick++ },
                                selected = i == epIdx,
                                dot = inProgress, focusRequester = focusFor(key),
                                requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key },
                            )
                        }
                    }
                }

                // ---- Lecteurs
                RowTitle(
                    when {
                        epLoading -> "Lecteurs · chargement…"
                        d.langs.isNotEmpty() && episode == null -> "Lecteurs (choisis un épisode)"
                        bestPlayer >= 0 -> "Lecteurs · ★ le plus fiable chez toi"
                        else -> "Lecteurs"
                    }
                )
                if (players.isEmpty()) {
                    if (!(d.langs.isNotEmpty() && episode == null)) Text("Aucun lecteur détecté automatiquement sur cette page.", color = TvColors.TextDim,
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = rowPadding) {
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

                // ---- 4K VOSTFR (Vidora)
                if (vidora != null) {
                    RowTitle("4K · VOSTFR")
                    Text("Audio original. Choisis les sous-titres français dans le lecteur (icône sous-titres / ⚙ en bas à droite).",
                        color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp, end = 20.dp, top = 4.dp))
                    Row(Modifier.padding(rowPadding)) {
                        val key = "vidora"
                        Chip("▶  Lire en 4K · VOSTFR", { play(players.size, vidora) },
                            requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key })
                    }
                }

                // ---- Fluxora (1080p) : VF en priorité, VOSTFR si dispo
                if (fluxoraVf != null || fluxoraVo != null) {
                    RowTitle("1080p · Fluxora")
                    Text("Haute qualité. VF doublée, ou VOSTFR (version originale sous-titrée). Si le titre n'est pas encore dispo dans une langue, essaie l'autre ou un lecteur du site.",
                        color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp, end = 20.dp, top = 4.dp))
                    Row(Modifier.padding(rowPadding), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (fluxoraVf != null) {
                            val key = "fluxora_vf"
                            Chip("▶  Lire en 1080p · VF", { play(players.size + 1, fluxoraVf) },
                                requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key })
                        }
                        if (fluxoraVo != null) {
                            val key = "fluxora_vo"
                            Chip("▶  Lire en 1080p · VOSTFR", { play(players.size + 2, fluxoraVo) },
                                requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key })
                        }
                    }
                }

                // ---- Saisons
                if (d.seasons.isNotEmpty()) {
                    RowTitle("Saisons")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = rowPadding) {
                        itemsIndexed(d.seasons) { i, s ->
                            val key = "season|$i"
                            Chip(s.title, { nav.push(Screen.Detail(s.url, s.title, d.poster)) },
                                requestInitialFocus = wantsFocus(key), onFocused = { entry.focusKey = key })
                        }
                    }
                }

                RowTitle("Autres options")
                Row(Modifier.padding(rowPadding), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val listed = Profiles.inList(d.url)
                    Chip(if (listed) "✓ Dans ${Profiles.listName().lowercase().replaceFirstChar { it.uppercase() }}" else "+ ${Profiles.listName()}",
                        { Profiles.toggleList(d.url, d.title, d.poster) }, selected = listed,
                        onFocused = { entry.focusKey = "list" }, requestInitialFocus = entry.focusKey == "list")
                    if (com.tvstream.app.ui.LocalIsTv.current) Chip("Ouvrir la page en mode web", {
                        PlayerActivity.start(ctx, d.url, Prefs.baseUrl, PlayerActivity.MODE_WEB, d.title)
                    }, focusRequester = focusFor("web"), requestInitialFocus = wantsFocus("web"), onFocused = { entry.focusKey = "web" })
                }
                // ligne à part : le bouton s'affiche toujours en entier
                if (d.langs.isEmpty()) {
                    Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
                        Chip(if (filmSeen) "✕  Marquer comme non vu" else "✓  Marquer comme vu", {
                            if (filmSeen) Profiles.unmarkFilm(d.url) else Profiles.markSeen(d.url, null, null)
                        }, onFocused = { entry.focusKey = "seen" }, requestInitialFocus = entry.focusKey == "seen")
                    }
                }
                // téléphone : « mode web » sur sa propre ligne, sous les autres boutons (toujours affiché en entier)
                if (!com.tvstream.app.ui.LocalIsTv.current) {
                    Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
                        Chip("🌐  Ouvrir la page en mode web", {
                            PlayerActivity.start(ctx, d.url, Prefs.baseUrl, PlayerActivity.MODE_WEB, d.title)
                        })
                    }
                }
        }
    }

    if (!com.tvstream.app.ui.LocalIsTv.current) {
        // ---- Téléphone : une seule colonne qui défile
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp + com.tvstream.app.ui.LocalDims.current.bottomInset)) {
            PhoneHeader(tm?.backdrop, backImg, posterImg, d.title)
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (filmSeen) SeenBadge()
                    tm?.let { RatingBadge(it.rating) }
                    d.badges.take(3).forEach { Badge(it) }
                    val meta = listOfNotNull(d.year, d.duration).joinToString("  •  ")
                    if (meta.isNotEmpty()) Text(meta, color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium)
                }
                if (d.genres.isNotEmpty()) Text(d.genres.joinToString(" / "), color = TvColors.Accent, style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            }
            QualityRow(d, Modifier.fillMaxWidth().padding(top = 10.dp), center = true)
            // Caster : envoyer la lecture sur la TV (même Wi-Fi)
            var picker by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                val t = com.tvstream.app.data.Cast.target
                Chip(if (t == null) "📺  Regarder sur la TV" else "📺  TV ✓", { picker = true },
                    selected = t != null, padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp))
                if (t != null) Chip("🎮  Télécommande", { nav.push(com.tvstream.app.ui.Screen.Remote) },
                    padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp))
                // se déconnecter : les lecteurs repartent sur le téléphone
                if (t != null) Chip("✕", { com.tvstream.app.data.Cast.disconnect() },
                    padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp))
            }
            if (picker) androidx.compose.ui.window.Dialog(onDismissRequest = { picker = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                CastPicker { picker = false }
            }
            (d.synopsis ?: tm?.overview)?.let {
                Text(it, color = TvColors.Text, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp))
            }
            tm?.cast?.takeIf { it.isNotEmpty() && !isAnimePage }?.let { cast ->
                androidx.compose.foundation.lazy.LazyRow(Modifier.padding(top = 14.dp), contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(cast.size) { i -> CastItem(cast[i], 64.dp) }
                }
            }
            d.info.filterNot { isAnimePage && it.first.lowercase().startsWith("acteur") }.take(4).forEach { (k, value) ->
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)) {
                    Text(k.uppercase(), color = TvColors.TextDim, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(110.dp).padding(top = 3.dp))
                    Text(value, color = TvColors.Text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            body()
        }
        return
    }

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        backImg?.let { Backdrop(it, sharp = tm?.backdrop != null) }
        val focusMgr = androidx.compose.ui.platform.LocalFocusManager.current
        val headerFr = remember { androidx.compose.ui.focus.FocusRequester() }
        val upScope = rememberCoroutineScope()
        var headerFocused by remember { mutableStateOf(false) }
        // ouverture directe sur le haut de la fiche, sans passer par les boutons
        LaunchedEffect(Unit) { if (entry.focusKey == null) runCatching { headerFr.requestFocus() } }
        Column(Modifier.fillMaxSize()
            // ▲ sur la première rangée de boutons : rien au-dessus de sélectionnable → on remonte voir toute la fiche
            .onPreviewKeyEvent { e ->
                if (headerFocused && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                    (e.key == androidx.compose.ui.input.key.Key.DirectionDown || e.key == androidx.compose.ui.input.key.Key.DirectionCenter || e.key == androidx.compose.ui.input.key.Key.Enter)) {
                    if (entry.focusKey != null || runCatching { targetFocus.requestFocus() }.isFailure || headerFocused) focusMgr.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                    return@onPreviewKeyEvent true
                }
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || e.key != androidx.compose.ui.input.key.Key.DirectionUp) return@onPreviewKeyEvent false
                if (focusMgr.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)) return@onPreviewKeyEvent true
                upScope.launch { scroll.animateScrollTo(0) }
                runCatching { headerFr.requestFocus() }
                true
            }
            .verticalScroll(scroll).padding(bottom = 40.dp)) {
            // ---- En-tête : affiche à gauche, infos à droite (comme la PS4)
            // l'en-tête peut prendre le focus : flèche haut depuis les boutons → on remonte voir toute la fiche
            val headerScope = rememberCoroutineScope()
            Row(Modifier.padding(start = 28.dp, end = 28.dp, top = 22.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (headerFocused) Color.White.copy(alpha = 0.06f) else Color.Transparent)
                .focusRequester(headerFr)
                .onFocusChanged { f ->
                    headerFocused = f.isFocused
                    if (f.isFocused) headerScope.launch { scroll.animateScrollTo(0) }
                }
                .focusable()
                .padding(12.dp)) {
                DetailPoster(
                    posterImg, d.title,
                    Modifier.width(190.dp).height(285.dp).shadow(24.dp, RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp)).background(TvColors.SurfaceHi)
                )
                Spacer(Modifier.width(34.dp))
                Column(Modifier.weight(1f)) {
                    // logo du titre (TMDB) comme sur les plateformes ; sinon le titre en texte
                    val logo = tm?.logo
                    if (logo != null) AsyncImage(logo, d.title, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
                        modifier = Modifier.height(96.dp).fillMaxWidth(0.6f))
                    else Text(d.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Color.White,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val meta = listOfNotNull(d.year, d.duration,
                            d.langs.firstOrNull()?.let { "${it.episodes.size} épisodes" }).joinToString("  ·  ")
                        if (meta.isNotEmpty()) Text(meta, color = TvColors.Text, style = MaterialTheme.typography.titleMedium)
                        tm?.let { RatingBadge(it.rating) }
                        if (filmSeen) SeenBadge()
                        d.badges.take(3).forEach { Badge(it) }
                    }
                    if (d.genres.isNotEmpty()) {
                        Text(d.genres.joinToString("  ·  "), color = TvColors.TextDim, style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    }
                    QualityRow(d, Modifier.padding(top = 10.dp))
                    (d.synopsis ?: tm?.overview)?.let {
                        Text(it, color = TvColors.Text, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(top = 12.dp).fillMaxWidth(0.95f))
                    }
                    tm?.cast?.takeIf { it.isNotEmpty() && !isAnimePage }?.let { cast ->
                        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            cast.take(8).forEach { CastItem(it, 58.dp) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    d.info.filterNot { isAnimePage && it.first.lowercase().startsWith("acteur") }.take(2).forEach { (k, value) ->
                        Row(Modifier.padding(top = 2.dp)) {
                            Text("$k : ", color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text(value, color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.padding(start = 12.dp)) { body() }
        }
    }
}

private val rowPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp)

/** Note TMDB (★ 7,8). */
@Composable
private fun RatingBadge(r: Double) {
    if (r <= 0) return
    Text("★ " + String.format(java.util.Locale.FRANCE, "%.1f", r), color = Color(0xFFFFC94D), fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 7.dp, vertical = 2.dp))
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
    val pills = listOfNotNull(d.quality?.let { "Qualité · $it" }, d.version?.let { "Version · $it" })
    if (pills.isEmpty()) return
    Row(modifier, horizontalArrangement = if (center) Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(8.dp)) {
        pills.forEachIndexed { i, p ->
            Text(p, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                color = if (i == 0) Color(0xFF93C5FD) else TvColors.Text,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (i == 0) Color(0x293B82F6) else Color.White.copy(alpha = 0.10f))
                    .padding(horizontal = 12.dp, vertical = 5.dp))
        }
    }
}

@Composable
private fun RowTitle(t: String) {
    Text(t, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = TvColors.Text,
        modifier = Modifier.padding(start = 8.dp, top = 10.dp))
}
