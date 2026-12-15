package com.tvstream.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.tvstream.app.data.Tmdb

/** Couleurs du nouveau style (sombre, bleu nuit, accent rouge Arasaka). */
object C {
    val Bg = Color(0xFF07090E)
    val Panel = Color(0xFF10131B)
    val Card = Color(0xFF171B25)
    val Line = Color(0x1FFFFFFF)
    val Text = Color(0xFFF3F4F7)
    val Dim = Color(0xFF9AA1AE)
    val Accent = Color(0xFFE50914)
    val Gold = Color(0xFFFFC94D)
}

sealed interface Screen {
    data object Home : Screen
    data object Animes : Screen
    data class Browse(val title: String, val url: String) : Screen
    data class Detail(val url: String, val title: String) : Screen
    data object Search : Screen
    data object WatchList : Screen
    data object Settings : Screen
    data class Player(val req: PlayRequest) : Screen
    data object Profiles : Screen
    data class EditProfile(val id: String?) : Screen
}

/** Fenêtre principale : plein écran pendant la lecture (barre latérale et barre du lecteur cachées). */
object AppWindow {
    var state: androidx.compose.ui.window.WindowState? = null
    var fullscreen by androidx.compose.runtime.mutableStateOf(false)
        private set
    fun goFullscreen(on: Boolean) {
        if (fullscreen == on) return
        fullscreen = on
        state?.placement = if (on) WindowPlacement.Fullscreen else WindowPlacement.Maximized
    }
}

class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Profiles)
    val current get() = stack.last()
    fun push(s: Screen) { stack += s }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun root(s: Screen) { stack.clear(); stack += s }
    fun replaceTop(s: Screen) { stack[stack.lastIndex] = s }
}

fun main() {
    Tmdb.init(FileStore("tmdb.properties"), System.getProperty("tmdb.token").orEmpty()) { Config.tmdb }
    com.tvstream.app.data.Profiles.init(DesktopProfileStore)
    application {
        val state = rememberWindowState(size = DpSize(1440.dp, 900.dp), placement = WindowPlacement.Maximized)
        AppWindow.state = state
        Window(onCloseRequest = ::exitApplication, state = state, title = "Arasaka",
            icon = painterResource("arasaka.xml")) {
            setSingletonImageLoaderFactory { ctx ->
                ImageLoader.Builder(ctx)
                    .components { add(OkHttpNetworkFetcherFactory(callFactory = { Net.images })) }
                    .crossfade(true).build()
            }
            MaterialTheme(colorScheme = darkColorScheme(primary = C.Accent, background = C.Bg, surface = C.Panel)) {
                App()
            }
        }
    }
}

@Composable
fun App() {
    val nav = remember { Nav() }
    LaunchedEffect(Unit) {
        Repo.resolveDomain()
        // test : ouvrir directement une fiche (variable d'environnement ARASAKA_OPEN=url)
        System.getenv("ARASAKA_OPEN")?.let { nav.push(Screen.Detail(it, "")) }
        // test : lancer une lecture (ARASAKA_PLAY=url|n° du lecteur ou url|vidora)
        System.getenv("ARASAKA_PLAY")?.split('|')?.let { (url, which) ->
            com.tvstream.app.data.Profiles.list().firstOrNull()?.let { com.tvstream.app.data.Profiles.select(it); nav.root(Screen.Home) }
            System.err.println("lecteur: test $url $which")
            val d = Repo.detail(url)
            val p = if (which == "vidora") com.tvstream.app.data.Tmdb.vidoraPlayer(Repo.tmdbFor(url), d, null) else d.players.getOrNull(which.toInt())
            if (p != null) nav.push(Screen.Player(
                if (p.url != null && p.click == null) PlayRequest(d.title, d.url, directUrl = p.url, label = p.name)
                else PlayRequest(d.title, d.url, playerClick = p.click, playerFirst = which == "0", label = p.name)))
        }
    }
    Row(Modifier.fillMaxSize().background(C.Bg)) {
        val chrome = nav.current !is Screen.Profiles && nav.current !is Screen.EditProfile
        if (chrome && !(AppWindow.fullscreen && nav.current is Screen.Player)) SideRail(nav)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Crossfade(nav.current, animationSpec = tween(250), label = "screen") { s ->
                when (s) {
                    Screen.Home -> HomeScreen(nav)
                    Screen.Animes -> HomeScreen(nav, anime = true)
                    is Screen.Browse -> BrowseScreen(nav, s)
                    is Screen.Detail -> DetailScreen(nav, s)
                    is Screen.Player -> PlayerScreen(nav, s)
                    Screen.Profiles -> ProfilesScreen(nav)
                    is Screen.EditProfile -> EditProfileScreen(nav, s.id)
                    Screen.WatchList -> WatchListScreen(nav)
                    else -> Placeholder(s)
                }
            }
        }
    }
}

/** Barre d'icônes à gauche (libellé au survol). */
@Composable
private fun SideRail(nav: Nav) {
    val home = remember { mutableStateListOf<Pair<String, String>>() }
    LaunchedEffect(Unit) {
        runCatching { Repo.home() }.getOrNull()?.let { h ->
            h.films?.let { home += "Films" to it.url }; h.series?.let { home += "Séries" to it.url }
        }
    }
    Column(
        Modifier.width(76.dp).fillMaxHeight().background(C.Bg).padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.foundation.Image(painterResource("arasaka.xml"), "Arasaka", Modifier.size(34.dp))
        Spacer(Modifier.height(36.dp))
        val cur = nav.current
        RailItem(Icons.Outlined.Home, "Accueil", cur == Screen.Home) { nav.root(Screen.Home) }
        RailItem(Icons.Outlined.Search, "Recherche", cur == Screen.Search) { nav.root(Screen.Search) }
        RailItem(Icons.Outlined.Movie, "Films", cur is Screen.Browse && cur.title == "Films") {
            home.firstOrNull { it.first == "Films" }?.let { nav.root(Screen.Browse("Films", it.second)) }
        }
        RailItem(Icons.Outlined.Tv, "Séries", cur is Screen.Browse && cur.title == "Séries") {
            home.firstOrNull { it.first == "Séries" }?.let { nav.root(Screen.Browse("Séries", it.second)) }
        }
        RailItem(Icons.Outlined.AutoAwesome, "Animés", cur == Screen.Animes) { nav.root(Screen.Animes) }
        RailItem(Icons.Outlined.BookmarkBorder, "Ma liste", cur == Screen.WatchList) { nav.root(Screen.WatchList) }
        Spacer(Modifier.weight(1f))
        RailItem(Icons.Outlined.Settings, "Réglages", cur == Screen.Settings) { nav.root(Screen.Settings) }
        // profil en cours : retour au choix du profil
        com.tvstream.app.data.Profiles.current?.let { p ->
            Spacer(Modifier.height(10.dp))
            Avatar(p.avatar, 38.dp, Modifier.clip(RoundedCornerShape(10.dp)).clickable { nav.root(Screen.Profiles) }.pointerHoverIcon(PointerIcon.Hand))
        }
    }
}

@Composable
private fun RailItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Box(Modifier.padding(vertical = 6.dp)) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                .background(if (selected) Color.White.copy(alpha = 0.10f) else if (hovered) Color.White.copy(alpha = 0.05f) else Color.Transparent)
                .hoverable(hover).clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = if (selected || hovered) C.Text else C.Dim, modifier = Modifier.size(23.dp))
        }
        if (selected) Box(Modifier.align(Alignment.CenterStart).offset(x = (-15).dp).width(3.dp).height(22.dp).clip(RoundedCornerShape(2.dp)).background(C.Accent))
        // libellé au survol
        val a by animateFloatAsState(if (hovered) 1f else 0f, tween(150), label = "tip")
        if (a > 0f) Text(label, color = C.Text.copy(alpha = a), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.CenterStart).offset(x = 56.dp).clip(RoundedCornerShape(8.dp))
                .background(C.Card.copy(alpha = 0.95f * a)).border(1.dp, C.Line, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

@Composable
private fun Placeholder(s: Screen) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(when (s) { Screen.Search -> "Recherche"; Screen.WatchList -> "Ma liste"; Screen.Settings -> "Réglages"; else -> "" },
                color = C.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Bientôt sur la version PC", color = C.Dim, fontSize = 15.sp)
        }
    }
}

/** Petit bouton arrondi (style plateforme). */
@Composable
fun Pill(text: String, primary: Boolean = false, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Text(
        text, color = if (primary) Color.Black else C.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
        modifier = Modifier.clip(CircleShape)
            .background(if (primary) (if (hovered) Color(0xFFDADADA) else Color.White) else Color.White.copy(alpha = if (hovered) 0.22f else 0.12f))
            .hoverable(hover).clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 22.dp, vertical = 11.dp),
    )
}
