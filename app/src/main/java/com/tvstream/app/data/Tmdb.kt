package com.tvstream.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * TMDB (The Movie Database) : affiches propres, images de fond, logos, note, distribution.
 * Le site reste la source des épisodes et des lecteurs ; TMDB ne sert qu'à l'affichage
 * (et à donner le numéro du film au lecteur Vidora). Rien n'est bloquant : sans réponse, on garde le site.
 */
object Tmdb {
    private const val API = "https://api.themoviedb.org/3"
    private const val IMG = "https://image.tmdb.org/t/p/"

    data class Person(val name: String, val character: String?, val photo: String?)
    data class Info(
        val id: Int, val tv: Boolean, val title: String, val overview: String?,
        val poster: String?, val backdrop: String?, val logo: String?,
        val rating: Double, val year: String?, val genres: List<String>, val cast: List<Person>,
    )

    /** Stockage clé → valeur de l'appareil (SharedPreferences sur Android, fichier sur PC). */
    interface Store { fun get(key: String): String?; fun put(key: String, value: String) }

    private var token = ""
    private var isOn: () -> Boolean = { true }
    private lateinit var sp: Store
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    private val gate = Semaphore(4)
    private val infos = ConcurrentHashMap<String, Info>()
    private val misses = ConcurrentHashMap.newKeySet<String>()

    /** Code commun Android / PC : chaque app donne son stockage, le jeton et le réglage « activé ». */
    fun init(store: Store, token: String, isOn: () -> Boolean) { sp = store; this.token = token; this.isOn = isOn }

    val enabled get() = token.isNotEmpty() && isOn()

    fun img(path: String?, size: String): String? = path?.takeIf { it.isNotEmpty() }?.let { IMG + size + it }

    // ------------------------------------------------------------ titres du site → recherche TMDB
    private val SEASON = Regex("""(?i)\bsaison\s*(\d+)""")

    /** « Dragon Ball Super: Beerus - Saison 1 (VF) » → « Dragon Ball Super: Beerus ». */
    fun cleanTitle(raw: String): String = raw
        .replace(Regex("""(?i)[-–:]?\s*saison\s*\d+.*$"""), "")
        .replace(Regex("""(?i)\((vf|vostfr|vff|vfq|french|truefrench)\)"""), "")
        .replace(Regex("""(?i)\b(vostfr|truefrench)\b"""), "")
        .replace(Regex("""\(\s*(19|20)\d{2}\s*\)"""), "")
        .trim().trimEnd('-', '–', ':', ' ')

    fun seasonOf(raw: String): Int = SEASON.find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 1

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "").replace("&", "and").replace(Regex("""[^a-z0-9]+"""), " ").trim()

    private fun get(path: String): JSONObject {
        val req = Request.Builder().url(API + path).header("Authorization", "Bearer $token").header("Accept", "application/json").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw Exception("TMDB HTTP ${r.code}")
            return JSONObject(r.body?.string().orEmpty())
        }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /**
     * Numéro TMDB d'un titre du site. tv = null : film ou série (cartes des listes).
     * Prudent : il faut le même titre (ou titre original), sinon l'année ; en cas de doute → rien (on garde le site).
     */
    private fun search(title: String, year: String?, tv: Boolean?): Pair<Int, Boolean>? {
        val q = cleanTitle(title).ifEmpty { return null }
        val nq = norm(q)
        val y = year?.let { Regex("""(19|20)\d{2}""").find(it)?.value }
        fun pick(arr: JSONArray, isTv: Boolean?): Pair<Int, Boolean>? {
            var best: Pair<Int, Boolean>? = null; var bestScore = 0
            for (i in 0 until minOf(arr.length(), 10)) {
                val o = arr.getJSONObject(i)
                val t = when (isTv) { null -> o.optString("media_type").takeIf { it == "movie" || it == "tv" }?.let { it == "tv" } ?: continue; else -> isTv }
                val names = listOf(o.optString(if (t) "name" else "title"), o.optString(if (t) "original_name" else "original_title")).map(::norm)
                val date = o.optString(if (t) "first_air_date" else "release_date").take(4)
                var score = 0
                if (nq in names) score += 10
                else if (names.any { it.isNotEmpty() && (it.startsWith(nq) || nq.startsWith(it)) && minOf(it.length, nq.length) * 10 >= maxOf(it.length, nq.length) * 7 }) score += 5
                if (y != null && date.isNotEmpty() && kotlin.math.abs((date.toIntOrNull() ?: 0) - y.toInt()) <= 1) score += 4
                if (score >= (if (y != null) 9 else 10) && score > bestScore) { bestScore = score; best = o.getInt("id") to t }
            }
            return best
        }
        return when (tv) {
            true -> pick(get("/search/tv?language=fr-FR&query=${enc(q)}").getJSONArray("results"), true)
            false -> pick(get("/search/movie?language=fr-FR&query=${enc(q)}").getJSONArray("results"), false)
            null -> pick(get("/search/multi?language=fr-FR&query=${enc(q)}").getJSONArray("results"), null)
        }
    }

    /** Correspondance gardée sur l'appareil (« id|tv » ou « - » si introuvable). */
    private suspend fun matchCached(key: String, title: String, year: String?, tv: Boolean?): Pair<Int, Boolean>? {
        sp.get("m|$key")?.let { v -> return if (v == "-") null else v.split("|").let { it[0].toInt() to (it[1] == "1") } }
        if (key in misses) return null
        val r = gate.withPermit { withContext(Dispatchers.IO) { runCatching { search(title, year, tv) } } }
        if (r.isFailure) { misses += key; return null }      // pas de réseau : on réessaiera au prochain lancement
        val m = r.getOrNull()
        sp.put("m|$key", m?.let { "${it.first}|${if (it.second) 1 else 0}" } ?: "-")
        return m
    }

    private fun parseInfo(id: Int, tv: Boolean, o: JSONObject): Info {
        val logos = o.optJSONObject("images")?.optJSONArray("logos") ?: JSONArray()
        var logo: String? = null
        for (lang in listOf("fr", "en", "")) {
            for (i in 0 until logos.length()) {
                val l = logos.getJSONObject(i)
                if ((l.optString("iso_639_1").takeIf { it != "null" } ?: "") == lang && l.optString("file_path").endsWith(".png")) { logo = l.getString("file_path"); break }
            }
            if (logo != null) break
        }
        val castArr = o.optJSONObject(if (tv) "aggregate_credits" else "credits")?.optJSONArray("cast") ?: JSONArray()
        val cast = (0 until minOf(castArr.length(), 15)).map { i ->
            val c = castArr.getJSONObject(i)
            val role = if (tv) c.optJSONArray("roles")?.optJSONObject(0)?.optString("character") else c.optString("character")
            Person(c.optString("name"), role?.takeIf { it.isNotBlank() && it != "null" }, img(c.optString("profile_path").takeIf { it != "null" }, "w185"))
        }
        val genres = o.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.getJSONObject(it).optString("name") } } ?: emptyList()
        fun str(k: String) = o.optString(k).takeIf { it.isNotBlank() && it != "null" }
        return Info(
            id, tv, str(if (tv) "name" else "title") ?: "", str("overview"),
            img(str("poster_path"), "w500"), img(str("backdrop_path"), "w1280"), img(logo, "w500"),
            o.optDouble("vote_average", 0.0), str(if (tv) "first_air_date" else "release_date")?.take(4), genres, cast,
        )
    }

    suspend fun info(id: Int, tv: Boolean): Info? {
        val key = "${if (tv) "tv" else "movie"}/$id"
        infos[key]?.let { return it }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val credits = if (tv) "aggregate_credits" else "credits"
                    parseInfo(id, tv, get("/$key?language=fr-FR&append_to_response=$credits,images&include_image_language=fr,en,null"))
                }.getOrNull()
            }
        }?.also { infos[key] = it }
    }

    /** Infos TMDB d'une fiche du site (null si TMDB désactivé ou titre introuvable). */
    suspend fun forDetail(d: Detail): Info? {
        if (!enabled) return null
        val tv = d.langs.isNotEmpty()
        val m = matchCached("d|${d.url}", d.title, d.year, tv) ?: return null
        return info(m.first, m.second)
    }

    // ------------------------------------------------------------ affiches des listes
    /** État de l'affiche sur l'appareil : URL TMDB, "" = pas de correspondance (garder le site), null = pas encore cherché. */
    fun cachedPosterState(url: String): String? = if (!enabled) "" else sp.get("p|$url")?.let { if (it == "-") "" else it }

    /** Affiche déjà connue sur l'appareil (instantané, pas de réseau). */
    fun cachedPoster(item: MediaItem): String? = if (!enabled) null else sp.get("p|${item.url}")?.takeIf { it != "-" }

    /** Affiche TMDB d'une carte de liste (null = garder celle du site). */
    suspend fun poster(item: MediaItem): String? {
        if (!enabled) return null
        sp.get("p|${item.url}")?.let { return it.takeIf { p -> p != "-" } }
        val tv = when {
            SEASON.containsMatchIn(item.title) || item.subtitle?.contains(Regex("(?i)saison|[ée]pisode")) == true -> true
            else -> null
        }
        val m = matchCached("c|${item.url}", item.title, null, tv)
        val p = m?.let { info(it.first, it.second) }?.poster?.replace("/w500/", "/w342/")
        if (m == null || p != null) sp.put("p|${item.url}", p ?: "-")
        return p
    }

    // ------------------------------------------------------------ lecteur Vidora (4K, VO + sous-titres)
    const val VIDORA_NAME = "Vidora · 4K VOSTFR"

    fun vidoraUrl(info: Info, season: Int, episode: Int?): String? {
        val opts = "?autoplay=true&title=false&primaryColor=E50914&iconColor=FFFFFF"
        return if (!info.tv) "https://vidora.ac/movie/${info.id}$opts"
        else episode?.let { "https://vidora.ac/tv/${info.id}/$season/$it$opts" }
    }

    /** Numéro d'un épisode du site (« Episode 12 », « 12 VOSTFR »…). */
    fun episodeNumber(ep: Episode): Int? = ep.number ?: Regex("""\d+""").find(ep.name)?.value?.toIntOrNull()

    /** Lecteur Vidora pour cette fiche / cet épisode, ou null. */
    fun vidoraPlayer(info: Info?, d: Detail, ep: Episode?): Player? {
        if (info == null) return null
        val url = if (info.tv) ep?.let { vidoraUrl(info, seasonOf(d.title), episodeNumber(it)) } else vidoraUrl(info, 1, null)
        return url?.let { Player(VIDORA_NAME, it, host = "vidora.ac") }
    }
}
