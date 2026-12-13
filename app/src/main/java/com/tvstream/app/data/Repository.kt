package com.tvstream.app.data

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.URLEncoder

object Repository {
    private val cache = LruCache<String, Any>(40)

    fun clearCache() = cache.evictAll()

    private fun requireBase(): String =
        Prefs.baseUrl.ifEmpty { throw IllegalStateException("Aucune URL configurée. Ouvre les Paramètres.") }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, block: () -> T): T = withContext(Dispatchers.IO) {
        (cache.get(key) as? T) ?: block().also { cache.put(key, it) }
    }

    private val homeLock = kotlinx.coroutines.sync.Mutex()
    private val prefetchScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /**
     * Prépare l'accueil en arrière-plan dès l'écran des profils (choix / création) : page d'accueil,
     * fiches du bandeau « À la une » et affiches des premières rangées → l'accueil s'affiche tout de suite.
     */
    fun prefetchHome(ctx: android.content.Context) {
        if (Prefs.baseUrl.isEmpty()) return
        val app = ctx.applicationContext
        prefetchScope.launch {
            val h = runCatching { home() }.getOrNull() ?: return@launch
            val loader = coil.Coil.imageLoader(app)
            h.sections.take(5).flatMap { it.items.take(12) }.mapNotNull { it.poster }.distinct().forEach { url ->
                loader.enqueue(coil.request.ImageRequest.Builder(app).data(url).build())
            }
            h.sections.firstOrNull { s -> s.items.count { it.poster != null } >= 3 }?.items?.take(3)?.forEach { runCatching { detail(it.url) } }
        }
    }

    suspend fun home(): HomeData = homeLock.withLock { homeUnlocked() }

    private suspend fun homeUnlocked(): HomeData {
        val base = requireBase()
        return cached("home|$base") {
            val (final, html) = Http.get(base)
            SiteParser.parseHome(html, final).also {
                if (it.sections.isEmpty()) throw Exception("Aucun contenu reconnu sur $final. Vérifie l'URL ou utilise le mode web.")
            }
        }
    }

    suspend fun page(url: String): PageData = cached("page|$url") {
        val (final, html) = Http.get(url, Prefs.baseUrl)
        // sections communes à toutes les pages du site concerné (flemmix ou site des animés)
        val siteBase = if (isAnime(url)) Prefs.animeBaseUrl else Prefs.baseUrl
        val globals = (cache.get("home|$siteBase") as? HomeData)?.sections?.map { it.title }?.toSet()
            ?: runCatching { val (hf, hh) = Http.get(siteBase); SiteParser.parseHome(hh, hf).sections.map { it.title }.toSet() }.getOrDefault(emptySet())
        val p = SiteParser.parsePage(html, final, globals)
        if (p.nextPage == null && p.items.size >= 10) p.copy(nextPage = SiteParser.guessNextPage(final)) else p
    }

    fun isAnime(url: String): Boolean = runCatching {
        val a = java.net.URI(Prefs.animeBaseUrl).host?.removePrefix("www."); val h = java.net.URI(url).host?.removePrefix("www.")
        a != null && h != null && (h == a || h.endsWith(".$a"))
    }.getOrDefault(false)

    suspend fun animeHome(): HomeData {
        val base = Prefs.animeBaseUrl
        return cached("home|$base") {
            val (final, html) = Http.get(base)
            SiteParser.parseHome(html, final).also {
                if (it.sections.isEmpty()) throw Exception("Aucun animé reconnu sur $final. Vérifie l'adresse du site des animés dans les Paramètres.")
            }
        }
    }

    /** Recherche sur les deux sites en parallèle : films/séries puis animés (badge « ANIME »). */
    suspend fun search(query: String): PageData = kotlinx.coroutines.coroutineScope {
        val main = async { runCatching { searchOn(Prefs.baseUrl, query) } }
        val anime = async {
            runCatching { searchOn(Prefs.animeBaseUrl, query) }.map { p ->
                p.copy(items = p.items.map { it.copy(badges = (listOf("ANIME") + it.badges).distinct().take(4)) })
            }
        }
        val a = main.await(); val b = anime.await()
        if (a.isFailure && b.isFailure) throw (a.exceptionOrNull() ?: Exception("Recherche impossible"))
        val items = (a.getOrNull()?.items.orEmpty() + b.getOrNull()?.items.orEmpty()).distinctBy { it.url }
        // sagas regroupées, saisons / suites dans l'ordre
        PageData(null, SearchSort.sort(items), null)
    }

    private suspend fun searchOn(siteBase: String, query: String): PageData {
        val base = siteBase.ifEmpty { requireBase() }
        val tpl = Prefs.searchTemplate
        if (tpl == Prefs.FORM_SEARCH) {
            val (final, html) = WebSearch.search(base, query.trim())
            return withContext(Dispatchers.Default) { SiteParser.parseSearch(html, final, query) }
        }
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val url = tpl.replace("{base}", base).replace("{q}", q)
        return withContext(Dispatchers.IO) {
            val (final, html) = Http.get(url, base)
            SiteParser.parseSearch(html, final, query)
        }
    }

    private val posterSem = kotlinx.coroutines.sync.Semaphore(3)
    private val posterMem = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Affiche d'un élément sans image (listes texte) : récupérée sur sa fiche, mise en cache durable. */
    suspend fun poster(url: String): String? {
        posterMem[url]?.let { return it }
        Prefs.cachedPoster(url)?.let { posterMem[url] = it; return it }
        return posterSem.withPermitCompat {
            runCatching { detail(url).poster }.getOrNull()
        }?.also { posterMem[url] = it; Prefs.cachePoster(url, it) }
    }

    private suspend fun <T> kotlinx.coroutines.sync.Semaphore.withPermitCompat(block: suspend () -> T): T {
        acquire(); try { return block() } finally { release() }
    }

    suspend fun detail(url: String): Detail = cached("detail|$url") {
        val (final, html) = Http.get(url, Prefs.baseUrl)
        SiteParser.parseDetail(html, final)
    }
}
