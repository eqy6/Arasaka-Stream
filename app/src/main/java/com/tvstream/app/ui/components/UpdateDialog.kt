package com.tvstream.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tvstream.app.BuildConfig
import com.tvstream.app.data.Updater
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.launch

/** État partagé : la vérification au lancement et le bouton des Réglages ouvrent la même fenêtre. */
object UpdateState {
    var release by mutableStateOf<Updater.Release?>(null)
    var dismissed by mutableStateOf(false)
    var progress by mutableStateOf<Float?>(null)
    var error by mutableStateOf<String?>(null)
    var checking by mutableStateOf(false)

    /** Vérifie GitHub ; `manual` = depuis les Réglages (on affiche aussi « à jour »). */
    suspend fun check(manual: Boolean): String? {
        checking = true
        val r = try { Updater.check() } catch (e: Exception) {
            checking = false
            android.util.Log.i("TVStream", "MAJ : ${e.message}")
            return if (manual) "Vérification impossible : ${e.message}" else null
        }
        checking = false
        if (r != null) { release = r; dismissed = false; error = null; return null }
        return if (manual) "Arasaka est à jour (version ${BuildConfig.VERSION_NAME})." else null
    }
}

/** Fenêtre « Mise à jour disponible » (au-dessus de tout, utilisable à la télécommande). */
@Composable
fun UpdateDialog() {
    val rel = UpdateState.release ?: return
    if (UpdateState.dismissed) return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var needPermission by androidx.compose.runtime.remember { mutableStateOf(false) }

    fun start() {
        if (!Updater.canInstall(ctx)) { needPermission = true; Updater.openInstallPermission(ctx); return }
        needPermission = false
        UpdateState.error = null
        UpdateState.progress = 0f
        scope.launch {
            try {
                val apk = Updater.download(ctx, rel) { UpdateState.progress = it }
                UpdateState.progress = null
                if (Updater.isRealUpdate(ctx, apk)) Updater.install(ctx, apk)
                else UpdateState.error = "Le fichier publié contient encore la version ${BuildConfig.VERSION_NAME} : rien à installer."
            } catch (e: Exception) {
                UpdateState.progress = null
                UpdateState.error = e.message ?: "Téléchargement impossible"
            }
        }
    }

    // vraie fenêtre : ni les clics ni la télécommande n'atteignent la page derrière
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (UpdateState.progress == null) UpdateState.dismissed = true },
        properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 620.dp).fillMaxWidth(0.9f).clip(RoundedCornerShape(22.dp))
                .background(TvColors.Surface).padding(28.dp)
        ) {
            Text("Mise à jour disponible", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Version ${rel.version} (tu as la ${BuildConfig.VERSION_NAME})", color = TvColors.Accent,
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            if (rel.notes.isNotBlank()) {
                Text(rel.notes.replace(Regex("[#*`|]"), "").replace(Regex("\n{3,}"), "\n\n").trim(),
                    color = TvColors.TextDim, style = MaterialTheme.typography.bodyMedium, maxLines = 9,
                    modifier = Modifier.padding(top = 12.dp))
            }
            Spacer(Modifier.height(18.dp))
            val p = UpdateState.progress
            when {
                p != null -> {
                    Text("Téléchargement… ${(p * 100).toInt()} %", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    LinearProgressIndicator(progress = { p }, color = TvColors.Accent, trackColor = Color.White.copy(alpha = 0.15f),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                else -> {
                    if (needPermission) Text("Autorise « Installer des applis inconnues » pour Arasaka dans l'écran qui s'est ouvert, puis reviens et appuie sur Mettre à jour.",
                        color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp))
                    UpdateState.error?.let { Text(it, color = TvColors.Accent, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Chip("Mettre à jour", { start() }, requestInitialFocus = true)
                        Chip("Plus tard", { UpdateState.dismissed = true })
                    }
                }
            }
        }
    }
    }
}

/** Vérification discrète au lancement (une fois). */
@Composable
fun UpdateCheckOnLaunch() {
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(4_000)
        UpdateState.check(manual = false)
    }
}
