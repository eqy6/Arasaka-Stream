package com.tvstream.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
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
    private lateinit var sp: SharedPreferences
    private val main = Handler(Looper.getMainLooper())

    /** Incrémenté à chaque changement → recomposition de l'UI. */
    var version by mutableIntStateOf(0)
        private set
    var current by mutableStateOf<Profile?>(null)
        private set

    const val AVATAR_COUNT = 13

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("tvstream_profiles", Context.MODE_PRIVATE)
        current = list().firstOrNull { it.id == sp.getString("current", null) }
    }

    private fun bump() { if (Looper.myLooper() == Looper.getMainLooper()) version++ else main.post { version++ } }

    // ------------------------------------------------------------ profils
    fun list(): List<Profile> {
        val arr = runCatching { JSONArray(sp.getString("profiles", "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Profile(o.getString("id"), o.getString("name"), o.optInt("avatar", 0), o.optString("lang", "VF"))
        }
    }

    private fun writeList(list: List<Profile>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("avatar", it.avatar).put("lang", it.lang)) }
        sp.edit().putString("profiles", arr.toString()).apply()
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
        sp.edit().remove("prog_$id").remove("seen_$id").remove("list_$id").apply()
        if (current?.id == id) select(null)
    }

    fun select(p: Profile?) {
        current = p
        sp.edit().putString("current", p?.id).apply()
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

    private fun readProgress(): JSONObject = runCatching { JSONObject(sp.getString(progKey(), "{}")!!) }.getOrDefault(JSONObject())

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
        sp.edit().putString(progKey(), o.toString()).apply(); bump()
    }

    /** Vu si on a dépassé 90 % (ou s'il reste moins de 7 min sur un film long : générique). */
    fun isCompleted(pos: Double, dur: Double) = dur > 60 && (pos >= dur * 0.9 || (dur >= 3000 && dur - pos <= 420))

    fun saveProgress(meta: WatchMeta, pos: Double, dur: Double) {
        if (current == null || dur <= 0 || pos < 5) return
        val done = isCompleted(pos, dur)
        if (done) markSeen(meta.pageUrl, meta.lang, meta.episode)
        val o = readProgress()
        if (done && !meta.series) o.remove(meta.pageUrl)
        else o.put(meta.pageUrl, JSONObject().put("meta", metaToJson(meta)).put("pos", pos).put("dur", dur)
            .put("at", System.currentTimeMillis()).put("done", done))
        sp.edit().putString(progKey(), o.toString()).apply()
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
        sp.edit().putString(progKey(), o.toString()).apply()
        bump()
    }

    // ------------------------------------------------------------ liste perso (« La liste de <nom> »)
    data class ListItem(val url: String, val title: String, val poster: String?, val addedAt: Long)

    private fun listKey() = "list_${current?.id ?: "none"}"

    fun listName(): String = current?.name?.let { "La liste de $it" } ?: "Ma liste"

    fun watchList(): List<ListItem> {
        val arr = runCatching { JSONArray(sp.getString(listKey(), "[]")) }.getOrDefault(JSONArray())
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
        val arr = JSONArray()
        next.forEach { arr.put(JSONObject().put("url", it.url).put("title", it.title).put("poster", it.poster).put("at", it.addedAt)) }
        sp.edit().putString(listKey(), arr.toString()).apply()
        bump()
    }

    // ------------------------------------------------------------ déjà vu
    private fun seenId(pageUrl: String, lang: String?, episode: String?) = "$pageUrl|${lang.orEmpty()}|${episode.orEmpty()}"

    fun markSeen(pageUrl: String, lang: String?, episode: String?) {
        val set = sp.getStringSet(seenKey(), emptySet())!!.toMutableSet()
        set += seenId(pageUrl, lang, episode)
        if (episode == null) set += seenId(pageUrl, null, null)
        sp.edit().putStringSet(seenKey(), set).apply()
        bump()
    }

    fun isSeen(pageUrl: String, lang: String?, episode: String?): Boolean {
        val set = sp.getStringSet(seenKey(), emptySet())!!
        return seenId(pageUrl, lang, episode) in set ||
            (episode != null && set.any { it.startsWith("$pageUrl|") && it.endsWith("|$episode") })   // vu dans l'autre langue
    }

    fun unmarkFilm(pageUrl: String) {
        val set = sp.getStringSet(seenKey(), emptySet())!!.filterNot { it.startsWith("$pageUrl|") }.toSet()
        sp.edit().putStringSet(seenKey(), set).apply(); bump()
    }

    fun isFilmSeen(pageUrl: String) = sp.getStringSet(seenKey(), emptySet())!!.any { it.startsWith("$pageUrl|") && it.endsWith("||") }
}
