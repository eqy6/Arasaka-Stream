package com.tvstream.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Repository
import com.tvstream.app.ui.Navigator
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.launch

/** Hauteur réservée en haut des onglets TV (barre d'onglets façon PS4). */
val TV_TOPBAR_H = 76.dp

private val TABS = listOf("Accueil", "Recherche", "Films", "Séries", "Animés", "Genres", "Ma liste", "Réglages")

/** Onglet correspondant à l'écran (ou -1 : fiche, page de genre… → pas de barre). */
fun tvTabOf(nav: Navigator): Int {
    val s = nav.current.screen
    val root = nav.stack.size == 1 || (nav.stack.size == 2 && nav.stack[0].screen == Screen.Home)
    if (!root) return -1
    return when (s) {
        Screen.Home -> 0
        Screen.Search -> 1
        is Screen.Browse -> when (s.title) { "Films" -> 2; "Séries" -> 3; else -> -1 }
        Screen.Animes -> 4
        is Screen.Genres -> 5
        Screen.WatchList -> 6
        Screen.Settings -> 7
        else -> -1
    }
}

/**
 * Barre du haut de la TV : logo, onglets (OK pour ouvrir), profil à droite.
 * Reprend l'interface de la version PS4 : pastille blanche sur l'onglet actif quand la barre a le focus.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvTopBar(nav: Navigator, selected: Int, modifier: Modifier = Modifier, content: FocusRequester? = null) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val selectedFr = remember { FocusRequester() }
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version

    fun open(i: Int) {
        if (i == selected) return
        when (i) {
            0 -> nav.resetTo(Screen.Home)
            1 -> { nav.resetTo(Screen.Home); nav.push(Screen.Search) }
            4 -> { nav.resetTo(Screen.Home); nav.push(Screen.Animes) }
            6 -> { nav.resetTo(Screen.Home); nav.push(Screen.WatchList) }
            7 -> { nav.resetTo(Screen.Home); nav.push(Screen.Settings) }
            else -> scope.launch {
                // Films / Séries / Genres : adresses trouvées dans le menu de l'accueil du site
                val home = runCatching { Repository.home() }.getOrNull()
                if (home == null) {
                    android.widget.Toast.makeText(ctx, "Accueil du site indisponible pour l'instant.", android.widget.Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val target: Screen? = when (i) {
                    2 -> home.films?.let { Screen.Browse("Films", it.url) }
                    3 -> home.series?.let { Screen.Browse("Séries", it.url) }
                    else -> if (home.genres.isNotEmpty()) Screen.Genres(home.genres) else null
                }
                if (target == null) {
                    android.widget.Toast.makeText(ctx, "Rubrique introuvable sur le site.", android.widget.Toast.LENGTH_SHORT).show()
                    return@launch
                }
                nav.resetTo(Screen.Home); nav.push(target)
            }
        }
    }

    // onglet survolé : on prépare déjà son contenu (formulaire de recherche, 1re page Films / Séries)
    fun prefetchTab(i: Int) {
        when (i) {
            1 -> Repository.prewarmSearch()
            2, 3 -> scope.launch {
                val home = runCatching { Repository.home() }.getOrNull() ?: return@launch
                Repository.prefetchPage((if (i == 2) home.films else home.series)?.url)
            }
        }
    }

    Row(
        modifier.fillMaxWidth().height(TV_TOPBAR_H)
            .background(Brush.verticalGradient(0f to TvColors.Bg.copy(alpha = 0.96f), 0.7f to TvColors.Bg.copy(alpha = 0.75f), 1f to Color.Transparent))
            .padding(horizontal = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArasakaWordmark(Modifier.height(20.dp).width(124.dp))
        Spacer(Modifier.width(18.dp))
        // en arrivant dans la barre (flèche haut), le focus revient sur l'onglet actif
        Row(Modifier.weight(1f)
            .focusProperties { @Suppress("DEPRECATION") enter = { selectedFr } }   // toujours l'onglet actif en entrant
            .focusGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            TABS.forEachIndexed { i, label ->
                var focused by remember { mutableStateOf(false) }
                val on = i == selected
                val bg by animateColorAsState(
                    when { focused -> Color.White; on -> Color.White.copy(alpha = 0.14f); else -> Color.Transparent }, label = "tabBg")
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .then(if (on) Modifier.focusRequester(selectedFr) else Modifier)
                        .focusProperties { if (content != null) down = content }
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) prefetchTab(i)
                        }
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { open(i) }
                        .background(bg)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(label, style = MaterialTheme.typography.titleMedium.copy(fontSize = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp)),
                        maxLines = 1, softWrap = false,
                        fontWeight = if (on || focused) FontWeight.Bold else FontWeight.Medium,
                        color = when { focused -> Color.Black; on -> Color.White; else -> TvColors.TextDim })
                }
            }
        }
        // profil (OK : changer de profil)
        var pf by remember { mutableStateOf(false) }
        Row(
            Modifier.clip(RoundedCornerShape(14.dp))
                .focusProperties { if (content != null) down = content }
                .onFocusChanged { pf = it.isFocused }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { nav.resetTo(Screen.Profiles) }
                .background(if (pf) Color.White else Color.Transparent)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(Profiles.current?.name ?: "Profil", style = MaterialTheme.typography.bodyMedium, color = if (pf) Color.Black else TvColors.TextDim)
            Spacer(Modifier.width(10.dp))
            Avatar(Profiles.current?.avatar ?: 0, 32.dp, Modifier.clip(RoundedCornerShape(9.dp)))
        }
    }
}
