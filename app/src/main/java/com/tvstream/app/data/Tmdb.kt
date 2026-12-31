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
        val seasonPosters: Map<Int, String> = emptyMap(),
        val release: String? = null,        // sortie au cinéma en France, sinon première sortie (« 2026-12-25 »)
        val trailers: List<String> = emptyList(),      // bandes-annonces YouTube, la meilleure d'abord
        val next: Airing? = null,           // série : prochain épisode annoncé
    )
    /** Diffusion d'un épisode (« 2026-12-30 »). */
    data class Airing(val season: Int, val episode: Int, val date: String, val name: String?)

    /** Stockage clé → valeur de l'appareil (SharedPreferences sur Android, fichier sur PC). */
    interface Store { fun get(key: String): String?; fun put(key: String, value: String) }

    private var token = ""
    private var isOn: () -> Boolean = { true }
    private lateinit var sp: Store
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    private val gate = Semaphore(6)
    /** Affiche et image large données par la recherche (« tv/id ») : pas besoin de demander toute la fiche pour une carte. */
    private val art = ConcurrentHashMap<String, Pair<String?, String?>>()
    private fun artKey(id: Int, tv: Boolean) = "${if (tv) "tv" else "movie"}/$id"
    private val infos = ConcurrentHashMap<String, Info>()
    /** Infos déjà obtenues, par adresse de fiche du site (affichage immédiat, sans repasser par un état vide). */
    private val byUrl = ConcurrentHashMap<String, Info>()
    fun knownInfo(url: String): Info? = if (enabled) byUrl[url] else null
    /** Année de la fiche du site : demandée seulement quand plusieurs titres TMDB portent le même nom. */
    var siteYear: (suspend (String) -> String?)? = null
    private val misses = ConcurrentHashMap.newKeySet<String>()

    /** Code commun Android / PC : chaque app donne son stockage, le jeton et le réglage « activé ». */
    fun init(store: Store, token: String, isOn: () -> Boolean) { sp = store; this.token = token; this.isOn = isOn }

    val enabled get() = token.isNotEmpty() && isOn()

    fun img(path: String?, size: String): String? = path?.takeIf { it.isNotEmpty() }?.let { IMG + size + it }

    // ------------------------------------------------------------ titres du site → recherche TMDB
    private val SEASON = Regex("""(?i)\bsaison\s*(\d+)""")
    // préparées une fois : elles servent pour chaque carte affichée
    private val CLEAN_SEASON = Regex("""(?i)[-–:]?\s*saison\s*\d+.*$""")
    private val CLEAN_LANG = Regex("""(?i)\((vf|vostfr|vff|vfq|french|truefrench)\)""")
    private val CLEAN_WORD = Regex("""(?i)\b(vostfr|truefrench)\b""")
    private val CLEAN_YEAR = Regex("""\(\s*(19|20)\d{2}\s*\)""")
    private val URL_TV = Regex("""saison-?\d|^s[ée]rie""")
    private val SEASON_ANY = Regex("""(?i)\bsaison[\s-]*(\d+)""")
    private val YEAR_TITLE = Regex("""\(\s*((?:19|20)\d{2})\s*\)""")
    private val YEAR_URL = Regex("""-((?:19|20)\d{2})\.html""")
    private val EPISODE_WORD = Regex("(?i)[ée]pisode")

    /** « Dragon Ball Super: Beerus - Saison 1 (VF) » → « Dragon Ball Super: Beerus ». */
    fun cleanTitle(raw: String): String = raw
        .replace(CLEAN_SEASON, "").replace(CLEAN_LANG, "").replace(CLEAN_WORD, "").replace(CLEAN_YEAR, "")
        .trim().trimEnd('-', '–', ':', ' ')

    fun seasonOf(raw: String): Int = SEASON.find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 1

    /** Film ou série d'après l'adresse du site (/film-ancien/…, /serie-en-streaming/…-saison-2), null si elle ne le dit pas. */
    internal fun tvFromUrl(url: String): Boolean? {
        val path = url.substringAfter("://").substringAfter('/').lowercase()
        return when {
            URL_TV.containsMatchIn(path) -> true
            path.startsWith("film") -> false
            else -> null
        }
    }

    /** Saison citée dans le titre, le sous-titre de la carte ou l'adresse. */
    internal fun seasonIn(vararg texts: String?): Int? = texts.firstNotNullOfOrNull { t ->
        t?.let { SEASON_ANY.find(it)?.groupValues?.get(1)?.toIntOrNull() }
    }

    internal fun yearIn(title: String, url: String): String? =
        YEAR_TITLE.find(title)?.groupValues?.get(1)
            ?: YEAR_URL.find(url)?.groupValues?.get(1)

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

    private class Match(val id: Int, val tv: Boolean, val twins: Boolean)

    /**
     * Numéro TMDB d'un titre du site. tv = null : film ou série inconnu.
     * Prudent : il faut le même titre (ou titre original), sinon l'année ; en cas de doute → rien (on garde le site).
     * « L'Arme fatale - Lethal Weapon » : titre français + original, chaque moitié compte.
     */
    private fun search(title: String, year: String?, tv: Boolean?): Match? {
        val q = cleanTitle(title).ifEmpty { return null }
        val nq = norm(q)
        val halves = q.split(Regex("""\s+[-–/]\s+""")).map(::norm).filter { it.isNotEmpty() }.takeIf { it.size == 2 }.orEmpty()
        val y = year?.let { Regex("""(19|20)\d{2}""").find(it)?.value }
        fun pick(arr: JSONArray, isTv: Boolean?): Match? {
            var best: Pair<Int, Boolean>? = null; var bestScore = 0; var exact = 0
            for (i in 0 until minOf(arr.length(), 10)) {
                val o = arr.getJSONObject(i)
                val t = when (isTv) { null -> o.optString("media_type").takeIf { it == "movie" || it == "tv" }?.let { it == "tv" } ?: continue; else -> isTv }
                val names = listOf(o.optString(if (t) "name" else "title"), o.optString(if (t) "original_name" else "original_title")).map(::norm)
                val date = o.optString(if (t) "first_air_date" else "release_date").take(4)
                var score = 0
                if (nq in names || (halves.isNotEmpty() && halves.all { it in names })) { score += 10; exact++ }
                else if (halves.any { it in names }) score += 5
                else if (names.any { it.isNotEmpty() && (it.startsWith(nq) || nq.startsWith(it)) && minOf(it.length, nq.length) * 10 >= maxOf(it.length, nq.length) * 7 }) score += 5
                if (y != null && date.isNotEmpty() && kotlin.math.abs((date.toIntOrNull() ?: 0) - y.toInt()) <= 1) score += 4
                if (score >= (if (y != null) 9 else 10) && score > bestScore) {
                    bestScore = score; best = o.getInt("id") to t
                    fun path(k: String) = o.optString(k).takeIf { it.isNotBlank() && it != "null" }
                    art[artKey(o.getInt("id"), t)] = path("poster_path") to path("backdrop_path")
                }
            }
            return best?.let { Match(it.first, it.second, exact > 1) }
        }
        fun ask(query: String) = when (tv) {
            true -> pick(get("/search/tv?language=fr-FR&query=${enc(query)}").getJSONArray("results"), true)
            false -> pick(get("/search/movie?language=fr-FR&query=${enc(query)}").getJSONArray("results"), false)
            null -> pick(get("/search/multi?language=fr-FR&query=${enc(query)}").getJSONArray("results"), null)
        }
        return ask(q) ?: if (halves.isNotEmpty()) ask(q.split(Regex("""\s+[-–/]\s+"""))[0]) else null
    }

    private fun readMatch(key: String): Pair<Int, Boolean>? =
        sp.get("m|$key")?.takeIf { it != "-" }?.split("|")?.let { it[0].toInt() to (it[1] == "1") }

    /** Correspondance gardée sur l'appareil (« id|tv » ou « - » si introuvable). */
    private suspend fun matchCached(key: String, title: String, year: String?, tv: Boolean?, url: String? = null): Pair<Int, Boolean>? {
        if (sp.get("m|$key") != null) return readMatch(key)
        if (key in misses) return null
        var r = gate.withPermit { withContext(Dispatchers.IO) { runCatching { search(title, year, tv) } } }
        // plusieurs titres du même nom (remakes…) : l'année de la fiche du site départage
        if (year == null && url != null && r.getOrNull()?.twins == true) {
            val y = runCatching { siteYear?.invoke(url) }.getOrNull()
            if (y != null) r = gate.withPermit { withContext(Dispatchers.IO) { runCatching { search(title, y, tv) } } }
        }
        if (r.isFailure) { misses += key; return null }      // pas de réseau : on réessaiera au prochain lancement
        val m = r.getOrNull()
        sp.put("m|$key", m?.let { "${it.id}|${if (it.tv) 1 else 0}" } ?: "-")
        return m?.let { it.id to it.tv }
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
            o.optJSONArray("seasons")?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    val se = arr.getJSONObject(i)
                    se.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { se.optInt("season_number") to IMG + "w500" + it }
                }.toMap()
            } ?: emptyMap(),
            frenchRelease(o) ?: str("release_date"),
            trailers(o.optJSONObject("videos")?.optJSONArray("results") ?: JSONArray(), str("original_language")),
            o.optJSONObject("next_episode_to_air")?.let { parseAirings(JSONArray().put(it), "").firstOrNull() },
        )
    }

    /** Numéros YouTube : VF, puis VOSTFR, puis langue d'origine, puis anglais ; bande-annonce avant teaser, officielle d'abord. */
    internal fun trailers(arr: JSONArray, original: String?): List<String> = (0 until arr.length()).map { arr.getJSONObject(it) }
        .filter { it.optString("site") == "YouTube" && it.optString("type") in listOf("Trailer", "Teaser") && Regex("[\\w-]{6,20}").matches(it.optString("key")) }
        .sortedBy { v ->
            val lang = v.optString("iso_639_1")
            val subbed = Regex("(?i)\\b(vost(fr)?|vo)\\b").containsMatchIn(v.optString("name"))
            (when { lang == "fr" && !subbed -> 0; lang == "fr" -> 10; lang == original -> 20; lang == "en" -> 30; else -> 40 }) +
                (if (v.optString("type") == "Trailer") 0 else 4) + (if (v.optBoolean("official")) 0 else 1)
        }.map { it.optString("key") }.distinct().take(5)

    private fun frenchRelease(o: JSONObject): String? {
        val all = o.optJSONObject("release_dates")?.optJSONArray("results") ?: return null
        val fr = (0 until all.length()).map { all.getJSONObject(it) }.firstOrNull { it.optString("iso_3166_1") == "FR" }?.optJSONArray("release_dates") ?: return null
        // 3 = sortie en salles
        return (0 until fr.length()).map { fr.getJSONObject(it) }.filter { it.optInt("type") == 3 }.map { it.optString("release_date").take(10) }.filter { it.length == 10 }.minOrNull()
    }

    /** Titre conseillé par TMDB : l'adresse n'existe pas sur le site, le titre y est cherché quand on l'ouvre. */
    data class Advice(val item: MediaItem, val tv: Boolean)

    private const val ADVICE = "conseil://"

    /** « Parce que tu as regardé… » : titres proches, déjà sortis, avec une affiche. */
    suspend fun advice(info: Info): List<Advice> {
        if (!enabled) return emptyList()
        val kind = if (info.tv) "tv" else "movie"
        val arr = gate.withPermit {
            withContext(Dispatchers.IO) { runCatching { get("/$kind/${info.id}/recommendations?language=fr-FR").optJSONArray("results") }.getOrNull() }
        } ?: return emptyList()
        val today = java.time.LocalDate.now().toString()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { o ->
            val tv = o.optString("media_type", kind) == "tv"
            val title = o.optString(if (tv) "name" else "title").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            val date = o.optString(if (tv) "first_air_date" else "release_date")
            val poster = img(o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }, "w342") ?: return@mapNotNull null
            if (date.length < 10 || date > today) return@mapNotNull null
            val url = "$ADVICE${if (tv) "tv" else "movie"}/${o.optInt("id")}"
            sp.put("p|$url", poster)
            Advice(MediaItem(url, title, poster, subtitle = date.take(4)), tv)
        }
    }

    suspend fun info(id: Int, tv: Boolean): Info? {
        val key = "${if (tv) "tv" else "movie"}/$id"
        infos[key]?.let { return it }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val credits = if (tv) "aggregate_credits" else "credits,release_dates"
                    parseInfo(id, tv, get("/$key?language=fr-FR&append_to_response=$credits,images,videos&include_image_language=fr,en,null&include_video_language=fr,en,ja,ko,es,null"))
                }.getOrNull()
            }
        }?.also { infos[key] = it }
    }

    data class EpisodeArt(val title: String?, val still: String?)
    private val seasons = ConcurrentHashMap<String, Map<Int, EpisodeArt>>()

    /** Titre et image de chaque épisode d'une saison (vide si TMDB ne l'a pas). */
    suspend fun episodes(info: Info, season: Int): Map<Int, EpisodeArt> {
        if (!enabled || !info.tv) return emptyMap()
        val key = "${info.id}/$season"
        seasons[key]?.let { return it }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val arr = get("/tv/${info.id}/season/$season?language=fr-FR").optJSONArray("episodes") ?: JSONArray()
                    (0 until arr.length()).associate { i ->
                        val e = arr.getJSONObject(i)
                        fun str(k: String) = e.optString(k).takeIf { it.isNotBlank() && it != "null" }
                        e.optInt("episode_number") to EpisodeArt(str("name")?.takeIf { !it.matches(Regex("(?i)[ée]pisode \\d+")) }, img(str("still_path"), "w300"))
                    }
                }.getOrNull()
            }
        }?.also { seasons[key] = it } ?: emptyMap()
    }

    private val airs = ConcurrentHashMap<String, List<Airing>>()

    /** Épisodes à venir d'une série, à partir de [from] : ceux de la saison en cours de diffusion (vide si rien n'est annoncé). */
    suspend fun airings(info: Info, from: java.time.LocalDate): List<Airing> {
        val next = info.next ?: return emptyList()
        val key = "${info.id}/${next.season}/$from"
        airs[key]?.let { return it }
        val list = gate.withPermit {
            withContext(Dispatchers.IO) { runCatching { parseAirings(get("/tv/${info.id}/season/${next.season}?language=fr-FR").optJSONArray("episodes") ?: JSONArray(), "$from") }.getOrNull() }
        } ?: return listOf(next)
        return list.ifEmpty { listOf(next) }.also { airs[key] = it }
    }

    internal fun parseAirings(arr: JSONArray, from: String): List<Airing> = (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { e ->
        val date = e.optString("air_date").takeIf { it.length == 10 && it >= from } ?: return@mapNotNull null
        Airing(e.optInt("season_number"), e.optInt("episode_number"), date,
            e.optString("name").takeIf { it.isNotBlank() && it != "null" && !it.matches(Regex("(?i)([éÉe]pisode|第) ?\\d+.*")) })
    }

    /** Affiche d'un titre : celle de la saison si elle existe (chaque saison a la sienne), sinon celle du titre. */
    private fun posterOf(info: Info, season: Int?): String? =
        (season?.let { info.seasonPosters[it] } ?: info.poster)?.replace("/w500/", "/w342/")

    /**
     * Infos TMDB d'une fiche du site (null si TMDB désactivé ou titre introuvable).
     * La fiche connaît l'année : si la carte de la liste s'était trompée de titre, son affiche est corrigée ici,
     * et sinon la fiche reprend exactement l'affiche de la carte.
     */
    suspend fun forDetail(d: Detail): Info? {
        if (!enabled) return null
        val key = "d|${d.url}"
        val m = matchCached(key, d.title, d.year, tvFromUrl(d.url) ?: d.langs.isNotEmpty())
        if (m == null) {
            if (sp.get("m|$key") == "-") sp.put("p|${d.url}", "-")     // introuvable : image du site partout
            return null
        }
        val inf = info(m.first, m.second) ?: return null
        if (sp.get("p|${d.url}").let { it == null || it == "-" } || readMatch("c|${d.url}").let { it != null && it != m })
            sp.put("p|${d.url}", posterOf(inf, seasonIn(d.title, d.url)) ?: "-")
        sp.put("m|c|${d.url}", "${m.first}|${if (m.second) 1 else 0}")
        byUrl[d.url] = inf
        return inf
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
        return withContext(Dispatchers.Default) { findPoster(item) }       // hors du fil de l'interface
    }

    private suspend fun findPoster(item: MediaItem): String? {
        val season = seasonIn(item.title, item.subtitle, item.url)
        val tv = tvFromUrl(item.url) ?: if (season != null || item.subtitle?.contains(EPISODE_WORD) == true) true else null
        val key = "c|${item.url}"
        val m = matchCached(key, item.title, yearIn(item.title, item.url), tv, item.url)
        // saison précise : son affiche est dans la fiche complète ; sinon celle de la recherche suffit
        val quick = if (season == null) m?.let { art[artKey(it.first, it.second)]?.first } else null
        val p = img(quick, "w342") ?: m?.let { info(it.first, it.second) }?.let { posterOf(it, season) }
        // réseau absent : rien n'est gardé, on réessaiera
        if (p != null || sp.get("m|$key") == "-") sp.put("p|${item.url}", p ?: "-")
        return p
    }

    /**
     * Titre et affiche d'une lecture lancée sans passer par la fiche (« Reprendre », Caster) : la correspondance
     * gardée sur l'appareil, sinon une recherche. L'affiche est celle de la saison regardée quand elle existe.
     */
    suspend fun forWatch(m: WatchMeta): Pair<Info, String?>? {
        if (!enabled) return null
        val inf = byUrl[m.pageUrl] ?: run {
            val id = readMatch("d|${m.pageUrl}") ?: readMatch("c|${m.pageUrl}")
                ?: matchCached("w|${m.pageUrl}", m.title, yearIn(m.title, m.pageUrl), tvFromUrl(m.pageUrl) ?: if (m.series) null else false, m.pageUrl)
                // « One Piece - Films », « … - Saga 3 » : le nom de l'œuvre seul
                ?: m.title.substringBeforeLast(" - ", "").takeIf { it.isNotBlank() }?.let { matchCached("w2|${m.pageUrl}", it, null, if (m.series) true else null) }
            id?.let { info(it.first, it.second) }
        } ?: return null
        return inf to (sp.get("p|${m.pageUrl}")?.takeIf { it.startsWith("https://") } ?: posterOf(inf, seasonIn(m.title, m.pageUrl)))
    }

    /** Image large déjà connue (« » = aucune), null = pas encore cherchée. */
    fun cachedBackdrop(url: String): String? = if (!enabled) "" else sp.get("b|$url")?.let { if (it == "-") "" else it }

    /** Image large TMDB d'une carte de liste, sans ouvrir la fiche du site. */
    suspend fun backdrop(item: MediaItem): String? {
        if (!enabled) return null
        sp.get("b|${item.url}")?.let { return it.takeIf { b -> b != "-" } }
        return withContext(Dispatchers.Default) { findBackdrop(item) }
    }

    /** Toutes les infos d'une carte de liste, sans ouvrir la fiche du site (null si le titre est inconnu de TMDB). */
    suspend fun forCard(item: MediaItem): Info? {
        if (!enabled) return null
        byUrl[item.url]?.let { return it }
        if (item.url.startsWith(ADVICE)) return item.url.removePrefix(ADVICE).split('/').let { info(it[1].toInt(), it[0] == "tv") }
        val tv = tvFromUrl(item.url)
            ?: if (seasonIn(item.title, item.subtitle, item.url) != null || item.subtitle?.contains(EPISODE_WORD) == true) true else null
        return withContext(Dispatchers.Default) { matchCached("c|${item.url}", item.title, yearIn(item.title, item.url), tv, item.url)?.let { info(it.first, it.second) } }
    }

    private suspend fun findBackdrop(item: MediaItem): String? {
        val tv = tvFromUrl(item.url)
            ?: if (seasonIn(item.title, item.subtitle, item.url) != null || item.subtitle?.contains(EPISODE_WORD) == true) true else null
        val key = "c|${item.url}"
        val m = matchCached(key, item.title, yearIn(item.title, item.url), tv, item.url)
        m?.let { art[artKey(it.first, it.second)]?.second }?.let { path -> return img(path, "w780").also { sp.put("b|${item.url}", it!!) } }
        val inf = m?.let { info(it.first, it.second) }
        val b = inf?.backdrop?.replace("/w1280/", "/w780/")
        if (inf != null || sp.get("m|$key") == "-") sp.put("b|${item.url}", b ?: "-")
        return b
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

    // ------------------------------------------------------------ lecteur Fluxora (moteur Zenix, 1080p VF / VOSTFR)
    // Comme Vidora, Fluxora s'appuie sur le numéro TMDB : on propose dès qu'une correspondance TMDB existe.
    // Deux pistes audio : « vf » (doublage français, atout principal) et « vo » (version originale sous-titrée).
    const val FLUXORA_HOST = "fluxora.sbs"
    const val FLUXORA_VF_NAME = "Fluxora · 1080p VF"
    const val FLUXORA_VO_NAME = "Fluxora · 1080p VOSTFR"

    /** Est-ce un lecteur Fluxora (d'après son nom) ? */
    fun isFluxoraName(name: String?): Boolean = name == FLUXORA_VF_NAME || name == FLUXORA_VO_NAME

    /** Adresse d'embed Zenix : film ou série, en « vf » ou « vo ». */
    fun fluxoraUrl(info: Info, season: Int, episode: Int?, lang: String): String? {
        if (info.tv && episode == null) return null
        val base = "https://$FLUXORA_HOST/embed/zenix?tmdb=${info.id}"
        return if (info.tv) "$base&type=tv&season=$season&episode=$episode&lang=$lang"
        else "$base&type=movie&lang=$lang"
    }

    /** Lecteur Fluxora (lang = "vf" ou "vo") pour cette fiche / cet épisode, ou null. */
    fun fluxoraPlayer(info: Info?, d: Detail, ep: Episode?, lang: String): Player? {
        if (info == null) return null
        val url = if (info.tv) ep?.let { fluxoraUrl(info, seasonOf(d.title), episodeNumber(it), lang) }
        else fluxoraUrl(info, 1, null, lang)
        val name = if (lang == "vo") FLUXORA_VO_NAME else FLUXORA_VF_NAME
        return url?.let { Player(name, it, host = FLUXORA_HOST) }
    }

    /** Reconstruit le lecteur Fluxora d'après le nom mémorisé (pour enchaîner l'épisode suivant dans la même langue). */
    fun fluxoraPlayerByName(info: Info?, d: Detail, ep: Episode?, name: String?): Player? =
        fluxoraPlayer(info, d, ep, if (name == FLUXORA_VO_NAME) "vo" else "vf")
}
