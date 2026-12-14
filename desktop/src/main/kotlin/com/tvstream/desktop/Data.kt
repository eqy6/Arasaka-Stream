package com.tvstream.desktop

import com.tvstream.app.data.Detail
import com.tvstream.app.data.HomeData
import com.tvstream.app.data.PageData
import com.tvstream.app.data.SiteParser
import com.tvstream.app.data.Tmdb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Base64
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Réglages de l'app PC (fichier dans le dossier utilisateur : %USERPROFILE%\.arasaka). */
object Config {
    val dir = File(System.getProperty("user.home"), ".arasaka").apply { mkdirs() }
    private val file = File(dir, "settings.properties")
    private val props = Properties().also { p -> if (file.exists()) file.inputStream().use { p.load(it) } }

    private fun save() = synchronized(props) { file.outputStream().use { props.store(it, "Arasaka") } }
    private fun prop(key: String, def: String) = props.getProperty(key, def)
    private fun set(key: String, v: String) { props.setProperty(key, v); save() }

    var baseUrl: String get() = prop("baseUrl", "https://flemmix.bio/"); set(v) = set("baseUrl", v)
    var animeBaseUrl: String get() = prop("animeBaseUrl", "https://french-anime.com/"); set(v) = set("animeBaseUrl", v)
    var domainSource: String get() = prop("domainSource", "https://ww1.wiflix-adresses.fun/"); set(v) = set("domainSource", v)
    var tmdb: Boolean get() = prop("tmdb", "true") == "true"; set(v) = set("tmdb", v.toString())
}

/** Stockage clé → valeur dans un fichier (cache TMDB), écrit au plus toutes les 2 s. */
class FileStore(name: String) : Tmdb.Store {
    private val file = File(Config.dir, name)
    private val props = Properties().also { p -> if (file.exists()) runCatching { file.inputStream().use { p.load(it) } } }
    @Volatile private var dirty = false

    init {
        Thread({
            while (true) {
                Thread.sleep(2000)
                if (dirty) { dirty = false; synchronized(props) { runCatching { file.outputStream().use { props.store(it, null) } } } }
            }
        }, "store-$name").apply { isDaemon = true }.start()
    }

    override fun get(key: String): String? = props.getProperty(key)
    override fun put(key: String, value: String) { props.setProperty(key, value); dirty = true }
}

object Net {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private object Jar : CookieJar {
        private val store = ConcurrentHashMap<String, MutableList<Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val l = store.getOrPut(url.host) { mutableListOf() }
            synchronized(l) { cookies.forEach { c -> l.removeAll { it.name == c.name }; l += c } }
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> = store[url.host]?.let { synchronized(it) { it.toList() } } ?: emptyList()
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(Jar).followRedirects(true).followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder()
                .header("User-Agent", UA)
                .header("Accept-Language", "fr-FR,fr;q=0.9,en;q=0.6")
                .build())
        }.build()

    /** Images : Referer = le site de l'image (certains sites refusent sinon). */
    val images: OkHttpClient = client.newBuilder().addInterceptor { chain ->
        val u = chain.request().url
        chain.proceed(chain.request().newBuilder().header("Referer", "${u.scheme}://${u.host}/").build())
    }.build()

    /** (urlFinale, html) */
    fun get(url: String, referer: String? = null): Pair<String, String> {
        val rb = Request.Builder().url(url).header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
        if (referer != null) rb.header("Referer", referer)
        client.newCall(rb.build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw Exception("HTTP ${r.code} sur $url")
            return r.request.url.toString() to body
        }
    }
}

/** Données des sites (même analyse que l'app Android : SiteParser partagé). */
object Repo {
    private val cache = ConcurrentHashMap<String, Any>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, block: suspend () -> T): T {
        (cache[key] as? T)?.let { return it }
        return locks.getOrPut(key) { Mutex() }.withLock {
            (cache[key] as? T) ?: block().also { cache[key] = it }
        }
    }

    fun isAnime(url: String): Boolean = runCatching {
        val a = java.net.URI(Config.animeBaseUrl).host.removePrefix("www."); val h = java.net.URI(url).host.removePrefix("www.")
        h == a || h.endsWith(".$a")
    }.getOrDefault(false)

    suspend fun home(): HomeData = cached("home") {
        withContext(Dispatchers.IO) { Net.get(Config.baseUrl).let { (f, h) -> SiteParser.parseHome(h, f) } }
    }

    suspend fun animeHome(): HomeData = cached("animeHome") {
        withContext(Dispatchers.IO) { Net.get(Config.animeBaseUrl).let { (f, h) -> SiteParser.parseHome(h, f) } }
    }

    suspend fun page(url: String): PageData = cached("page|$url") {
        val globals = runCatching { (if (isAnime(url)) animeHome() else home()).sections.map { it.title }.toSet() }.getOrDefault(emptySet())
        withContext(Dispatchers.IO) {
            val (f, h) = Net.get(url, Config.baseUrl)
            val p = SiteParser.parsePage(h, f, globals)
            if (p.nextPage == null && p.items.size >= 10) p.copy(nextPage = SiteParser.guessNextPage(f)) else p
        }
    }

    suspend fun detail(url: String): Detail = cached("detail|$url") {
        withContext(Dispatchers.IO) { Net.get(url, Config.baseUrl).let { (f, h) -> SiteParser.parseDetail(h, f) } }
    }

    suspend fun tmdbFor(url: String): Tmdb.Info? = runCatching { Tmdb.forDetail(detail(url)) }.getOrNull()

    /** Adresse actuelle du site (le domaine change) : page d'adresses → _SAFE_PAYLOAD (base64) → redirections. */
    suspend fun resolveDomain(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val (_, html) = Net.get(Config.domainSource)
            val raw = Regex("""_SAFE_PAYLOAD\s*=\s*['"]([A-Za-z0-9+/=_-]+)['"]""").find(html)!!.groupValues[1]
            var b64 = raw.replace('-', '+').replace('_', '/'); b64 += "=".repeat((4 - b64.length % 4) % 4)
            val target = String(Base64.getDecoder().decode(b64)).trim()
            val (final, _) = Net.get(target)
            val u = java.net.URI(final)
            "${u.scheme}://${u.host}/"
        }.getOrNull()?.also { if (it != Config.baseUrl) { Config.baseUrl = it; cache.clear() } }
    }
}
