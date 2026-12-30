package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import com.tvstream.app.ui.components.tvPage
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Repository
import com.tvstream.app.player.PlayerActivity
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.CARD_W
import com.tvstream.app.ui.components.ErrorView
import com.tvstream.app.ui.components.Loading
import com.tvstream.app.ui.components.PosterCard
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** État paginé conservé dans l'entrée de pile. */
class PagedState {
    val items = mutableStateListOf<MediaItem>()
    var next by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var started = false

    fun load(scope: CoroutineScope, url: String) {
        if (loading) return
        loading = true; error = null
        scope.launch {
            try {
                val p = Repository.page(url)
                val known = items.map { it.url }.toHashSet()
                val fresh = p.items.filter { it.url !in known }
                items += fresh
                next = if (fresh.isEmpty() || p.nextPage == url) null else p.nextPage
                Repository.prefetchPage(next)   // page suivante prête avant d'arriver en bas
            } catch (e: kotlinx.coroutines.CancellationException) {
                started = false
                throw e
            } catch (e: Exception) {
                if (items.isEmpty()) error = e.message ?: e.toString() else next = null
            } finally {
                loading = false
            }
        }
    }
}

@Composable
fun BrowseScreen(entry: Entry, screen: Screen.Browse) {
    val st = entry.cache.getOrPut("paged") { PagedState() } as PagedState
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        if (!st.started) { st.started = true; st.load(scope, screen.url) }
    }
    when {
        st.items.isEmpty() && st.error != null -> ErrorView(st.error!!, listOf(
            "Réessayer" to { st.load(scope, screen.url) },
            "Ouvrir en mode web" to { PlayerActivity.start(ctx, screen.url, null, PlayerActivity.MODE_WEB) },
        ))
        st.items.isEmpty() && (st.loading || !st.started) -> Loading()
        st.items.isEmpty() -> ErrorView("Aucun élément trouvé sur cette page.", listOf(
            "Ouvrir en mode web" to { PlayerActivity.start(ctx, screen.url, null, PlayerActivity.MODE_WEB) },
        ))
        else -> {
            val grid = com.tvstream.app.ui.components.rememberTvGridState()
            // téléphone : rien ne prend le focus en faisant défiler, c'est la position à l'écran qui charge la suite
            LaunchedEffect(grid) {
                snapshotFlow {
                    val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    st.next?.takeIf { !st.loading && last >= st.items.size - 12 }
                }.collect { n -> if (n != null) st.load(scope, n) }
            }
            MediaGrid(entry, screen.title, st.items, grid,
            subtitle = if (com.tvstream.app.ui.LocalIsTv.current) "${st.items.size} titres" else null) { index ->
            val n = st.next
            if (n != null && index >= st.items.size - 12) st.load(scope, n)
        }
        }
    }
}

@Composable
fun MediaGrid(
    entry: Entry,
    title: String?,
    items: List<MediaItem>,
    gridState: LazyGridState,
    header: (@Composable () -> Unit)? = null,
    focusFirst: Boolean = true,
    subtitle: String? = if (items.isNotEmpty()) "${items.size} titres" else null,
    onItemFocused: (Int) -> Unit = {},
) {
    val nav = LocalNav.current
    val tv = com.tvstream.app.ui.LocalIsTv.current
    Box(Modifier.fillMaxSize()) {
    com.tvstream.app.ui.components.TopGlow()
    val scroll = com.tvstream.app.ui.components.rememberTvScroll(gridState, cards = true)
    com.tvstream.app.ui.components.TvScrollPage(scroll) {
    LazyVerticalGrid(
        // TV : 6 affiches par ligne, comme la grille de la PS4 ; téléphone : 3, comme la recherche ; tablette : selon la largeur
        columns = if (tv) GridCells.Fixed(6) else if (com.tvstream.app.ui.LocalWide.current) GridCells.Adaptive(150.dp) else GridCells.Fixed(3),
        state = gridState,
        modifier = Modifier.fillMaxSize().tvPage(scroll),
        contentPadding = com.tvstream.app.ui.LocalDims.current.let { d ->
            PaddingValues(start = d.pad, end = d.pad, top = if (tv) 24.dp else 8.dp, bottom = 48.dp + d.bottomInset)
        },
        horizontalArrangement = Arrangement.spacedBy(if (com.tvstream.app.ui.LocalIsTv.current) 20.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (com.tvstream.app.ui.LocalIsTv.current) 28.dp else 16.dp),
    ) {
        if (title != null || header != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    title?.let { com.tvstream.app.ui.components.PageHeader(it, subtitle) }
                    header?.invoke()
                }
            }
        }
        // listes texte (derniers épisodes) : tuile large, donc plusieurs colonnes
        itemsIndexed(items, key = { _, it -> it.url }, span = { _, it -> GridItemSpan(if (!it.isTextOnly) 1 else if (maxLineSpan >= 6) 3 else maxLineSpan) }) { i, item ->
            val key = "g|${item.url}"
            val card: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { w ->
                PosterCard(
                    item,
                    onClick = { nav.push(Screen.Detail(item.url, item.title, item.poster)) },
                    width = w,
                    requestInitialFocus = entry.focusKey == key || (focusFirst && entry.focusKey == null && i == 0),
                    titleLines = if (tv) 2 else 3,
                    onFocused = { entry.focusKey = key; onItemFocused(i) },
                )
            }
            // TV : largeur connue d'avance, pas besoin de mesurer chaque case (BoxWithConstraints est lent)
            if (tv) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { card(126.dp) }
            else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { card(maxWidth) }
        }
    }
    }
}
}
