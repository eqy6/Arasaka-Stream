package com.tvstream.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.concurrent.CompletableFuture

/**
 * Site d'animés « Anime-Sama ». Une œuvre (/catalogue/chainsaw-man/) a plusieurs saisons / films, et chaque
 * saison une page par langue (/saison1/vostfr/, /saison1/vf/) avec deux listes : épisode et lecteur.
 *
 * Les pages ne donnent pas l'adresse des vidéos, seulement un repère : l'app ne la demande pas elle-même.
 * PlayerActivity ouvre la vraie page (MODE_PAGE), y choisit l'épisode et le lecteur, et le site charge la vidéo.
 */
object AnimeSama {
    const val DEFAULT_BASE = "https://anime-sama.tv/"

    /** Balise des lecteurs de ce site dans [ClickTarget] : listes déroulantes (text = n° d'épisode, ordinal = n° de lecteur). */
    const val SELECT = "select"

    private val HOST = Regex("""^https?://(?:www\.)?anime-sama\.[a-z]{2,10}(?:/|$)""", RegexOption.IGNORE_CASE)
    private val WORK = Regex("""^(https?://[^/]+)/catalogue/([^/?#]+)(?:/([^/?#]+))?(?:/([^/?#]+))?""")
    private val PANEL = Regex("""panneauAnime\(\s*"((?:[^"\\]|\\.)*)"\s*,\s*"([^"]+)"\s*\)""")
    private val SEASON_TITLE = Regex(""" - Saison \d+$""")

    fun isSite(url: String): Boolean = HOST.containsMatchIn(url)

    /** Saga, OAV, film… : la numérotation ne suit pas celle de TMDB, donc pas d'images d'épisodes ni de lecteurs par numéro. */
    fun isSpecial(d: Detail): Boolean = isSite(d.url) && !SEASON_TITLE.containsMatchIn(d.title)

    fun searchUrl(base: String, query: String) = base + "catalogue/?search=" + java.net.URLEncoder.encode(query.trim(), "UTF-8")

    /** Raccourcis de l'onglet Animés (crochets encodés : java.net.URI les refuse sinon). */
    fun shortcuts(base: String): List<Pair<String, String>> = listOf(
        "Animés VF" to base + "catalogue/?type%5B%5D=Anime&langue%5B%5D=VF",
        "Animés VOSTFR" to base + "catalogue/?type%5B%5D=Anime&langue%5B%5D=VOSTFR",
        "Films animés" to base + "catalogue/?type%5B%5D=Film",
        "Tout le catalogue" to base + "catalogue/?type%5B%5D=Anime",
    )

    private fun clean(s: String?) = s?.replace(Regex("\\s+"), " ")?.trim().orEmpty()

    // ------------------------------------------------------------ listes

    private fun card(el: Element): MediaItem? {
        val link = el.selectFirst("a.as-carte-lien[href]") ?: return null
        val url = link.absUrl("href").ifEmpty { return null }
        // mangas et webcomics : rien à regarder
        if ("/scan" in url || el.hasClass("as-carte-scan") || el.selectFirst(".as-badge-anime") == null) return null
        val title = clean(el.attr("data-nom")).ifEmpty { clean(el.selectFirst(".as-carte-titre")?.text()) }.ifEmpty { return null }
        val langs = el.select(".as-drapeau img[alt]").map { it.attr("alt") }.filter { it.isNotEmpty() }
        val film = el.select(".as-badge").any { it.text().equals("Film", true) }
        return MediaItem(
            url.trimEnd('/') + "/", title,
            el.selectFirst(".as-carte-image img")?.absUrl("src")?.ifEmpty { null },
            (langs.sortedBy { if (it == "VF") 0 else 1 } + if (film) listOf("Film") else emptyList()).distinct().take(4),
            clean(el.selectFirst(".as-carte-info > span:not(.as-carte-temps)")?.text()).ifEmpty { null },
        )
    }

    /** Une carte par saison : le site en met une par langue, elles ouvrent toutes la même fiche. */
    private fun cards(root: Element) = root.select("div.as-carte").mapNotNull(::card)
        .groupBy { WORK.find(it.url)?.let { m -> m.groupValues[2] + "/" + m.groupValues[3] } ?: it.url }.values
        .map { same -> same.first().copy(badges = same.flatMap { it.badges }.distinct().sortedBy { if (it == "VF") 0 else 1 }.take(4)) }

    fun parseHome(html: String, url: String, catalogHtml: String? = null): HomeData {
        val doc = SiteParser.parse(html, url)
        val base = Regex("""^https?://[^/]+/""").find(url)?.value ?: DEFAULT_BASE
        fun row(id: String, title: String) = doc.getElementById(id)?.let(::cards)?.takeIf { it.size >= 3 }?.let { Section(title, it) }
        val days = listOf("Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche")
        val sections = listOfNotNull(
            row("containerAjoutsAnimes", "Derniers épisodes ajoutés"),
            row("containerSorties", "Nouveautés"),
            row("containerClassiques", "Les classiques"),
            row("containerPepites", "Des pépites à découvrir"),
        ) + days.mapNotNull { row("container$it", "Sorties du ${it.lowercase()}") }
        return HomeData(sections, null, null, null, catalogHtml?.let { parseGenres(it, base) }.orEmpty(), emptyList())
    }

    private fun parseGenres(html: String, base: String): List<NavLink> =
        SiteParser.parse(html, base).select("input[name=genre[]][value]").map { it.attr("value") }.filter { it.isNotBlank() }.distinct()
            .map { NavLink(it, base + "catalogue/?type%5B%5D=Anime&genre%5B%5D=" + java.net.URLEncoder.encode(it, "UTF-8")) }

    /** Catalogue, genre ou recherche. */
    fun parseList(html: String, url: String): PageData {
        val doc = SiteParser.parse(html, url)
        val page = Regex("""[?&]page=(\d+)""").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val more = doc.select("a[href*=page=]").any { Regex("""[?&]page=${page + 1}(?!\d)""").containsMatchIn(it.attr("href")) }
        val bare = url.replace(Regex("""([?&])page=\d+&?"""), "$1").trimEnd('&', '?')
        val next = if (more) bare + (if ('?' in bare) "&" else "?") + "page=${page + 1}" else null
        return PageData(null, cards(doc), next)
    }

    // ------------------------------------------------------------ fiche

    /** Saisons d'une œuvre : nom affiché → chemin (« saison1/vostfr »). Les exemples en commentaire de la page sont ignorés. */
    internal fun seasons(html: String): List<Pair<String, String>> =
        PANEL.findAll(html.replace(Regex("""(?s)/\*.*?\*/|<!--.*?-->"""), ""))
            .map { clean(org.jsoup.parser.Parser.unescapeEntities(it.groupValues[1].replace("\\\"", "\"").replace("\\'", "'"), false)) to it.groupValues[2].trim('/') }
            .distinctBy { it.second }.toList()

    /** Noms des épisodes, dans l'ordre de la liste du site (épisodes spéciaux et films compris). */
    internal fun episodeNames(html: String, count: Int): List<String> {
        val js = html.replace(Regex("""(?s)/\*.*?\*/"""), "").replace(Regex("""(?m)(^|\s)//.*$"""), "$1")
        val names = ArrayList<String>()
        Regex("""(creerListe|newSPF|newSP|finirListe\w*)\(\s*(?:(\d+)\s*(?:,\s*(\d+)\s*)?|"((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)')\)""")
            .findAll(js.substring(js.lastIndexOf("resetListe()").coerceAtLeast(0))).forEach { m ->
                val (fn, a, b, s1, s2) = m.destructured
                val text = (s1 + s2).replace("\\'", "'").replace("\\\"", "\"").ifEmpty { a }
                when {
                    fn == "creerListe" -> if (a.isNotEmpty() && b.isNotEmpty()) for (i in a.toInt()..minOf(b.toInt(), a.toInt() + count)) names += "Episode $i"
                    fn == "newSPF" -> names += text
                    fn == "newSP" -> names += "Episode $text"
                    a.isNotEmpty() -> { var i = a.toInt(); while (names.size < count) names += "Episode ${i++}" }
                }
            }
        if (names.isEmpty()) for (i in 1..count) names += "Episode $i"
        return names.take(count)
    }

    private fun json(html: String, name: String): JSONObject =
        Regex("""(?s)\b$name\s*=\s*(\{.*?\})\s*;""").find(html)?.let { runCatching { JSONObject(it.groupValues[1]) }.getOrNull() } ?: JSONObject()

    /** Page d'une saison dans une langue. Les lecteurs que le site signale morts ou absents sont retirés. */
    internal fun parseEpisodes(html: String, pageUrl: String): List<Episode> {
        val lists = Regex("""(?s)\bvar\s+eps(\d+)\s*=\s*\[(.*?)\]\s*;""").findAll(html)
            .map { m -> m.groupValues[1].toInt() to Regex(""""([^"]*)"|'([^']*)'""").findAll(m.groupValues[2]).map { it.groupValues[1] + it.groupValues[2] }.toList() }
            .sortedBy { it.first }.toList()
        val count = lists.maxOfOrNull { it.second.size } ?: 0
        if (count == 0) return emptyList()
        val meta = json(html, "epsMeta"); val hosts = json(html, "lecteursInfos")
        fun info(host: String): JSONObject? {
            val p = host.removePrefix("www.").split('.')
            return (0 until p.size - 1).firstNotNullOfOrNull { hosts.optJSONObject(p.drop(it).joinToString(".")) }
        }
        return episodeNames(html, count).mapIndexed { e, name ->
            val players = lists.mapNotNull { (n, links) ->
                val link = links.getOrNull(e)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val m: JSONArray? = if (link.startsWith("lien:")) meta.optJSONArray(link.substring(5)) else null
                val host = m?.optString(0) ?: runCatching { java.net.URI(link).host }.getOrNull().orEmpty()
                val i = info(host)
                if ((m?.optInt(1) ?: 0) > 0 || i?.optBoolean("mort") == true) return@mapNotNull null
                val label = i?.optString("nom").orEmpty().ifEmpty { host.split('.').dropLast(1).lastOrNull().orEmpty().replaceFirstChar { it.uppercase() } }
                Player("Lecteur $n" + if (label.isEmpty()) "" else " · $label", null, ClickTarget("#selectLecteurs", SELECT, "$e", n - 1), host.ifEmpty { null })
            }
            Episode(name, Regex("""^Episode (\d+)$""").find(name)?.groupValues?.get(1)?.toIntOrNull(), players, if (players.isEmpty()) null else pageUrl)
        }
    }

    /**
     * Fiche : l'œuvre + la saison demandée (la première sinon), dans toutes ses langues.
     * Adresse de la fiche = celle donnée par l'œuvre pour cette saison, quelle que soit la langue du lien ouvert :
     * reprise, « déjà vu » et liste restent les mêmes.
     */
    fun detail(url: String, get: (String) -> Pair<String, String>): Detail {
        val (host, slug, wanted, _) = (WORK.find(url) ?: throw Exception("Adresse d'animé non reconnue : $url")).destructured
        val (workUrl, work) = get("$host/catalogue/$slug/")
        val root = workUrl.trimEnd('/') + "/"
        val all = seasons(work)
        if (all.isEmpty()) throw Exception("Aucune vidéo pour ce titre (scans seulement).")
        val (name, path) = all.firstOrNull { it.second.substringBefore('/') == wanted } ?: all.first()
        val pageUrl = "$root$path/"
        val dir = path.substringBefore('/'); val firstLang = path.substringAfter('/', "vostfr")

        val html = get(pageUrl).second
        val codes = Regex("""languesDispo\s*=\s*\[(.*?)\]""").find(html)?.groupValues?.get(1)
            ?.let { l -> Regex("""["']([a-z0-9]+)["']""").findAll(l).map { it.groupValues[1] }.toList() }.orEmpty().ifEmpty { listOf(firstLang) }
        val pages = codes.map { c ->
            c to CompletableFuture.supplyAsync { runCatching { if (c == firstLang) html else get("$root$dir/$c/").second }.getOrNull() }
        }
        val langs = pages.mapNotNull { (c, f) ->
            val eps = f.get()?.let { parseEpisodes(it, "$root$dir/$c/") }.orEmpty()
            if (eps.isEmpty()) null else LangGroup(c.uppercase(), eps)
        }
        val doc: Document = SiteParser.parse(work, root)
        val title = clean(doc.getElementById("titreOeuvre")?.text()).ifEmpty { slug.replace('-', ' ') }
        val facts = clean(doc.selectFirst(".oe-meta")?.text()).split('·').map { it.trim() }.filter { it.isNotEmpty() }
        val other = clean(doc.getElementById("titreAlter")?.text())
        return Detail(
            url = pageUrl, title = "$title - $name",
            poster = doc.selectFirst("meta[property=og:image]")?.attr("content")?.ifEmpty { null } ?: doc.getElementById("imgOeuvre")?.absUrl("src"),
            badges = langs.map { it.lang }.sortedBy { if (it.startsWith("VF")) 0 else 1 }.take(4),
            year = facts.firstOrNull { Regex("""(19|20)\d{2}""").matches(it) }, duration = null,
            genres = doc.select(".oe-genres a").map { clean(it.text()) },
            synopsis = clean(doc.getElementById("synopsisText")?.text()).ifEmpty { null },
            info = listOfNotNull(
                other.takeIf { it.isNotEmpty() }?.let { "Autres titres" to it },
                facts.firstOrNull { it in listOf("En cours", "Terminé") }?.let { "Statut" to it },
            ),
            players = emptyList(), langs = langs, seasons = all.map { NavLink(it.first, "$root${it.second}/") },
        )
    }
}
