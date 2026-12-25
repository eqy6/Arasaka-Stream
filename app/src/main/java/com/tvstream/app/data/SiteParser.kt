package com.tvstream.app.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

/**
 * Parseur heuristique : aucune classe CSS du site n'est codée en dur.
 * Il reconnaît les motifs visibles sur les captures (DLE) : cartes affiche, listes
 * "Titre - Saison X Ep YY" + drapeaux, "Lecteur N", blocs "VOSTFR"/"VF" d'"Episode N".
 */
object SiteParser {
    /**
     * Sélecteurs CSS compilés une seule fois : jsoup les réanalysait à chaque appel
     * (des milliers de fois par page → plusieurs secondes sur une TV).
     */
    private val evaluators = java.util.concurrent.ConcurrentHashMap<String, org.jsoup.select.Evaluator>()
    /**
     * absUrl rapide : jsoup passe chaque adresse dans une expression régulière, très lente sur Android
     * (des milliers d'appels par page). Cas courants traités directement, le reste confié à jsoup.
     */
    private val baseUris = java.util.concurrent.ConcurrentHashMap<String, java.net.URI>()
    private fun org.jsoup.nodes.Node.abs(attr: String): String {
        val raw = attr(attr).trim()
        if (raw.isEmpty()) return ""
        if (raw.startsWith("https://") || raw.startsWith("http://")) return if (raw.any { it < ' ' }) absUrl(attr) else raw
        if (raw.startsWith("javascript:") || raw.startsWith("data:") || raw.startsWith("mailto:")) return absUrl(attr)
        val base = baseUri()
        if (base.isEmpty() || raw.startsWith("?") || raw.any { it < ' ' || it == ' ' || it == '\\' || it.code > 126 }) return absUrl(attr)
        return runCatching {
            val b = baseUris.getOrPut(base) { java.net.URI(base).let { u -> if (u.rawPath.isNullOrEmpty()) java.net.URI("$base/") else u } }
            b.resolve(if (raw.startsWith("//")) b.scheme + ":" + raw else raw).toString()
        }.getOrElse { absUrl(attr) }
    }

    private fun Q(css: String): org.jsoup.select.Evaluator = evaluators.getOrPut(css) { org.jsoup.select.QueryParser.parse(css) }


    private val EP_TEXT = Regex("""(?i)\b(saison\s*\d+|ep\.?\s*\d+|[ée]pisode\s*\d+|s\d{1,2}\s*e\d{1,3})""")
    private val EPISODE_ITEM = Regex("""(?i)^\s*(?:[ée]pisode|ep\.?|e)\s*0*(\d{1,4})\b.*$""")
    private val PLAYER_TEXT = Regex("""(?i)^\s*(lecteur|player|serveur|server|source)\s*(\d+|[a-z]+)?\s*$""")
    private val SEASON_TEXT = Regex("""(?i)^\s*saison\s*(\d+)""")
    private val BADGE_TEXT = Regex("""^(VF|VOSTFR|VOST|VFQ|VFF|MULTI|HD|FHD|4K|CAM|TS|French|FRENCH|\d{1,3}(\s*Final)?)$""")
    private val URL_IN_TEXT = Regex("""(?:https?:)?//[^\s"'<>\\]+""")
    private val EMBED_IN_SCRIPT = Regex("""https?://[^\s"'<>\\]+/(?:e|embed|v|video|player|iframe)/[^\s"'<>\\]+""")
    private val INFO_LABEL = Regex(
        """(?i)^\s*(ann[ée]e|date de sortie|sortie|dur[ée]e|genres?|r[ée]alisateurs?|acteurs?|pays|qualit[ée]|langues?|version|titre original|cr[ée]ateurs?)\s*:?\s*(.*)$"""
    )
    private val NON_CONTENT_HREF = Regex(
        """(?i)(/genre|/categor|/tags?/|/xfsearch|/page/\d|[?&]s=|do=search|/user/|/login|/register|/profile|/contact|/dmca|/faq|/rss|\.xml$|/feed|#|^javascript:|^mailto:|/lastnews|/favorites|/statistics|/index\.php\?do=)"""
    )
    private val URL_ATTRS = listOf(
        "data-src", "data-url", "data-link", "data-embed", "data-iframe", "data-video", "data-href",
        "data-player", "data-file", "data-server", "href", "value", "src",
    )
    private val IMG_ATTRS = listOf("data-src", "data-lazy-src", "data-original", "data-lazy", "data-srcset", "srcset", "src")

    // ------------------------------------------------------------------ utils

    fun parse(html: String, url: String): Document = Jsoup.parse(html, url)

    private fun host(u: String?) = runCatching { URI(u).host?.removePrefix("www.") }.getOrNull()

    private fun isInternal(abs: String, base: String): Boolean {
        if (!abs.startsWith("http")) return false
        val h = host(abs) ?: return false
        val b = host(base) ?: return false
        return h == b || h.endsWith(".$b") || b.endsWith(".$h")
    }

    private fun clean(s: String?) = s?.replace(Regex("\\s+"), " ")?.trim().orEmpty()

    private val POSTER_TAG = Regex("""<img\b[^>]*\bid\s*=\s*["']posterimg["'][^>]*>""", RegexOption.IGNORE_CASE)

    /**
     * Affiche d'une fiche lue directement dans le HTML (balise <img id="posterimg">), sans analyser
     * toute la page : pour les tuiles des listes texte de l'accueil. null → analyse complète.
     */
    fun quickPoster(html: String, url: String): String? {
        val tag = POSTER_TAG.find(html)?.value ?: return null
        for (a in IMG_ATTRS) {
            if (a == "srcset" || a == "data-srcset") continue
            val raw = Regex("""\b${Regex.escape(a)}\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(tag)
                ?.groupValues?.get(1)?.trim()?.replace("&amp;", "&") ?: continue
            if (raw.isEmpty() || raw.startsWith("data:") || raw.contains("blank.gif") || raw.contains("spacer")) continue
            return runCatching { URI(url).resolve(raw).toString() }.getOrNull()
        }
        return null
    }

    private fun imageOf(el: Element): String? {
        for (a in IMG_ATTRS) {
            val raw = el.attr(a).trim()
            if (raw.isEmpty() || raw.startsWith("data:")) continue
            val first = raw.split(",").first().trim().split(" ").first()
            val abs = el.abs(a).takeIf { it.isNotEmpty() && a != "srcset" && a != "data-srcset" }
                ?: runCatching { URI(el.baseUri()).resolve(first).toString() }.getOrNull()
            if (abs != null && !abs.contains("blank.gif") && !abs.contains("spacer")) return abs
        }
        return null
    }

    private fun bgImageOf(el: Element): String? {
        val style = el.attr("style")
        val m = Regex("""url\((['"]?)(.*?)\1\)""").find(style) ?: return null
        return runCatching { URI(el.baseUri()).resolve(m.groupValues[2]).toString() }.getOrNull()
    }

    private fun isChrome(el: Element): Boolean =
        el.parents().any { p ->
            val tag = p.tagName()
            val idc = (p.id() + " " + p.className()).lowercase()
            tag == "header" || tag == "footer" || tag == "nav" ||
                idc.contains("footer") || idc.contains("logo") || idc.contains("header-")
        }

    const val FLAG_SEL = "img, i[class], span[class*=lang], span[class*=flag], [class*=langue]"

    /** Langue déduite d'un drapeau (img) ou d'une icône CSS (<i class="langue vf">). */
    fun langFromImg(img: Element): String? {
        val s = if (img.tagName() == "img")
            (img.attr("src") + " " + img.attr("data-src") + " " + img.attr("alt") + " " + img.attr("title") + " " + img.className()).lowercase()
        else (img.className() + " " + img.attr("title") + " " + img.attr("data-lang")).lowercase()
        if (img.tagName() != "img" && !Regex("""lang|flag|drapeau|\bvf\b|vostfr|\bvo\b""").containsMatchIn(s)) return null
        return when {
            Regex("vostfr|vost|\\buk\\b|\\ben\\b|\\bgb\\b|english|anglais|/en[._-]|/uk[._-]|-en\\.|_en\\.").containsMatchIn(s) -> "VOSTFR"
            Regex("\\bvf\\b|/vf|vf[._-]|french|france|\\bfr\\b|/fr[._-]|-fr\\.|_fr\\.").containsMatchIn(s) -> "VF"
            else -> null
        }
    }

    // ------------------------------------------------------------------ cartes

    private data class Card(val root: Element, val item: MediaItem)

    private fun buildCard(root: Element, link: Element, base: String): MediaItem? {
        val url = link.abs("href").substringBefore('#')
        if (url.isEmpty() || !isInternal(url, base) || NON_CONTENT_HREF.containsMatchIn(url)) return null
        if (url.trimEnd('/') == base.trimEnd('/')) return null

        val img = root.selectFirst(Q("img"))
        val poster = img?.let { imageOf(it) } ?: root.select(Q("[style*=background]")).firstNotNullOfOrNull { bgImageOf(it) }

        val titleEl = root.select(Q("[class*=title], [class*=name], h2, h3, h4, h5, strong")).firstOrNull {
            clean(it.text()).length in 2..150 && !BADGE_TEXT.matches(clean(it.text()))
        }
        var title = clean(titleEl?.text())
        if (title.isEmpty()) title = clean(link.text()).takeIf { it.length in 2..150 && !BADGE_TEXT.matches(it) }.orEmpty()
        if (title.isEmpty()) title = clean(link.attr("title"))
        if (title.isEmpty()) title = clean(img?.attr("alt"))
        // alt du type "Titre nomdusite"
        host(base)?.substringBefore('.')?.takeIf { it.length >= 3 }?.let { site ->
            title = title.replace(Regex("""(?i)\s*[-|·]?\s*""" + Regex.escape(site) + """\s*$"""), "").trim()
        }
        if (title.isEmpty()) title = clean(link.text())
        if (title.isEmpty()) return null

        val badges = linkedSetOf<String>()
        root.select(Q(FLAG_SEL)).forEach { im -> if (im !== img) langFromImg(im)?.let { badges += it } }
        root.select(Q("span, div, i, b, em, small")).forEach { e ->
            if (e.children().isEmpty()) {
                val t = clean(e.text())
                if (t.length <= 12 && BADGE_TEXT.matches(t)) badges += t.replace("FRENCH", "VF").replace("French", "VF")
            }
        }
        val lowerAll = root.text().lowercase()
        if (lowerAll.contains("vostfr")) badges += "VOSTFR"
        if (Regex("\\bfrench\\b|\\bvf\\b").containsMatchIn(lowerAll)) badges += "VF"

        // sous-titre : lignes secondaires (titre original, "Saison 2 French", "Episode 06")
        val subs = root.select(Q("span, div, p, small, a")).mapNotNull { e ->
            if (e.children().any { it.tagName() != "br" }) return@mapNotNull null
            clean(e.text()).takeIf {
                it.isNotEmpty() && !title.contains(it, true) && !it.contains(title, true) && it.length <= 60 && !BADGE_TEXT.matches(it)
            }
        }.distinct().take(2)

        return MediaItem(url, title, poster, badges.toList().take(4), subs.joinToString(" · ").ifEmpty { null })
    }

    private fun collectCards(doc: Document, base: String): List<Card> {
        val seen = HashSet<Element>()
        val out = ArrayList<Card>()

        // 1) Cartes avec image
        val imgs = doc.select(Q("img, [style*=background-image]"))
        for (img in imgs) {
            if (isChrome(img)) continue
            if (img.tagName() == "img") {
                val alt = (img.attr("alt") + img.attr("src")).lowercase()
                if (alt.contains("logo") || alt.contains("avatar") || alt.contains("icon")) continue
                if (langFromImg(img) != null && img.attr("width").toIntOrNull()?.let { it < 60 } != false &&
                    imageOf(img)?.let { Regex(if (img.hasAttr("width")) "flag|drapeau|/lang|vf\\.|vostfr\\." else "flag|drapeau|/lang|/(vf|vostfr)\\.").containsMatchIn(it.lowercase()) } == true
                ) continue // drapeau, pas une affiche (« /images/…-vostfr.jpg » sans taille = affiche d'un animé)
            }
            var root: Element? = img
            var link: Element? = img.closest(Q("a[href]"))
            var depth = 0
            while (link == null && root != null && depth < 4) {
                root = root.parent()
                link = root?.selectFirst(Q("a[href]"))
                depth++
            }
            if (link == null) continue
            val cardRoot = when {
                // bloc parent du lien s'il ne contient qu'une carte. Les conditions ne font que croître en
                // remontant (plus de liens, d'images, de texte) : seul le parent direct peut convenir.
                // (avant : tous les ancêtres, avec résolution de chaque lien → très lent sur Android)
                depth == 0 -> link.parent()?.takeIf { p ->
                    p.tagName() != "body" && p.select(Q("img")).size <= 3 &&
                        p.select(Q("a[href]")).map { it.attr("href").substringBefore('#') }.distinct().size <= 2 &&
                        clean(p.text()).length < 300
                } ?: link
                else -> root!!
            }
            if (!seen.add(cardRoot)) continue
            buildCard(cardRoot, link, base)?.let { out += Card(cardRoot, it) }
        }

        // 2) Listes texte "Titre - Saison X Ep YY" (derniers épisodes, saisons complètes)
        val roots = out.mapTo(HashSet()) { it.root }
        for (a in doc.select(Q("a[href]"))) {
            if (isChrome(a)) continue
            if (a in roots || a.parents().any { it in roots }) continue
            val t = clean(a.text())
            if (t.length !in 4..160 || !EP_TEXT.containsMatchIn(t)) continue
            val root = a.parent()?.takeIf { it.select(Q("a[href]")).size == 1 && it.tagName() != "body" } ?: a
            if (!seen.add(root)) continue
            val url = a.abs("href").substringBefore('#')
            if (!isInternal(url, base) || NON_CONTENT_HREF.containsMatchIn(url)) continue
            val badges = root.select(Q(FLAG_SEL)).mapNotNull { langFromImg(it) }.distinct()
            out += Card(root, MediaItem(url, t, null, badges))
        }
        return out
    }

    // ------------------------------------------------------------------ sections

    private var cardRoots: Set<Element> = emptySet()

    private fun isCardish(el: Element): Boolean =
        el in cardRoots || el.parents().any { it in cardRoots } || el.select(Q("*")).any { it in cardRoots }

    private fun headingFor(container: Element, stopAt: Element?): Pair<String, String?>? {
        var cur: Element? = container
        var hops = 0
        while (cur != null && cur !== stopAt && hops < 4) {
            // titre à l'intérieur du conteneur, avant les cartes
            cur.children().firstOrNull()?.let { first ->
                headingText(first)?.let { return it to moreLink(first) }
            }
            // titre dans les frères précédents
            var sib = cur.previousElementSibling()
            var n = 0
            while (sib != null && n < 3) {
                headingText(sib)?.let { return it to moreLink(sib!!) }
                sib = sib.previousElementSibling(); n++
            }
            cur = cur.parent(); hops++
        }
        return null
    }

    private fun headingText(el: Element): String? {
        if (isCardish(el)) return null
        val h = if (el.tagName().matches(Regex("h[1-5]"))) el
        else el.selectFirst(Q("h1, h2, h3, h4, h5, [class*=title], [class*=head], [class*=titre]"))
            ?: return null
        if (el.select(Q("img")).isNotEmpty() || h.select(Q("img")).isNotEmpty()) return null
        val t = clean(h.ownText().ifBlank { h.text() })
            .replace(Regex("(?i)voir la suite.*|voir tout.*|tout voir.*"), "").trim().trimEnd(':').trim()
        return t.takeIf { it.length in 3..80 }
    }

    private fun moreLink(el: Element): String? =
        el.select(Q("a[href]")).firstOrNull {
            Regex("(?i)voir la suite|voir tout|tout voir|voir plus|plus|»|more").containsMatchIn(clean(it.text()))
        }?.abs("href")
            // titre lui-même cliquable (<span class="title-b"><a href="/serie-en-streaming/">…</a></span>)
            ?: el.select(Q("a[href]")).singleOrNull()?.abs("href")?.takeIf { it.isNotEmpty() && !it.endsWith(".html") }

    fun parseHome(html: String, url: String): HomeData {
        val doc = parse(html, url)
        val sections = sectionsOf(doc, url)
        return homeMenus(doc, url, sections)
    }

    /** Mots trop courants : présents dans presque toutes les suggestions, ils ne disent rien du film cherché. */
    private val STOP_WORDS = setOf("le", "la", "les", "un", "une", "des", "du", "de", "et", "en", "au", "aux", "the", "of", "and", "to", "in")

    /**
     * Résultats donnés par le site lui-même (moteur DLE), sans les suggestions ni la colonne de côté.
     * null = page non reconnue → on devine d'après les titres.
     */
    private fun siteResults(doc: Document, url: String): List<MediaItem>? {
        val info = clean(doc.select(Q(".berrors")).text())
        val form = doc.selectFirst(Q("form#fullsearch"))
        val zone = if (form != null) form.parent() else doc.getElementById("dle-content")
        val found = if (zone == null) emptyList() else collectCards(doc, url)
            .filter { c -> c.root.parents().let { p -> zone in p && (form == null || form !in p) } }
            .map { it.item }.distinctBy { it.url }
        return when {
            Regex("(?i)trouv[ée]\\s+\\d+").containsMatchIn(info) -> found.ifEmpty { null }
            Regex("(?i)aucun r[ée]sultat|recherche est suspendue").containsMatchIn(info) -> emptyList()
            else -> null
        }
    }

    /** Résultats de recherche : ceux annoncés par le site, sinon la section qui correspond le mieux (pas le carrousel). */
    fun parseSearch(html: String, url: String, query: String): PageData {
        val doc = parse(html, url)
        fun norm(x: String) = java.text.Normalizer.normalize(x.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "").replace(Regex("[^a-z0-9 ]"), " ")
        val words = norm(query).split(" ").filter { it.length >= 2 }
        val tokens = words.filter { it !in STOP_WORDS }.ifEmpty { words }
        /** Nombre de mots de la recherche présents dans le titre. */
        fun hits(item: MediaItem): Int = norm(item.title + " " + (item.subtitle ?: "")).let { t -> tokens.count { t.contains(it) } }
        val title = clean(doc.selectFirst(Q("h1"))?.text()).ifEmpty { null }
        siteResults(doc, url)?.let { r -> return PageData(title, r, null) }   // ordre du site (« the godfather » → Le Parrain d'abord)

        val sections = sectionsOf(doc, url, minItems = 1)
        val isResults = Regex("(?i)recherche|r[ée]sultat")
        val best = sections.maxByOrNull { s ->
            (s.items.maxOfOrNull(::hits) ?: 0) * 100_000 + s.items.count { hits(it) > 0 } * 1000 + (if (isResults.containsMatchIn(s.title)) 500 else 0)
        }
        val items = if (best != null && (best.items.any { hits(it) > 0 } || isResults.containsMatchIn(best.title)))
            best.items.sortedByDescending(::hits) else emptyList()
        return PageData(title, items, null)
    }

    private fun sectionsOf(doc: Document, url: String, minItems: Int = 3): List<Section> {
        val cards = collectCards(doc, url)
        cardRoots = cards.map { it.root }.toHashSet()

        // regroupement par conteneur (parent de la racine de carte)
        val groups = LinkedHashMap<Element, MutableList<Card>>()
        for (c in cards) {
            val container = c.root.parent() ?: continue
            groups.getOrPut(container) { mutableListOf() } += c
        }
        // fusion des petits groupes (cartes enveloppées dans des <li>/<div> individuels)
        val merged = LinkedHashMap<Element, MutableList<Card>>()
        for ((cont, list) in groups) {
            val key = if (list.size == 1) (cont.parent() ?: cont) else cont
            merged.getOrPut(key) { mutableListOf() } += list
        }

        val sections = ArrayList<Section>()
        val others = ArrayList<MediaItem>()
        for ((cont, list) in merged) {
            val items = list.map { it.item }.distinctBy { it.url }
            if (items.size < minItems) { others += items; continue }
            val (rawTitle, more) = headingFor(cont, doc.body()) ?: ("À la une" to null)
            val site = host(url)?.substringBefore('.').orEmpty()
            var title = rawTitle.replace(Regex("[✦★☆•|]+"), " ")
                .let { if (site.length >= 3) it.replace(Regex("(?i)^" + Regex.escape(site) + "\\s*[-:]?\\s*"), "") else it }
                .replace(Regex("\\s+"), " ").trim()
            if (Regex("(?i)recherche dans le site").containsMatchIn(title)) title = "Suggestions"
            if (title.length < 3) title = "À la une"
            val existing = sections.indexOfFirst { it.title == title }
            if (existing >= 0) {
                val s = sections[existing]
                sections[existing] = s.copy(items = (s.items + items).distinctBy { it.url })
            } else sections += Section(title, items, more)
        }
        if (others.size >= minItems) sections += Section("Autres", others.distinctBy { it.url })
        return sections
    }

    private fun homeMenus(doc: Document, url: String, sections: List<Section>): HomeData {

        // menus
        val links = doc.select(Q("a[href]")).mapNotNull { a ->
            val t = clean(a.text()); val u = a.abs("href")
            if (t.length in 2..40 && isInternal(u, url)) NavLink(t, u) else null
        }
        fun find(rx: Regex, hrefRx: Regex) =
            links.firstOrNull { rx.matches(it.title.trim()) } ?: links.firstOrNull { hrefRx.containsMatchIn(it.url) && it.title.length < 20 }

        val films = find(Regex("(?i)^(les\\s+)?films?(\\s+streaming)?$"), Regex("(?i)/films?/?$|/films?/[^/]*$"))
        val series = find(Regex("(?i)^(les\\s+)?s[ée]ries?(\\s*-?\\s*tv)?(\\s+streaming)?$"), Regex("(?i)/s[ée]ries?/?$"))
        val animes = find(Regex("(?i)^(les\\s+)?(animes?|mangas?)(\\s+streaming)?$"), Regex("(?i)/animes?/?$|/mangas?/?$"))

        val genreBlock = doc.select(Q("*")).firstOrNull { el ->
            Regex("""(?i)par genre|^\s*genres?\s*$""").containsMatchIn(el.ownText()) && el.ownText().length < 40
        }
        val genreLinks = LinkedHashMap<String, NavLink>()
        links.filter { Regex("(?i)/genres?/|/categor|xfsearch/genre").containsMatchIn(it.url) }
            .forEach { genreLinks.putIfAbsent(it.url, it) }
        genreBlock?.let { gb ->
            val container = gb.parent()?.takeIf { it.select(Q("a[href]")).size in 4..80 } ?: gb.parent()?.parent()
            container?.select(Q("a[href]"))?.forEach { a ->
                val t = clean(a.text()); val u = a.abs("href")
                if (t.length in 3..30 && isInternal(u, url)) genreLinks.putIfAbsent(u, NavLink(t, u))
            }
        }
        val mainUrls = setOfNotNull(films?.url, series?.url, animes?.url)
        val genres = genreLinks.values.filter { it.url !in mainUrls && !EP_TEXT.containsMatchIn(it.title) }.take(60)

        val extras = links.filter {
            Regex("(?i)saisons? compl[èe]tes?|derniers? [ée]pisodes?|calendrier|top|nouveaut").containsMatchIn(it.title)
        }.distinctBy { it.url }.take(8)

        return HomeData(sections, films, series, animes, genres, extras)
    }

    // ------------------------------------------------------------------ page catégorie / recherche

    /**
     * Page catégorie / genre : uniquement la liste principale. Le carrousel et les « Suggestions »
     * présents sur toutes les pages (mêmes titres que l'accueil) sont écartés.
     */
    fun parsePage(html: String, url: String, globalTitles: Set<String> = emptySet()): PageData {
        val doc = parse(html, url)
        val sections = sectionsOf(doc, url, minItems = 1)
        val main = sections
            .filterNot { it.title in globalTitles || it.title == "Suggestions" }
            .maxByOrNull { it.items.size + (if (Regex("(?i)^voir |streaming").containsMatchIn(it.title)) 1000 else 0) }
        val items = (main?.items ?: collectCards(doc, url).map { it.item }).distinctBy { it.url }
        val title = clean(doc.selectFirst(Q("h1"))?.text()).ifEmpty { null }
        return PageData(title, items, nextPage(doc, url))
    }

    private fun nextPage(doc: Document, url: String): String? {
        doc.selectFirst(Q("a[rel=next], link[rel=next]"))?.abs("href")?.takeIf { it.isNotEmpty() }?.let { return it }
        val pag = doc.select(Q("[class*=navigation] a, [class*=pagination] a, [class*=pages] a, [class*=pagi] a, [class*=nav] a"))
        pag.firstOrNull { Regex("(?i)^(suivant|next|»|›|>)\\s*$|suivant|next").containsMatchIn(clean(it.text())) }
            ?.abs("href")?.takeIf { it.isNotEmpty() }?.let { return it }
        val cur = Regex("/page/(\\d+)").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        pag.firstOrNull { clean(it.text()) == (cur + 1).toString() }?.abs("href")?.let { return it }
        return null
    }

    fun guessNextPage(url: String): String {
        val m = Regex("/page/(\\d+)/?").find(url)
        return if (m != null) url.replaceRange(m.range, "/page/${m.groupValues[1].toInt() + 1}/")
        else url.substringBefore('?').trimEnd('/') + "/page/2/"
    }

    // ------------------------------------------------------------------ fiche

    private fun urlFrom(el: Element): String? {
        for (a in URL_ATTRS) {
            if (!el.hasAttr(a)) continue
            val raw = el.attr(a).trim()
            if (raw.isEmpty() || raw.startsWith("#") || raw.startsWith("javascript")) continue
            if (a == "value" && !raw.contains("//")) continue
            val abs = el.abs(a).ifEmpty { if (raw.startsWith("//")) "https:$raw" else raw }
            if (abs.startsWith("http")) return abs
        }
        val onclick = el.attr("onclick")
        if (onclick.isNotEmpty()) URL_IN_TEXT.find(onclick)?.value?.let { return if (it.startsWith("//")) "https:$it" else it }
        return null
    }

    private fun targetOf(el: Element, doc: Document): Element? {
        val ignore = setOf("nofollow", "noopener", "noreferrer", "external", "bookmark")
        val ref = listOf("data-rel", "rel", "data-target", "data-tab", "aria-controls", "href")
            .map { el.attr(it).trim() }
            .firstOrNull { it.isNotEmpty() && it !in ignore && (it.startsWith("#") || !it.contains("/")) && !it.contains(" ") }
            ?: return null
        val id = ref.removePrefix("#")
        if (id.isEmpty() || !Regex("^[A-Za-z_][\\w-]*$").matches(id)) return null
        val bad = el.parents().toHashSet().apply { add(el) }
        return doc.getElementById(id)?.takeIf { it !in bad }
            ?: doc.select(Q("[data-id=\"$id\"], [name=\"$id\"], .$id")).firstOrNull { it !in bad }
    }

    private fun labelOf(el: Element): String =
        clean(el.ownText()).ifEmpty { if (el.children().size <= 2) clean(el.text()) else "" }

    private fun <T : Element> innermost(list: List<T>): List<T> {
        val set = list.toHashSet()
        return list.filter { el -> el.select(Q("*")).none { d -> d !== el && d in set } }
    }

    /** Cible cliquable dans la vraie page (lecteurs chiffrés, ex. data-v + playSafe()). */
    private fun clickTarget(el: Element, doc: Document): ClickTarget {
        val text = clean(el.text())
        // textes des éléments de même balise calculés une seule fois par page (avant : à chaque lecteur / épisode)
        val all = synchronized(tagTexts) {
            tagTexts.getOrPut(doc) { HashMap() }.getOrPut(el.tagName()) { doc.getElementsByTag(el.tagName()).map { it to clean(it.text()) } }
        }
        var index = 0
        for ((e, t) in all) {
            if (e === el) break
            if (t == text) index++
        }
        if (all.none { it.first === el }) index = 0
        return ClickTarget(runCatching { el.cssSelector() }.getOrDefault(""), el.tagName(), text, index)
    }
    private val tagTexts = java.util.WeakHashMap<Document, HashMap<String, List<Pair<Element, String>>>>()

    /** Nom d'hébergeur encodé (ex. data-n="Vm9l" → "Voe"). */
    private fun hostLabel(el: Element): String? {
        val raw = el.attr("data-n").ifEmpty { el.selectFirst(Q("[data-n]"))?.attr("data-n").orEmpty() }
            .ifEmpty { el.parent()?.attr("data-n").orEmpty() }
        if (raw.isEmpty()) return null
        return runCatching { String(java.util.Base64.getDecoder().decode(raw)) }.getOrNull()
            ?.takeIf { it.length in 2..30 && it.all { c -> c.isLetterOrDigit() || c in " ._-" } }
    }

    private fun externalUrlNear(el: Element, doc: Document, pageUrl: String): String? {
        val u = urlFrom(el)
            ?: el.select(Q("*")).firstNotNullOfOrNull { urlFrom(it) }
            ?: el.parent()?.let { p -> if (p.select(Q("a,button,li,span")).size <= 3) urlFrom(p) else null }
            ?: targetOf(el, doc)?.let { t -> t.selectFirst(Q("iframe"))?.let { urlFrom(it) } ?: urlFrom(t) }
        return u?.takeIf { !isInternal(it, pageUrl) || it.contains("/embed") || it.contains("/e/") }
    }

    private fun playersIn(container: Element, doc: Document, pageUrl: String, exclude: Set<Element> = emptySet()): List<Player> {
        val raw = ArrayList<Player>()
        val labelled = innermost(container.select(Q("a, button, li, span, div, option")).filter { PLAYER_TEXT.matches(labelOf(it)) })
            .filter { el -> el.parents().none { it in exclude } }
        for (el in labelled) {
            val host = hostLabel(el)
            raw += Player(labelOf(el), externalUrlNear(el, doc, pageUrl), clickTarget(el, doc), host)
        }
        container.select(Q("iframe")).forEach { f ->
            if (f.parents().any { it in exclude }) return@forEach
            val src = urlFrom(f) ?: return@forEach
            if (com.tvstream.app.adblock.AdBlocker.isBlockedHost(host(src)) || src.contains("facebook") || src.contains("youtube.com/embed")) return@forEach
            raw += Player("Lecteur", src, null, host(src))
        }
        val dedup = raw.distinctBy { it.url ?: it.click?.selector }
        val namesUnique = dedup.map { it.name }.toSet().size == dedup.size
        return dedup.mapIndexed { i, p ->
            val base = if (namesUnique && Regex("(?i)^(lecteur|player|serveur|server)\\s*\\d+$").matches(p.name)) p.name else "Lecteur ${i + 1}"
            p.copy(name = if (p.host != null) "$base · ${p.host}" else base)
        }
    }

    fun parseDetail(html: String, url: String): Detail {
        val doc = parse(html, url)
        val title = clean(doc.selectFirst(Q("h1"))?.text()).ifEmpty {
            clean(doc.selectFirst(Q("meta[property=og:title]"))?.attr("content")).substringBefore(" - ")
        }.ifEmpty { "Sans titre" }

        val poster = doc.select(Q("#posterimg, [itemprop=thumbnailUrl], .mov-img img, [class*=poster] img, [class*=cover] img, [class*=affiche] img, [class*=fposter] img, [class*=thumb] img, [itemprop=image]"))
            .firstNotNullOfOrNull { imageOf(it) }
            ?: doc.selectFirst(Q("meta[property=og:image]"))?.abs("content")?.ifEmpty { null }

        // synopsis
        val synopsis = listOf(
            "[itemprop=description]", "[class*=synop], [class*=syn-text]",
            "[class*=full-text], [class*=fdesc], [class*=story], [class*=resume]", "[class*=desc]",
        ).asSequence()
            .flatMap { sel -> doc.select(Q(sel)).asSequence() }
            .filter { it.tagName() != "meta" && it.select(Q("li, [class*=label]")).isEmpty() }
            .map { clean(it.text()).replace(Regex("(?i)^synopsis\\s*:?\\s*"), "").replace(Regex("(?i)lire la suite.*$"), "").trim() }
            .firstOrNull { it.length > 60 }
            ?: clean(doc.selectFirst(Q("meta[name=description], meta[property=og:description]"))?.attr("content")).ifEmpty { null }

        // infos "Label : valeur"
        val info = LinkedHashMap<String, String>()
        doc.select(Q("li, p, div, tr, span")).forEach { el ->
            val t = clean(el.text())
            if (t.length > 220) return@forEach
            val m = INFO_LABEL.matchEntire(t) ?: return@forEach
            // garder l'élément le plus interne
            if (el.children().any { c -> INFO_LABEL.matchEntire(clean(c.text()))?.groupValues?.get(2)?.isNotBlank() == true }) return@forEach
            val label = m.groupValues[1].lowercase().replaceFirstChar { it.uppercase() }
            val value = m.groupValues[2].trim().trimStart(':').trim()
            if (value.isNotEmpty() && label !in info) info[label] = value
        }
        // qualité (« HDLight », « 1080p »…) et version (« TrueFrench », « VOSTFR »…) de la fiche
        val quality = info.entries.firstOrNull { it.key.lowercase().startsWith("qualit") }?.value?.take(30)
        val version = info.entries.firstOrNull { it.key.lowercase().let { k -> k.startsWith("version") || k.startsWith("langue") } }?.value?.take(30)
        val badges = linkedSetOf<String>()
        doc.select(Q("[class*=badge], [class*=label], [class*=qual], [class*=lang], [class*=tag]")).forEach { e ->
            val t = clean(e.text())
            if (t.length in 2..20 && !t.contains(":")) {
                if (Regex("(?i)vostfr|vf|french|hd|4k|multi").containsMatchIn(t)) badges += t
            }
        }
        val headText = doc.body().text().take(4000)
        val year = info.entries.firstOrNull { it.key.lowercase().startsWith("ann") || it.key.lowercase().contains("sortie") }
            ?.value?.let { Regex("(19|20)\\d{2}").find(it)?.value }
            ?: Regex("\\b(19[5-9]\\d|20[0-4]\\d)\\b").find(title)?.value
            ?: Regex("\\b(19[5-9]\\d|20[0-4]\\d)\\b").find(headText)?.value
        val duration = info.entries.firstOrNull { it.key.lowercase().startsWith("dur") }?.value
            ?: Regex("(?i)\\b(\\d{1,3}\\s*(mn|min|minutes)|\\dh\\s?\\d{0,2}(min)?)\\b").find(headText)?.value
        val genres = (info.entries.firstOrNull { it.key.lowercase().startsWith("genre") }?.value
            ?.split(Regex("\\s*[/,|]\\s*"))
            ?: doc.select(Q("[itemprop=genre] a")).map { clean(it.text()) }.ifEmpty { null }
            ?: doc.select(Q("a[href]")).filter { Regex("(?i)/genres?/|/categor|xfsearch/genre").containsMatchIn(it.attr("href")) && !isChrome(it) }
                .map { clean(it.text()) })
            .filter { it.length in 2..30 }.distinct().take(6)

        // ---- lecteurs
        // conteneurs cibles des épisodes (rel="ep1vs" → <div class="ep1vs">) : leurs lecteurs appartiennent aux épisodes
        val episodeTargets = doc.select(Q("[data-rel], [rel], [data-target], [aria-controls], a[href^=#]"))
            .filter { EPISODE_ITEM.matches(clean(it.text())) }
            .mapNotNull { targetOf(it, doc) }.toHashSet()
        val players = ArrayList(playersIn(doc.body(), doc, url, episodeTargets))
        doc.select(Q("script")).forEach { s ->
            EMBED_IN_SCRIPT.findAll(s.data()).take(10).forEach { m ->
                players += Player("Lecteur ${players.size + 1}", m.value.trimEnd(';', ',', ')'), null, host(m.value))
            }
        }
        val dedupPlayers = players.distinctBy { it.url ?: it.click?.selector }

        // ---- langues & épisodes
        val epEls = doc.select(Q("a, li, span, div, button, option")).filter { el ->
            val t = clean(el.ownText()).ifEmpty { if (el.children().size <= 1) clean(el.text()) else "" }
            t.length <= 40 && EPISODE_ITEM.matches(t)
        }.let { all ->
            val set = all.toHashSet()
            // garder l'élément le plus interne (ex. <a> plutôt que <li> parent)
            all.filter { el -> el.select(Q("*")).none { d -> d !== el && d in set } }
        }

        val groups = LinkedHashMap<String, MutableList<Episode>>()
        for (el in epEls) {
            val t = clean(el.ownText()).ifEmpty { clean(el.text()) }
            val num = EPISODE_ITEM.matchEntire(t)?.groupValues?.get(1)?.toIntOrNull()
            val lang = langOf(el) ?: "Épisodes"
            var eps = playersIn(el, doc, url)
            if (eps.isEmpty()) urlFrom(el)?.takeIf { !isInternal(it, url) }?.let { eps = listOf(Player("Lecteur 1", it, null, host(it))) }
            if (eps.isEmpty()) targetOf(el, doc)?.let { eps = playersIn(it, doc, url) }
            val pageUrl = el.abs("href").takeIf { it.isNotEmpty() && isInternal(it, url) && it.substringBefore('#') != url.substringBefore('#') }
            val list = groups.getOrPut(lang) { mutableListOf() }
            if (list.none { it.name == t }) list += Episode(t, num, eps, pageUrl, clickTarget(el, doc))
        }
        val langs = groups.map { (k, v) -> LangGroup(k, v) }
            .sortedBy { if (it.lang == "VOSTFR") 0 else if (it.lang == "VF") 1 else 2 }

        // ---- saisons
        val seasons = doc.select(Q("a[href]")).mapNotNull { a ->
            val t = clean(a.text())
            if (SEASON_TEXT.containsMatchIn(t) && t.length < 60 && isInternal(a.abs("href"), url) && !isChrome(a)) NavLink(t, a.abs("href")) else null
        }.distinctBy { it.url }.filter { it.url.substringBefore('#') != url.substringBefore('#') }.take(30)

        // ---- Format « french-anime » : <div class="eps">1!url1,url2 2!url1,url2…</div> (liens directs)
        val epsBlock = parseEpsBlock(doc, url)
        if (epsBlock != null) {
            val (lang, eps) = epsBlock
            val isFilm = eps.size == 1 && Regex("(?i)/films?[-/]").containsMatchIn(url)
            return Detail(
                url = url, title = title, poster = poster, badges = (listOf(lang) + badges).distinct().take(4), year = year,
                duration = duration, genres = genres, synopsis = synopsis,
                info = info.entries.filterNot { it.key.lowercase().startsWith("genre") }.map { it.key to it.value }.take(6),
                players = if (isFilm) eps.first().players else emptyList(),
                langs = if (isFilm) emptyList() else listOf(LangGroup(lang, eps)),
                seasons = seasons, quality = quality, version = version,
            )
        }

        return Detail(
            url = url, title = title, poster = poster, badges = badges.toList().take(4), year = year,
            duration = duration, genres = genres, synopsis = synopsis,
            info = info.entries.filterNot { it.key.lowercase().startsWith("genre") }.map { it.key to it.value }.take(6),
            players = dedupPlayers, langs = langs, seasons = seasons, quality = quality, version = version,
        )
    }

    private val HOST_NAMES = mapOf(
        "vidmoly" to "Vidmoly", "loritrainingstate" to "Voe", "voe" to "Voe", "vidara" to "Vidara", "vabiou" to "Vidara",
        "lplaygo" to "Lplaygo", "playmogo" to "Playmogo", "uqload" to "Uqload", "mixdrop" to "Mixdrop", "filelions" to "Filelions",
        "streamtape" to "Streamtape", "sibnet" to "Sibnet", "sendvid" to "Sendvid", "doodstream" to "Dood",
    )

    fun hostName(u: String): String {
        val h = host(u)?.split('.')?.dropLast(1)?.lastOrNull() ?: return "Lecteur"
        return HOST_NAMES.entries.firstOrNull { h.contains(it.key) }?.value ?: h.replaceFirstChar { it.uppercase() }
    }

    /** Bloc d'épisodes en clair (french-anime). Retourne (langue, épisodes) ou null. */
    private fun parseEpsBlock(doc: Document, url: String): Pair<String, List<Episode>>? {
        val raw = doc.select(Q("div.eps")).joinToString(" ") { it.wholeText() }.trim()
        if (!Regex("""\d+!https?://""").containsMatchIn(raw)) return null
        val eps = Regex("""(\d+)!(\S+)""").findAll(raw).mapNotNull { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val links = m.groupValues[2].split(',').map { it.trim() }.filter { it.startsWith("http") }
            if (links.isEmpty()) return@mapNotNull null
            val players = links.mapIndexed { i, l -> Player("Lecteur ${i + 1} · ${hostName(l)}", l, null, null) }
            Episode("Episode $n", n, players, null, null)
        }.distinctBy { it.number }.sortedBy { it.number }.toList()
        if (eps.isEmpty()) return null
        val html = doc.outerHtml()
        // champ « Version : FRENCH / VOSTFR » de la fiche (le plus fiable : les pages /exclue/ ne le disent pas dans l'adresse)
        val version = doc.select(Q("li")).firstOrNull { li ->
            li.children().firstOrNull()?.text()?.trim()?.lowercase()?.startsWith("version") == true
        }?.children()?.getOrNull(1)?.text()?.trim()?.uppercase()
        val lang = when {
            version != null && (version.startsWith("FRENCH") || version == "VF" || version.startsWith("VFF") || version.startsWith("TRUEFRENCH")) -> "VF"
            version != null && version.startsWith("VOST") -> "VOSTFR"
            Regex("(?i)/animes?-vf/").containsMatchIn(url) -> "VF"
            Regex("(?i)/animes?-vostfr/").containsMatchIn(url) -> "VOSTFR"
            Regex("""(?i)Animes VF\b""").containsMatchIn(html) && !Regex("(?i)Animes VOSTFR").containsMatchIn(html) -> "VF"
            Regex("""(?i)\bVF\b""").containsMatchIn(doc.title()) && !Regex("(?i)VOSTFR").containsMatchIn(doc.title()) -> "VF"
            else -> "VOSTFR"
        }
        return lang to eps
    }

    private fun langOf(el: Element): String? {
        var cur: Element? = el
        var depth = 0
        while (cur != null && depth < 7) {
            val idc = (cur.id() + " " + cur.className() + " " + cur.attr("data-lang")).lowercase()
            if (Regex("vostfr|vost\\b|\\bvo\\b").containsMatchIn(idc)) return "VOSTFR"
            if (Regex("(^|[\\s_-])vf($|[\\s_-]|\\d)|french").containsMatchIn(idc)) return "VF"
            // titre précédent dans le même conteneur
            var sib = cur.previousElementSibling()
            var n = 0
            while (sib != null && n < 40) {
                val st = clean(sib.ownText().ifBlank { if (sib.children().size <= 2) sib.text() else "" }).uppercase()
                if (st == "VOSTFR" || st == "VOST") return "VOSTFR"
                if (st == "VF" || st == "FRENCH") return "VF"
                sib = sib.previousElementSibling(); n++
            }
            cur = cur.parent(); depth++
        }
        return null
    }
}
