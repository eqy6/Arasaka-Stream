package com.tvstream.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.tvstream.app.data.DomainResolver
import com.tvstream.app.data.Follow
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Repository
import com.tvstream.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Nouveaux épisodes et films attendus. Téléphone et tablette : vérification toutes les 4 h environ, même app fermée,
 * avec une notification. TV : vérification à l'ouverture, affichée sur l'accueil.
 */
object Alerts {
    private const val CHANNEL = "sorties"
    private const val JOB = 4801
    private val lock = Mutex()

    /** Titre à ouvrir, demandé par une notification (l'écran principal l'ouvre puis le remet à null). */
    data class Target(val url: String, val title: String, val poster: String?, val profile: String?)
    var target by mutableStateOf<Target?>(null)

    /** Demande l'autorisation des notifications (l'écran principal affiche la fenêtre d'Android). */
    var askPermission by mutableStateOf(false)

    fun allowed(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    /** L'utilisateur vient de suivre un titre : il faut pouvoir le prévenir. */
    fun ask(ctx: Context) {
        if (BuildConfig.IS_TV || !Prefs.alerts || Build.VERSION.SDK_INT < 33) return
        if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askPermission = true
    }

    /** Programme (ou arrête) la vérification régulière. */
    fun schedule(ctx: Context) {
        if (BuildConfig.IS_TV) return
        val js = ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        if (!Prefs.alerts) { js.cancel(JOB); return }
        if (js.getPendingJob(JOB) != null) return
        runCatching {
            js.schedule(JobInfo.Builder(JOB, ComponentName(ctx, AlertJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(4L * 3600_000).setPersisted(true).build())
        }.onFailure { android.util.Log.w("TVStream", "alertes : $it") }
    }

    /** Cherche les nouveautés ; `minAge` évite de recommencer à chaque ouverture de l'app. */
    suspend fun check(ctx: Context, minAge: Long) = lock.withLock {
        if (!Prefs.alerts || Prefs.baseUrl.isEmpty() || System.currentTimeMillis() - Prefs.lastAlertCheck < minAge) return@withLock
        val soon = runCatching { Repository.soon(fresh = true) }.getOrDefault(emptyList())
        val found = Follow.check(soon, Prefs.alertAllSoon) { url -> kotlinx.coroutines.delay(250); Repository.fresh(url) }
        Prefs.lastAlertCheck = System.currentTimeMillis()
        android.util.Log.i("TVStream", "ALERTES ${found.size} nouveauté(s)")
        if (!BuildConfig.IS_TV) notify(ctx, found)
    }

    @SuppressLint("MissingPermission")
    private suspend fun notify(ctx: Context, found: List<Follow.Found>) {
        val nm = NotificationManagerCompat.from(ctx)
        if (found.isEmpty() || !nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Nouveaux épisodes et sorties", NotificationManager.IMPORTANCE_DEFAULT))
        val several = Profiles.list().size > 1
        found.take(6).forEach { f ->
            val title = com.tvstream.app.data.Tmdb.cleanTitle(f.item.title)
            val open = Intent(ctx, MainActivity::class.java).setAction("ouvrir:${f.profile.id}:${f.item.url}")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("url", f.item.url).putExtra("title", f.item.title).putExtra("poster", f.item.poster).putExtra("profile", f.profile.id)
            val id = (f.profile.id + f.item.url).hashCode()
            val picture = f.item.poster?.let { p ->
                val image = com.tvstream.app.data.Tmdb.cachedPosterState(f.item.url)?.ifEmpty { null } ?: p
                val r = coil.Coil.imageLoader(ctx).execute(coil.request.ImageRequest.Builder(ctx).data(image).size(256, 384).allowHardware(false).build())
                (r.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
            }
            nm.notify(id, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notif).setColor(0xFFE50914.toInt())
                .setContentTitle(title).setContentText(f.item.note).setLargeIcon(picture).setAutoCancel(true)
                .setSubText(if (several) f.profile.name else null)
                .setContentIntent(PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build())
        }
    }

    /** Notification touchée : seulement une page de nos deux sites (l'écran principal est ouvert aux autres apps). */
    fun handle(intent: Intent?) {
        val url = intent?.getStringExtra("url") ?: return
        val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return
        if (host != runCatching { java.net.URI(Prefs.baseUrl).host }.getOrNull() && !Repository.isAnime(url)) return
        intent.removeExtra("url")
        target = Target(url, intent.getStringExtra("title").orEmpty(), intent.getStringExtra("poster"), intent.getStringExtra("profile"))
    }
}

/** Vérification lancée par Android, app ouverte ou non. */
class AlertJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try {
                // le site a pu changer d'adresse depuis la dernière ouverture
                if (Prefs.autoDomain) DomainResolver.checkAndUpdate()
                Alerts.check(applicationContext, 3600_000)
            } catch (e: Exception) {
                android.util.Log.w("TVStream", "alertes : $e")
            } finally { jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { scope.cancel(); return true }
}