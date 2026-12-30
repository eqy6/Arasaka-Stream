package com.tvstream.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import com.tvstream.app.ui.components.tvPage
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.MediaItem
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.ArtTile
import com.tvstream.app.ui.components.Ico
import com.tvstream.app.ui.components.LineIcon
import com.tvstream.app.ui.components.PosterCard
import com.tvstream.app.ui.components.TvFocusable
import com.tvstream.app.ui.theme.TvColors

private val KEYS = "abcdefghijklmnopqrstuvwxyz0123456789".map { it.toString() }

/**
 * onEdit transforme le texte courant (et pas celui du dernier affichage) : aucune lettre perdue en tapant vite.
 *
 * Recherche sur TV : clavier de l'app à gauche, affiches à droite (le clavier Android ne cache plus la page).
 */
@Composable
internal fun TvSearch(
    entry: Entry, query: String, onEdit: ((String) -> String) -> Unit, onSearch: () -> Unit,
    results: List<MediaItem>, status: String?, fromPhone: Boolean,
) {
    val nav = LocalNav.current
    val firstKey = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    // après « Rechercher » : le focus passe au premier résultat dès qu'il arrive
    var jump by remember { mutableStateOf(fromPhone) }
    LaunchedEffect(Unit) { if (entry.focusKey == null && !fromPhone) runCatching { firstKey.requestFocus() } }
    // (status non nul = recherche en cours : les anciens résultats sont encore là, on attend les nouveaux)
    LaunchedEffect(results, jump, status) {
        if (!jump || status != null || results.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(150)
        entry.focusKey = null
        runCatching { firstResult.requestFocus() }
        jump = false
    }
    val ideas by produceState(emptyList<MediaItem>()) {
        value = searchIdeas()
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 40.dp)) {
        Column(
            Modifier.width(286.dp).padding(top = 8.dp)
                // clavier physique branché à la TV
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val c = e.utf16CodePoint.takeIf { it in 33..0x17F }?.toChar()
                    when {
                        e.key == Key.Backspace && query.isNotEmpty() -> { onEdit { it.dropLast(1) }; true }
                        e.key == Key.Spacebar && query.isNotEmpty() -> { onEdit { "$it " }; true }
                        c != null && (c.isLetterOrDigit() || c in "'-:&.") -> { onEdit { it + c }; true }
                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(21.dp)).background(Color.White.copy(alpha = 0.14f)).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                LineIcon(Ico.SEARCH, TvColors.Text, 18.dp)
                Spacer(Modifier.width(10.dp))
                Text(query.ifEmpty { "Titre à chercher" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.StartEllipsis,
                    color = if (query.isEmpty()) TvColors.Text.copy(alpha = 0.7f) else TvColors.Text)
            }
            Spacer(Modifier.height(1.dp))
            KEYS.chunked(6).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    row.forEachIndexed { c, k ->
                        KeyCap({ onEdit { it + k } }, Modifier.weight(1f), if (r == 0 && c == 0) firstKey else null) { Text(k, style = MaterialTheme.typography.titleMedium, color = it) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                KeyCap({ onEdit { if (it.isEmpty()) it else "$it " } }, Modifier.weight(1f)) { Text("Espace", style = MaterialTheme.typography.bodyMedium, color = it) }
                KeyCap({ onEdit { it.dropLast(1) } }, Modifier.weight(1f), onLongClick = { onEdit { "" } }) { Text("Effacer", style = MaterialTheme.typography.bodyMedium, color = it) }
            }
            KeyCap({ entry.focusKey = null; jump = true; onSearch() }, Modifier.fillMaxWidth(), strong = true) {
                Text("Rechercher", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = it)
            }
        }
        Spacer(Modifier.width(34.dp))
        val found = results.isNotEmpty()
        Column(Modifier.weight(1f).padding(top = 8.dp)) {
            Text(status ?: if (found) "${results.size} résultats" else "À découvrir", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = TvColors.Text, maxLines = 2)
            val gridState = rememberResultsState(results)
            val scroll = com.tvstream.app.ui.components.rememberTvScroll(gridState, cards = true)
            com.tvstream.app.ui.components.TvScrollPage(scroll) {
            LazyVerticalGrid(
                GridCells.Fixed(4), Modifier.fillMaxSize().tvPage(scroll), gridState,
                contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                fun open(it: MediaItem) = nav.push(Screen.Detail(it.url, it.title, it.poster))
                if (found) itemsIndexed(results, key = { _, it -> it.url }, span = { _, it -> GridItemSpan(if (it.isTextOnly) 4 else 1) }) { i, it ->
                    val key = "g|${it.url}"
                    PosterCard(it, { open(it) }, width = 126.dp, focusRequester = if (i == 0) firstResult else null,
                        requestInitialFocus = entry.focusKey == key, onFocused = { entry.focusKey = key })
                }
                // rien de cherché : mosaïque de l'accueil, une grande image toutes les six cases
                else if (status == null) itemsIndexed(ideas, key = { _, it -> "i|" + it.url }, span = { i, _ -> GridItemSpan(if (i % 6 == 0 || i % 6 == 5) 2 else 1) }) { i, it ->
                    val key = "i|${it.url}"
                    ArtTile(it, i % 6 == 0 || i % 6 == 5, { open(it) }, Modifier.fillMaxWidth().height(186.dp),
                        requestInitialFocus = entry.focusKey == key, onFocused = { entry.focusKey = key })
                }
            }
            }
        }
    }
}

/** Position dans les résultats : gardée au retour d'une fiche, remise tout en haut à chaque nouvelle recherche. */
@Composable
internal fun rememberResultsState(results: List<MediaItem>): androidx.compose.foundation.lazy.grid.LazyGridState =
    androidx.compose.runtime.saveable.rememberSaveable(results.map { it.url }.hashCode(), saver = androidx.compose.foundation.lazy.grid.LazyGridState.Saver) {
        androidx.compose.foundation.lazy.grid.LazyGridState()
    }

@Composable
private fun KeyCap(onClick: () -> Unit, modifier: Modifier, fr: FocusRequester? = null, strong: Boolean = false, onLongClick: (() -> Unit)? = null,
                   label: @Composable BoxScope.(Color) -> Unit) {
    TvFocusable(onClick, modifier.height(38.dp), RoundedCornerShape(10.dp), focusedScale = 1.06f, focusRequester = fr, onLongClick = onLongClick) { focused ->
        Box(Modifier.fillMaxSize().background(if (focused || strong) TvColors.Ivory.copy(alpha = if (focused) 1f else 0.82f) else Color.White.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center) { label(if (focused || strong) TvColors.Ink else TvColors.Text) }
    }
}
