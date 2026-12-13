package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (com.tvstream.app.ui.LocalIsTv.current) 220.dp else 150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = com.tvstream.app.ui.LocalDims.current.let { d -> PaddingValues(start = d.pad, end = d.pad, top = if (tv) 32.dp else 8.dp, bottom = 32.dp + d.bottomInset) },
        horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            com.tvstream.app.ui.components.PageHeader("Genres", "🎭", "${genres.size} catégories")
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

/** « La liste de <nom> » en grille. */
@Composable
fun WatchListScreen(entry: Entry) {
    @Suppress("UNUSED_VARIABLE") val v = com.tvstream.app.data.Profiles.version
    val items = com.tvstream.app.data.Profiles.watchList().map { com.tvstream.app.data.MediaItem(it.url, it.title, it.poster) }
    if (items.isEmpty() && !com.tvstream.app.ui.LocalIsTv.current) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
            com.tvstream.app.ui.components.TopGlow()
            androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().padding(horizontal = 32.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                com.tvstream.app.ui.components.PageHeader(com.tvstream.app.data.Profiles.listName(), "★", "Vide pour l'instant")
                androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 60.dp))
                Text("Appuie sur « + Ma liste » sur la fiche d'un film ou d'une série pour le retrouver ici.",
                    color = TvColors.TextDim, style = MaterialTheme.typography.bodyLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    } else if (items.isEmpty()) {
        com.tvstream.app.ui.components.ErrorView(
            "${com.tvstream.app.data.Profiles.listName()} est vide. Ajoute un film ou une série depuis sa fiche.",
            emptyList(),
        )
    } else {
        MediaGrid(entry, com.tvstream.app.data.Profiles.listName(), items, androidx.compose.foundation.lazy.grid.rememberLazyGridState())
    }
}
