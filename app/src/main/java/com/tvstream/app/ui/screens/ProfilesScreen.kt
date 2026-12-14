package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Profile
import com.tvstream.app.data.Profiles
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.Avatar
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.components.TvFocusable
import com.tvstream.app.ui.components.tvTextField
import com.tvstream.app.ui.theme.TvColors

/** Écran de lancement : « Qui regarde ? » */
@Composable
fun ProfilesScreen(entry: Entry) {
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val profiles = Profiles.list()
    var manage by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // l'accueil se prépare pendant qu'on choisit son profil
    LaunchedEffect(Unit) { com.tvstream.app.data.Repository.prefetchHome(ctx) }

    fun open(p: Profile) {
        if (manage) { nav.push(Screen.EditProfile(p.id)); return }
        Profiles.select(p)
        com.tvstream.app.data.Repository.prefetchHome(ctx)
        nav.resetTo(Screen.Home)
        if (Prefs.baseUrl.isEmpty() && !Prefs.autoDomain) nav.push(Screen.Settings)
    }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        com.tvstream.app.ui.components.ArasakaWordmark(
            if (com.tvstream.app.ui.LocalIsTv.current) Modifier.height(64.dp).width(420.dp) else Modifier.height(44.dp).fillMaxWidth(0.82f))
        Spacer(Modifier.height(10.dp))
        Text(if (manage) "Gérer les profils" else "Qui regarde ?", style = MaterialTheme.typography.headlineLarge, color = TvColors.Text)
        Spacer(Modifier.height(36.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(36.dp), contentPadding = PaddingValues(horizontal = 48.dp, vertical = 28.dp)) {
            itemsIndexed(profiles, key = { _, p -> p.id }) { i, p ->
                val key = "prof|${p.id}"
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TvFocusable(
                        { open(p) }, Modifier.size(150.dp), shape = RoundedCornerShape(26.dp), focusedScale = 1.12f,
                        requestInitialFocus = entry.focusKey == key || (entry.focusKey == null &&
                            (p.id == Profiles.current?.id || (Profiles.current == null && i == profiles.lastIndex))),   // dernier créé
                        onFocused = { entry.focusKey = key },
                    ) {
                        Avatar(p.avatar, 150.dp)
                        if (manage) Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
                            Text("✎", style = MaterialTheme.typography.headlineLarge, color = Color.White)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(p.name, style = MaterialTheme.typography.titleMedium, color = TvColors.Text)
                    Text(p.lang, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim)
                }
            }
            item(key = "add") {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TvFocusable(
                        { nav.push(Screen.EditProfile(null)) }, Modifier.size(150.dp), shape = RoundedCornerShape(26.dp), focusedScale = 1.12f,
                        requestInitialFocus = profiles.isEmpty(), onFocused = { entry.focusKey = null },
                    ) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) TvColors.SurfaceHi else TvColors.Surface), contentAlignment = Alignment.Center) {
                            Text("+", style = MaterialTheme.typography.headlineLarge, color = TvColors.Text)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Ajouter un profil", style = MaterialTheme.typography.titleMedium, color = TvColors.TextDim)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        if (profiles.isNotEmpty()) Chip(if (manage) "Terminé" else "Gérer les profils", { manage = !manage })
    }
}

/** Création / modification d'un profil : nom, avatar, langue par défaut. */
@Composable
fun EditProfileScreen(screen: Screen.EditProfile) {
    val nav = LocalNav.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val existing = remember { Profiles.list().firstOrNull { it.id == screen.id } }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var avatar by remember { mutableIntStateOf(existing?.avatar ?: (Profiles.list().size % Profiles.AVATAR_COUNT)) }
    var lang by remember { mutableStateOf(existing?.lang ?: "VF") }
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { nameFocus.requestFocus() } }

    fun save() {
        if (existing != null) Profiles.update(existing.copy(name = name.trim().ifEmpty { existing.name }, avatar = avatar, lang = lang))
        else { Profiles.create(name, avatar, lang); com.tvstream.app.data.Repository.prefetchHome(ctx) }
        nav.pop()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .then(if (com.tvstream.app.ui.LocalIsTv.current) Modifier else Modifier.statusBarsPadding())
            .padding(horizontal = if (com.tvstream.app.ui.LocalIsTv.current) 64.dp else 20.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(if (existing == null) "Nouveau profil" else "Modifier le profil", style = MaterialTheme.typography.headlineLarge, color = TvColors.Text)
        val phone = !com.tvstream.app.ui.LocalIsTv.current
        if (phone) Avatar(avatar, 96.dp, Modifier.clip(RoundedCornerShape(20.dp)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!phone) Avatar(avatar, 110.dp, Modifier.clip(RoundedCornerShape(20.dp)))
            if (!phone) Spacer(Modifier.size(28.dp))
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(20) }, singleLine = true,
                label = { Text(if (com.tvstream.app.ui.LocalIsTv.current) "Nom du profil (OK pour écrire)" else "Nom du profil") },
                keyboardOptions = KeyboardOptions(showKeyboardOnFocus = false),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = TvColors.Focus, unfocusedBorderColor = TvColors.SurfaceHi,
                    cursorColor = TvColors.Accent, focusedLabelColor = TvColors.Text, unfocusedLabelColor = TvColors.TextDim),
                textStyle = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.fillMaxWidth(if (com.tvstream.app.ui.LocalIsTv.current) 0.6f else 1f).focusRequester(nameFocus).tvTextField(focus, keyboard),
            )
        }
        Text("Avatar", style = MaterialTheme.typography.titleMedium, color = TvColors.TextDim)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(vertical = 20.dp, horizontal = 8.dp)) {
            itemsIndexed(List(Profiles.AVATAR_COUNT) { it }) { _, a ->
                TvFocusable({ avatar = a }, Modifier.size(84.dp), shape = RoundedCornerShape(18.dp), focusedScale = 1.15f) {
                    Avatar(a, 84.dp)
                    if (a == avatar) Box(Modifier.fillMaxSize().background(Color(0x55000000)), contentAlignment = Alignment.Center) {
                        Text("✓", style = MaterialTheme.typography.headlineLarge, color = Color.White, textAlign = TextAlign.Center)
                    }
                }
            }
        }
        Text("Langue par défaut des séries", style = MaterialTheme.typography.titleMedium, color = TvColors.TextDim)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("VF", "VOSTFR").forEach { l -> Chip(l, { lang = l }, selected = lang == l) }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Chip("Enregistrer", { save() })
            Chip("Annuler", { nav.pop() })
            if (existing != null) Chip("Supprimer le profil", { Profiles.delete(existing.id); nav.pop() })
        }
    }
}
