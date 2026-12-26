package com.tvstream.app.discord

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tvstream.app.BuildConfig
import com.tvstream.app.data.Tmdb
import com.tvstream.app.data.WatchMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Présence Discord : « Regarde <titre> » sur le profil Discord pendant la lecture.
 *
 * - Liaison du compte une fois pour toutes par code (discord.com/activate), même sur TV sans navigateur.
 * - Sans liaison, sur téléphone, le SDK passe par l'app Discord si elle est installée et connectée.
 * - Ne montre que le titre, l'épisode, l'affiche TMDB, un lien TMDB et la page GitHub de l'app : jamais le site ni le lecteur.
 * Tout ce qui touche au SDK tourne sur un seul fil (exec) : le SDK n'est pas prévu pour plusieurs fils.
 */
object DiscordPresence {
    private const val TAG = "ArasakaDiscord"
    /** Page de l'app, ouverte en cliquant sur la présence. */
    private const val APP_URL = "https://github.com/${BuildConfig.UPDATE_REPO}"
    /** Logo de l'app, quand le titre n'a pas d'affiche TMDB. */
    private const val LOGO_URL = "https://raw.githubusercontent.com/${BuildConfig.UPDATE_REPO}/main/ps4/sce_sys/icon0.png"
    private const val API = "https://discord.com/api"
    private const val SCOPES = "openid sdk.social_layer_presence identify"
    private const val SCOPES_MIN = "openid sdk.social_layer_presence"

    private lateinit var sp: SharedPreferences
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private val exec = Executors.newSingleThreadScheduledExecutor { Thread(it, "discord").apply { isDaemon = true } }
    private val appId get() = BuildConfig.DISCORD_APP_ID

    /** Le SDK est-il dans cet APK et chargé ? */
    var available by mutableStateOf(false); private set
    private var started = false

    // état lu par l'écran des réglages
    var enabled by mutableStateOf(false); private set
    var userName by mutableStateOf<String?>(null); private set
    /** Dernier refus de Discord (affiché dans les réglages), ou null. */
    var error by mutableStateOf<String?>(null); private set
    val linked get() = sp.getString("access", null) != null

    // lecture en cours (fil exec uniquement)
    private data class Show(val id: Long, val meta: WatchMeta, val since: Long, val info: Tmdb.Info? = null, val poster: String? = null)
    private var current: Show? = null
    private var sent = false
    private var connecting = false
    private var connectAt = 0L
    private var refreshTry = 0L
    private var nextId = 1L
    private var idle = 0

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("discord", Context.MODE_PRIVATE)
        enabled = sp.getBoolean("enabled", false)
        userName = sp.getString("user", null)
    }

    /** À appeler depuis l'écran principal : le SDK a besoin d'une activité pour démarrer. */
    fun attach(activity: Activity) {
        if (!BuildConfig.DISCORD || started) return
        started = true
        // la bibliothèque est grosse : lue hors du fil de l'interface, une fois le premier écran affiché
        exec.schedule({
            val loaded = runCatching { System.loadLibrary("discord_partner_sdk"); System.loadLibrary("arasaka_discord") }
                .onFailure { Log.w(TAG, "SDK Discord indisponible", it) }.isSuccess
            if (loaded) activity.runOnUiThread {
                available = runCatching {
                    Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
                        .getMethod("setEngineActivity", Activity::class.java).invoke(null, activity)
                    true
                }.onFailure { Log.w(TAG, "SDK Discord indisponible", it) }.getOrDefault(false)
                if (available) {
                    exec.execute { DiscordNative.init(appId.toLong()) }
                    exec.scheduleWithFixedDelay({ runCatching { loop() }.onFailure { Log.w(TAG, "boucle", it) } }, 500, 250, TimeUnit.MILLISECONDS)
                }
            }
        }, 1500, TimeUnit.MILLISECONDS)
    }

    fun enable(on: Boolean) {
        enabled = on
        sp.edit().putBoolean("enabled", on).apply()
        if (!on && available) exec.execute { stopNow() }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Début d'une lecture. Renvoie un numéro à rendre à [stopped]. */
    fun watching(meta: WatchMeta): Long {
        if (!available) return 0
        val id = synchronized(this) { nextId++ }
        val since = System.currentTimeMillis() / 1000
        exec.execute { current = Show(id, meta, since); sent = false }
        // « Reprendre » ne passe pas par la fiche : l'affiche n'est pas encore connue. On la cherche, puis on renvoie la présence.
        if (enabled) scope.launch {
            val (info, poster) = runCatching { withTimeoutOrNull(20_000) { Tmdb.forWatch(meta) } }.getOrNull() ?: return@launch
            exec.execute { current?.takeIf { it.id == id }?.let { current = it.copy(info = info, poster = poster); sent = false } }
        }
        return id
    }

    /** Fin de la lecture [id] (un épisode suivant déjà lancé n'est pas effacé). */
    fun stopped(id: Long) {
        if (!available || id == 0L) return
        exec.execute { if (current?.id == id) stopNow() }
    }

    private fun stopNow() {
        current = null; sent = false
        DiscordNative.clear()
        if (connecting || DiscordNative.status() != 0) DiscordNative.disconnect()
        connecting = false
    }

    // ---------- boucle du SDK (fil exec) ----------

    private fun loop() {
        // rien à montrer et pas connecté : le SDK se repose (il tournait 4 fois par seconde pendant toute la navigation)
        if (current != null || DiscordNative.status() != 0) idle = 0 else if (++idle > 40) return
        DiscordNative.tick()
        val err = if (DiscordNative.lastResult() < 0) DiscordNative.lastError().ifEmpty { "refusée" } else null
        if (err != error) error = err
        // connexion bloquée (jeton refusé, réseau) : on retente au bout de 20 s
        if (connecting && DiscordNative.status() != DiscordNative.READY && System.currentTimeMillis() - connectAt > 20_000) connecting = false
        val show = current ?: return
        if (!enabled || sent) return
        val token = validToken()
        if (token == null) {
            // pas de compte relié : sur téléphone, passe par l'app Discord si elle est là
            if (!BuildConfig.IS_TV) send(show)
            return
        }
        when {
            DiscordNative.status() == DiscordNative.READY -> send(show)
            !connecting -> { connecting = true; connectAt = System.currentTimeMillis(); DiscordNative.connect(token) }
        }
    }

    private fun send(show: Show) {
        sent = true
        val m = show.meta
        val info = show.info ?: Tmdb.knownInfo(m.pageUrl)
        val title = info?.title?.ifEmpty { null } ?: Tmdb.cleanTitle(m.title)
        val state = when {
            m.series && !m.episode.isNullOrBlank() -> m.episode
            m.series -> "Série"
            else -> listOfNotNull("Film", info?.year).joinToString(" · ")
        }
        // seule une affiche TMDB est montrée (jamais une image du site), sinon le logo de l'app
        val poster = show.poster ?: info?.poster ?: m.poster?.takeIf { it.startsWith("https://image.tmdb.org/") } ?: LOGO_URL
        val link = info?.let { "https://www.themoviedb.org/${if (it.tv) "tv" else "movie"}/${it.id}" }
        Log.i(TAG, "présence : $title | ${if (poster == LOGO_URL) "logo" else "affiche $poster"}")
        DiscordNative.update(title.take(128), state?.take(128), poster, title.take(128).padEnd(2), show.since,
            "Découvrir Arasaka", APP_URL,
            if (link != null) "Voir sur TMDB" else null, link)
    }

    // ---------- jetons ----------

    private fun validToken(): String? {
        val access = sp.getString("access", null) ?: return null
        val exp = sp.getLong("expires", 0)
        if (exp - System.currentTimeMillis() > 24 * 3600_000L) return access
        // bientôt expiré : on le renouvelle
        val refresh = sp.getString("refresh", null) ?: return access
        if (System.currentTimeMillis() - refreshTry < 10 * 60_000L) return access
        refreshTry = System.currentTimeMillis()
        return runCatching {
            val o = post("$API/oauth2/token", "grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to appId)
            if (o.has("access_token")) { save(o); o.getString("access_token") }
            else { if (o.optString("error") == "invalid_grant") unlink(); null }
        }.getOrElse { access }
    }

    private fun save(o: JSONObject) {
        sp.edit()
            .putString("access", o.getString("access_token"))
            .putString("refresh", o.optString("refresh_token").ifEmpty { sp.getString("refresh", null) })
            .putLong("expires", System.currentTimeMillis() + o.optLong("expires_in", 604800) * 1000)
            .apply()
    }

    fun unlink() {
        sp.edit().remove("access").remove("refresh").remove("expires").remove("user").apply()
        userName = null
        if (available) exec.execute { sent = false; DiscordNative.clear(); DiscordNative.disconnect(); connecting = false }
    }

    private fun post(url: String, vararg form: Pair<String, String>): JSONObject {
        val body = FormBody.Builder().apply { form.forEach { add(it.first, it.second) } }.build()
        http.newCall(Request.Builder().url(url).post(body).build()).execute().use { r ->
            return JSONObject(r.body?.string().orEmpty().ifEmpty { "{}" })
        }
    }

    // ---------- liaison par code ----------

    data class DeviceCode(val userCode: String, val url: String, val fullUrl: String?, val deviceCode: String, val interval: Long, val expiresAt: Long, val scopes: String)

    /** Demande un code à saisir sur discord.com/activate. */
    suspend fun startLink(): DeviceCode = withContext(Dispatchers.IO) {
        var scopes = SCOPES
        var o = post("$API/oauth2/device/authorize", "client_id" to appId, "scope" to scopes)
        if (o.optString("error") == "invalid_scope") { scopes = SCOPES_MIN; o = post("$API/oauth2/device/authorize", "client_id" to appId, "scope" to scopes) }
        if (o.optString("error") == "invalid_client") error("l'application Discord n'accepte pas encore la liaison par code (option « Public Client » à activer dans l'onglet OAuth2 du portail)")
        if (!o.has("user_code")) error(o.optString("error_description").ifEmpty { o.optString("error").ifEmpty { o.optString("message", "réponse inattendue") } })
        DeviceCode(
            userCode = o.getString("user_code"),
            url = o.optString("verification_uri").ifEmpty { "https://discord.com/activate" },
            fullUrl = o.optString("verification_uri_complete").ifEmpty { null },
            deviceCode = o.getString("device_code"),
            interval = o.optLong("interval", 5).coerceAtLeast(2),
            expiresAt = System.currentTimeMillis() + o.optLong("expires_in", 300) * 1000,
            scopes = scopes,
        )
    }

    /** Attend la validation du code. Renvoie null si c'est bon, sinon le message d'erreur. */
    suspend fun finishLink(code: DeviceCode): String? = withContext(Dispatchers.IO) {
        var wait = code.interval
        while (System.currentTimeMillis() < code.expiresAt) {
            delay(wait * 1000)
            val o = runCatching {
                post("$API/oauth2/token", "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                    "device_code" to code.deviceCode, "client_id" to appId)
            }.getOrNull() ?: continue
            if (o.has("access_token")) {
                save(o)
                fetchUser(o.getString("access_token"))
                if (available) exec.execute { sent = false }
                return@withContext null
            }
            when (o.optString("error")) {
                "authorization_pending" -> {}
                "slow_down" -> wait += 5
                "access_denied" -> return@withContext "Liaison refusée sur Discord."
                "expired_token" -> return@withContext "Le code a expiré, recommence."
                else -> return@withContext o.optString("error_description").ifEmpty { o.optString("error", "Erreur inconnue") }
            }
        }
        "Le code a expiré, recommence."
    }

    private fun fetchUser(token: String) {
        val name = runCatching {
            http.newCall(Request.Builder().url("$API/users/@me").header("Authorization", "Bearer $token").build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val o = JSONObject(r.body?.string().orEmpty())
                o.optString("global_name").takeIf { it.isNotBlank() && it != "null" } ?: o.optString("username").takeIf { it.isNotBlank() }
            }
        }.getOrNull()
        sp.edit().putString("user", name).apply()
        userName = name
    }
}
