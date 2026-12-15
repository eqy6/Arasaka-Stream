package com.tvstream.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvstream.app.data.Detail
import com.tvstream.app.data.Episode
import com.tvstream.app.data.LangGroup
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Player
import com.tvstream.app.data.Profile
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Tmdb
import com.tvstream.app.data.WatchMeta
import org.json.JSONArray
import java.io.File
import java.util.Properties

/** Profils PC : même code que l'app Android (Profiles.kt), stockés dans %USERPROFILE%\.arasaka\profiles.properties. */
object DesktopProfileStore : Profiles.Store {
    private val file = File(Config.dir, "profiles.properties")
    private val props = Properties().also { p -> if (file.exists()) runCatching { file.inputStream().use { p.load(it) } } }
    private fun save() = synchronized(props) { runCatching { file.outputStream().use { props.store(it, "Arasaka - profils") } } }

    override fun get(key: String): String? = props.getProperty(key)
    override fun put(key: String, value: String?) { if (value == null) props.remove(key) else props.setProperty(key, value); save() }
    override fun getSet(key: String): Set<String> = props.getProperty(key)?.let { s ->
        runCatching { JSONArray(s).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }.getOrNull()
    } ?: emptySet()
    override fun putSet(key: String, value: Set<String>) = put(key, JSONArray(value.toList()).toString())
    override fun onMain(f: () -> Unit) { if (javax.swing.SwingUtilities.isEventDispatchThread()) f() else javax.swing.SwingUtilities.invokeLater(f) }
}

private val AVATAR_FILES = (1..13).map { if (it == 12) "avatars/avatar_12.webp" else "avatars/avatar_%02d.jpg".format(it) }

@Composable
fun Avatar(index: Int, size: Dp, modifier: Modifier = Modifier) {
    val i = ((index % AVATAR_FILES.size) + AVATAR_FILES.size) % AVATAR_FILES.size
    Image(painterResource(AVATAR_FILES[i]), null, contentScale = ContentScale.Crop, modifier = modifier.size(size))
}

// ======================================================================= « Qui regarde ? »

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfilesScreen(nav: Nav) {
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    var manage by remember { mutableStateOf(false) }
    val list = Profiles.list()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource("arasaka_logo.jpg"), "Arasaka", contentScale = ContentScale.Fit, modifier = Modifier.height(90.dp))
            Spacer(Modifier.height(10.dp))
            Text(if (manage) "Gérer les profils" else "Qui regarde ?", color = C.Text, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(40.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally), modifier = Modifier.widthIn(max = 1100.dp)) {
                list.forEach { p ->
                    ProfileTile(p.name, p.lang, manage, { Avatar(p.avatar, 150.dp) }) {
                        if (manage) nav.push(Screen.EditProfile(p.id))
                        else { Profiles.select(p); nav.root(Screen.Home) }
                    }
                }
                if (list.size < 8) ProfileTile("Ajouter un profil", null, false, {
                    Box(Modifier.size(150.dp).background(C.Card), contentAlignment = Alignment.Center) { Text("+", color = C.Text, fontSize = 56.sp) }
                }) { nav.push(Screen.EditProfile(null)) }
            }
            Spacer(Modifier.height(40.dp))
            if (list.isNotEmpty()) Pill(if (manage) "Terminé" else "Gérer les profils") { manage = !manage }
        }
    }
}

@Composable
private fun ProfileTile(name: String, sub: String?, editing: Boolean, image: @Composable () -> Unit, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hovered) 1.06f else 1f, tween(150), label = "tile")
    Column(Modifier.width(150.dp).hoverable(hover).clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(22.dp))
            .border(if (hovered) 3.dp else 0.dp, if (hovered) Color.White else Color.Transparent, RoundedCornerShape(22.dp))) {
            image()
            if (editing) Box(Modifier.size(150.dp).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Text("✎", color = Color.White, fontSize = 40.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(name, color = if (hovered) C.Text else C.Dim, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        sub?.let { Text(it, color = C.Dim, fontSize = 13.sp) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditProfileScreen(nav: Nav, id: String?) {
    val existing = remember(id) { Profiles.list().firstOrNull { it.id == id } }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var avatar by remember { mutableIntStateOf(existing?.avatar ?: (Profiles.list().size % 13)) }
    var lang by remember { mutableStateOf(existing?.lang ?: "VF") }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 860.dp).padding(40.dp)) {
            Text(if (existing == null) "Nouveau profil" else "Modifier le profil", color = C.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(avatar, 120.dp, Modifier.clip(RoundedCornerShape(20.dp)))
                Spacer(Modifier.width(28.dp))
                Column(Modifier.weight(1f)) {
                    OutlinedTextField(name, { name = it.take(20) }, singleLine = true, label = { Text("Nom") },
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.White, unfocusedBorderColor = C.Line,
                            focusedTextColor = C.Text, unfocusedTextColor = C.Text, cursorColor = C.Accent, focusedLabelColor = C.Text, unfocusedLabelColor = C.Dim),
                        modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(14.dp))
                    Text("Langue par défaut des séries", color = C.Dim, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("VF", "VOSTFR").forEach { l -> Pill(l, primary = lang == l) { lang = l } }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Text("Image", color = C.Dim, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                (0 until 13).forEach { i ->
                    Avatar(i, 74.dp, Modifier.clip(RoundedCornerShape(14.dp))
                        .border(if (i == avatar) 3.dp else 0.dp, if (i == avatar) Color.White else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { avatar = i }.pointerHoverIcon(PointerIcon.Hand))
                }
            }
            Spacer(Modifier.height(30.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill("Enregistrer", primary = true) {
                    val n = name.trim().ifEmpty { "Profil ${Profiles.list().size + 1}" }
                    if (existing != null) Profiles.update(existing.copy(name = n, avatar = avatar, lang = lang))
                    else Profiles.create(n, avatar, lang)
                    nav.pop()
                }
                Pill("Annuler") { nav.pop() }
                if (existing != null) Pill("Supprimer le profil") { Profiles.delete(existing.id); nav.pop() }
            }
        }
    }
}

// ======================================================================= Ma liste

@Composable
fun WatchListScreen(nav: Nav) {
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val items = Profiles.watchList()
    LazyVerticalGrid(GridCells.Adaptive(170.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 56.dp, end = 56.dp, top = 40.dp, bottom = 60.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text(Profiles.listName(), color = C.Text, fontSize = 34.sp, fontWeight = FontWeight.Black)
                Text(if (items.isEmpty()) "Vide pour l'instant : « + Ma liste » sur une fiche pour l'ajouter ici." else "${items.size} titres",
                    color = C.Dim, fontSize = 14.sp)
            }
        }
        items(items, key = { it.url }) { it ->
            PosterCard(MediaItem(it.url, it.title, it.poster), 170.dp) { nav.push(Screen.Detail(it.url, it.title)) }
        }
    }
}

// ======================================================================= lecture suivie (comme ui/Watch.kt sur Android)

fun buildMeta(d: Detail, lang: LangGroup?, epIndex: Int, ep: Episode?, playerIndex: Int, p: Player, episodePage: String?) = WatchMeta(
    pageUrl = d.url, title = d.title, poster = d.poster, series = d.langs.isNotEmpty(),
    lang = lang?.lang?.takeIf { ep != null }, episode = ep?.name, episodeIndex = if (ep != null) epIndex else -1,
    episodeClick = ep?.click, episodePage = episodePage,
    playerIndex = playerIndex, playerName = p.name, playerClick = p.click, playerUrl = p.url,
)

/** Minute de reprise si c'est le même épisode (pas terminé) ; le lecteur choisi devient celui de la reprise. */
fun resumeSeekFor(meta: WatchMeta): Double {
    val prog = Profiles.progressFor(meta.pageUrl)
    val same = prog != null && !prog.completed && prog.meta.episode == meta.episode && prog.meta.lang == meta.lang
    if (same && (prog!!.meta.playerIndex != meta.playerIndex || prog.meta.playerName != meta.playerName)) Profiles.switchProgressPlayer(meta)
    return if (same) prog!!.position else 0.0
}

/** Épisode suivant, même langue, même lecteur (par nom ; Vidora reste Vidora). */
suspend fun nextEpisodeMeta(m: WatchMeta): WatchMeta? {
    val d = Repo.detail(m.pageUrl)
    val g = d.langs.firstOrNull { it.lang == m.lang } ?: d.langs.firstOrNull() ?: return null
    val idx = m.episodeIndex + 1
    val ep = g.episodes.getOrNull(idx) ?: return null
    if (m.playerName == Tmdb.VIDORA_NAME) {
        Tmdb.vidoraPlayer(Tmdb.forDetail(d), d, ep)?.let { return buildMeta(d, g, idx, ep, m.playerIndex, it, null) }
    }
    val players = ep.players.ifEmpty { ep.pageUrl?.let { runCatching { Repo.detail(it).players }.getOrNull() } ?: emptyList() }
    val plIdx = players.indexOfFirst { it.name == m.playerName }.takeIf { it >= 0 } ?: m.playerIndex.takeIf { it in players.indices } ?: 0
    val pl = players.getOrNull(plIdx) ?: return null
    return buildMeta(d, g, idx, ep, plIdx, pl, ep.pageUrl?.takeIf { ep.players.isEmpty() })
}

/** « Reprendre » : même minute ; épisode terminé → le suivant. */
suspend fun resumeRequest(p: com.tvstream.app.data.Progress): PlayRequest? =
    if (!p.completed) PlayRequest.of(p.meta, p.position) else nextEpisodeMeta(p.meta)?.let { PlayRequest.of(it) }

@Suppress("unused")
private fun profileOf(p: Profile) = p
