package com.tvstream.app.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Où commence et finit l'intro d'un épisode.
 *  - marquée par l'utilisateur (il l'a passée à la main une fois) : valable pour toute la saison ;
 *  - animés : base publique AniSkip, qui demande le numéro MyAnimeList (trouvé avec AniList).
 */
object Intro {
    data class Range(val start: Double, val end: Double)

    /** Une saison (ou moitié de saison) sur AniList. */
    data class Part(val mal: Int, val episodes: Int, val title: String)

    // la même saison reste reconnue si le site change d'adresse
    private fun key(m: WatchMeta) = "intro|" + m.pageUrl.substringAfter("://").substringAfter('/')

    fun marked(m: WatchMeta): Range? = Prefs.getString(key(m))?.split('|')?.mapNotNull { it.toDoubleOrNull() }
        ?.takeIf { it.size == 2 && it[1] > it[0] }?.let { Range(it[0], it[1]) }

    fun mark(m: WatchMeta, r: Range) = Prefs.putString(key(m), "${r.start}|${r.end}")

    /** Intro de cet épisode, null si on ne la connaît pas. À appeler hors du fil de l'interface. */
    fun find(m: WatchMeta, duration: Double): Range? = marked(m) ?: aniSkip(m, duration, listOf("op", "mixed-op"))

    /** Générique de fin (animés). À appeler hors du fil de l'interface. */
    fun outro(m: WatchMeta, duration: Double): Range? = aniSkip(m, duration, listOf("ed", "mixed-ed"))?.takeIf { it.start > duration * 0.6 }

    private fun aniSkip(m: WatchMeta, duration: Double, types: List<String>): Range? {
        if (!m.series || !Repository.isAnime(m.pageUrl)) return null
        // saga, OAV, film : numéros différents
        if (AnimeSama.isSite(m.pageUrl) && !Regex(""" - Saison \d+$""").containsMatchIn(m.title)) return null
        val ep = Regex("""\d+""").find(m.episode.orEmpty())?.value?.toIntOrNull() ?: return null
        val (mal, n) = locate(chain(Tmdb.cleanTitle(m.title)), Tmdb.seasonOf(m.title), ep) ?: return null
        val body = Http.get("https://api.aniskip.com/v2/skip-times/$mal/$n?${types.joinToString("&") { "types=$it" }}&episodeLength=0").second
        return parse(body, duration, types)
    }

    /** Réponse AniSkip → intro (ou générique de fin). Écartée si la vidéo n'a pas à peu près la même durée (autre montage : l'intro serait ailleurs). */
    internal fun parse(body: String, duration: Double, types: List<String> = listOf("op", "mixed-op")): Range? {
        val arr = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return null
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("skipType") in types }
            .filter { o -> o.optDouble("episodeLength", 0.0).let { it <= 0 || kotlin.math.abs(it - duration) <= 60 } }
            .sortedBy { if (it.optString("skipType") == types[0]) 0 else 1 }
            .firstNotNullOfOrNull { o ->
                val i = o.optJSONObject("interval") ?: return@firstNotNullOfOrNull null
                Range(i.optDouble("startTime"), i.optDouble("endTime")).takeIf { it.end - it.start in 20.0..240.0 }
            }
    }

    // ------------------------------------------------------------ saison du site → numéro MyAnimeList
    private val SAME_SEASON = Regex("""(?i)\b(part|cour)\s*(2|3|ii|iii)\b|\b(2nd|3rd) (cour|part)\b""")
    private val SEASON_NO = Regex("""(?i)\bseason (\d{1,2})\b|\b(\d{1,2})(?:st|nd|rd|th) season\b""")

    /** Le site compte « Saison 1 » d'un bloc quand AniList la coupe en deux : on avance de moitié en moitié. */
    internal fun locate(chain: List<Part>, season: Int, episode: Int): Pair<Int, Int>? {
        var no = 0
        val parts = chain.filter { p ->
            if (no == 0 || !SAME_SEASON.containsMatchIn(p.title)) {
                val told = SEASON_NO.find(p.title)?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toInt() }
                no = if (told != null && told > no) told else no + 1
            }
            no == season
        }
        var ep = episode
        for (p in parts) {
            if (ep <= p.episodes || p.episodes == 0) return p.mal to ep
            ep -= p.episodes
        }
        return null
    }

    private const val FIELDS = "id idMal format episodes title{romaji english} synonyms relations{edges{relationType node{id format}}}"
    private val TV = listOf("TV", "ONA", "TV_SHORT")

    private fun ask(query: String, vars: JSONObject): JSONObject {
        val body = JSONObject().put("query", query).put("variables", vars).toString().toRequestBody("application/json".toMediaType())
        Http.client.newCall(Request.Builder().url("https://graphql.anilist.co").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw Exception("AniList HTTP ${r.code}")
            return JSONObject(r.body?.string().orEmpty()).getJSONObject("data")
        }
    }

    private fun byId(id: Int) = ask("query(\$i:Int){Media(id:\$i){$FIELDS}}", JSONObject().put("i", id)).getJSONObject("Media")

    private fun linked(o: JSONObject, relation: String): Int? {
        val e = o.optJSONObject("relations")?.optJSONArray("edges") ?: return null
        return (0 until e.length()).map { e.getJSONObject(it) }
            .firstOrNull { it.optString("relationType") == relation && it.getJSONObject("node").optString("format") in TV }?.getJSONObject("node")?.optInt("id")
    }

    private fun names(o: JSONObject): List<String> {
        val t = o.optJSONObject("title"); val s = o.optJSONArray("synonyms") ?: JSONArray()
        return (listOfNotNull(t?.optString("romaji"), t?.optString("english")) + (0 until s.length()).map { s.optString(it) }).map(Titles::norm).filter { it.isNotEmpty() }
    }

    /** Toutes les saisons d'un animé dans l'ordre, gardées sur l'appareil pendant une semaine. */
    private fun chain(title: String): List<Part> {
        val k = "mal|" + Titles.norm(title)
        Prefs.getString(k)?.let { raw ->
            val o = runCatching { JSONObject(raw) }.getOrNull()
            if (o != null && System.currentTimeMillis() - o.optLong("at") < 7L * 24 * 3600_000) return o.getJSONArray("parts").let { a ->
                (0 until a.length()).map { a.getJSONArray(it) }.map { Part(it.getInt(0), it.getInt(1), it.getString(2)) }
            }
        }
        val found = ask("query(\$s:String){Page(perPage:8){media(search:\$s,type:ANIME,sort:SEARCH_MATCH){$FIELDS}}}", JSONObject().put("s", title))
            .getJSONObject("Page").getJSONArray("media")
        val want = Titles.norm(title)
        // même nom exigé : un voisin de recherche donnerait l'intro d'un autre animé
        var cur: JSONObject? = (0 until found.length()).map { found.getJSONObject(it) }.filter { it.optString("format") in TV }.firstOrNull { want in names(it) }
        repeat(6) { cur?.let { c -> linked(c, "PREQUEL")?.let { cur = byId(it) } } }
        val parts = ArrayList<Part>(); val done = HashSet<Int>()
        while (parts.size < 12) {
            val c = cur ?: break
            if (!done.add(c.optInt("id"))) break
            parts += Part(c.optInt("idMal"), if (c.isNull("episodes")) 0 else c.optInt("episodes"),
                c.optJSONObject("title")?.let { t -> t.optString("english").takeIf { it.isNotEmpty() && it != "null" } ?: t.optString("romaji") }.orEmpty())
            cur = linked(c, "SEQUEL")?.let { byId(it) }
        }
        Prefs.putString(k, JSONObject().put("at", System.currentTimeMillis())
            .put("parts", JSONArray(parts.map { JSONArray(listOf(it.mal, it.episodes, it.title)) })).toString())
        return parts
    }
}

/** Comparaison de titres entre les sites, TMDB et AniList. */
object Titles {
    fun norm(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "").replace("&", "and").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    /** « L'Arme fatale - Lethal Weapon » : le titre entier et chaque moitié. */
    private fun forms(raw: String): Set<String> = Tmdb.cleanTitle(raw).let { t -> (listOf(t) + t.split(Regex("""\s+[-–/]\s+"""))) }.map(::norm).filter { it.isNotEmpty() }.toSet()

    fun same(a: String, b: String): Boolean = norm(Tmdb.cleanTitle(a)).let { it.isNotEmpty() && it in forms(b) }

    /** Dans des résultats de recherche : le même titre, film ou série comme demandé, première saison d'abord. */
    fun best(items: List<MediaItem>, title: String, tv: Boolean): MediaItem? = items
        .filter { same(title, it.title) && (Tmdb.tvFromUrl(it.url) ?: tv) == tv }
        .minByOrNull { Tmdb.seasonIn(it.title, it.subtitle, it.url) ?: 1 }
}
