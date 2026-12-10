package com.tvstream.app.data

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Tests sur de vraies pages enregistrées localement (dossier = variable d'env TVSTREAM_FIXTURES). Ignoré sinon. */
class RealPagesTest {
    private val dir = System.getenv("TVSTREAM_FIXTURES")?.let { File(it) }
    private val base = System.getenv("TVSTREAM_BASE") ?: "https://example.com/"

    private fun read(name: String): String? = dir?.resolve(name)?.takeIf { it.exists() }?.readText()

    @Test fun home() {
        val html = read("home.html"); assumeTrue(html != null)
        val h = SiteParser.parseHome(html!!, base)
        h.sections.forEach { s -> println("[${s.title}] more=${s.moreUrl} (${s.items.size}) -> " + s.items.take(4).joinToString { "${it.title}${it.badges}{${it.subtitle}} poster=${it.poster?.takeLast(30)}" }) }
        println("films=${h.films} series=${h.series} animes=${h.animes}\ngenres=${h.genres.map { it.title }}\nextras=${h.extraLinks.map { it.title }}")
    }

    @Test fun film() {
        val html = read("film.html"); assumeTrue(html != null)
        val d = SiteParser.parseDetail(html!!, base + "film-en-streaming/x.html")
        println("FILM title=${d.title} poster=${d.poster} year=${d.year} dur=${d.duration} genres=${d.genres} badges=${d.badges}\ninfo=${d.info}\nsyn=${d.synopsis?.take(80)}")
        d.players.forEach { println("  P ${it.name} url=${it.url} click=${it.click}") }
        println("langs=${d.langs.map { it.lang + ":" + it.episodes.size }} seasons=${d.seasons.map { it.title }}")
    }

    @Test fun serie() {
        val html = read("serie.html"); assumeTrue(html != null)
        val d = SiteParser.parseDetail(html!!, base + "serie-en-streaming/x.html")
        println("SERIE title=${d.title} poster=${d.poster} year=${d.year} genres=${d.genres}\ninfo=${d.info}")
        println("main players=${d.players.map { it.name }}")
        d.langs.forEach { g -> println("  ${g.lang}: " + g.episodes.take(3).joinToString { e -> "${e.name}[${e.players.joinToString { it.name + "/" + (it.url ?: it.click?.selector?.takeLast(25)) }}] click=${e.click?.ordinal}" }) }
        println("seasons=${d.seasons.map { it.title }}")
    }

    @Test fun categories() {
        for (f in listOf("cat_series.html", "cat_action.html")) {
            val html = read(f) ?: continue
            val h = SiteParser.parseHome(html, base + "serie-en-streaming/")
            println("== $f")
            h.sections.forEach { s -> println("  [${s.title}] (${s.items.size}) " + s.items.take(3).joinToString { it.title }) }
            val home = read("home.html")?.let { SiteParser.parseHome(it, base).sections.map { s -> s.title }.toSet() } ?: emptySet()
            val p = SiteParser.parsePage(html, base + "serie-en-streaming/", home)
            println("  PAGE ${p.items.size} next=${p.nextPage} first=" + p.items.take(5).joinToString { it.title })
        }
    }

    @Test fun anime() {
        val fa = "https://french-anime.com/"
        read("fa_home.html")?.let { html ->
            val h = SiteParser.parseHome(html, fa)
            println("== FA HOME"); h.sections.forEach { s -> println("  [${s.title}] (${s.items.size}) more=${s.moreUrl} " + s.items.take(3).joinToString { it.title + it.badges }) }
            println("  genres=${h.genres.map { it.title }}")
        }
        read("fa_detail.html")?.let { html ->
            val d = SiteParser.parseDetail(html, fa + "exclue/2131-black-clover.html")
            println("== FA DETAIL ${d.title} poster=${d.poster} langs=${d.langs.map { it.lang + ":" + it.episodes.size }} players=${d.players.size}")
            d.langs.firstOrNull()?.episodes?.take(2)?.forEach { e -> println("  ${e.name}: " + e.players.joinToString { it.name + " " + it.url }) }
        }
        read("fa_vf.html")?.let { html ->
            val d = SiteParser.parseDetail(html, fa + "animes-vf/2111-overgeared.html")
            println("== FA VF ${d.title} langs=${d.langs.map { it.lang + ":" + it.episodes.size }}")
        }
        read("fa_cat.html")?.let { html ->
            val home = read("fa_home.html")?.let { SiteParser.parseHome(it, fa).sections.map { s -> s.title }.toSet() } ?: emptySet()
            val p = SiteParser.parsePage(html, fa + "animes-vf/", home)
            println("== FA CAT ${p.items.size} next=${p.nextPage} " + p.items.take(4).joinToString { it.title })
        }
    }
}
