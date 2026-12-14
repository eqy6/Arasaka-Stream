package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Repository
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.components.tvTextField
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.onFocusChanged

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
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    val tv = com.tvstream.app.ui.LocalIsTv.current
    LaunchedEffect(Unit) {
        Repository.prewarmSearch()
        // TV : focus direct sur le champ (télécommande). Téléphone : rien, le clavier s'ouvre quand on touche le champ.
        if (tv && entry.focusKey == null && !fromPhone) runCatching { fieldFocus.requestFocus() }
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

    MediaGrid(
        entry = entry,
        title = "Recherche",
        items = results,
        gridState = rememberLazyGridState(),
        focusFirst = fromPhone,
        subtitle = if (results.isNotEmpty()) "${results.size} résultats" else "Films, séries et animés",
        header = {
            Column(Modifier.fillMaxWidth().padding(top = if (tv) 16.dp else 4.dp, bottom = 8.dp),
                horizontalAlignment = if (tv) Alignment.Start else Alignment.CenterHorizontally) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(if (tv) "OK pour écrire, puis Rechercher sur le clavier" else "Film, série, animé… puis Rechercher", maxLines = 1) },
                    leadingIcon = if (tv) null else ({ Text("🔍") }),
                    trailingIcon = if (tv || query.isEmpty()) null else ({
                        Text("✕", color = TvColors.TextDim, modifier = Modifier.clickable { query = ""; submitted = ""; results = emptyList(); status = null }.padding(12.dp))
                    }),
                    shape = if (tv) OutlinedTextFieldDefaults.shape else RoundedCornerShape(28.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, showKeyboardOnFocus = false),
                    keyboardActions = KeyboardActions(onSearch = {
                        submit()
                        keyboard?.hide()
                        focus.moveFocus(FocusDirection.Down)
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TvColors.Focus,
                        unfocusedBorderColor = if (tv) TvColors.SurfaceHi else Color(0x33FFFFFF),
                        cursorColor = TvColors.Accent,
                        focusedContainerColor = if (tv) Color.Transparent else Color(0x1AFFFFFF),
                        unfocusedContainerColor = if (tv) Color.Transparent else Color(0x14FFFFFF),
                    ),
                    textStyle = if (tv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth(if (tv) 0.7f else 1f).focusRequester(fieldFocus)
                        .onFocusChanged { if (!it.isFocused && query.trim() != submitted) submit() }
                        .tvTextField(focus, keyboard),
                )
                // téléphone relié à une TV : la recherche peut s'afficher sur la TV
                if (!tv && com.tvstream.app.data.Cast.target != null) {
                    val castScope = androidx.compose.runtime.rememberCoroutineScope()
                    Spacer(Modifier.height(10.dp))
                    com.tvstream.app.ui.components.Chip("📺  Afficher sur la TV", {
                        val q = query.trim()
                        if (q.length < 2) { status = "Tape au moins 2 lettres"; return@Chip }
                        keyboard?.hide()
                        castScope.launch {
                            status = if (com.tvstream.app.data.Cast.search(q)) "Recherche « $q » affichée sur la TV"
                                else "La TV ne répond pas : Arasaka est-il ouvert dessus ?"
                        }
                    })
                }
                status?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = TvColors.TextDim, style = MaterialTheme.typography.bodyLarge)
                }
                if (!tv && status == null && results.isEmpty()) {
                    // téléphone, rien de tapé : petite aide centrée
                    Spacer(Modifier.height(48.dp))
                    Text("🎬  📺  🐉", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(10.dp))
                    Text("Tape le titre puis Rechercher :\nles résultats des deux sites s'affichent.",
                        color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
            }
        },
    )
}
