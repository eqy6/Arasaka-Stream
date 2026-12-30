package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import com.tvstream.app.ui.components.tvPage
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.theme.TvColors

@Composable
fun GenresScreen(entry: Entry, screen: Screen.Genres) {
    val nav = LocalNav.current
    // doublons du site (ex. « Comédie » deux fois, avec des espaces différents)
    val genres = androidx.compose.runtime.remember(screen.genres) {
        screen.genres.distinctBy { it.title.replace(Regex("""[\s ]+"""), " ").trim().lowercase() }
    }
    val tv = com.tvstream.app.ui.LocalIsTv.current
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    com.tvstream.app.ui.components.TopGlow()
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val scroll = com.tvstream.app.ui.components.rememberTvScroll(gridState, cards = true)
    com.tvstream.app.ui.components.TvScrollPage(scroll) {
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(if (com.tvstream.app.ui.LocalIsTv.current) 220.dp else if (com.tvstream.app.ui.LocalWide.current) 200.dp else 150.dp),
        modifier = Modifier.fillMaxSize().tvPage(scroll),
        contentPadding = com.tvstream.app.ui.LocalDims.current.let { d -> PaddingValues(start = d.pad, end = d.pad, top = if (tv) 32.dp else 8.dp, bottom = 32.dp + d.bottomInset) },
        horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            com.tvstream.app.ui.components.PageHeader("Genres", "${genres.size} catégories")
        }
        itemsIndexed(genres) { i, g ->
            val key = "genre|${g.url}"
            Chip(
                g.title, { nav.push(Screen.Browse(g.title, g.url)) }, Modifier.fillMaxWidth(), fill = true,
                padding = if (tv) PaddingValues(horizontal = 20.dp, vertical = 10.dp) else PaddingValues(horizontal = 8.dp, vertical = 11.dp),
                requestInitialFocus = entry.focusKey == key || (entry.focusKey == null && i == 0),
                onFocused = { entry.focusKey = key; com.tvstream.app.data.Repository.prefetchPage(g.url) },
            )
        }
    }
    }
    }
}

/** « La liste de <nom> » en grille, avec un bouton pour passer aux films marqués comme vus. */
@Composable
fun WatchListScreen(entry: Entry) {
    @Suppress("UNUSED_VARIABLE") val v = com.tvstream.app.data.Profiles.version
    val profiles = com.tvstream.app.data.Profiles
    val nav = LocalNav.current
    @Suppress("UNCHECKED_CAST")
    val seenTab = entry.cache.getOrPut("seenTab") { mutableStateOf(false) } as MutableState<Boolean>
    val seen = seenTab.value
    val films = profiles.seenFilms()
    val items = (if (seen) films else profiles.watchList()).map { f ->
        // affiche inconnue (films vus avant la 2.2.0) : « » et non null, sinon une tuile large de liste texte débordait dans la grille
        com.tvstream.app.data.MediaItem(f.url, f.title, f.poster.orEmpty())
    }
    val tv = com.tvstream.app.ui.LocalIsTv.current
    // une position de défilement par onglet
    val grid = key(seen) { com.tvstream.app.ui.components.rememberTvGridState() }
    MediaGrid(entry, if (seen) "Films vus" else profiles.listName(), items, grid,
        subtitle = if (items.isEmpty()) "Vide pour l'instant" else "${items.size} titre${if (items.size > 1) "s" else ""}",
        header = {
            Column {
                com.tvstream.app.ui.components.ButtonFlow(Modifier.padding(vertical = if (tv) 14.dp else 8.dp)) {
                    listOf("Ma liste" to false, "Films vus" to true).forEach { (label, isSeen) ->
                        val k = "tab|$isSeen"
                        Chip(label, { seenTab.value = isSeen }, selected = seen == isSeen,
                            requestInitialFocus = entry.focusKey == k || (items.isEmpty() && entry.focusKey == null && seen == isSeen),
                            onFocused = { entry.focusKey = k })
                    }
                    Chip(if (tv) "Calendrier des sorties" else "Calendrier", { nav.push(Screen.Calendar) }, requestInitialFocus = entry.focusKey == "tab|cal", onFocused = { entry.focusKey = "tab|cal" })
                }
                if (items.isEmpty()) Text(
                    if (seen) "Les films que tu finis, ou que tu marques comme vus sur leur fiche, s'affichent ici."
                    else "Appuie sur « ${if (tv) "Ajouter à ma liste" else "Ma liste"} » sur la fiche d'un film ou d'une série pour le retrouver ici.",
                    color = TvColors.TextDim, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 24.dp))
            }
        })
}
