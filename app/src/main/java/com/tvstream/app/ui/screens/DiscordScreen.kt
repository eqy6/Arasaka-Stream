package com.tvstream.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tvstream.app.R
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Tmdb
import com.tvstream.app.discord.DiscordPresence
import com.tvstream.app.ui.LocalDims
import com.tvstream.app.ui.LocalIsTv
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.LocalWide
import com.tvstream.app.ui.components.Ico
import com.tvstream.app.ui.components.LineIcon
import com.tvstream.app.ui.components.SettingRow
import com.tvstream.app.ui.theme.TvColors
import com.tvstream.app.ui.theme.ambientBackground
import kotlinx.coroutines.launch

/** Même ton que la barre d'onglets : le logo reste blanc, pas de bleu Discord dans l'app. */
private val Disc = Color(0xFF1E1F23)
private val Online = Color(0xFF23A55A)

private const val LOGO = "M20.317 4.3698a19.7913 19.7913 0 0 0 -4.8851-1.5152.0741.0741 0 0 0 -.0785.0371c-.211.3753-.4447.8648-.6083 1.2495-1.8447-.2762-3.68-.2762-5.4868 0-.1636-.3933-.4058-.8742-.6177-1.2495a.077.077 0 0 0 -.0785-.037 19.7363 19.7363 0 0 0 -4.8852 1.515.0699.0699 0 0 0 -.0321.0277C.5334 9.0458-.319 13.5799.0992 18.0578a.0824.0824 0 0 0 .0312.0561c2.0528 1.5076 4.0413 2.4228 5.9929 3.0294a.0777.0777 0 0 0 .0842-.0276c.4616-.6304.8731-1.2952 1.226-1.9942a.076.076 0 0 0 -.0416-.1057c-.6528-.2476-1.2743-.5495-1.8722-.8923a.077.077 0 0 1 -.0076-.1277c.1258-.0943.2517-.1923.3718-.2914a.0743.0743 0 0 1 .0776-.0105c3.9278 1.7933 8.18 1.7933 12.0614 0a.0739.0739 0 0 1 .0785.0095c.1202.099.246.1981.3728.2924a.077.077 0 0 1 -.0066.1276 12.2986 12.2986 0 0 1 -1.873.8914.0766.0766 0 0 0 -.0407.1067c.3604.698.7719 1.3628 1.225 1.9932a.076.076 0 0 0 .0842.0286c1.961-.6067 3.9495-1.5219 6.0023-3.0294a.077.077 0 0 0 .0313-.0552c.5004-5.177-.8382-9.6739-3.5485-13.6604a.061.061 0 0 0 -.0312-.0286zM8.02 15.3312c-1.1825 0-2.1569-1.0857-2.1569-2.419 0-1.3332.9555-2.4189 2.157-2.4189 1.2108 0 2.1757 1.0952 2.1568 2.419 0 1.3332-.9555 2.4189-2.1569 2.4189zm7.9748 0c-1.1825 0-2.1569-1.0857-2.1569-2.419 0-1.3332.9554-2.4189 2.1569-2.4189 1.2108 0 2.1757 1.0952 2.1568 2.419 0 1.3332-.946 2.4189-2.1568 2.4189Z"

/** Rond sombre avec le logo Discord en blanc ; point vert quand la présence est activée. */
@Composable
fun DiscordBadge(size: Dp, modifier: Modifier = Modifier, dot: Boolean = true) {
    val path = remember { PathParser().parsePathString(LOGO).toPath() }
    Box(modifier.size(size).semantics { contentDescription = "Discord" }) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(Disc), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(size * 0.6f)) {
                scale(this.size.width / 24f, this.size.height / 24f, androidx.compose.ui.geometry.Offset.Zero) { drawPath(path, Color.White) }
            }
        }
        if (dot && DiscordPresence.enabled) Box(Modifier.align(Alignment.BottomEnd).size(size * 0.32f).clip(CircleShape).background(TvColors.Bg).padding(2.dp)
            .clip(CircleShape).background(Online))
    }
}

/** Page Discord : ce que ça fait, en quoi ça aide le projet, et comment se connecter. */
@Composable
fun DiscordScreen() {
    val nav = LocalNav.current
    val tv = LocalIsTv.current
    if (tv || LocalWide.current) {
        val first = remember { FocusRequester() }
        if (tv) LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Column(Modifier.fillMaxSize().ambientBackground(0.2f)) {
            if (!tv) BackButton { nav.pop() }
            Row(Modifier.fillMaxSize().padding(horizontal = if (tv) 56.dp else LocalDims.current.pad), horizontalArrangement = Arrangement.spacedBy(44.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = if (tv) 40.dp else 12.dp, bottom = 32.dp)) { Pitch() }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = if (tv) 40.dp else 12.dp, bottom = 32.dp)
                    .focusRequester(first).focusGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) { Connect() }
            }
        }
    } else Column(Modifier.fillMaxSize().ambientBackground(0.5f).verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
        BackButton { nav.pop() }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Pitch()
            Spacer(Modifier.height(26.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Connect() }
        }
    }
}

@Composable
private fun BackButton(onClick: () -> Unit) = Box(Modifier.statusBarsPadding().padding(12.dp).size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))
    .clickable(onClickLabel = "Retour", onClick = onClick), contentAlignment = Alignment.Center) { LineIcon(Ico.BACK, TvColors.Text) }

/** Présentation et aperçu. */
@Composable
private fun Pitch() {
    val tv = LocalIsTv.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        DiscordBadge(if (tv) 52.dp else 56.dp, dot = false)
        Spacer(Modifier.width(16.dp))
        PageTitle("Arasaka sur Discord")
    }
    Text("Pendant que tu regardes un film, une série ou un animé, ton profil Discord l'affiche : le titre, l'épisode, l'affiche et le temps écoulé.",
        style = MaterialTheme.typography.bodyLarge, color = TvColors.Text, modifier = Modifier.padding(top = 16.dp))
    Text("Tu soutiens le projet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TvColors.Text, modifier = Modifier.padding(top = 16.dp))
    Text("Un bouton « Découvrir Arasaka » apparaît avec : tes amis peuvent trouver l'app en un clic. C'est gratuit, et c'est la meilleure pub pour nous aider.",
        style = MaterialTheme.typography.bodyLarge, color = TvColors.Text, modifier = Modifier.padding(top = 4.dp))
    Text("Ce que tes amis voient", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TvColors.Text.copy(alpha = 0.75f),
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
    Preview()
    Text("Le site et le lecteur que tu utilises ne sont jamais montrés.", style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.75f),
        modifier = Modifier.padding(top = 10.dp))
}

@Composable
private fun PageTitle(t: String) = Text(t, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold, color = TvColors.Text)

/** Aperçu de la présence, avec le dernier titre regardé par le profil. */
@Composable
private fun Preview() {
    val last = remember { Profiles.progressList().firstOrNull()?.meta }
    val poster = last?.let { Tmdb.cachedPoster(MediaItem(it.pageUrl, it.title, it.poster)) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF232428)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val art = Modifier.size(76.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black)
        if (poster != null) AsyncImage(poster, null, contentScale = ContentScale.Crop, modifier = art)
        else Image(painterResource(R.drawable.arasaka_logo), null, contentScale = ContentScale.Fit, modifier = art)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Arasaka", style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.7f))
            Text(last?.let { Tmdb.cleanTitle(it.title) } ?: "Le titre que tu regardes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TvColors.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(last?.episode ?: if (last != null) "Film" else "Film ou épisode", style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.8f), maxLines = 1)
            Text("Découvrir Arasaka", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1,
                modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF4E5058)).padding(horizontal = 12.dp, vertical = 5.dp))
        }
    }
}

@Composable
private fun Hint(t: String) = Text(t, style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.75f), modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))

/** Activer, puis les façons de se connecter. */
@Composable
private fun Connect() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    var linked by remember { mutableStateOf(DiscordPresence.linked) }
    var code by remember { mutableStateOf<DiscordPresence.DeviceCode?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    SettingRow("Afficher ce que je regarde", when {
        !DiscordPresence.enabled -> "Désactivé : rien n'apparaît sur ton profil."
        tv && !linked -> "Activé. Il reste à relier ton compte juste en dessous."
        else -> "Activé : lance une vidéo et regarde ton profil Discord."
    }, on = DiscordPresence.enabled) { DiscordPresence.enable(!DiscordPresence.enabled) }

    Text("Se connecter", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = TvColors.Text, modifier = Modifier.padding(top = 12.dp))
    if (linked) {
        SettingRow("Compte relié", "Tout est prêt sur cet appareil.", value = DiscordPresence.userName ?: "Oui") {}
        SettingRow("Délier le compte") { DiscordPresence.unlink(); linked = false; status = "Compte délié." }
    } else {
        if (!tv) SettingRow("Avec l'app Discord", "Le plus simple : Discord doit être installé et connecté sur cet appareil. Rien d'autre à faire.") {
            DiscordPresence.enable(true)
            status = "C'est activé. Garde Discord connecté sur cet appareil et lance une vidéo."
        }
        SettingRow(if (code == null) "Avec un code" else "Demander un nouveau code",
            if (tv) "L'app te donne un code, tu l'entres sur Discord depuis ton téléphone ou ton PC. À faire une seule fois."
            else "Sans l'app Discord : tu entres un code sur le site de Discord. À faire une seule fois.") {
            job?.cancel()
            code = null
            status = "Demande d'un code…"
            job = scope.launch {
                val c = runCatching { DiscordPresence.startLink() }.getOrElse {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    status = "Liaison impossible : ${it.message}"; return@launch
                }
                code = c
                status = null
                val err = DiscordPresence.finishLink(c)
                code = null
                if (err == null) {
                    linked = true
                    DiscordPresence.enable(true)        // relier son compte, c'est vouloir l'afficher
                    status = "C'est relié" + (DiscordPresence.userName?.let { " : $it" } ?: "") + ". Merci pour le soutien."
                } else status = err
            }
        }
        code?.let { c ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.4f)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Va sur ${c.url.removePrefix("https://")} et entre ce code :", style = MaterialTheme.typography.bodyLarge, color = TvColors.Text)
                Text(c.userCode, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = TvColors.Ivory)
                Text("En attente de ta validation…", style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.8f))
            }
            if (!tv) SettingRow("Ouvrir la page Discord") {
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(c.fullUrl ?: c.url))) }
            }
        }
    }
    status?.let { Hint(it) }
    if (!DiscordPresence.available) Hint("Discord n'a pas pu démarrer sur cet appareil.")
    DiscordPresence.error?.let { Hint("Dernier refus de Discord : $it") }
}
