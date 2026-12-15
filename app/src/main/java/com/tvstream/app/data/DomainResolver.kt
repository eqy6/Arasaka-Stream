package com.tvstream.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Détection automatique de l'adresse du site (le domaine change régulièrement).
 * Même logique que le bot Telegram : la page d'adresses contient
 * `_SAFE_PAYLOAD = "<base64>"` → URL cible → on suit les redirections → URL finale.
 */
object DomainResolver {
    const val DEFAULT_SOURCE = "https://ww1.wiflix-adresses.fun/"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val PAYLOAD = Regex("""_SAFE_PAYLOAD\s*=\s*['"]([A-Za-z0-9+/=_-]+)['"]""")

    private val client by lazy {
        OkHttpClient.Builder()
            .followRedirects(true).followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** Extrait et décode `_SAFE_PAYLOAD` (base64 classique ou « URL-safe », padding optionnel). */
    fun decodePayload(html: String): String {
        val raw = PAYLOAD.find(html)?.groupValues?.get(1)
            ?: throw IllegalStateException("Variable _SAFE_PAYLOAD introuvable sur la page d'adresses.")
        var b64 = raw.replace('-', '+').replace('_', '/')
        b64 += "=".repeat((4 - b64.length % 4) % 4)
        val target = String(Base64.getDecoder().decode(b64), Charsets.UTF_8).trim()
        require(target.startsWith("http://") || target.startsWith("https://")) { "_SAFE_PAYLOAD décodé invalide : $target" }
        return target
    }

    private fun get(url: String): Pair<String, String> {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code} sur $url")
            return r.request.url.toString() to (r.body?.string().orEmpty())
        }
    }

    /** Résout l'adresse actuelle du site (URL de base normalisée, ex. https://flemmix.bio/). */
    suspend fun resolve(source: String = Prefs.domainSource): String = withContext(Dispatchers.IO) {
        val (_, html) = get(source)
        val target = decodePayload(html)
        val (final, _) = get(target)
        val u = java.net.URI(final)
        Prefs.normalizeBase("${u.scheme}://${u.host}/")
    }

    sealed interface Result {
        data class Unchanged(val url: String) : Result
        data class Changed(val old: String, val new: String) : Result
        data class Failed(val message: String) : Result
    }

    /** Vérifie et, si besoin, remplace l'URL enregistrée. */
    suspend fun checkAndUpdate(): Result = try {
        val found = resolve()
        val old = Prefs.baseUrl
        if (found.trimEnd('/') == old.trimEnd('/')) Result.Unchanged(found)
        else {
            Prefs.baseUrl = found
            Profiles.rebase(listOf(found))
            Repository.clearCache()
            withContext(Dispatchers.Main) { Prefs.bump() }
            Result.Changed(old, found)
        }.also { Prefs.lastDomainCheck = System.currentTimeMillis() }
    } catch (e: Exception) {
        Result.Failed(e.message ?: e.toString())
    }
}
