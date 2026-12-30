package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import com.tvstream.app.ui.components.TvLazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.Follow
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Repository
import com.tvstream.app.data.Section
import com.tvstream.app.data.Titles
import com.tvstream.app.data.Tmdb
import com.tvstream.app.data.WatchMeta
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.LocalDims
import com.tvstream.app.ui.LocalIsTv
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.ErrorView
import com.tvstream.app.ui.components.Loading
import com.tvstream.app.ui.components.PosterCard
import com.tvstream.app.ui.components.rememberRowEntry
import com.tvstream.app.ui.theme.TvColors

/** « Nouveau pour toi » : épisodes sortis et films attendus enfin disponibles. Ouvrir la fiche les retire. */
@Composable
internal fun NewsRow(entry: Entry) {
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val items = Follow.news()
    if (items.isEmpty()) return
    Column(Modifier.padding(top = 4.dp)) {
        Row(Modifier.padding(horizontal = LocalDims.current.pad), verticalAlignment = Alignment.CenterVertically) {
            Text("Nouveau pour toi", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = TvColors.Text)
            Text("${items.size}", style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim, modifier = Modifier.padding(start = 12.dp))
        }
        val rowState = rememberLazyListState()
        val row = rememberRowEntry(rowState, entry.focusKey) { it.startsWith("n|") }
        TvLazyRow(row.modifier, rowState, horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = LocalDims.current.pad, vertical = if (LocalIsTv.current) 16.dp else 12.dp)) {
            itemsIndexed(items, key = { _, it -> "n|" + it.url }) { i, it ->
                val key = "n|${it.url}"
                PosterCard(MediaItem(it.url, Tmdb.cleanTitle(it.title), it.poster.orEmpty(), subtitle = it.note),
                    onClick = { nav.push(Screen.Detail(it.url, it.title, it.poster)) },
                    focusRequester = row.at(key, i), requestInitialFocus = entry.focusKey == key, onFocused = { entry.focusKey = key; row.focused(key) })
            }
        }
    }
}

/** « Prochainement » : films annoncés par le site, à suivre pour être prévenu de leur sortie. */
@Composable
internal fun SoonRow(entry: Entry) {
    val items by produceState(emptyList<MediaItem>(), Prefs.baseUrl, Prefs.version) { value = runCatching { Repository.soon() }.getOrDefault(emptyList()) }
    if (items.size >= 3) SectionRow(entry, 900, Section("Prochainement", items.map { it.copy(badges = emptyList(), subtitle = null) }.take(20), Follow.soonPage(Prefs.baseUrl)))
}

/** Conseils gardés pendant que l'app est ouverte : l'accueil les retrouve tout de suite. */
private val advised = java.util.concurrent.ConcurrentHashMap<String, List<Pair<String, List<Tmdb.Advice>>>>()

/** Titres introuvables sur le site : plus proposés. */
private fun missing() = Prefs.getString("advice_missing").orEmpty().split('\n').filter { it.isNotEmpty() }

/** « Parce que tu as regardé… » : titres proches des deux derniers regardés par ce profil. */
@Composable
internal fun BecauseRows(entry: Entry) {
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val profile = Profiles.current?.id ?: return
    // recalculé quand le dernier titre regardé change, pas à chaque minute de lecture
    val last = remember(v) { (Profiles.progressList().map { it.meta } + Profiles.seenFilms().filter { it.addedAt > 0 }.map { WatchMeta(it.url, it.title, it.poster, false) }).distinctBy { it.pageUrl } }
    val seeds = last.take(2)
    val key = profile + seeds.joinToString { it.pageUrl }
    val rows by produceState(advised[key].orEmpty(), key) {
        advised[key]?.let { value = it; return@produceState }
        val known = last.map { Titles.norm(Tmdb.cleanTitle(it.title)) }.toHashSet()
        val used = missing().toHashSet()
        val out = seeds.mapNotNull { m ->
            val info = runCatching { Tmdb.forWatch(m)?.first }.getOrNull() ?: return@mapNotNull null
            val list = Tmdb.advice(info).filter { Titles.norm(it.item.title) !in known && it.item.url !in used }.onEach { used += it.item.url }.take(15)
            if (list.size >= 3) Tmdb.cleanTitle(m.title) to list else null
        }
        if (out.isNotEmpty()) advised[key] = out
        value = out
    }
    Column {
        rows.forEachIndexed { i, (title, list) ->
            SectionRow(entry, 910 + i, Section("Parce que tu as regardé $title", list.map { it.item }), open = { item ->
                list.firstOrNull { it.item.url == item.url }?.let { nav.push(Screen.Find(item.title, item.url, it.tv)) }
            })
        }
    }
}

/** Titre conseillé : cherché sur le site, puis sa fiche s'ouvre à la place de cet écran. */
@Composable
fun FindScreen(screen: Screen.Find) {
    val nav = LocalNav.current
    var attempt by remember { mutableStateOf(0) }
    var problem by remember(attempt) { mutableStateOf<String?>(null) }
    var absent by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        val r = runCatching { kotlinx.coroutines.withTimeout(40_000) { Repository.search(screen.title) } }
        val hit = r.getOrNull()?.let { Titles.best(it.items, screen.title, screen.tv) }
        when {
            hit != null -> nav.replace(Screen.Detail(hit.url, hit.title, hit.poster))
            r.isFailure -> problem = "La recherche n'a pas répondu."
            else -> {
                absent = true
                Prefs.putString("advice_missing", (missing() + screen.id).distinct().takeLast(200).joinToString("\n"))
                advised.keys.toList().forEach { k -> advised.computeIfPresent(k) { _, rows -> rows.map { (t, l) -> t to l.filterNot { it.item.url == screen.id } }.filter { it.second.isNotEmpty() } } }
                problem = "« ${screen.title} » n'est pas sur le site pour l'instant."
            }
        }
    }
    val p = problem
    if (p == null) Loading() else ErrorView(p, listOfNotNull(
        if (absent) null else "Réessayer" to { attempt++; Unit },
        "Voir la recherche" to { nav.replace(Screen.Search); nav.current.cache["pq"] = screen.title },
        "Retour" to { nav.pop(); Unit },
    ))
}