package com.tvstream.app.adblock

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import com.tvstream.app.data.Prefs
import java.io.ByteArrayInputStream

object AdBlocker {
    private val hosts = HashSet<String>()
    private val urlPatterns = listOf(
        "popunder", "popads", "/pop.js", "/ads/", "/adserver", "adsbygoogle", "/afu.php",
        "/vast", "prebid", "/banner/", "clickunder", "/push/", "sw.js?", "/tag.min.js",
    )

    fun init(ctx: Context) {
        runCatching {
            ctx.assets.open("adblock_hosts.txt").bufferedReader().useLines { lines ->
                lines.map { it.substringBefore('#').trim().lowercase() }
                    .filter { it.isNotEmpty() }
                    .forEach { hosts += it }
            }
        }
    }

    fun isBlockedHost(host: String?): Boolean {
        if (host == null) return false
        var h = host.lowercase()
        while (true) {
            if (h in hosts) return true
            val i = h.indexOf('.')
            if (i < 0 || i == h.lastIndexOf('.')) return h in hosts
            h = h.substring(i + 1)
        }
    }

    /** TLD très utilisés par les régies à domaines jetables (pulletsbucky.cyou…). */
    private val junkTlds = setOf(
        "cyou", "top", "xyz", "click", "icu", "buzz", "sbs", "cfd", "lol", "quest", "monster", "bond",
        "rest", "pics", "autos", "boats", "homes", "yachts", "skin", "hair", "makeup", "beauty", "cam",
        "mom", "pro", "life", "fun", "space", "website", "site", "online", "store", "shop",
    )
    /** Chemin typique des tags pub : /1clkn/35789, /r6b15a174892d2/42662 */
    private val adTagPath = Regex("""^/[a-z0-9]{3,16}/\d{4,6}/?$""")

    fun isBlocked(url: String, mainFrame: Boolean = false): Boolean {
        if (!Prefs.adblock) return false
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host ?: return false
        if (isBlockedHost(host)) return true
        val lower = url.lowercase()
        if (urlPatterns.any { lower.contains(it) }) return true
        if (!mainFrame && !sameSite(host, Prefs.baseHost)) {
            val path = uri.path.orEmpty()
            if (adTagPath.matches(path) && uri.query.isNullOrEmpty()) return true
        }
        return false
    }

    private fun isJunkTld(host: String?) = host?.substringAfterLast('.')?.lowercase() in junkTlds

    private val cdnAllow = listOf(
        "jquery.com", "googleapis.com", "gstatic.com", "cloudflare.com", "jsdelivr.net", "unpkg.com",
        "bootstrapcdn.com", "fontawesome.com", "recaptcha.net", "hcaptcha.com",
        // bibliothèques de lecteurs vidéo
        "jwpcdn.com", "jwplatform.com", "jwplayer.com", "zencdn.net", "videojs.com", "plyr.io",
        "fluidplayer.com", "clappr.io", "flowplayer.com", "flowplayer.org", "hlsjs.video-dev.org",
        // fichiers des lecteurs Vidmoly (jQuery, styles) et Dood / Playmogo, rangés sur un autre domaine que le lecteur
        "staticmoly.me", "doodcdn.io", "doodcdn.co",
        // Swish y range les morceaux du film (adresses « ad-site… » qui ressemblent à de la pub)
        "tiktokcdn.com", "tiktokcdn-us.com", "tiktokcdn-eu.com",
    )

    private fun isCdn(h: String) = cdnAllow.any { h == it || h.endsWith(".$it") }

    private val mediaHint = Regex(
        """(?i)(\.(m3u8|mpd|mp4|m4s|m4a|m4v|ts|aac|webm|mkv|vtt|srt|ass|key|woff2?|ttf)(\?|$))|/(hls|dash|manifest|playlist|segment|stream|video|media|master|index-|seg-|frag|subtitles?|captions?|thumbnails?|sprite)"""
    )

    /**
     * Mode strict sur la page d'un hébergeur : toute requête vers un autre domaine est bloquée,
     * sauf flux vidéo / sous-titres / polices et CDN connus (les pubs viennent de domaines jetables).
     */
    fun isStrictBlocked(url: String, pageHost: String?, trusted: Collection<String> = emptyList()): Boolean {
        if (!Prefs.adblock || !Prefs.strictPlayers || pageHost == null) return false
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val h = uri.host ?: return false
        if (sameSite(h, pageHost) || isCdn(h) || trusted.any { sameSite(it, h) || sisterDomain(it, h) }) return false
        // reCAPTCHA invisible (google.com/recaptcha) : certains lecteurs (mixdrop) attendent son jeton
        if (uri.path.orEmpty().startsWith("/recaptcha/") && (h == "www.google.com" || h == "google.com")) return false
        // Dood vérifie que son serveur vidéo répond en y chargeant cette petite image ; sinon « Network error »
        if (uri.path == "/favicon.ico") return false
        return !mediaHint.containsMatchIn(uri.path.orEmpty() + (if (uri.query != null) "?" else ""))
    }

    /**
     * Demande faite par la balise vidéo elle-même : c'est le film, même sur un domaine inconnu
     * (Playmogo / Dood : cloudatacdn.com, adresse sans extension). Chrome y demande des morceaux, sans compression.
     */
    fun isMediaRequest(headers: Map<String, String>): Boolean = headers.any { (k, v) ->
        (k.equals("Range", true) && v.startsWith("bytes=")) || (k.equals("Accept-Encoding", true) && v.startsWith("identity"))
    }

    /** Domaines « frères » d'un lecteur : même squelette sans voyelles (mixdrop.top ↔ mxdrop.click). */
    fun sisterDomain(a: String, b: String): Boolean {
        fun skel(h: String) = h.lowercase().removePrefix("www.").split('.').dropLast(1).lastOrNull().orEmpty()
            .replace(Regex("[aeiouy0-9-]"), "")
        val x = skel(a); val y = skel(b)
        return x.length >= 4 && x == y
    }

    /** Sur la page d'un hébergeur vidéo : script .js tiers hors CDN connus = pub (ex. /in.js). */
    fun isThirdPartyScript(url: String, pageHost: String?, trusted: Collection<String> = emptyList()): Boolean {
        if (!Prefs.adblock || pageHost == null) return false
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val h = uri.host ?: return false
        if (!uri.path.orEmpty().lowercase().endsWith(".js")) return false
        if (mediaHint.containsMatchIn(uri.path.orEmpty())) return false   // segments HLS déguisés en .js
        return !sameSite(h, pageHost) && !isCdn(h) && trusted.none { sameSite(it, h) || sisterDomain(it, h) }
    }
    private val scriptTag = Regex("""<script\b[^>]*\bsrc\s*=\s*["']?([^"' >]+)[^>]*>\s*</script>""", RegexOption.IGNORE_CASE)

    /** Retire des pages du site les <script src> tiers (régies pub tournantes). */
    fun stripThirdPartyScripts(html: String, pageHost: String): String =
        scriptTag.replace(html) { m ->
            val src = m.groupValues[1]
            val h = runCatching { Uri.parse(if (src.startsWith("//")) "https:$src" else src).host }.getOrNull()
            when {
                h == null -> m.value                                   // script local
                sameSite(h, pageHost) -> m.value
                isCdn(h) -> m.value
                else -> "<!-- tvstream: script retiré $h -->"
            }
        }

    /**
     * Pages HTML du site configuré (frame principale ou iframe) : récupérées via OkHttp
     * (cookies partagés), nettoyées des scripts pub tiers, puis rendues à la WebView.
     */
    fun cleanSiteDocument(req: android.webkit.WebResourceRequest): WebResourceResponse? {
        if (!Prefs.adblock || req.method != "GET") return null
        val accept = req.requestHeaders["Accept"].orEmpty()
        if (!req.isForMainFrame && !accept.contains("text/html")) return null
        val url = req.url.toString()
        val host = req.url.host ?: return null
        if (!sameSite(host, Prefs.baseHost)) return null
        return runCatching {
            val b = okhttp3.Request.Builder().url(url)
            req.requestHeaders.forEach { (k, v) ->
                if (!k.equals("Accept-Encoding", true) && !k.equals("Cookie", true)) b.header(k, v)
            }
            com.tvstream.app.data.Http.client.newCall(b.build()).execute().use { resp ->
                if (resp.request.url.toString() != url) return null      // redirection : laisser la WebView gérer
                val type = resp.header("Content-Type").orEmpty()
                if (!resp.isSuccessful || !type.contains("html")) return null
                val html = stripThirdPartyScripts(resp.body?.string().orEmpty(), host)
                WebResourceResponse("text/html", "utf-8", resp.code, "OK",
                    mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(html.toByteArray()))
            }
        }.getOrNull()
    }

    fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    /** Compare les domaines "enregistrables" (approx. : deux derniers labels). */
    fun sameSite(a: String?, b: String?): Boolean {
        if (a == null || b == null) return false
        fun root(h: String) = h.lowercase().removePrefix("www.").split('.').takeLast(2).joinToString(".")
        return root(a) == root(b)
    }
}
