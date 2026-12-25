package com.tvstream.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Profile
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Repository
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.LocalIsTv
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.AVATARS
import com.tvstream.app.ui.components.ArasakaWordmark
import com.tvstream.app.ui.components.Avatar
import com.tvstream.app.ui.components.ButtonFlow
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.components.ConfirmDialog
import com.tvstream.app.ui.components.EditField
import com.tvstream.app.ui.components.PageHeader
import com.tvstream.app.ui.components.TvFocusable
import com.tvstream.app.ui.theme.Ambient
import com.tvstream.app.ui.theme.TvColors
import com.tvstream.app.ui.theme.ambientBackground

private fun avatarRes(i: Int) = AVATARS[Math.floorMod(i, AVATARS.size)]

/** Écran de lancement : « Qui regarde ? ». L'écran prend les couleurs de l'avatar sélectionné. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfilesScreen(entry: Entry) {
    val nav = LocalNav.current
    val tv = LocalIsTv.current
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val profiles = Profiles.list()
    var manage by remember { mutableStateOf(false) }
    // l'accueil se prépare pendant qu'on choisit son profil
    LaunchedEffect(Unit) {
        Repository.prefetchHome(ctx)
        (Profiles.current ?: profiles.lastOrNull())?.let { Ambient.follow(ctx, avatarRes(it.avatar)) }
    }

    fun open(p: Profile) {
        if (manage) { nav.push(Screen.EditProfile(p.id)); return }
        Profiles.select(p)
        Repository.prefetchHome(ctx)
        nav.resetTo(Screen.Home)
        if (Prefs.baseUrl.isEmpty() && !Prefs.autoDomain) nav.push(Screen.Settings)
    }

    val size = if (tv) 132.dp else if (com.tvstream.app.ui.LocalWide.current) 156.dp else 128.dp
    Column(Modifier.fillMaxSize().ambientBackground(0.5f).verticalScroll(rememberScrollState())
        .then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(if (tv) 40.dp else 56.dp))
        ArasakaWordmark(Modifier.height(26.dp).width(170.dp))
        Text(if (manage) "Quel profil modifier ?" else "Qui regarde ?", fontSize = if (tv) 46.sp else 36.sp, lineHeight = 48.sp,
            fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, color = TvColors.Text, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = if (tv) 44.dp else 48.dp, bottom = if (tv) 34.dp else 40.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 34.dp else 26.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(26.dp)) {
            profiles.forEachIndexed { i, p ->
                val key = "prof|${p.id}"
                ProfileTile(p.name, p.lang, size, { open(p) },
                    requestInitialFocus = entry.focusKey == key || (entry.focusKey == null &&
                        (p.id == Profiles.current?.id || (Profiles.current == null && i == profiles.lastIndex))),   // dernier créé
                    onFocused = { entry.focusKey = key; Ambient.follow(ctx, avatarRes(p.avatar)) }) {
                    Avatar(p.avatar, size)
                    if (manage) Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                        Text("Modifier", style = MaterialTheme.typography.titleMedium, color = TvColors.Text)
                    }
                }
            }
            ProfileTile("Ajouter", null, size, { nav.push(Screen.EditProfile(null)) },
                requestInitialFocus = profiles.isEmpty(), onFocused = { entry.focusKey = null }) { focused ->
                Box(Modifier.fillMaxSize().background(com.tvstream.app.ui.components.rowColor(focused)), contentAlignment = Alignment.Center) {
                    Text("+", fontSize = 44.sp, color = TvColors.Text)
                }
            }
        }
        Spacer(Modifier.height(if (tv) 36.dp else 44.dp))
        if (profiles.isNotEmpty()) Chip(if (manage) "Terminé" else "Gérer les profils", { manage = !manage })
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun ProfileTile(
    name: String, sub: String?, size: Dp, onClick: () -> Unit, requestInitialFocus: Boolean, onFocused: () -> Unit,
    content: @Composable BoxScope.(Boolean) -> Unit,
) {
    Column(Modifier.width(size), horizontalAlignment = Alignment.CenterHorizontally) {
        TvFocusable(onClick, Modifier.size(size), shape = CircleShape, focusedScale = 1.1f,
            requestInitialFocus = requestInitialFocus, onFocused = onFocused, content = content)
        Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TvColors.Text, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.dp))
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.7f))
    }
}

/** Création / modification d'un profil : nom, avatar, langue par défaut. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditProfileScreen(screen: Screen.EditProfile) {
    val nav = LocalNav.current
    val tv = LocalIsTv.current
    val ctx = LocalContext.current
    val existing = remember { Profiles.list().firstOrNull { it.id == screen.id } }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var avatar by remember { mutableIntStateOf(existing?.avatar ?: (Profiles.list().size % Profiles.AVATAR_COUNT)) }
    var lang by remember { mutableStateOf(existing?.lang ?: "VF") }
    var askDelete by remember { mutableStateOf(false) }
    LaunchedEffect(avatar) { Ambient.follow(ctx, avatarRes(avatar)) }

    fun save() {
        if (existing != null) Profiles.update(existing.copy(name = name.trim().ifEmpty { existing.name }, avatar = avatar, lang = lang))
        else { Profiles.create(name, avatar, lang); Repository.prefetchHome(ctx) }
        nav.pop()
    }
    if (askDelete && existing != null) ConfirmDialog(
        "Supprimer « ${existing.name} » ?", "Sa liste, ses reprises et ses épisodes vus seront effacés.", "Supprimer",
        onConfirm = { askDelete = false; Profiles.delete(existing.id); nav.pop() }, onDismiss = { askDelete = false })

    val form: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EditField(name, { name = it.take(20) }, "Nom du profil", Modifier.fillMaxWidth(), keyboardType = KeyboardType.Text,
                textStyle = MaterialTheme.typography.titleMedium, initialFocus = true)
            Label("Avatar")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(Profiles.AVATAR_COUNT) { a ->
                    val s = if (tv) 62.dp else 66.dp
                    TvFocusable({ avatar = a }, Modifier.size(s), shape = CircleShape, focusedScale = 1.12f) {
                        Avatar(a, s)
                        if (a == avatar) Box(Modifier.fillMaxSize().background(Color(0x80000000)), contentAlignment = Alignment.Center) {
                            Text("✓", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
            }
            Label("Langue par défaut des séries")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("VF", "VOSTFR").forEach { l -> Chip(l, { lang = l }, selected = lang == l) }
            }
            ButtonFlow(Modifier.padding(top = 10.dp)) {
                Chip(if (existing == null) "Créer le profil" else "Enregistrer", { save() })
                Chip("Annuler", { nav.pop() })
                if (existing != null) Chip("Supprimer", { askDelete = true })
            }
        }
    }
    val title = if (existing == null) "Nouveau profil" else "Modifier le profil"
    if (tv || com.tvstream.app.ui.LocalWide.current) Row(Modifier.fillMaxSize().ambientBackground(0.15f).then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(horizontal = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(260.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(avatar, 200.dp, Modifier.clip(CircleShape))
            Text(name.ifBlank { title }, fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, color = TvColors.Text,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 20.dp))
        }
        Spacer(Modifier.width(56.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 28.dp, horizontal = 8.dp)) { form() }
    } else Column(Modifier.fillMaxSize().ambientBackground(0.5f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
        PageHeader(title)
        Avatar(avatar, 132.dp, Modifier.padding(vertical = 10.dp).clip(CircleShape).align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(14.dp))
        form()
    }
}

@Composable
private fun Label(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TvColors.Text,
    modifier = Modifier.padding(top = 6.dp))
