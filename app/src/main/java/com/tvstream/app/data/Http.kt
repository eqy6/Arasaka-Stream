package com.tvstream.app.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object Http {
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private var defaultUa: String = DESKTOP_UA

    val userAgent: String get() = if (Prefs.desktopUa) DESKTOP_UA else chromeUa(defaultUa)

    /** UA WebView → UA Chrome Android classique. */
    fun chromeUa(ua: String): String = ua.replace("; wv)", ")").replace(Regex("""Version/\d+(\.\d+)* """), "")

    /** Cookies partagés avec la WebView (Cloudflare, sessions). */
    private object WebViewCookieJar : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
            cookies.forEach { cm.setCookie(url.toString(), it.toString()) }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val raw = runCatching { CookieManager.getInstance().getCookie(url.toString()) }.getOrNull()
                ?: return emptyList()
            return raw.split(";").mapNotNull { Cookie.parse(url, it.trim()) }
        }
    }

    /**
     * Décalage horloge de l'appareil ↔ serveurs (ms, positif = appareil en retard), d'après l'en-tête Date.
     * Une TV en retard de quelques jours rejette des certificats récents (ex. JW Player : Vidara…).
     */
    @Volatile var clockSkewMs: Long? = null
        private set

    private fun noteServerTime(serverMs: Long) { clockSkewMs = serverMs - System.currentTimeMillis() }

    /** Texte d'alerte si l'heure de l'appareil est fausse de plus de 3 h, sinon null. */
    fun clockWarning(): String? {
        val skew = clockSkewMs ?: return null
        if (kotlin.math.abs(skew) < 3 * 3600_000L) return null
        val h = kotlin.math.abs(skew) / 3600_000L
        val ecart = if (h >= 48) "${h / 24} jours" else "$h h"
        val sens = if (skew > 0) "en retard" else "en avance"
        return "L'heure de l'appareil est $sens de $ecart : certains lecteurs (Vidara…) ne marcheront pas. " +
            "Mets la date et l'heure en automatique dans les paramètres."
    }

    lateinit var client: OkHttpClient
        private set
    lateinit var imageClient: OkHttpClient
        private set

    fun init(ctx: Context) {
        // le demander charge tout le moteur web (lent sur TV) : valeur du dernier lancement, vérifiée ensuite en arrière-plan
        val saved = Prefs.getString("web_ua")
        fun ask() = runCatching { WebSettings.getDefaultUserAgent(ctx) }.getOrNull()?.also { defaultUa = it; if (it != saved) Prefs.putString("web_ua", it) }
        if (saved.isNullOrEmpty()) ask()
        else {
            defaultUa = saved
            Thread { Thread.sleep(6_000); ask() }.apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        }
        client = OkHttpClient.Builder()
            .cookieJar(WebViewCookieJar)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", userAgent)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "fr-FR,fr;q=0.9,en;q=0.6")
                    .build()
                chain.proceed(req).also { resp -> resp.headers.getDate("Date")?.let { noteServerTime(it.time) } }
            }
            .build()
        imageClient = client.newBuilder()
            .addInterceptor { chain ->
                val b = chain.request().newBuilder()
                // Referer = le site de l'image (flemmix ou site des animés)
                val u = chain.request().url
                b.header("Referer", "${u.scheme}://${u.host}/")
                chain.proceed(b.build())
            }
            .build()
    }

    /** Retourne (urlFinale, html). */
    fun get(url: String, referer: String? = null): Pair<String, String> {
        val rb = Request.Builder().url(url)
        if (referer != null) rb.header("Referer", referer)
        client.newCall(rb.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if ((resp.code == 403 || resp.code == 503) &&
                (body.contains("cf-chl") || body.contains("Just a moment") || body.contains("challenge-platform"))
            ) {
                throw ChallengeException("Protection Cloudflare détectée. Ouvre le site en mode web une fois pour la valider, puis réessaie.")
            }
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} sur $url")
            return resp.request.url.toString() to body
        }
    }
}
