package com.tvstream.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Profile(val id: String, val name: String, val avatar: Int, val lang: String = "VF")

/** Tout ce qu'il faut pour relancer exactement la même lecture (épisode, langue, serveur). */
data class WatchMeta(
    val pageUrl: String,
    val title: String,
    val poster: String?,
    val series: Boolean,
    val lang: String? = null,
    val episode: String? = null,
    val episodeIndex: Int = -1,
    val episodeClick: ClickTarget? = null,
    val episodePage: String? = null,
    val playerIndex: Int = 0,
    val playerName: String? = null,
    val playerClick: ClickTarget? = null,
    val playerUrl: String? = null,
)

data class Progress(
    val meta: WatchMeta,
    val position: Double,
    val duration: Double,
    val updatedAt: Long,
    val completed: Boolean,
) {
    val fraction: Float get() = if (duration > 0) (position / duration).toFloat().coerceIn(0f, 1f) else 0f
}

/** Profils + progression + épisodes vus, stockés par profil dans les SharedPreferences. */
object Profiles {
    /** Stockage de l'appareil (SharedPreferences sur Android, fichier sur PC) : code commun aux deux apps. */
    interface Store {
        fun get(key: String): String?
        fun put(key: String, value: String?)          // null = supprimer
        fun getSet(key: String): Set<String>
        fun putSet(key: String, value: Set<String>)
        /** Exécute sur le fil de l'interface (tout de suite si on y est déjà). */
        fun onMain(f: () -> Unit)
    }

    private lateinit var sp: Store

    /** Incrémenté à chaque changement → recomposition de l'UI. */
    var version by mutableIntStateOf(0)
        private set
    var current by mutableStateOf<Profile?>(null)
        private set

    const val AVATAR_COUNT = 13

    fun init(store: Store) {
        sp = store
        current = list().firstOrNull { it.id == sp.get("current") }
    }

    /**
     * Le site a changé d'adresse (flemmix.bio → flemmix.channel) : reprises, listes et « déjà vu » enregistrés
     * avec l'ancienne adresse passent à la nouvelle. Sinon « Reprendre » ouvrait un domaine abandonné (page blanche).
     */
    fun rebase(baseUrls: List<String>) {
        var changed = false
        fun fix(t: String) = rebaseText(t, baseUrls).also { if (it != t) changed = true }
        (list().map { it.id } + "none").forEach { id ->
            sp.get("prog_$id")?.let { raw ->
                val o = runCatching { JSONObject(raw) }.getOrNull() ?: return@let
                val out = JSONObject(); var diff = false
                o.keys().asSequence().toList().forEach { k ->
                    val e = o.optJSONObject(k) ?: return@forEach
                    val nk = fix(k); val text = e.toString(); val nt = fix(text)
                    if (nk != k || nt != text) diff = true
                    // même titre sous les deux adresses : la lecture la plus récente gagne
                    if ((out.optJSONObject(nk)?.optLong("at") ?: -1) < e.optLong("at")) out.put(nk, JSONObject(nt))
                }
                if (diff) sp.put("prog_$id", out.toString())
            }
            for (key in listOf("list_$id", "films_$id")) sp.get(key)?.let { raw ->
                val fixed = fix(raw); if (fixed == raw) return@let
                val arr = runCatching { JSONArray(fixed) }.getOrNull() ?: return@let
                val seen = HashSet<String>(); val out = JSONArray()
                for (i in 0 until arr.length()) arr.getJSONObject(i).let { if (seen.add(it.optString("url"))) out.put(it) }
                sp.put(key, out.toString())
            }
            val set = sp.getSet("seen_$id")
            val ns = set.map { fix(it) }.toSet()
            if (ns != set) sp.putSet("seen_$id", ns)
        }
        if (changed) bump()
    }

    /** Même nom de site, autre extension (flemmix.xyz) → domaine actuel. Les liens JSON ont des « \\/ ». */
    internal fun rebaseText(t: String, baseUrls: List<String>): String = baseUrls.fold(t) { acc, base ->
        val host = base.substringAfter("://").substringBefore('/').removePrefix("www.")
        val name = host.substringBeforeLast('.', "")
        if (name.length < 4 || '.' in name) acc
        else Regex("""(https?:\\?/\\?/)(?:www\.)?${Regex.escape(name)}\.[a-z]{2,15}(?=[\\/"|]|$)""").replace(acc) { it.groupValues[1] + host }
    }

    private fun bump() = sp.onMain { version++ }

    // ------------------------------------------------------------ profils
    fun list(): List<Profile> {
        val arr = runCatching { JSONArray((sp.get("profiles") ?: "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Profile(o.getString("id"), o.getString("name"), o.optInt("avatar", 0), o.optString("lang", "VF"))
        }
    }

    private fun writeList(list: List<Profile>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("avatar", it.avatar).put("lang", it.lang)) }
        sp.put("profiles", arr.toString())
        current = current?.let { c -> list.firstOrNull { it.id == c.id } }
        bump()
    }

    fun create(name: String, avatar: Int, lang: String): Profile {
        val p = Profile(UUID.randomUUID().toString().take(8), name.trim().ifEmpty { "Profil" }, avatar, lang)
        writeList(list() + p)
        return p
    }

    fun update(p: Profile) = writeList(list().map { if (it.id == p.id) p else it })

    fun delete(id: String) {
        writeList(list().filterNot { it.id == id })
        sp.put("prog_$id", null); sp.put("seen_$id", null); sp.put("list_$id", null); sp.put("films_$id", null)
        if (current?.id == id) select(null)
    }

    fun select(p: Profile?) {
        current = p
        sp.put("current", p?.id)
        bump()
    }

    // ------------------------------------------------------------ progression
    private fun progKey() = "prog_${current?.id ?: "none"}"
    private fun seenKey() = "seen_${current?.id ?: "none"}"

    private fun ClickTarget.json() = JSONObject().put("sel", selector).put("tag", tag).put("text", text).put("ord", ordinal)
    private fun JSONObject.click(name: String): ClickTarget? = optJSONObject(name)?.let {
        ClickTarget(it.optString("sel"), it.optString("tag"), it.optString("text"), it.optInt("ord"))
    }
    private fun JSONObject.str(name: String): String? = if (isNull(name) || !has(name)) null else optString(name)

    fun metaToJson(m: WatchMeta): JSONObject = JSONObject()
        .put("pageUrl", m.pageUrl).put("title", m.title).put("poster", m.poster).put("series", m.series)
        .put("lang", m.lang).put("episode", m.episode).put("episodeIndex", m.episodeIndex)
        .put("episodeClick", m.episodeClick?.json()).put("episodePage", m.episodePage)
        .put("playerIndex", m.playerIndex).put("playerName", m.playerName)
        .put("playerClick", m.playerClick?.json()).put("playerUrl", m.playerUrl)

    fun metaFromJson(o: JSONObject) = WatchMeta(
        pageUrl = o.getString("pageUrl"), title = o.optString("title"), poster = o.str("poster"),
        series = o.optBoolean("series"), lang = o.str("lang"), episode = o.str("episode"),
        episodeIndex = o.optInt("episodeIndex", -1), episodeClick = o.click("episodeClick"),
        episodePage = o.str("episodePage"), playerIndex = o.optInt("playerIndex"),
        playerName = o.str("playerName"), playerClick = o.click("playerClick"), playerUrl = o.str("playerUrl"),
    )

    private fun readProgress(): JSONObject = runCatching { JSONObject((sp.get(progKey()) ?: "{}")) }.getOrDefault(JSONObject())

    fun progressList(): List<Progress> {
        val o = readProgress()
        return o.keys().asSequence().mapNotNull { k ->
            runCatching {
                val e = o.getJSONObject(k)
                Progress(metaFromJson(e.getJSONObject("meta")), e.getDouble("pos"), e.getDouble("dur"), e.getLong("at"), e.optBoolean("done"))
            }.getOrNull()
        }.sortedByDescending { it.updatedAt }.toList()
    }

    fun progressFor(pageUrl: String): Progress? = progressList().firstOrNull { it.meta.pageUrl == pageUrl }

    fun removeProgress(pageUrl: String) {
        val o = readProgress(); o.remove(pageUrl)
        sp.put(progKey(), o.toString()); bump()
    }

    /** Vu si on a dépassé 90 % (ou s'il reste moins de 7 min sur un film long : générique). */
    fun isCompleted(pos: Double, dur: Double) = dur > 60 && (pos >= dur * 0.9 || (dur >= 3000 && dur - pos <= 420))

    fun saveProgress(meta: WatchMeta, pos: Double, dur: Double) {
        if (current == null || dur <= 0 || pos < 5) return
        val done = isCompleted(pos, dur)
        if (done) markSeen(meta.pageUrl, meta.lang, meta.episode, meta.title.takeIf { !meta.series }, meta.poster)
        val o = readProgress()
        if (done && !meta.series) o.remove(meta.pageUrl)
        else o.put(meta.pageUrl, JSONObject().put("meta", metaToJson(meta)).put("pos", pos).put("dur", dur)
            .put("at", System.currentTimeMillis()).put("done", done))
        sp.put(progKey(), o.toString())
        bump()
    }

    /**
     * Lecteur changé sur un titre commencé : la reprise utilisera désormais ce lecteur
     * (avant, « Reprendre » / « à finir » relançaient l'ancien tant que le nouveau n'avait rien enregistré).
     */
    fun switchProgressPlayer(meta: WatchMeta) {
        val o = readProgress()
        val e = o.optJSONObject(meta.pageUrl) ?: return
        e.put("meta", metaToJson(meta)).put("at", System.currentTimeMillis())
        sp.put(progKey(), o.toString())
        bump()
    }

    // ------------------------------------------------------------ liste perso (« La liste de <nom> »)
    data class ListItem(val url: String, val title: String, val poster: String?, val addedAt: Long)

    private fun listKey() = "list_${current?.id ?: "none"}"

    fun listName(): String = current?.name?.let { "La liste de $it" } ?: "Ma liste"

    fun watchList(): List<ListItem> = readItems(listKey())

    private fun readItems(key: String): List<ListItem> {
        val arr = runCatching { JSONArray((sp.get(key) ?: "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ListItem(o.getString("url"), o.optString("title"), o.str("poster"), o.optLong("at"))
        }.sortedByDescending { it.addedAt }
    }

    fun inList(url: String) = watchList().any { it.url == url }

    fun toggleList(url: String, title: String, poster: String?) {
        val cur = watchList()
        val next = if (cur.any { it.url == url }) cur.filterNot { it.url == url }
        else cur + ListItem(url, title, poster, System.currentTimeMillis())
        writeItems(listKey(), next)
        bump()
    }

    private fun writeItems(key: String, items: List<ListItem>) {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("url", it.url).put("title", it.title).put("poster", it.poster).put("at", it.addedAt)) }
        sp.put(key, arr.toString())
    }

    // ------------------------------------------------------------ déjà vu
    private fun seenId(pageUrl: String, lang: String?, episode: String?) = "$pageUrl|${lang.orEmpty()}|${episode.orEmpty()}"

    private fun filmsKey() = "films_${current?.id ?: "none"}"

    /** Films marqués comme vus, le plus récent d'abord. Ceux d'avant la 2.2.0 n'ont que leur adresse : titre retrouvé dedans. */
    fun seenFilms(): List<ListItem> {
        val known = (readItems(filmsKey()) + watchList()).distinctBy { it.url }.associateBy { it.url }
        val saved = readItems(filmsKey()).associate { it.url to it.addedAt }
        return sp.getSet(seenKey()).filter { it.endsWith("||") }.map { it.removeSuffix("||") }.distinct()
            .map { url -> (known[url] ?: ListItem(url, titleFromUrl(url), null, 0)).copy(addedAt = saved[url] ?: 0) }
            .sortedWith(compareByDescending<ListItem> { it.addedAt }.thenBy { it.title })
    }

    /** « …/18532-le-silence-des-agneaux.html » → « Le silence des agneaux ». */
    internal fun titleFromUrl(url: String): String = url.trimEnd('/').substringAfterLast('/').substringBefore('?').removeSuffix(".html")
        .replace(Regex("""^\d+-"""), "").replace('-', ' ').trim().replaceFirstChar { it.uppercase() }.ifEmpty { url }

    /** `title` : seulement pour un film, il apparaît alors dans « Films vus ». */
    fun markSeen(pageUrl: String, lang: String?, episode: String?, title: String? = null, poster: String? = null) {
        if (title != null && episode == null) {
            val films = readItems(filmsKey())
            if (films.none { it.url == pageUrl }) writeItems(filmsKey(), films + ListItem(pageUrl, title, poster, System.currentTimeMillis()))
        }
        val set = sp.getSet(seenKey()).toMutableSet()
        set += seenId(pageUrl, lang, episode)
        if (episode == null) set += seenId(pageUrl, null, null)
        sp.putSet(seenKey(), set)
        bump()
    }

    fun isSeen(pageUrl: String, lang: String?, episode: String?): Boolean {
        val set = sp.getSet(seenKey())
        return seenId(pageUrl, lang, episode) in set ||
            (episode != null && set.any { it.startsWith("$pageUrl|") && it.endsWith("|$episode") })   // vu dans l'autre langue
    }

    fun unmarkFilm(pageUrl: String) {
        val set = sp.getSet(seenKey()).filterNot { it.startsWith("$pageUrl|") }.toSet()
        sp.putSet(seenKey(), set)
        writeItems(filmsKey(), readItems(filmsKey()).filterNot { it.url == pageUrl })
        bump()
    }

    fun isFilmSeen(pageUrl: String) = sp.getSet(seenKey()).any { it.startsWith("$pageUrl|") && it.endsWith("||") }
}
