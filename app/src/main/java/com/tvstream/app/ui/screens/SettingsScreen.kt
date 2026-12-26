package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tvstream.app.BuildConfig
import com.tvstream.app.data.Cast
import com.tvstream.app.discord.DiscordPresence
import com.tvstream.app.data.DomainResolver
import com.tvstream.app.data.Http
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Repository
import com.tvstream.app.data.SiteParser
import com.tvstream.app.player.PlayerActivity
import com.tvstream.app.ui.LocalDims
import com.tvstream.app.ui.LocalIsTv
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.ButtonFlow
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.components.EditField
import com.tvstream.app.ui.components.PageHeader
import com.tvstream.app.ui.components.SettingGroup
import com.tvstream.app.ui.components.SettingRow
import com.tvstream.app.ui.components.UpdateState
import com.tvstream.app.ui.theme.TvColors
import com.tvstream.app.ui.theme.ambientBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
/** Réglages. TV : rubriques à gauche, réglages à droite. Téléphone : tout dans une colonne. */
@Composable
fun SettingsScreen() {
    val pages = buildList<Pair<String, @Composable () -> Unit>> {
        add("Lecture" to { PlaybackSettings() })
        add("Alertes" to { AlertSettings() })
        add("Profil" to { ProfileSettings() })
        add("Sites" to { SiteSettings() })
        add("Application" to { AppSettings() })
        if (BuildConfig.DISCORD) add("Discord" to { DiscordSettings() })
    }
    // tablette à l'horizontale : deux colonnes (les adresses des sites et l'application à droite)
    if (com.tvstream.app.ui.LocalWide.current) {
        Column(Modifier.fillMaxSize().ambientBackground(0.5f).verticalScroll(rememberScrollState()).padding(horizontal = LocalDims.current.pad)
            .padding(bottom = 24.dp + LocalDims.current.bottomInset)) {
            PageHeader("Réglages")
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                pages.partition { it.first != "Sites" && it.first != "Application" }.toList().forEach { col ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        col.forEach { (title, page) -> SettingGroup(title) { page() } }
                    }
                }
            }
        }
        return
    }
    if (!LocalIsTv.current) {
        Column(Modifier.fillMaxSize().ambientBackground(0.5f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            .padding(bottom = 24.dp + LocalDims.current.bottomInset), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            PageHeader("Réglages")
            pages.forEach { (title, page) -> SettingGroup(title) { page() } }
        }
        return
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val pageFocus = remember { FocusRequester() }
    val tabFocus = remember { List(pages.size) { FocusRequester() } }
    Row(Modifier.fillMaxSize().padding(horizontal = 40.dp)) {
        Column(Modifier.width(200.dp).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PageHeader("Réglages", modifier = Modifier.padding(bottom = 10.dp))
            pages.forEachIndexed { i, (title, _) ->
                // parcourir les rubriques suffit à les afficher
                Chip(title, { tab = i }, Modifier.fillMaxWidth().focusProperties { right = pageFocus }, selected = i == tab, fill = true, focusRequester = tabFocus[i], requestInitialFocus = i == tab, onFocused = { tab = i })
            }
        }
        Spacer(Modifier.width(36.dp))
        key(tab) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 40.dp)) {
                // ◀ revient toujours sur la rubrique ouverte ; ▼ tout en bas ne saute pas dans la colonne de gauche
                Box(Modifier.focusRequester(pageFocus).focusProperties {
                    @Suppress("DEPRECATION")
                    exit = { when (it) { FocusDirection.Left -> tabFocus[tab]; FocusDirection.Down -> FocusRequester.Cancel; else -> FocusRequester.Default } }
                }.focusGroup()) { SettingGroup(null) { pages[tab].second() } }
            }
        }
    }
}

@Composable
private fun Note(t: String) = Text(t, style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.75f),
    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))

@Composable
private fun PlaybackSettings() {
    var autoNext by remember { mutableStateOf(Prefs.autoNext) }
    var autoPlayer by remember { mutableStateOf(Prefs.autoPlayer) }
    var skipIntro by remember { mutableStateOf(Prefs.skipIntro) }
    var sharpen by remember { mutableStateOf(Prefs.sharpen) }
    var tmdb by remember { mutableStateOf(Prefs.tmdb) }
    var adblock by remember { mutableStateOf(Prefs.adblock) }
    var strict by remember { mutableStateOf(Prefs.strictPlayers) }
    var desktop by remember { mutableStateOf(Prefs.desktopUa) }
    SettingRow("Épisode suivant automatique", "Compte à rebours à la fin de chaque épisode.", on = autoNext) { autoNext = !autoNext; Prefs.autoNext = autoNext }
    SettingRow("Lecteur suivant automatique", "Si un lecteur ne marche pas, l'app essaie le suivant toute seule.", on = autoPlayer) { autoPlayer = !autoPlayer; Prefs.autoPlayer = autoPlayer }
    SettingRow("Bouton « Passer l'intro »", "Animés : souvent trouvé tout seul. Séries : passe l'intro une fois à la main, l'app propose de la retenir.", on = skipIntro) { skipIntro = !skipIntro; Prefs.skipIntro = skipIntro }
    SettingRow("Image plus nette", "Meilleure qualité forcée, contraste un peu renforcé.", on = sharpen) { sharpen = !sharpen; Prefs.sharpen = sharpen }
    SettingRow("Images et infos TMDB", "Affiches, notes, distribution, vignettes d'épisodes et lecteur 4K.", on = tmdb) { tmdb = !tmdb; Prefs.tmdb = tmdb }
    SettingRow("Bloqueur de pubs", on = adblock) { adblock = !adblock; Prefs.adblock = adblock }
    SettingRow("Blocage strict dans les lecteurs", "À couper si un lecteur ne démarre pas.", on = strict) { strict = !strict; Prefs.strictPlayers = strict }
    SettingRow("Se présenter comme un ordinateur", "Certains sites affichent une page différente.", on = desktop) { desktop = !desktop; Prefs.desktopUa = desktop }
}

@Composable
private fun ProfileSettings() {
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    Profiles.current?.let { prof ->
        SettingRow("Langue des séries", "Choisie d'office à l'ouverture d'une fiche.", value = prof.lang) {
            Profiles.update(prof.copy(lang = if (prof.lang == "VF") "VOSTFR" else "VF"))
        }
        SettingRow("Nom et avatar", value = prof.name) { nav.push(Screen.EditProfile(prof.id)) }
    }
    SettingRow("Changer de profil") { nav.resetTo(Screen.Profiles) }
    ProfileCopy()
}

/** Copie des profils entre le téléphone et la TV (même Wi-Fi). Se lance depuis le téléphone. */
@Composable
private fun ProfileCopy() {
    if (BuildConfig.IS_TV) {
        Note("Copier les profils avec un téléphone : sur le téléphone, ouvre Réglages puis Profil. La TV te demandera d'accepter.")
        return
    }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<Boolean?>(null) }       // sens voulu, le temps de choisir la TV
    fun copy(toTv: Boolean) {
        if (busy) return
        if (Cast.target == null) { pick = toTv; return }
        busy = true
        status = "Accepte la demande sur la TV…"
        scope.launch { status = Cast.copyProfiles(toTv); busy = false }
    }
    SettingRow("Copier mes profils sur la TV", "Profils, listes et reprises, par le Wi-Fi. Ouvre Arasaka sur la TV.") { copy(true) }
    SettingRow("Copier les profils de la TV ici", "Ils s'ajoutent aux tiens, rien n'est effacé.") { copy(false) }
    status?.let { Note(it) }
    pick?.let { toTv ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { pick = null }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            CastPicker { pick = null; if (Cast.target != null) copy(toTv) }
        }
    }
}

@Composable
private fun AlertSettings() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Prefs.alerts) }
    var all by remember { mutableStateOf(Prefs.alertAllSoon) }
    SettingRow("Nouveaux épisodes et sorties", if (BuildConfig.IS_TV) "Affichés sur l'accueil : séries commencées ou dans ta liste, et films que tu attends."
        else "Une notification pour les séries commencées ou dans ta liste, et pour les films que tu attends.", on = on) {
        on = !on; Prefs.alerts = on
        com.tvstream.app.Alerts.schedule(ctx)
        com.tvstream.app.Alerts.ask(ctx)
    }
    if (on) SettingRow("Tous les films « Prochainement »", "Prévenir pour chaque film annoncé qui sort, pas seulement ceux que tu as choisis.", on = all) { all = !all; Prefs.alertAllSoon = all }
    // relu à chaque affichage : l'autorisation se change dans les réglages d'Android
    if (on && !BuildConfig.IS_TV && !com.tvstream.app.Alerts.allowed(ctx)) SettingRow("Autoriser les notifications", "Android les bloque pour l'instant. Touche ici pour les autoriser.") {
        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }
    }
}

@Composable
private fun SiteSettings() {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(Prefs.baseUrl) }
    var auto by remember { mutableStateOf(Prefs.autoDomain) }
    var source by remember { mutableStateOf(Prefs.domainSource) }
    var animeUrl by remember { mutableStateOf(Prefs.animeBaseUrl) }
    var tpl by remember { mutableStateOf(Prefs.searchTemplate) }
    var status by remember { mutableStateOf<String?>(null) }

    fun save() {
        Prefs.baseUrl = url
        Prefs.autoDomain = auto
        Prefs.animeBaseUrl = animeUrl
        Profiles.rebase(listOf(Prefs.baseUrl, Prefs.animeBaseUrl))
        Prefs.domainSource = source
        Prefs.searchTemplate = tpl
        Repository.clearCache()
        Prefs.bump()
        nav.resetTo(Screen.Home)
    }

    SettingRow("Trouver l'adresse du site tout seul", "Vérifiée à chaque lancement.", on = auto) { auto = !auto }
    if (auto) {
        val last = Prefs.lastDomainCheck
        Note("Adresse actuelle : ${url.ifEmpty { "pas encore détectée" }}" + if (last > 0) "\nDernière vérification : " +
            java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE).format(java.util.Date(last)) else "")
        EditField(source, { source = it.trim() }, "Page qui donne l'adresse", Modifier.fillMaxWidth())
        SettingRow("Vérifier l'adresse maintenant") {
            status = "Recherche de l'adresse…"
            scope.launch {
                status = try {
                    val found = DomainResolver.resolve(Prefs.normalizeBase(source))
                    val changed = found.trimEnd('/') != url.trimEnd('/')
                    url = found
                    if (changed) "Nouvelle adresse : $found. Enregistre pour l'utiliser." else "L'adresse est à jour : $found"
                } catch (e: Exception) { "Adresse introuvable : ${e.message}" }
            }
        }
        if (source != DomainResolver.DEFAULT_SOURCE) SettingRow("Remettre la page par défaut") { source = DomainResolver.DEFAULT_SOURCE }
    } else EditField(url, { url = it.trim() }, "Adresse du site", Modifier.fillMaxWidth())
    EditField(animeUrl, { animeUrl = it.trim() }, "Site des animés", Modifier.fillMaxWidth())

    // méthode de recherche : on passe de l'une à l'autre avec OK
    val presets = Prefs.SEARCH_PRESETS
    val at = presets.indexOfFirst { it.second == tpl }
    SettingRow("Méthode de recherche", "À changer seulement si la recherche ne trouve plus rien.", value = presets.getOrNull(at)?.first ?: "Personnalisée") {
        tpl = presets[(at + 1) % presets.size].second
    }
    if (tpl != Prefs.FORM_SEARCH) EditField(tpl, { tpl = it }, "Modèle de recherche ({base} = adresse, {q} = texte)", Modifier.fillMaxWidth())

    SettingRow("Tester la connexion") {
        val target = Prefs.normalizeBase(url)
        if (target.isEmpty()) { status = "Aucune adresse à tester."; return@SettingRow }
        status = "Test en cours…"
        scope.launch {
            status = try {
                withContext(Dispatchers.IO) {
                    val (final, html) = Http.get(target)
                    val h = SiteParser.parseHome(html, final)
                    "Le site répond : ${h.sections.size} rubriques, ${h.sections.sumOf { it.items.size }} titres, ${h.genres.size} genres."
                }
            } catch (e: Exception) { "Le site ne répond pas : ${e.message}" }
        }
    }
    status?.let { Note(it) }
    SettingRow("Ouvrir le site en mode web", "Utile si le site demande une vérification : laisse la page se charger, puis reviens.") {
        val target = Prefs.normalizeBase(url)
        if (target.isNotEmpty()) PlayerActivity.start(ctx, target, null, PlayerActivity.MODE_WEB)
    }
    ButtonFlow(Modifier.padding(top = 8.dp)) { Chip("Enregistrer les adresses", { save() }) }
}

@Composable
private fun AppSettings() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    SettingRow("Chercher une mise à jour", value = "Version ${BuildConfig.VERSION_NAME}") {
        status = "Recherche d'une mise à jour…"
        scope.launch { status = UpdateState.check(manual = true) }
    }
    SettingRow("Vider le cache", "Recharge toutes les pages du site.") { Repository.clearCache(); status = "Cache vidé." }
    status?.let { Note(it) }
    if (BuildConfig.IS_TV) Note("Depuis le téléphone : ouvre une fiche, puis « Regarder sur la TV ». Si cette TV n'apparaît pas, ajoute-la avec son adresse : " +
        (Cast.localIp() ?: "inconnue, vérifie le réseau"))
}

@Composable
private fun DiscordSettings() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    var linked by remember { mutableStateOf(DiscordPresence.linked) }
    var code by remember { mutableStateOf<DiscordPresence.DeviceCode?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    SettingRow("Afficher ce que je regarde", "Sur ton profil Discord : titre, épisode, affiche, temps écoulé et un lien vers la page GitHub de l'app. Jamais le site ni le lecteur.",
        on = DiscordPresence.enabled) { DiscordPresence.enable(!DiscordPresence.enabled) }
    if (!DiscordPresence.available) Note("La présence Discord n'a pas pu démarrer sur cet appareil.")

    if (linked) {
        SettingRow("Compte Discord relié", value = DiscordPresence.userName ?: "Oui") {}
        SettingRow("Délier le compte") { DiscordPresence.unlink(); linked = false; status = "Compte délié." }
    } else {
        SettingRow(if (code == null) "Relier mon compte Discord" else "Nouveau code",
            if (tv) "Un code à valider depuis ton téléphone ou ton PC." else "Facultatif si l'app Discord est installée sur ce téléphone.") {
            job?.cancel()
            code = null
            status = "Demande d'un code…"
            job = scope.launch {
                val c = runCatching { DiscordPresence.startLink() }.getOrElse { status = "Liaison impossible : ${it.message}"; return@launch }
                code = c
                status = null
                val err = DiscordPresence.finishLink(c)
                code = null
                if (err == null) { linked = true; status = "C'est relié" + (DiscordPresence.userName?.let { " : $it" } ?: "") + "." }
                else status = err
            }
        }
        code?.let { c ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Va sur ${c.url.removePrefix("https://")} et entre ce code :", style = MaterialTheme.typography.bodyLarge, color = TvColors.Text)
                Text(c.userCode, style = MaterialTheme.typography.displaySmall, color = TvColors.Ivory)
                Text("En attente de la validation…", style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.7f))
            }
            if (!tv) SettingRow("Ouvrir la page Discord") {
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(c.fullUrl ?: c.url))) }
            }
        }
    }
    status?.let { Note(it) }
    DiscordPresence.error?.let { Note("Dernier refus de Discord : $it") }
}
