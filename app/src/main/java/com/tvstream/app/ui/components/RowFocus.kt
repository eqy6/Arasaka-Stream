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

/**
 * TV : en arrivant dans une rangée (▲ ou ▼), on se place sur la carte la plus à gauche,
 * ou sur la dernière carte choisie si on était déjà venu. Sans ça, Android prend la carte la plus proche en dessous.
 */
class RowEntry(tv: Boolean, state: LazyListState, initial: String?) {
    private val fr = FocusRequester()
    private var last by mutableStateOf(initial)
    private val first by derivedStateOf { state.firstVisibleItemIndex }

    @OptIn(ExperimentalComposeUiApi::class)
    val modifier: Modifier = if (!tv) Modifier
        else Modifier.focusProperties { @Suppress("DEPRECATION") enter = { fr } }.focusGroup()

    /** À donner à chaque carte : [leftmost] = carte la plus à gauche de l'élément n° [i] de la rangée. */
    fun at(key: String, i: Int, leftmost: Boolean = true): FocusRequester? =
        if (last?.let { it == key } ?: (leftmost && i == first)) fr else null

    /** À appeler quand une carte prend le focus. */
    fun focused(key: String) { last = key }
}

/** [focusKey] = élément quitté (retour d'une fiche), repris s'il est dans cette rangée ([owns]). */
@Composable
fun rememberRowEntry(state: LazyListState, focusKey: String?, owns: (String) -> Boolean): RowEntry {
    val tv = com.tvstream.app.ui.LocalIsTv.current
    return remember(state) { RowEntry(tv, state, focusKey?.takeIf(owns)) }
}
