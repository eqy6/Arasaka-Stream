package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import com.tvstream.app.ui.components.tvPage
import com.tvstream.app.ui.components.TvLazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.HomeData
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Repository
import com.tvstream.app.player.PlayerActivity
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.Load
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.components.ErrorView
import com.tvstream.app.ui.components.Loading
import com.tvstream.app.ui.rememberLoad
import com.tvstream.app.ui.theme.TvColors

/** Onglet Animés : accueil du site des animés (sections, raccourcis VF / VOSTFR / Films, genres). */
@Composable
fun AnimeScreen(entry: Entry) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val (state, retry) = rememberLoad(entry, "anime|${Prefs.animeBaseUrl}|${Prefs.version}") { Repository.animeHome() }
    when (state) {
        Load.Loading -> Loading()
        is Load.Error -> ErrorView(state.message, listOf(
            "Réessayer" to retry,
            "Paramètres" to { nav.push(Screen.Settings) },
            "Ouvrir en mode web" to { PlayerActivity.start(ctx, Prefs.animeBaseUrl, null, PlayerActivity.MODE_WEB) },
        ))
        is Load.Ok -> AnimeContent(entry, state.data)
    }
}

@Composable
private fun AnimeContent(entry: Entry, home: HomeData) {
    val nav = LocalNav.current
    val base = Prefs.animeBaseUrl
    val shortcuts = if (com.tvstream.app.data.AnimeSama.isSite(base)) com.tvstream.app.data.AnimeSama.shortcuts(base) else listOf(
        "Animés VF" to base + "animes-vf/",
        "Animés VOSTFR" to base + "animes-vostfr/",
        "Films animés" to base + "films-vf-vostfr/",
        "Top animés" to base + "exclue/",
    )
    val tv = com.tvstream.app.ui.LocalIsTv.current
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    com.tvstream.app.ui.components.TopGlow()
    val listState = com.tvstream.app.ui.components.rememberTvListState()
    val scroll = com.tvstream.app.ui.components.rememberTvScroll(listState, cards = false)
    com.tvstream.app.ui.components.TvScrollPage(scroll) {
    LazyColumn(Modifier.fillMaxSize().tvPage(scroll), state = listState,
        contentPadding = PaddingValues(bottom = 48.dp + com.tvstream.app.ui.LocalDims.current.bottomInset)) {
        if (!tv) item(key = "head") {
            // téléphone : en-tête + raccourcis qui passent à la ligne
            Column(Modifier.padding(horizontal = com.tvstream.app.ui.LocalDims.current.pad)) {
                com.tvstream.app.ui.components.PageHeader("Animés", "VF, VOSTFR et films d'animation")
                com.tvstream.app.ui.components.ButtonFlow(Modifier.padding(bottom = 18.dp)) {
                    shortcuts.forEach { (label, url) ->
                        Chip(label, { nav.push(Screen.Browse(label, url)) }, padding = PaddingValues(horizontal = 16.dp, vertical = 9.dp))
                    }
                    if (home.genres.isNotEmpty())
                        Chip("Genres", { nav.push(Screen.Genres(home.genres)) }, padding = PaddingValues(horizontal = 16.dp, vertical = 9.dp))
                }
            }
        } else item(key = "head") {
            val pad = com.tvstream.app.ui.LocalDims.current.pad
            val rowState = rememberLazyListState()
            val row = com.tvstream.app.ui.components.rememberRowEntry(rowState, entry.focusKey) { it.startsWith("a|") }
            Column(Modifier.padding(top = 28.dp)) {
                com.tvstream.app.ui.components.PageHeader("Animés", modifier = Modifier.padding(horizontal = pad))
                TvLazyRow(row.modifier, rowState, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 20.dp, horizontal = pad)) {
                    itemsIndexed(shortcuts) { i, (label, url) ->
                        val key = "a|sc|$i"
                        Chip(label, { nav.push(Screen.Browse(label, url)) }, onFocused = { entry.focusKey = key; row.focused(key); com.tvstream.app.data.Repository.prefetchPage(url) },
                            focusRequester = row.at(key, i), requestInitialFocus = entry.focusKey == key || (entry.focusKey == null && i == 0))
                    }
                    if (home.genres.isNotEmpty()) item {
                        Chip("Genres animés", { nav.push(Screen.Genres(home.genres)) }, focusRequester = row.at("a|genres", shortcuts.size), onFocused = { entry.focusKey = "a|genres"; row.focused("a|genres") },
                            requestInitialFocus = entry.focusKey == "a|genres")
                    }
                }
            }
        }
        itemsIndexed(home.sections, key = { i, s -> "asec$i|${s.title}" }) { si, section ->
            SectionRow(entry, si, section, keyPrefix = "a", mosaic = si % 2 == 0)
        }
    }
    }
}
}
