package com.tvstream.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvstream.app.data.Cast
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.fmtTime
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Choix de la TV où envoyer les lectures (téléphone). */
@Composable
fun CastPicker(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ip by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        Cast.startDiscovery(ctx)
        onDispose { }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth(0.92f).clip(RoundedCornerShape(22.dp)).background(TvColors.Surface)
                .clickable(enabled = false) {}.padding(22.dp)
        ) {
            Text("Regarder sur la TV", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Ouvre Arasaka sur la TV (même Wi-Fi) : elle apparaît ici.", color = TvColors.TextDim,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            if (Cast.devices.isEmpty()) Text("Recherche des TV…", color = TvColors.TextDim, style = MaterialTheme.typography.bodyLarge)
            Cast.devices.forEach { d ->
                val on = Cast.target?.host == d.host
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (on) TvColors.Accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f))
                        .clickable { Cast.target = d; onClose() }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (on) "✓" else "•", color = Color.White, modifier = Modifier.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name, color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text(if (on) "${d.host} · connectée" else d.host, color = TvColors.TextDim, style = MaterialTheme.typography.bodySmall)
                    }
                    // supprimer cette TV de la liste
                    Text("✕", color = TvColors.TextDim, fontSize = 18.sp,
                        modifier = Modifier.clip(CircleShape).clickable { Cast.forget(d) }.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("Elle n'apparaît pas ? Adresse IP de la TV (Réglages Arasaka sur la TV) :", color = TvColors.TextDim,
                style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(ip, { ip = it }, singleLine = true, placeholder = { Text("192.168.1.20") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.weight(1f))
                Spacer(Modifier.size(8.dp))
                Chip("Ajouter", {
                    msg = "Connexion…"
                    scope.launch {
                        val d = Cast.addManual(ip)
                        if (d != null) { Cast.target = d; onClose() } else msg = "Pas de réponse : Arasaka est-il ouvert sur la TV ?"
                    }
                })
            }
            msg?.let { Text(it, color = TvColors.Accent, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (Cast.target != null) Chip("Se déconnecter", { Cast.disconnect(); onClose() })
                Chip("Fermer", onClose)
            }
        }
    }
}

/** Télécommande de la TV (téléphone) : pause, ±10 s / ±30 s, arrêt, position. */
@Composable
fun RemoteScreen() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var lost by remember { mutableStateOf(false) }
    LaunchedEffect(Cast.target) {
        while (true) {
            val r = Cast.command("status")
            lost = r == null; if (r != null) st = r
            delay(1500)
        }
    }
    fun send(cmd: String, v: Int = 0) = scope.launch { Cast.command(cmd, v); delay(400); Cast.command("status")?.let { st = it } }

    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).statusBarsPadding().padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Color.White, fontSize = 34.sp, modifier = Modifier.clickable { nav.pop() }.padding(end = 14.dp))
            Column(Modifier.weight(1f)) {
                Text("Télécommande", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
                Text(Cast.target?.name ?: "Aucune TV", color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(36.dp))
        val s = st
        when {
            Cast.target == null -> Text("Choisis une TV avec « Regarder sur la TV » sur une fiche.", color = TvColors.TextDim)
            lost -> Text("TV injoignable. Arasaka est-il ouvert sur la TV, sur le même Wi-Fi ?", color = TvColors.Accent, textAlign = TextAlign.Center)
            s == null || !s.optBoolean("active") -> Text("Rien en lecture sur la TV.", color = TvColors.TextDim)
            else -> {
                Text(s.optString("title"), style = MaterialTheme.typography.headlineSmall, color = Color.White, textAlign = TextAlign.Center)
                s.optString("episode").takeIf { it.isNotEmpty() && it != "null" }?.let {
                    Text(it, color = TvColors.TextDim, style = MaterialTheme.typography.bodyLarge)
                }
                s.optString("player").takeIf { it.isNotEmpty() && it != "null" }?.let {
                    Text(it, color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium)
                }
                val pos = s.optDouble("pos"); val dur = s.optDouble("dur")
                Spacer(Modifier.height(26.dp))
                if (dur > 0) {
                    LinearProgressIndicator(progress = { (pos / dur).toFloat().coerceIn(0f, 1f) }, color = TvColors.Accent,
                        trackColor = Color.White.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)))
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text(fmtTime(pos), color = TvColors.TextDim, modifier = Modifier.weight(1f))
                        Text(fmtTime(dur), color = TvColors.TextDim)
                    }
                } else Text(if (s.optBoolean("video")) "Lecture en cours…" else "Chargement du lecteur sur la TV…", color = TvColors.TextDim)
            }
        }
        Spacer(Modifier.height(40.dp))
        // boutons à la taille de l'écran : les 5 tiennent toujours sur la ligne, centrés
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 8.dp
            val small = ((maxWidth - gap * 4) / 5.4f).coerceAtMost(60.dp)
            val big = small * 1.4f
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                RoundBtn("−30", small) { send("seek", -30) }
                RoundBtn("−10", small) { send("seek", -10) }
                RoundBtn(if (st?.optBoolean("playing") == true) "❚❚" else "▶", big, accent = true) { send("toggle") }
                RoundBtn("+10", small) { send("seek", 10) }
                RoundBtn("+30", small) { send("seek", 30) }
            }
        }
        Spacer(Modifier.height(30.dp))
        Chip("Arrêter la vidéo sur la TV", { send("stop") })
        // taper la recherche au clavier du téléphone, résultats sur la TV
        Spacer(Modifier.height(28.dp))
        var q by remember { mutableStateOf("") }
        var qMsg by remember { mutableStateOf<String?>(null) }
        val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        fun sendSearch() {
            val t = q.trim()
            if (t.length < 2) { qMsg = "Tape au moins 2 lettres"; return }
            kb?.hide()
            scope.launch { qMsg = if (Cast.search(t)) "« $t » affiché sur la TV" else "La TV ne répond pas" }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Rechercher sur la TV…") },
                leadingIcon = { com.tvstream.app.ui.components.LineIcon(com.tvstream.app.ui.components.Ico.SEARCH, TvColors.TextDim, 20.dp) }, shape = RoundedCornerShape(28.dp),
                keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { sendSearch() }),
                modifier = Modifier.weight(1f))
            Spacer(Modifier.size(8.dp))
            Chip("Envoyer", { sendSearch() })
        }
        qMsg?.let { Text(it, color = TvColors.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
        Spacer(Modifier.height(12.dp))
        Chip("Se déconnecter de la TV", { Cast.disconnect(); nav.pop() })
    }
}

@Composable
private fun RoundBtn(label: String, size: androidx.compose.ui.unit.Dp, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (accent) TvColors.Accent else Color.White.copy(alpha = 0.10f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (accent) TvColors.Ink else Color.White, fontSize = if (accent) 26.sp else 15.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.Bold) }
}
