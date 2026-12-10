package com.tvstream.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** HTML synthétique reproduisant la structure visible sur les captures (DLE). */
class SiteParserTest {
    private val base = "https://site.test/"

    private val home = """
    <html><body>
    <header><a href="/"><img src="/logo.png" alt="logo"></a></header>
    <div class="slider"><div class="slider-title">Film et Série Streaming VF et VOSTFR en HD :</div>
      <div class="items">
        <div class="item"><a href="/films/1-clayface.html"><img data-src="/p/1.jpg" alt="Clayface"></a><div class="title">Clayface</div><span class="orig">Clayface</span></div>
        <div class="item"><a href="/films/2-odyssee.html"><img data-src="/p/2.jpg" alt="L'Odyssée"></a><div class="title">L'Odyssée (2026)</div><span class="orig">The Odyssey</span></div>
        <div class="item"><a href="/films/3-sf.html"><img data-src="/p/3.jpg" alt="Street Fighter"></a><div class="title">Street Fighter</div><span class="orig">Street Fighter</span></div>
      </div>
    </div>
    <div class="last-block">
      <div class="col"><h3>Derniers Episodes Séries-TV ajoutés</h3>
        <ul>
          <li><a href="/series/10-f1-saison-1.html">Formule 1 – Grand Prix - Saison 1 Ep 05</a><img src="/img/flag-vf.png"></li>
          <li><a href="/series/11-river.html">River of No Return - Saison 1 Ep 04</a><img src="/img/flag-vostfr.png"></li>
          <li><a href="/series/12-fightland.html">Fightland - Saison 1 Ep 05</a><img src="/img/flag-vf.png"></li>
        </ul>
      </div>
      <div class="col"><h3>Séries-TV Saison complète</h3>
        <ul>
          <li><a href="/series/20-kim.html">Romantic Doctor - Saison 1 Ep 21 Final</a><img src="/img/flag-vostfr.png"></li>
          <li><a href="/series/21-devil.html">The Devil's Hour - Saison 2 Ep 05 Final</a><img src="/img/flag-vf.png"></li>
          <li><a href="/series/22-chris.html">Tout le monde déteste Chris - Saison 4 Ep 22 Final</a><img src="/img/flag-vf.png"></li>
        </ul>
      </div>
    </div>
    <div class="block"><div class="block-head"><span class="block-title">TOP Séries 2026</span><a href="/top-series/">Voir la suite...</a></div>
      <div class="short"><a href="/series/30-dexter.html"><img src="/p/30.jpg"></a><span class="ep">06</span><div class="short-title">Dexter : Resurrection</div><div>Saison 2 French</div><a href="/series/30-dexter.html">Episode 06</a></div>
      <div class="short"><a href="/series/31-tulsa.html"><img src="/p/31.jpg"></a><span class="ep">08</span><div class="short-title">Tulsa King – Saison 4</div><div>Saison 4 French</div></div>
      <div class="short"><a href="/series/32-nocturne.html"><img src="/p/32.jpg"></a><span class="ep">07</span><div class="short-title">Nocturne - Saison 1</div><div>Saison 1 French</div></div>
    </div>
    <aside>
      <div class="side"><div class="side-title">Catégories</div><a href="/series/">Series</a><a href="/films/">Films</a><a href="/animes/">Animes</a></div>
      <div class="side"><div class="side-title">Films par genre</div>
        <a href="/films/action/">Action</a><a href="/films/animation/">Animation</a><a href="/films/aventure/">Aventure</a><a href="/films/drame/">Drame</a><a href="/films/western/">Western</a>
      </div>
    </aside>
    </body></html>
    """.trimIndent()

    private val detail = """
    <html><head><meta property="og:image" content="https://site.test/p/30.jpg"></head><body>
    <h1>Dexter : Resurrection – Saison 2</h1>
    <div class="fposter"><img src="/p/30.jpg"></div>
    <div class="badges"><span class="badge">French / VOSTFR</span><span class="badge">HD</span> 2026 · 50 mn · U.S.A.</div>
    <ul class="finfo">
      <li>Titre original : Dexter : Resurrection</li>
      <li>Réalisateur : Clyde Phillips</li>
      <li>Genres : Series / VF / VOSTFR</li>
    </ul>
    <div class="synopsis">Synopsis Dexter Morgan poursuit sa nouvelle vie à New York, mais deux dangereux tueurs en série viennent bouleverser son quotidien.</div>
    <div class="players">
      <a class="lecteur" data-src="https://embed-one.test/e/abc">Lecteur 1</a>
      <a class="lecteur" data-src="https://embed-two.test/embed/def">Lecteur 2</a>
      <a class="lecteur" href="#" onclick="load('https://embed-three.test/v/ghi')">Lecteur 3</a>
    </div>
    <div class="eps-wrap">
      <div class="eps-vostfr"><div class="head">VOSTFR</div>
        <a href="#" data-rel="ep1vo">Episode 1</a><a href="#" data-rel="ep2vo">Episode 2</a>
      </div>
      <div class="eps-vf"><div class="head">VF</div>
        <a href="#" data-rel="ep1vf">Episode 1</a>
      </div>
    </div>
    <div id="ep1vo" style="display:none"><a href="https://embed-one.test/e/vo1">Lecteur 1</a><a href="https://embed-two.test/e/vo1">Lecteur 2</a></div>
    <div id="ep2vo" style="display:none"><a href="https://embed-one.test/e/vo2">Lecteur 1</a></div>
    <div id="ep1vf" style="display:none"><a href="https://embed-one.test/e/vf1">Lecteur 1</a></div>
    <a href="/series/29-dexter-saison-1.html">Saison 1</a>
    </body></html>
    """.trimIndent()

    @Test fun home() {
        val h = SiteParser.parseHome(home, base)
        h.sections.forEach { s -> println("[${s.title}] more=${s.moreUrl} -> " + s.items.joinToString { "${it.title}${it.badges}{${it.subtitle}}" }) }
        println("films=${h.films} series=${h.series} animes=${h.animes} genres=${h.genres.map { it.title }}")
        val titles = h.sections.map { it.title }
        assertTrue(titles.toString(), titles.any { it.startsWith("Derniers Episodes") })
        assertTrue(titles.toString(), titles.any { it.contains("Saison complète") })
        assertTrue(titles.toString(), titles.any { it.startsWith("TOP Séries") })
        val last = h.sections.first { it.title.startsWith("Derniers Episodes") }
        assertEquals(listOf("VF"), last.items.first().badges)
        assertEquals(listOf("VOSTFR"), last.items[1].badges)
        assertTrue(h.films != null && h.series != null && h.animes != null)
        assertTrue(h.genres.map { it.title }.containsAll(listOf("Action", "Western")))
        assertEquals("https://site.test/top-series/", h.sections.first { it.title.startsWith("TOP") }.moreUrl)
    }

    @Test fun detail() {
        val d = SiteParser.parseDetail(detail, "https://site.test/series/30-dexter.html")
        println(d)
        assertEquals("Dexter : Resurrection – Saison 2", d.title)
        assertEquals(3, d.players.size)
        assertEquals("https://embed-three.test/v/ghi", d.players[2].url)
        assertEquals(listOf("VOSTFR", "VF"), d.langs.map { it.lang })
        assertEquals(2, d.langs[0].episodes.size)
        assertEquals(2, d.langs[0].episodes[0].players.size)
        assertEquals("https://embed-one.test/e/vf1", d.langs[1].episodes[0].players[0].url)
        assertEquals("2026", d.year)
        assertTrue(d.synopsis!!.startsWith("Dexter Morgan"))
        assertTrue(d.seasons.any { it.title == "Saison 1" })
    }
}
