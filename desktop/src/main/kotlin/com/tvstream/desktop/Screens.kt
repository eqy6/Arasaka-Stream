package com.tvstream.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.tvstream.app.data.Detail
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Tmdb
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ======================================================================= données TMDB pour l'interface

/** Affiche TMDB si connue (sinon cadre vide le temps de la première réponse, puis TMDB ou site). */
@Composable
fun rememberPoster(item: MediaItem): String? {
    val known = remember(item.url) { Tmdb.cachedPosterState(item.url) }
    var p by remember(item.url) { mutableStateOf(if (known == null) null else known.ifEmpty { item.poster }) }
    if (known == null) LaunchedEffect(item.url) { p = Tmdb.poster(item) ?: item.poster }
    return p
}

@Composable
fun rememberInfo(url: String): Tmdb.Info? {
    val info by produceState<Tmdb.Info?>(null, url) { value = Repo.tmdbFor(url) }
    return info
}

@Composable
fun rememberDetail(url: String): Detail? {
    val d by produceState<Detail?>(null, url) { value = runCatching { Repo.detail(url) }.getOrNull() }
    return d
}

private fun fmtRating(r: Double) = String.format(java.util.Locale.FRANCE, "%.1f", r)

@Composable
fun Loading(modifier: Modifier = Modifier) = Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    CircularProgressIndicator(color = C.Accent, strokeWidth = 3.dp, modifier = Modifier.size(42.dp))
}

@Composable
fun Note(r: Double) {
    if (r <= 0) return
    Text("★ " + fmtRating(r), color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
}

// ======================================================================= accueil

@Composable
fun HomeScreen(nav: Nav, anime: Boolean = false) {
    val home by produceState<com.tvstream.app.data.HomeData?>(null, anime) {
        value = runCatching { if (anime) Repo.animeHome() else Repo.home() }.getOrNull()
    }
    val h = home ?: return Loading()
    val heroItems = remember(h) {
        h.sections.firstOrNull { s -> s.items.count { it.poster != null } >= 3 }?.items?.filter { it.poster != null }?.take(8).orEmpty()
    }
    // « Top 10 » à droite du bandeau : une rangée « TOP » du site s'il y en a une, sinon la 2e rangée
    val top10 = remember(h) {
        (h.sections.firstOrNull { it.title.contains("top", true) } ?: h.sections.getOrNull(1))?.let { it.title to it.items.take(10) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
        item { if (heroItems.isNotEmpty()) Hero(nav, heroItems, top10) }
        // « Reprendre » du profil
        item { ResumeShelf(nav) }
        items(h.sections.filter { it.items.isNotEmpty() }) { s -> Shelf(nav, s.title, s.items) }
    }
}

@Composable
private fun Hero(nav: Nav, items: List<MediaItem>, top10: Pair<String, List<MediaItem>>?) {
    var idx by remember { mutableIntStateOf(0) }
    LaunchedEffect(items) { while (true) { delay(9000); idx = (idx + 1) % items.size } }
    val item = items[idx % items.size]
    BoxWithConstraints(Modifier.fillMaxWidth().height(640.dp)) {
        val wide = maxWidth > 1150.dp
        Crossfade(item, animationSpec = tween(900), label = "heroBg") { it ->
            val info = rememberInfo(it.url)
            Box(Modifier.fillMaxSize()) {
                val img = info?.backdrop
                if (img != null) AsyncImage(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                // voiles : gauche (lecture du texte) et bas (fondu dans la page)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to C.Bg.copy(alpha = 0.92f), 0.45f to C.Bg.copy(alpha = 0.35f), 0.75f to Color.Transparent)))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to C.Bg.copy(alpha = 0.35f), 0.25f to Color.Transparent, 0.7f to Color.Transparent, 1f to C.Bg)))
            }
        }
        Crossfade(item, animationSpec = tween(600), label = "heroText", modifier = Modifier.align(Alignment.BottomStart)) { it ->
            val info = rememberInfo(it.url)
            val d = rememberDetail(it.url)
            Column(Modifier.padding(start = 56.dp, bottom = 70.dp).widthIn(max = 600.dp)) {
                Text("À LA UNE", color = C.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.height(10.dp))
                TitleOrLogo(info?.logo, it.title, 110.dp, 46.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    info?.let { i -> Note(i.rating) }
                    val meta = listOfNotNull(info?.year ?: d?.year, d?.duration, (info?.genres?.takeIf { g -> g.isNotEmpty() } ?: d?.genres)?.take(3)?.joinToString(" · "))
                    Text(meta.joinToString("  ·  "), color = C.Dim, fontSize = 14.sp)
                }
                (info?.overview ?: d?.synopsis)?.let { o ->
                    Spacer(Modifier.height(12.dp))
                    Text(o, color = C.Text.copy(alpha = 0.88f), fontSize = 15.sp, lineHeight = 22.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("▶  Regarder", primary = true) { nav.push(Screen.Detail(it.url, it.title)) }
                    Pill("ⓘ  Plus d'infos") { nav.push(Screen.Detail(it.url, it.title)) }
                }
            }
        }
        // points du carrousel
        Row(Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = 34.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.indices.forEach { i ->
                val on = i == idx % items.size
                Box(Modifier.height(4.dp).width(if (on) 22.dp else 8.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (on) C.Text else C.Dim.copy(alpha = 0.45f)).clickable { idx = i })
            }
        }
        if (wide && top10 != null) Top10(nav, top10.first, top10.second, Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 34.dp))
    }
}

@Composable
private fun TitleOrLogo(logo: String?, title: String, h: Dp, size: androidx.compose.ui.unit.TextUnit) {
    if (logo != null) AsyncImage(logo, title, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
        modifier = Modifier.height(h).widthIn(max = 460.dp))
    else Text(title, color = Color.White, fontSize = size, fontWeight = FontWeight.Black, lineHeight = size * 1.05, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** Colonne « Top 10 » : numéro, vignette, titre. */
@Composable
private fun Top10(nav: Nav, title: String, items: List<MediaItem>, modifier: Modifier) {
    Column(modifier.width(330.dp).clip(RoundedCornerShape(18.dp)).background(C.Panel.copy(alpha = 0.72f))
        .border(1.dp, C.Line, RoundedCornerShape(18.dp)).padding(16.dp)) {
        Text("Top 10", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(title, color = C.Dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        items.forEachIndexed { i, it ->
            val hover = remember { MutableInteractionSource() }
            val hovered by hover.collectIsHoveredAsState()
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (hovered) Color.White.copy(alpha = 0.06f) else Color.Transparent)
                .hoverable(hover).clickable { nav.push(Screen.Detail(it.url, it.title)) }.pointerHoverIcon(PointerIcon.Hand).padding(vertical = 2.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", color = C.Text.copy(alpha = 0.85f), fontSize = 22.sp, fontWeight = FontWeight.Black, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    modifier = Modifier.width(34.dp))
                AsyncImage(rememberPoster(it), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(30.dp).height(44.dp).clip(RoundedCornerShape(5.dp)).background(C.Card))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(it.title, color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    it.subtitle?.let { s -> Text(s, color = C.Dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

/** Rangée horizontale d'affiches. */
@Composable
private fun Shelf(nav: Nav, title: String, items: List<MediaItem>) {
    Column(Modifier.padding(top = 26.dp)) {
        Text(title, color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 56.dp, bottom = 12.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(items, key = { it.url }) { PosterCard(it, 168.dp) { nav.push(Screen.Detail(it.url, it.title)) } }
        }
    }
}

private fun fmtTime(sec: Double): String {
    val t = sec.toInt(); val h = t / 3600; val m = (t % 3600) / 60; val r = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
}

@Composable
private fun ResumeShelf(nav: Nav) {
    @Suppress("UNUSED_VARIABLE") val v = com.tvstream.app.data.Profiles.version
    val list = com.tvstream.app.data.Profiles.progressList()
    if (list.isEmpty()) return
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.padding(top = 26.dp)) {
        Text("Reprendre · ${com.tvstream.app.data.Profiles.current?.name.orEmpty()}", color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 56.dp, bottom = 12.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(list, key = { it.meta.pageUrl }) { p ->
                val sub = when {
                    p.completed && p.meta.series -> "Épisode suivant"
                    p.meta.episode != null -> "${p.meta.episode} · ${fmtTime(p.position)}"
                    else -> "Reprendre à ${fmtTime(p.position)}"
                }
                Column(Modifier.width(168.dp)) {
                    PosterCard(MediaItem(p.meta.pageUrl, p.meta.title, p.meta.poster, emptyList(), sub), 168.dp) {
                        scope.launch { resumeRequest(p)?.let { nav.push(Screen.Player(it)) } ?: nav.push(Screen.Detail(p.meta.pageUrl, p.meta.title)) }
                    }
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(C.Card)) {
                        Box(Modifier.fillMaxWidth(p.fraction).height(3.dp).background(C.Accent))
                    }
                }
            }
        }
    }
}

@Composable
fun PosterCard(item: MediaItem, width: Dp, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hovered) 1.05f else 1f, tween(160), label = "card")
    Column(Modifier.width(width).hoverable(hover).clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(12.dp)).background(C.Card)
            .border(if (hovered) 2.dp else 0.dp, if (hovered) Color.White.copy(alpha = 0.85f) else Color.Transparent, RoundedCornerShape(12.dp))) {
            AsyncImage(rememberPoster(item), item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Row(Modifier.padding(7.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                item.badges.take(2).forEach { b ->
                    Text(b, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(when (b.uppercase()) {
                            "VF", "FRENCH" -> Color(0xFF2563EB); "VOSTFR" -> Color(0xFFF59E0B); else -> C.Accent
                        }).padding(horizontal = 5.dp, vertical = 1.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(item.title, color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        item.subtitle?.let { Text(it, color = C.Dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

// ======================================================================= grille (Films, Séries…)

@Composable
fun BrowseScreen(nav: Nav, s: Screen.Browse) {
    val page by produceState<com.tvstream.app.data.PageData?>(null, s.url) { value = runCatching { Repo.page(s.url) }.getOrNull() }
    val p = page ?: return Loading()
    LazyVerticalGrid(GridCells.Adaptive(170.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 56.dp, end = 56.dp, top = 40.dp, bottom = 60.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Column {
                Text(s.title, color = C.Text, fontSize = 34.sp, fontWeight = FontWeight.Black)
                Text("${p.items.size} titres", color = C.Dim, fontSize = 14.sp)
            }
        }
        items(p.items, key = { it.url }) { PosterCard(it, 170.dp) { nav.push(Screen.Detail(it.url, it.title)) } }
    }
}

// ======================================================================= fiche

@Composable
fun DetailScreen(nav: Nav, s: Screen.Detail) {
    val d = rememberDetail(s.url) ?: return Loading()
    val info = rememberInfo(s.url)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var langIdx by remember(d.url) { mutableIntStateOf(d.langs.indexOfFirst { it.lang == "VF" }.coerceAtLeast(0)) }
    var epIdx by remember(d.url) { mutableIntStateOf(0) }
    val lang = d.langs.getOrNull(langIdx)
    val episode = lang?.episodes?.getOrNull(epIdx)
    // lecteurs : ceux de la fiche (film) ou de l'épisode choisi (sur la fiche ou sur la page de l'épisode)
    val players by produceState(if (d.langs.isEmpty()) d.players else episode?.players.orEmpty(), d.url, langIdx, epIdx) {
        if (d.langs.isNotEmpty() && episode != null && episode.players.isEmpty() && episode.pageUrl != null)
            value = runCatching { Repo.detail(episode.pageUrl!!).players }.getOrDefault(emptyList())
    }
    val vidora = Tmdb.vidoraPlayer(info, d, episode)
    // lecture suivie par le profil (Reprendre, déjà vu, épisode suivant), comme sur la TV
    fun play(i: Int, p: com.tvstream.app.data.Player) {
        val epPage = episode?.pageUrl?.takeIf { episode.players.isEmpty() }
        val meta = buildMeta(d, lang, epIdx, episode, i, p, epPage)
        nav.push(Screen.Player(PlayRequest.of(meta, resumeSeekFor(meta))))
    }
    @Suppress("UNUSED_VARIABLE") val pv = com.tvstream.app.data.Profiles.version
    val prog = com.tvstream.app.data.Profiles.progressFor(d.url)
    Box(Modifier.fillMaxSize()) {
        // grande image de fond en haut, fondue dans la page
        Box(Modifier.fillMaxWidth().height(640.dp)) {
            info?.backdrop?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to C.Bg.copy(alpha = 0.9f), 0.5f to C.Bg.copy(alpha = 0.3f), 0.8f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 1f to C.Bg)))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 56.dp, end = 56.dp, bottom = 60.dp)) {
            Text("‹  Retour", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(top = 26.dp).clip(CircleShape)
                .clickable { nav.pop() }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 6.dp, vertical = 4.dp))
            Spacer(Modifier.height(210.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).widthIn(max = 720.dp)) {
                    TitleOrLogo(info?.logo, d.title, 130.dp, 52.sp)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        info?.let { Note(it.rating) }
                        val meta = listOfNotNull(info?.year ?: d.year, d.duration, d.langs.firstOrNull()?.let { "${it.episodes.size} épisodes" })
                        Text(meta.joinToString("  ·  "), color = C.Text, fontSize = 15.sp)
                    }
                    val genres = info?.genres?.takeIf { it.isNotEmpty() } ?: d.genres
                    if (genres.isNotEmpty()) Text(genres.take(4).joinToString("  ·  "), color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (prog != null) {
                            val label = if (prog.completed) "▶  Épisode suivant" else "▶  Reprendre à " + fmtTime(prog.position)
                            Pill(label, primary = true) { scope.launch { resumeRequest(prog)?.let { nav.push(Screen.Player(it)) } } }
                        } else Pill("▶  Regarder", primary = true) { players.firstOrNull()?.let { play(0, it) } }
                        val listed = com.tvstream.app.data.Profiles.inList(d.url)
                        Pill(if (listed) "✓  Dans ma liste" else "+  Ma liste") {
                            com.tvstream.app.data.Profiles.toggleList(d.url, d.title, info?.poster ?: d.poster)
                        }
                    }
                    (d.synopsis ?: info?.overview)?.let {
                        Text(it, color = C.Text.copy(alpha = 0.88f), fontSize = 15.sp, lineHeight = 23.sp, modifier = Modifier.padding(top = 18.dp))
                    }
                }
                Spacer(Modifier.width(40.dp))
                InfoBox(d)
            }

            // distribution (pas pour les animés)
            val cast = info?.cast.orEmpty()
            if (cast.isNotEmpty() && !Repo.isAnime(d.url)) {
                SectionTitle("Distribution")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    items(cast) { p ->
                        Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            AsyncImage(p.photo, p.name, contentScale = ContentScale.Crop, modifier = Modifier.size(84.dp).clip(CircleShape).background(C.Card))
                            Text(p.name, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            p.character?.let { Text(it, color = C.Dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }

            // épisodes : langues puis liste verticale numérotée
            if (d.langs.isNotEmpty()) {
                SectionTitle("Épisodes")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    d.langs.forEachIndexed { i, g ->
                        Pill("${g.lang}  (${g.episodes.size})", primary = i == langIdx) { langIdx = i; epIdx = 0 }
                    }
                }
                Spacer(Modifier.height(14.dp))
                val eps = d.langs.getOrNull(langIdx)?.episodes.orEmpty()
                Column(Modifier.widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    eps.forEachIndexed { i, ep -> EpisodeRow(i, ep.name, info?.backdrop, i == epIdx) { epIdx = i } }
                }
            }

            SectionTitle(if (d.langs.isNotEmpty()) "Lecteurs · ${episode?.name ?: ""}" else "Lecteurs")
            if (players.isEmpty()) Text("Aucun lecteur trouvé sur la page.", color = C.Dim, fontSize = 14.sp)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                players.forEachIndexed { i, p -> Pill("▶  ${p.name}") { play(i, p) } }
            }
            if (vidora != null) {
                SectionTitle("4K · VOSTFR")
                Text("Audio original. Choisis les sous-titres français dans le lecteur (icône sous-titres / ⚙ en bas à droite).", color = C.Dim, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Pill("▶  Lire en 4K · VOSTFR") { play(players.size, vidora) }
            }
        }
    }
}

@Composable
private fun SectionTitle(t: String) =
    Text(t, color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 34.dp, bottom = 14.dp))

/** Petit encadré d'infos à droite (durée, sortie, qualité, version). */
@Composable
private fun InfoBox(d: Detail) {
    val rows = buildList {
        d.duration?.let { add("Durée" to it) }
        d.year?.let { add("Sortie" to it) }
        d.quality?.let { add("Qualité" to it) }
        d.version?.let { add("Version" to it) }
    }
    if (rows.isEmpty()) return
    Column(Modifier.width(260.dp).clip(RoundedCornerShape(14.dp)).background(C.Panel.copy(alpha = 0.75f))
        .border(1.dp, C.Line, RoundedCornerShape(14.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { (k, v) ->
            Row { Text(k, color = C.Dim, fontSize = 13.sp, modifier = Modifier.width(80.dp)); Text(v, color = C.Text, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun EpisodeRow(i: Int, name: String, thumb: String?, selected: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(if (selected) Color.White.copy(alpha = 0.09f) else if (hovered) Color.White.copy(alpha = 0.05f) else Color.Transparent)
        .hoverable(hover).clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(120.dp).height(68.dp).clip(RoundedCornerShape(8.dp)).background(C.Card), contentAlignment = Alignment.Center) {
            thumb?.let { AsyncImage(it.replace("/w1280/", "/w300/"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f }) }
            Text("${i + 1}", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(16.dp))
        Text(name.replace(Regex("(?i)^[ée]pisode"), "Épisode"), color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
