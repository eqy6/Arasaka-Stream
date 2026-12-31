package com.tvstream.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import com.tvstream.app.data.Prefs
import com.tvstream.app.ui.screens.BrowseScreen
import com.tvstream.app.ui.screens.DetailScreen
import com.tvstream.app.ui.screens.GenresScreen
import com.tvstream.app.ui.screens.HomeScreen
import com.tvstream.app.ui.screens.SearchScreen
import com.tvstream.app.ui.screens.SettingsScreen
import com.tvstream.app.ui.screens.ProfilesScreen
import com.tvstream.app.ui.screens.EditProfileScreen
import com.tvstream.app.ui.components.recordBackdrop
import com.tvstream.app.ui.theme.Appearance
import com.tvstream.app.ui.theme.TvColors
import com.tvstream.app.ui.theme.TvTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // téléphone : l'app s'affiche jusqu'en haut de l'écran (sous l'heure / la batterie), plus de bande noire
        if (!com.tvstream.app.BuildConfig.IS_TV) enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(0xFF0E1014.toInt()),
        )
        com.tvstream.app.discord.DiscordPresence.attach(this)
        if (savedInstanceState == null) com.tvstream.app.Alerts.handle(intent)
        setContent { TvTheme { AppRoot() } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        com.tvstream.app.Alerts.handle(intent)
    }
}

@Composable
private fun AppRoot() {
    val nav = remember {
        Navigator(listOf(Screen.Profiles))
    }
    val holder = rememberSaveableStateHolder()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // À chaque lancement (mode automatique) : l'adresse du site est-elle toujours la bonne ?
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!Prefs.autoDomain) return@LaunchedEffect
        when (val r = com.tvstream.app.data.DomainResolver.checkAndUpdate()) {
            is com.tvstream.app.data.DomainResolver.Result.Changed ->
                android.widget.Toast.makeText(ctx, "Nouvelle adresse du site détectée : ${r.new}", android.widget.Toast.LENGTH_LONG).show()
            is com.tvstream.app.data.DomainResolver.Result.Failed ->
                android.util.Log.w("TVStream", "détection d'adresse impossible : ${r.message}")
            else -> {}
        }
    }
    // Notification touchée : le bon profil, puis la fiche
    val target = com.tvstream.app.Alerts.target
    androidx.compose.runtime.LaunchedEffect(target) {
        val t = target ?: return@LaunchedEffect
        com.tvstream.app.Alerts.target = null
        val profiles = com.tvstream.app.data.Profiles
        (profiles.list().firstOrNull { it.id == t.profile } ?: profiles.current)?.let { p ->
            profiles.select(p)
            nav.resetTo(Screen.Home)
            nav.push(Screen.Detail(t.url, t.title, t.poster))
        }
    }
    // Nouveaux épisodes et films attendus : à l'ouverture (au plus une fois par heure), puis régulièrement sur téléphone
    val profileId = com.tvstream.app.data.Profiles.current?.id
    androidx.compose.runtime.LaunchedEffect(profileId) {
        if (profileId == null) return@LaunchedEffect
        kotlinx.coroutines.delay(8_000)
        com.tvstream.app.Alerts.schedule(ctx)
        // une seule demande d'office, quand il y a déjà des séries à suivre
        if (!Prefs.alertsAsked && com.tvstream.app.data.Profiles.let { p -> p.watchList().isNotEmpty() || p.progressList().any { it.meta.series } }) {
            Prefs.alertsAsked = true
            com.tvstream.app.Alerts.ask(ctx)
        }
        while (com.tvstream.app.player.PlayerActivity.current?.get() != null) kotlinx.coroutines.delay(20_000)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.tvstream.app.Alerts.check(ctx.applicationContext, 3600_000) } }
    }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}
    val ask = com.tvstream.app.Alerts.askPermission
    androidx.compose.runtime.LaunchedEffect(ask) {
        if (!ask) return@LaunchedEffect
        com.tvstream.app.Alerts.askPermission = false
        if (android.os.Build.VERSION.SDK_INT >= 33) runCatching { permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }
    // Heure de l'appareil fausse (TV souvent en retard) → certains lecteurs refusés : prévenir une fois
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(10_000)
        com.tvstream.app.data.Http.clockWarning()?.let {
            android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    com.tvstream.app.ui.components.UpdateCheckOnLaunch()
    // TV : recherche tapée sur le téléphone → écran Recherche avec les résultats
    val incoming = com.tvstream.app.data.Cast.incomingSearch
    androidx.compose.runtime.LaunchedEffect(incoming) {
        val q = incoming ?: return@LaunchedEffect
        com.tvstream.app.data.Cast.incomingSearch = null
        // comme l'onglet Recherche (barre d'onglets visible) ; profil pas encore choisi : par-dessus
        if (com.tvstream.app.data.Profiles.current != null) nav.resetTo(Screen.Home)
        else if (nav.current.screen == Screen.Search) nav.pop()
        nav.push(Screen.Search)
        nav.current.cache["pq"] = q
    }
    BackHandler(enabled = nav.stack.size > 1) {
        val gone = nav.current
        if (nav.pop()) holder.removeState(gone.id.toString())
    }

    val isTv = remember { isTvDevice(ctx) }
    val contentFr = remember { androidx.compose.ui.focus.FocusRequester() }
    val mainTarget = remember { MainTarget() }
    val barFr = remember { androidx.compose.ui.focus.FocusRequester() }
    val tvTab = if (isTv) com.tvstream.app.ui.components.tvTabOf(nav) else -1
    val wide = !isTv && isWide(androidx.compose.ui.platform.LocalConfiguration.current)     // change quand on tourne la tablette
    CompositionLocalProvider(LocalNav provides nav, LocalIsTv provides isTv, LocalWide provides wide, LocalDims provides if (isTv) TvDims else if (wide) WideDims else PhoneDims,
        LocalBarFocus provides barFr, LocalMainTarget provides mainTarget, LocalTopInset provides if (tvTab >= 0) com.tvstream.app.ui.components.TV_TOPBAR_H else 0.dp) {
        Box(Modifier.fillMaxSize().background(TvColors.Bg)
            // téléphone : rien sous la barre de navigation Android (boutons / geste)
            .then(if (isTv) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars))) {
            val entry = nav.current
            // TV, onglets autres que l'accueil : halo de la couleur de la dernière affiche et place pour la barre
            val padTop = tvTab > 0
            if (padTop) Box(Modifier.fillMaxSize().drawBehind {
                val c = com.tvstream.app.ui.theme.Ambient.tint.mid      // lue au dessin : la page n'est pas recomposée
                drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to c.copy(alpha = 0.7f), 0.5f to c.copy(alpha = 0.1f), 1f to androidx.compose.ui.graphics.Color.Transparent))
            })
            // téléphone : barre du bas visible sur les écrans principaux ; en verre, elle a besoin de la page derrière elle
            val tabScreens = remember { listOf(Screen.Home, Screen.Search, Screen.Animes, Screen.WatchList, Screen.Settings) }
            val phoneTab = if (isTv) -1 else tabScreens.indexOf(entry.screen)
            val glass = !isTv && Appearance.style == Appearance.GLASS
            val backdrop = if (glass && Appearance.realGlass) com.tvstream.app.ui.components.rememberBackdrop() else null
            key(entry.id) {
              Box((if (padTop) Modifier.fillMaxSize().padding(top = com.tvstream.app.ui.components.TV_TOPBAR_H) else Modifier.fillMaxSize())
                  // TV : flèche bas depuis la barre d'onglets → retour dans la page, sur l'élément quitté
                  .then(if (tvTab >= 0) Modifier.focusRequester(contentFr).focusRestorer().focusGroup() else Modifier)
                  .then(if (backdrop != null && phoneTab >= 0) Modifier.recordBackdrop(backdrop) else Modifier)) {
                holder.SaveableStateProvider(entry.id.toString()) {
                    when (val s = entry.screen) {
                        Screen.Home -> HomeScreen(entry)
                        is Screen.Browse -> BrowseScreen(entry, s)
                        is Screen.Genres -> GenresScreen(entry, s)
                        Screen.Search -> SearchScreen(entry)
                        is Screen.Detail -> DetailScreen(entry, s)
                        is Screen.Find -> com.tvstream.app.ui.screens.FindScreen(s)
                        Screen.Settings -> SettingsScreen()
                        Screen.Profiles -> ProfilesScreen(entry)
                        Screen.Animes -> com.tvstream.app.ui.screens.AnimeScreen(entry)
                        Screen.WatchList -> com.tvstream.app.ui.screens.WatchListScreen(entry)
                        Screen.Calendar -> com.tvstream.app.ui.screens.CalendarScreen(entry)
                        is Screen.EditProfile -> EditProfileScreen(s)
                        Screen.Discord -> com.tvstream.app.ui.screens.DiscordScreen()
                        Screen.Remote -> com.tvstream.app.ui.screens.RemoteScreen()
                    }
                }
              }
            }
            // TV : barre d'onglets en haut (style PS4) sur les écrans principaux
            if (tvTab >= 0) com.tvstream.app.ui.components.TvTopBar(nav, tvTab, Modifier.align(androidx.compose.ui.Alignment.TopCenter),
                { if (mainTarget.ready) mainTarget.fr else contentFr }, barFr)
            if (com.tvstream.app.BuildConfig.IS_TV) com.tvstream.app.ui.components.TrailerPreviewHost()
            // Téléphone : barre de navigation en bas, en verre ou en couleur (Réglages, Apparence)
            if (phoneTab >= 0) {
                val tabs = remember { with(com.tvstream.app.ui.components.Ico) { listOf(
                    com.tvstream.app.ui.components.NavTab("Accueil", HOME), com.tvstream.app.ui.components.NavTab("Recherche", SEARCH),
                    com.tvstream.app.ui.components.NavTab("Animés", SPARK), com.tvstream.app.ui.components.NavTab("Ma liste", LIST),
                    com.tvstream.app.ui.components.NavTab("Réglages", SETTINGS)) } }
                val go = { i: Int -> if (i != phoneTab) { nav.resetTo(Screen.Home); if (i > 0) nav.push(tabScreens[i]) } }
                val place = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)
                    .then(if (wide) Modifier.widthIn(max = 560.dp) else Modifier)
                if (glass) com.tvstream.app.ui.components.LiquidGlassBar(tabs, phoneTab, go, backdrop, Appearance.glow.run { glow ?: bar }, place)
                else com.tvstream.app.ui.components.GlassNavBar(tabs, phoneTab, go, place)
            }
            // TV : un téléphone veut copier les profils
            com.tvstream.app.data.Cast.profileAsk?.let { a ->
                com.tvstream.app.ui.components.ConfirmDialog(
                    if (a.give) "Copier les profils vers le téléphone ?" else "Recevoir les profils du téléphone ?",
                    if (a.give) "Le téléphone recevra les profils, les listes et les reprises de cette TV."
                    else "Ils s'ajoutent à ceux de cette TV. Rien n'est effacé.",
                    "Accepter", onConfirm = { a.answer(true) }, onDismiss = { a.answer(false) })
            }
            // mise à jour disponible (GitHub) : fenêtre par-dessus tout
            com.tvstream.app.ui.components.UpdateDialog()
        }
    }
}
