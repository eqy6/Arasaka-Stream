package com.tvstream.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tvstream.app.data.Http
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Repository
import com.tvstream.app.data.SiteParser
import com.tvstream.app.player.PlayerActivity
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.components.tvTextField
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen() {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    var url by remember { mutableStateOf(Prefs.baseUrl) }
    var tpl by remember { mutableStateOf(Prefs.searchTemplate) }
    var adblock by remember { mutableStateOf(Prefs.adblock) }
    var desktop by remember { mutableStateOf(Prefs.desktopUa) }
    var strict by remember { mutableStateOf(Prefs.strictPlayers) }
    var auto by remember { mutableStateOf(Prefs.autoDomain) }
    var animeUrl by remember { mutableStateOf(Prefs.animeBaseUrl) }
    var source by remember { mutableStateOf(Prefs.domainSource) }
    var domainStatus by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val urlFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { urlFocus.requestFocus() } }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = TvColors.Focus, unfocusedBorderColor = TvColors.SurfaceHi, cursorColor = TvColors.Accent,
        focusedLabelColor = TvColors.Text, unfocusedLabelColor = TvColors.TextDim,
    )

    fun save() {
        Prefs.baseUrl = url
        Prefs.autoDomain = auto
        Prefs.animeBaseUrl = animeUrl
        Prefs.domainSource = source
        Prefs.searchTemplate = tpl
        Prefs.adblock = adblock
        Prefs.desktopUa = desktop
        Prefs.strictPlayers = strict
        Repository.clearCache()
        Prefs.bump()
        nav.resetTo(Screen.Home)
    }

    val tv = com.tvstream.app.ui.LocalIsTv.current
    val fw = if (tv) 0.8f else 1f
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    com.tvstream.app.ui.components.TopGlow()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = if (tv) 40.dp else 20.dp, vertical = if (tv) 24.dp else 8.dp)
            .padding(bottom = com.tvstream.app.ui.LocalDims.current.bottomInset),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (tv) Text("Réglages", style = MaterialTheme.typography.headlineLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = TvColors.Text)
        else com.tvstream.app.ui.components.PageHeader("Réglages", "⚙", "Site, lecteurs et profil")
        // ---- Adresse du site : automatique (détection au lancement) ou manuelle
        Text("Adresse du site", color = TvColors.TextDim, style = MaterialTheme.typography.titleMedium)
        com.tvstream.app.ui.components.ButtonFlow {
            Chip("Automatique", { auto = true }, selected = auto, focusRequester = urlFocus)
            Chip("Manuel", { auto = false }, selected = !auto)
        }
        if (auto) {
            Text(
                "L'app vérifie l'adresse à chaque lancement sur la page d'adresses et la met à jour seule si le domaine a changé.",
                color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth(fw)
            )
            Text("Adresse actuelle : ${url.ifEmpty { "(pas encore détectée)" }}", color = TvColors.Text, style = if (tv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = source, onValueChange = { source = it.trim() }, singleLine = true,
                label = { Text("Page d'adresses (contient _SAFE_PAYLOAD)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, showKeyboardOnFocus = false),
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); focus.moveFocus(FocusDirection.Down) }),
                colors = fieldColors, modifier = Modifier.fillMaxWidth(fw).tvTextField(focus, keyboard),
            )
            com.tvstream.app.ui.components.ButtonFlow {
                Chip("Vérifier maintenant", {
                    domainStatus = "Recherche de l'adresse…"
                    scope.launch {
                        domainStatus = try {
                            val found = com.tvstream.app.data.DomainResolver.resolve(Prefs.normalizeBase(source))
                            val changed = found.trimEnd('/') != url.trimEnd('/')
                            url = found
                            if (changed) "Nouvelle adresse trouvée : $found (Enregistrer pour l'appliquer)" else "Adresse à jour : $found"
                        } catch (e: Exception) { "Échec de la détection : ${e.message}" }
                    }
                })
                if (source != com.tvstream.app.data.DomainResolver.DEFAULT_SOURCE) {
                    Chip("Page par défaut", { source = com.tvstream.app.data.DomainResolver.DEFAULT_SOURCE })
                }
            }
            val last = Prefs.lastDomainCheck
            Text(
                domainStatus ?: if (last > 0) "Dernière vérification : " +
                    java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE).format(java.util.Date(last)) else "Jamais vérifiée",
                color = TvColors.TextDim, style = MaterialTheme.typography.bodyLarge
            )
        } else {
            OutlinedTextField(
                value = url, onValueChange = { url = it.trim() }, singleLine = true,
                label = { Text("URL de base du site (ex. https://exemple.com/)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, showKeyboardOnFocus = false),
                keyboardActions = KeyboardActions(onNext = { keyboard?.hide(); focus.moveFocus(FocusDirection.Down) }),
                colors = fieldColors, textStyle = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.fillMaxWidth(fw).tvTextField(focus, keyboard),
            )
        }

        OutlinedTextField(
            value = animeUrl, onValueChange = { animeUrl = it.trim() }, singleLine = true,
            label = { Text("Site des animés (onglet Animés + recherche)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, showKeyboardOnFocus = false),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); focus.moveFocus(FocusDirection.Down) }),
            colors = fieldColors, modifier = Modifier.fillMaxWidth(fw).tvTextField(focus, keyboard),
        )

        Text("Modèle de recherche ({base} = URL, {q} = texte)", color = TvColors.TextDim, style = MaterialTheme.typography.titleMedium)
        com.tvstream.app.ui.components.ButtonFlow {
            Prefs.SEARCH_PRESETS.forEach { (name, value) -> Chip(name, { tpl = value }, selected = tpl == value) }
        }
        OutlinedTextField(
            value = tpl, onValueChange = { tpl = it }, singleLine = true,
            label = { Text("Modèle d'URL de recherche") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, showKeyboardOnFocus = false),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); focus.moveFocus(FocusDirection.Down) }),
            colors = fieldColors, modifier = Modifier.fillMaxWidth(fw).tvTextField(focus, keyboard),
        )

        com.tvstream.app.ui.components.ButtonFlow {
            Chip("Bloqueur de pubs : ${if (adblock) "ACTIVÉ" else "désactivé"}", { adblock = !adblock }, selected = adblock)
            Chip("Blocage strict lecteurs : ${if (strict) "oui" else "non"}", { strict = !strict }, selected = strict)
            Chip("User-Agent bureau : ${if (desktop) "oui" else "non"}", { desktop = !desktop }, selected = desktop)
        }

        Profiles.current?.let { prof ->
            @Suppress("UNUSED_VARIABLE") val v = Profiles.version
            Text("Langue par défaut des séries (profil ${prof.name})", color = TvColors.TextDim, style = MaterialTheme.typography.titleMedium)
            com.tvstream.app.ui.components.ButtonFlow {
                listOf("VF", "VOSTFR").forEach { l ->
                    Chip(l, { Profiles.update(prof.copy(lang = l)) }, selected = Profiles.current?.lang == l)
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        com.tvstream.app.ui.components.ButtonFlow {
            Chip("Enregistrer", { save() })
            Chip("Tester la connexion", {
                val target = Prefs.normalizeBase(url)
                if (target.isEmpty()) { status = "Saisis une URL."; return@Chip }
                status = "Test en cours…"
                scope.launch {
                    status = try {
                        withContext(Dispatchers.IO) {
                            val (final, html) = Http.get(target)
                            val h = SiteParser.parseHome(html, final)
                            "OK : $final\n${h.sections.size} sections, ${h.sections.sumOf { it.items.size }} éléments, " +
                                "${h.genres.size} genres · Films:${h.films != null} Séries:${h.series != null} Animes:${h.animes != null}"
                        }
                    } catch (e: Exception) {
                        "Échec : ${e.message}"
                    }
                }
            })
            Chip("Ouvrir le site (mode web)", {
                val target = Prefs.normalizeBase(url)
                if (target.isNotEmpty()) PlayerActivity.start(ctx, target, null, PlayerActivity.MODE_WEB)
            })
            Chip("Vider le cache", { Repository.clearCache(); status = "Cache vidé." })
            Chip("Mises à jour (v${com.tvstream.app.BuildConfig.VERSION_NAME})", {
                status = "Recherche d'une mise à jour…"
                scope.launch {
                    status = com.tvstream.app.ui.components.UpdateState.check(manual = true)
                }
            })
        }
        status?.let { Text(it, color = TvColors.Text, style = MaterialTheme.typography.bodyLarge) }
        if (com.tvstream.app.BuildConfig.IS_TV) {
            Spacer(Modifier.height(12.dp))
            Text("📱 Caster depuis le téléphone : ouvre une fiche sur l'app du téléphone → « Regarder sur la TV ». " +
                "Si cette TV n'apparaît pas, ajoute-la avec son adresse : ${com.tvstream.app.data.Cast.localIp() ?: "inconnue (pas de réseau ?)"}",
                color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth(fw))
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "Astuce : si le site affiche une vérification Cloudflare, ouvre-le une fois en mode web, " +
                "laisse la page se charger, puis reviens : les cookies sont partagés avec l'application.",
            color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth(fw)
        )
    }
}
}
