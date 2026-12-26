package com.tvstream.app.data

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.URLEncoder

object Repository {
    private val cache = LruCache<String, Any>(120)

    fun clearCache() = cache.evictAll()

    private fun requireBase(): String =
        Prefs.baseUrl.ifEmpty { throw IllegalStateException("Aucune URL configurée. Ouvre les Paramètres.") }

    private val inflight = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<Any>>()

    /**
     * Résultat en cache, sinon calculé une seule fois même si plusieurs écrans le demandent en même temps
     * (bandeau d'accueil + préchargement + tuile → avant, la même fiche était téléchargée et analysée 3 fois).
     */
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, block: () -> T): T {
        (cache.get(key) as? T)?.let { return it }
        val job = inflight.computeIfAbsent(key) {
            prefetchScope.async(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try { (cache.get(key) ?: block().also { cache.put(key, it) }) } finally { inflight.remove(key) }
            }
        }
        job.start()
        return job.await() as T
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
            // l'affiche que la carte montrera vraiment (TMDB si elle est connue), à sa taille : avant, 60 images du site
            // étaient chargées en entier au moment où l'accueil s'ouvre, souvent sans jamais servir
            h.sections.take(3).flatMap { it.items.take(8) }.mapNotNull { m -> Tmdb.cachedPosterState(m.url)?.ifEmpty { m.poster } }.distinct().forEach { url ->
                loader.enqueue(coil.request.ImageRequest.Builder(app).data(url).size(300, 450).build())
            }
            h.sections.firstOrNull { s -> s.items.count { it.poster != null } >= 3 }?.items?.take(3)?.forEach { runCatching { detail(it.url) } }
            // puis, une fois l'accueil affiché, les 1res pages Films / Séries (l'une après l'autre, sans gêner l'accueil)
            kotlinx.coroutines.delay(2500)
            listOfNotNull(h.films?.url, h.series?.url).forEach { runCatching { page(it) } }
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

    suspend fun page(url: String): PageData {
        (cache.get("page|$url") as? PageData)?.let { return it }
        return pageLock(url).withLock { pageUnlocked(url) }
    }

    /** Un seul téléchargement par page même si elle est demandée deux fois en même temps (préchargement + écran). */
    private val pageLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private fun pageLock(url: String) = pageLocks.getOrPut(url) { kotlinx.coroutines.sync.Mutex() }

    private suspend fun pageUnlocked(url: String): PageData = kotlinx.coroutines.coroutineScope {
        (cache.get("page|$url") as? PageData)?.let { return@coroutineScope it }
        if (AnimeSama.isSite(url)) return@coroutineScope withContext(Dispatchers.IO) {
            val (final, html) = Http.get(url, Prefs.animeBaseUrl)
            AnimeSama.parseList(html, final)
        }.also { cache.put("page|$url", it) }
        val t0 = android.os.SystemClock.elapsedRealtime()
        // la page et l'accueil du site (titres des rangées communes à ignorer) en parallèle ;
        // l'accueil vient du cache dans la plupart des cas et y reste pour les pages suivantes
        val anime = isAnime(url)
        val globalsJob = async(Dispatchers.IO) {
            runCatching { (if (anime) animeHome() else home()).sections.map { it.title }.toSet() }.getOrDefault(emptySet())
        }
        val (final, html) = withContext(Dispatchers.IO) { Http.get(url, Prefs.baseUrl) }
        val t1 = android.os.SystemClock.elapsedRealtime()
        val globals = globalsJob.await()
        val t2 = android.os.SystemClock.elapsedRealtime()
        val p = withContext(Dispatchers.Default) {
            val p = SiteParser.parsePage(html, final, globals)
            if (p.nextPage == null && p.items.size >= 10) p.copy(nextPage = SiteParser.guessNextPage(final)) else p
        }
        cache.put("page|$url", p)
        android.util.Log.d("TVStream", "page $url : ${p.items.size} en ${android.os.SystemClock.elapsedRealtime() - t0} ms (http ${t1 - t0}, accueil ${t2 - t1})")
        p
    }

    /** Films annoncés sur le site (« Prochainement »), vide si le site n'a pas cette page. */
    suspend fun soon(fresh: Boolean = false): List<MediaItem> {
        val url = Follow.soonPage(Prefs.baseUrl.ifEmpty { return emptyList() })
        if (fresh) cache.remove("page|$url")
        return page(url).items.filter { Follow.isSoon(it.url) }
    }

    /** Fiche relue sur le site, sans le cache (recherche de nouveaux épisodes). */
    suspend fun fresh(url: String): Detail {
        cache.remove("detail|$url"); cache.remove("detail+|$url")
        return detail(url)
    }

    /** Télécharge une page en arrière-plan (page suivante d'une grille, catégorie survolée…). */
    fun prefetchPage(url: String?) {
        if (url.isNullOrEmpty() || cache.get("page|$url") != null) return
        prefetchScope.launch { runCatching { page(url) } }
    }

    /** Prépare la recherche (formulaire des deux sites déjà chargé). */
    fun prewarmSearch() {
        if (Prefs.searchTemplate != Prefs.FORM_SEARCH) return
        WebSearch.prewarm(Prefs.baseUrl)
        if (!AnimeSama.isSite(Prefs.animeBaseUrl)) WebSearch.prewarm(Prefs.animeBaseUrl)
    }

    fun isAnime(url: String): Boolean = runCatching {
        val a = java.net.URI(Prefs.animeBaseUrl).host?.removePrefix("www."); val h = java.net.URI(url).host?.removePrefix("www.")
        a != null && h != null && (h == a || h.endsWith(".$a"))
    }.getOrDefault(false) || AnimeSama.isSite(url)

    suspend fun animeHome(): HomeData {
        val base = Prefs.animeBaseUrl
        return cached("home|$base") {
            if (AnimeSama.isSite(base)) {
                // les genres sont sur la page du catalogue (facultatifs)
                val genres = java.util.concurrent.CompletableFuture.supplyAsync { runCatching { Http.get(base + "catalogue/", base).second }.getOrNull() }
                val (final, html) = Http.get(base)
                return@cached AnimeSama.parseHome(html, final, genres.get()).also {
                    if (it.sections.isEmpty()) throw Exception("Aucun animé reconnu sur $final. Vérifie l'adresse du site des animés dans les Paramètres.")
                }
            }
            val (final, html) = Http.get(base)
            SiteParser.parseHome(html, final).also {
                if (it.sections.isEmpty()) throw Exception("Aucun animé reconnu sur $final. Vérifie l'adresse du site des animés dans les Paramètres.")
            }
        }
    }

    /** Recherche sur les deux sites en parallèle : films/séries puis animés (badge « ANIME »). */
    suspend fun search(query: String): PageData {
        val key = "search|${query.trim().lowercase()}"
        (cache.get(key) as? PageData)?.let { return it }
        val t0 = android.os.SystemClock.elapsedRealtime()
        return searchBoth(query).also {
            android.util.Log.i("TVStream", "recherche « $query » : ${it.items.size} résultats en ${android.os.SystemClock.elapsedRealtime() - t0} ms")
            if (it.items.isNotEmpty()) cache.put(key, it)
        }
    }

    private suspend fun searchBoth(query: String): PageData = kotlinx.coroutines.coroutineScope {
        val main = async { runCatching { searchOn(Prefs.baseUrl, query) }.onFailure { android.util.Log.w("TVStream", "recherche flemmix : $it") } }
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
        if (AnimeSama.isSite(base)) return withContext(Dispatchers.IO) {
            val (final, html) = Http.get(AnimeSama.searchUrl(base, query), base)
            AnimeSama.parseList(html, final)
        }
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
            (cache.get("detail|$url") as? Detail)?.let { return@withPermitCompat it.poster }
            runCatching {
                withContext(Dispatchers.IO) {
                    val (final, html) = Http.get(url, Prefs.baseUrl)
                    // affiche lue directement (rapide) ; sinon analyse complète de la fiche, gardée en cache
                    SiteParser.quickPoster(html, final)
                        ?: SiteParser.parseDetail(html, final).also { cache.put("detail|$url", it) }.poster
                }
            }.getOrNull()
        }?.also { posterMem[url] = it; Prefs.cachePoster(url, it) }
    }

    private suspend fun <T> kotlinx.coroutines.sync.Semaphore.withPermitCompat(block: suspend () -> T): T {
        acquire(); try { return block() } finally { release() }
    }

    suspend fun detail(url: String): Detail {
        if (AnimeSama.isSite(url)) return cached("detail|$url") { AnimeSama.detail(url) { Http.get(it, Prefs.animeBaseUrl) } }
        val d = cached("detail|$url") {
            val (final, html) = Http.get(url, Prefs.baseUrl)
            SiteParser.parseDetail(html, final)
        }
        if (!(isAnime(d.url) && d.langs.size == 1)) return d
        // animé : réunir VF + VOSTFR (une fois, puis en cache)
        (cache.get("detail+|$url") as? Detail)?.let { return it }
        return withOtherVersion(d).also { cache.put("detail+|$url", it) }
    }

    private val VERSION_WORDS = Regex("""(?i)\b(vostfr|vf|french)\b""")

    private fun normTitle(t: String) = java.text.Normalizer.normalize(
        t.lowercase().substringBefore(" en streaming").replace(VERSION_WORDS, " "), java.text.Normalizer.Form.NFD,
    ).replace(Regex("""\p{M}+"""), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    /**
     * french-anime : la VF et la VOSTFR d'un animé sont deux pages séparées. On cherche l'autre version
     * (même titre) et on réunit les deux langues sur la fiche. Adresses trouvées gardées sur l'appareil.
     */
    private suspend fun withOtherVersion(d: Detail): Detail {
        val have = d.langs.first().lang
        val key = "sibling|${d.url}"
        val urls: List<String> = Prefs.getString(key)?.split('\n')?.filter { it.isNotEmpty() } ?: run {
            val want = normTitle(d.title)
            val res = runCatching {
                kotlinx.coroutines.withTimeout(20_000) { searchOn(Prefs.animeBaseUrl, d.title.replace(VERSION_WORDS, " ").trim()) }
            }
            val found = res.getOrNull()?.items.orEmpty().filter { it.url != d.url && normTitle(it.title) == want }.map { it.url }.take(3)
            if (res.isSuccess) Prefs.putString(key, found.joinToString("\n"))   // pas de réseau : on réessaiera
            found
        }
        val extra = urls.mapNotNull { u ->
            runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val (f, h) = Http.get(u, Prefs.animeBaseUrl)
                    SiteParser.parseDetail(h, f).langs.singleOrNull()
                }
            }.onFailure { android.util.Log.w("TVStream", "autre version $u : $it") }.getOrNull()?.takeIf { it.lang != have }
        }.distinctBy { it.lang }
        android.util.Log.i("TVStream", "autre version de ${d.url} : $urls → ${extra.map { it.lang }}")
        if (extra.isEmpty()) return d
        val langs = (d.langs + extra).sortedBy { if (it.lang == "VOSTFR") 0 else if (it.lang == "VF") 1 else 2 }
        return d.copy(langs = langs, badges = (d.badges + extra.map { it.lang }).distinct().take(4))
    }
}
