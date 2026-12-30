package com.tvstream.app.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp

/**
 * TV : en arrivant dans une rangée (▲ ou ▼), on se place sur la carte la plus à gauche,
 * ou sur la dernière carte choisie si on était déjà venu. Sans ça, Android prend la carte la plus proche en dessous.
 */
class RowEntry(tv: Boolean, state: LazyListState, initial: String?, scroll: TvScroll? = null) {
    private val fr = FocusRequester()
    private var last by mutableStateOf(initial)
    private val first by derivedStateOf { state.firstVisibleItemIndex }

    @OptIn(ExperimentalComposeUiApi::class)
    val modifier: Modifier = if (!tv) Modifier
        else Modifier.tvAnchor(scroll).focusProperties { @Suppress("DEPRECATION") enter = { fr } }.focusGroup()

    /** Seules la carte quittée et la carte choisie sont redessinées (avant : toutes celles à l'écran). À donner à chaque carte : [leftmost] = carte la plus à gauche de l'élément n° [i] de la rangée. */
    @Composable
    fun at(key: String, i: Int, leftmost: Boolean = true): FocusRequester? {
        val mine by remember(this, key, i, leftmost) { derivedStateOf { last?.let { it == key } ?: (leftmost && i == first) } }
        return if (mine) fr else null
    }

    /** À appeler quand une carte prend le focus. */
    fun focused(key: String) { last = key }
}

/** [focusKey] = élément quitté (retour d'une fiche), repris s'il est dans cette rangée ([owns]). */
@Composable
fun rememberRowEntry(state: LazyListState, focusKey: String?, owns: (String) -> Boolean): RowEntry {
    val tv = com.tvstream.app.ui.LocalIsTv.current
    val scroll = LocalTvScroll.current?.takeIf { !it.cards }
    return remember(state) { RowEntry(tv, state, focusKey?.takeIf(owns), scroll) }
}

/** Position d'une page à rangées. TV : les rangées juste au-dessus et en dessous de l'écran restent prêtes. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun rememberTvListState(): LazyListState =
    if (com.tvstream.app.ui.LocalIsTv.current) androidx.compose.foundation.lazy.rememberLazyListState(
        cacheWindow = androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(ahead = 400.dp, behind = 700.dp))
    else androidx.compose.foundation.lazy.rememberLazyListState()

/** Position d'une grille d'affiches, avec la même réserve sur TV. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun rememberTvGridState(): androidx.compose.foundation.lazy.grid.LazyGridState =
    if (com.tvstream.app.ui.LocalIsTv.current) androidx.compose.foundation.lazy.grid.rememberLazyGridState(
        cacheWindow = androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(ahead = 260.dp, behind = 260.dp))
    else androidx.compose.foundation.lazy.grid.rememberLazyGridState()
