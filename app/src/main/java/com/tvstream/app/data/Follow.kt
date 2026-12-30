package com.tvstream.app.data

/**
 * Sorties suivies : films « Prochainement » attendus et séries commencées ou dans la liste.
 * [check] compare avec la dernière visite et range les nouveautés par profil ; l'accueil les affiche,
 * et le téléphone envoie une notification.
 */
object Follow {
    private const val SOON_PATH = "/films-prochainement/"
    const val SOON = "soon"             // films attendus
    private const val SOON_ALL = "soonall"      // tous ceux du site (réglage)
    private const val EPS = "eps"       // note = nombre d'épisodes par langue
    private const val NEWS = "news"     // note = « Épisode 12 disponible »

    /** Une série plus regardée depuis ce délai n'est plus suivie (sauf si elle est dans la liste). */
    private const val STALE_MS = 120L * 24 * 3600_000

    class Found(val profile: Profile, val item: Profiles.ListItem)

    /** Film annoncé, pas encore disponible. À sa sortie, le site redirige cette adresse vers sa vraie rubrique. */
    fun isSoon(url: String) = SOON_PATH in url
    fun soonPage(base: String) = base.trimEnd('/') + SOON_PATH

    fun follows(url: String) = Profiles.items(SOON).any { it.url == url }

    fun toggle(url: String, title: String, poster: String?) {
        val cur = Profiles.items(SOON)
        Profiles.setItems(SOON, if (cur.any { it.url == url }) cur.filterNot { it.url == url }
            else cur + Profiles.ListItem(url, title, poster, System.currentTimeMillis()))
    }

    /** Séries suivies : commencées depuis peu, puis celles de la liste. */
    fun series(id: String?): List<Profiles.ListItem> {
        val now = System.currentTimeMillis()
        return (started(id, now).map { Profiles.ListItem(it.meta.pageUrl, it.meta.title, it.meta.poster, it.updatedAt) } + listed(id)).distinctBy { it.url }.take(40)
    }

    /** Films annoncés que le profil attend. */
    fun films(id: String?): List<Profiles.ListItem> = (Profiles.items(SOON, id) + Profiles.watchList(id).filter { isSoon(it.url) }).distinctBy { it.url }.take(40)

    private fun started(id: String?, now: Long) = Profiles.progressList(id).filter { it.meta.series && now - it.updatedAt < STALE_MS }
    private fun listed(id: String?) = Profiles.watchList(id).filter { !isSoon(it.url) && Tmdb.tvFromUrl(it.url) != false }

    fun news() = Profiles.items(NEWS)

    /** Fiche ouverte : la nouveauté est vue. */
    fun read(url: String) {
        val cur = Profiles.items(NEWS)
        if (cur.any { it.url == url }) Profiles.setItems(NEWS, cur.filterNot { it.url == url })
    }

    internal fun counts(note: String?): Map<String, Int> = note.orEmpty().split(';').mapNotNull { p ->
        val n = p.substringAfterLast('=', "").toIntOrNull() ?: return@mapNotNull null
        p.substringBeforeLast('=') to n
    }.toMap()

    /** Texte de la nouveauté si une langue suivie a plus d'épisodes qu'avant, sinon null. */
    internal fun newEpisodes(d: Detail, before: Map<String, Int>, langs: List<LangGroup>, seen: (String, String) -> Boolean): String? {
        for (g in langs) {
            val more = g.episodes.size - (before[g.lang] ?: 0)
            if (more <= 0) continue
            val fresh = g.episodes.takeLast(more).filterNot { seen(g.lang, it.name) }
            if (fresh.isEmpty()) continue
            val lang = if (g.lang == "Épisodes") "" else " · ${g.lang}"
            val name = fresh.last().name.replace(Regex("(?i)^[ée]pisode"), "Épisode").let { if (it.first().isDigit()) "Épisode $it" else it }
            return if (fresh.size == 1) "$name$lang" else "${fresh.size} nouveaux épisodes$lang"
        }
        return null
    }

    /**
     * Cherche les nouveautés de tous les profils. `load` rouvre une fiche sans passer par le cache ; `soonNow` = films
     * encore annoncés sur la page du site (inutile de rouvrir leur fiche) ; `all` = prévenir pour chacun d'eux.
     */
    suspend fun check(soonNow: List<MediaItem>, all: Boolean, load: suspend (String) -> Detail): List<Found> {
        val out = ArrayList<Found>()
        val pages = HashMap<String, Detail?>()
        suspend fun open(url: String) = pages.getOrPut(url) {
            try { load(url) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        }
        val listed = soonNow.map { it.url }.toSet()
        val now = System.currentTimeMillis()
        val current = Profiles.current?.id
        for (p in Profiles.list()) {
            val news = ArrayList<Profiles.ListItem>()

            // films attendus
            if (all && p.id == current) {
                val had = Profiles.items(SOON_ALL, p.id)
                val add = soonNow.filter { s -> had.none { it.url == s.url } }.map { Profiles.ListItem(it.url, it.title, it.poster, now) }
                if (add.isNotEmpty()) Profiles.setItems(SOON_ALL, had + add, p.id)
            } else if (!all) Profiles.setItems(SOON_ALL, emptyList(), p.id)
            val waiting = (Profiles.items(SOON, p.id) + Profiles.watchList(p.id).filter { isSoon(it.url) } + Profiles.items(SOON_ALL, p.id)).distinctBy { it.url }
            for (w in waiting) {
                if (w.url in listed) continue
                val d = open(w.url) ?: continue
                if (isSoon(d.url) || (d.players.isEmpty() && d.langs.isEmpty())) continue
                for (kind in listOf(SOON, SOON_ALL)) Profiles.items(kind, p.id).let { l ->
                    if (l.any { it.url == w.url }) Profiles.setItems(kind, l.filterNot { it.url == w.url }, p.id)
                }
                Profiles.replaceInList(w.url, d.url, p.id)
                news += Profiles.ListItem(d.url, d.title, d.poster ?: w.poster, now, "Disponible maintenant")
            }

            // séries commencées (dans leur langue) puis celles de la liste (langue du profil)
            val series = started(p.id, now).map { it.meta.pageUrl to it.meta.lang } + listed(p.id).map { it.url to null }
            val saved = Profiles.items(EPS, p.id).associateBy { it.url }.toMutableMap()
            for ((url, lang) in series.distinctBy { it.first }.take(40)) {
                val d = open(url) ?: continue
                if (d.langs.isEmpty()) continue
                val before = saved[url]?.let { counts(it.note) }
                val langs = d.langs.filter { it.lang == (lang ?: p.lang) }.ifEmpty { d.langs }
                if (before != null) newEpisodes(d, before, langs) { l, e -> Profiles.isSeen(url, l, e, p.id) }?.let { text ->
                    news += Profiles.ListItem(url, d.title, d.poster, now, text)
                }
                // le nombre ne redescend pas : une page incomplète ne déclenche pas une fausse alerte ensuite
                val next = before.orEmpty() + d.langs.associate { g -> g.lang to maxOf(g.episodes.size, before?.get(g.lang) ?: 0) }
                saved[url] = Profiles.ListItem(url, d.title, null, now, next.entries.joinToString(";") { "${it.key}=${it.value}" })
            }
            Profiles.setItems(EPS, saved.values.sortedByDescending { it.addedAt }.take(80), p.id)

            if (news.isNotEmpty()) {
                val old = Profiles.items(NEWS, p.id).filter { o -> news.none { it.url == o.url } }
                Profiles.setItems(NEWS, (news + old).take(30), p.id)
                news.forEach { out += Found(p, it) }
            }
        }
        return out
    }
}
