package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.text.font.FontWeight
import com.tvstream.app.ui.components.ArtTile
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.components.Ico
import com.tvstream.app.ui.components.LineIcon
import com.tvstream.app.ui.components.PageHeader
import com.tvstream.app.ui.components.PosterCard
import com.tvstream.app.ui.theme.ambientBackground
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Repository
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(entry: Entry) {
    // recherche envoyée par le téléphone (Caster) : déjà remplie et lancée
    val pushed = entry.cache.remove("pq") as? String
    // TV : résultats envoyés du téléphone → focus sur le 1er résultat, pas sur le champ (pas de clavier)
    val fromPhone = rememberSaveable { pushed != null }
    var query by rememberSaveable { mutableStateOf(pushed ?: (entry.cache["q"] as? String).orEmpty()) }
    @Suppress("UNCHECKED_CAST")
    var results by remember { mutableStateOf((entry.cache["r"] as? List<MediaItem>).orEmpty()) }
    var status by remember { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    val tv = com.tvstream.app.ui.LocalIsTv.current
    LaunchedEffect(Unit) {
        Repository.prewarmSearch()
    }

    // recherche seulement quand on valide (touche Rechercher / OK du clavier, ou en quittant le champ) :
    // plus de recherche à chaque lettre (ça faisait ramer la frappe)
    var submitted by rememberSaveable { mutableStateOf(pushed ?: (entry.cache["q"] as? String).orEmpty()) }
    fun submit() { submitted = query.trim() }
    LaunchedEffect(submitted) {
        if (submitted == entry.cache["q"]) return@LaunchedEffect
        if (submitted.length < 2) { results = emptyList(); status = if (submitted.isEmpty()) null else "Tape au moins 2 lettres"; return@LaunchedEffect }
        status = "Recherche…"
        try {
            val r = Repository.search(submitted).items
            results = r; entry.cache["q"] = submitted; entry.cache["r"] = r
            status = if (r.isEmpty()) "Aucun résultat pour « $submitted »" else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = e.message ?: "Erreur de recherche"
        }
    }

    if (tv) {
        TvSearch(entry, query, { f -> query = f(query); if (query.isEmpty()) submitted = ""; if (results.isEmpty() && status != "Recherche…") status = null }, { submit() }, results, status, fromPhone)
        return
    }
    val nav = com.tvstream.app.ui.LocalNav.current
    val castScope = androidx.compose.runtime.rememberCoroutineScope()
    val ideas by androidx.compose.runtime.produceState(emptyList<MediaItem>()) { value = searchIdeas() }
    val found = results.isNotEmpty()
    val wide = com.tvstream.app.ui.LocalWide.current
    val side = com.tvstream.app.ui.LocalDims.current.pad
    fun open(it: MediaItem) = nav.push(com.tvstream.app.ui.Screen.Detail(it.url, it.title, it.poster))
    Column(Modifier.fillMaxSize().ambientBackground(0.5f)) {
        Column(Modifier.padding(horizontal = side)) {
            PageHeader("Recherche")
            // champ toujours visible, même en faisant défiler
            TextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Film, série ou animé", maxLines = 1) },
                leadingIcon = { LineIcon(Ico.SEARCH, TvColors.Text, 20.dp) },
                trailingIcon = if (query.isEmpty()) null else ({
                    Text("✕", color = TvColors.Text, modifier = Modifier.clickable(onClickLabel = "Effacer") {
                        query = ""; submitted = ""; results = emptyList(); status = null
                    }.padding(14.dp))
                }),
                shape = RoundedCornerShape(28.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit(); keyboard?.hide(); focus.clearFocus() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.White.copy(alpha = 0.18f), unfocusedContainerColor = Color.White.copy(alpha = 0.13f),
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = TvColors.Accent,
                    focusedTextColor = TvColors.Text, unfocusedTextColor = TvColors.Text,
                    focusedPlaceholderColor = TvColors.Text.copy(alpha = 0.7f), unfocusedPlaceholderColor = TvColors.Text.copy(alpha = 0.7f),
                ),
                textStyle = MaterialTheme.typography.bodyLarge, modifier = if (wide) Modifier.widthIn(max = 640.dp).fillMaxWidth() else Modifier.fillMaxWidth(),
            )
            // téléphone relié à une TV : la recherche peut s'afficher sur la TV
            if (com.tvstream.app.data.Cast.target != null) Chip("Afficher sur la TV", {
                val q = query.trim()
                if (q.length < 2) { status = "Tape au moins 2 lettres"; return@Chip }
                keyboard?.hide()
                castScope.launch {
                    status = if (com.tvstream.app.data.Cast.search(q)) "Recherche « $q » affichée sur la TV"
                        else "La TV ne répond pas : Arasaka est-il ouvert dessus ?"
                }
            }, Modifier.padding(top = 10.dp))
            Text(status ?: if (found) "${results.size} résultats" else "À découvrir", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = TvColors.Text, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))
        }
        val pad = PaddingValues(start = side, end = side, bottom = 24.dp + com.tvstream.app.ui.LocalDims.current.bottomInset)
        if (found) LazyVerticalGrid(if (wide) GridCells.Adaptive(150.dp) else GridCells.Fixed(3), state = rememberResultsState(results), contentPadding = pad,
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(results.size, key = { results[it].url }, span = { GridItemSpan(if (results[it].isTextOnly) maxLineSpan else 1) }) { i ->
                BoxWithConstraints { PosterCard(results[i], { open(results[i]) }, width = maxWidth) }
            }
        }
        // tablette à l'horizontale : images larges et affiches mêlées, six par bloc de deux lignes
        else if (status == null && wide) LazyVerticalGrid(GridCells.Fixed(6), contentPadding = pad,
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(ideas.size - ideas.size % 8, key = { ideas[it].url }, span = { GridItemSpan(if (it % 8 == 0 || it % 8 == 7) 3 else 1) }) { i ->
                ArtTile(ideas[i], i % 8 == 0 || i % 8 == 7, { open(ideas[i]) }, Modifier.fillMaxWidth().height(264.dp), corner = 20.dp)
            }
        }
        // rien de cherché : affiches de l'accueil en mosaïque
        else if (status == null) LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2), contentPadding = pad,
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalItemSpacing = 12.dp) {
            items(ideas.size, key = { ideas[it].url },
                span = { if (it % 5 == 4) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane }) { i ->
                val wide = i % 5 == 4
                val h = when { wide -> 180.dp; i % 5 == 0 || i % 5 == 2 -> 256.dp; else -> 206.dp }   // deux colonnes de même hauteur
                ArtTile(ideas[i], wide, { open(ideas[i]) }, Modifier.fillMaxWidth().height(h), corner = 20.dp)
            }
        }
    }
}

/** Titres proposés tant que rien n'est cherché : ceux de l'accueil. */
internal suspend fun searchIdeas(): List<MediaItem> = runCatching { Repository.home() }.getOrNull()?.sections.orEmpty()
    .flatMap { it.items }.filter { it.poster != null }.distinctBy { it.url }.take(36)
