package com.tvstream.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pages d'Anime-Sama (structure réelle, réduite). */
class AnimeSamaTest {
    private val root = "https://anime-sama.tv/catalogue/chainsaw-man/"

    private val work = """<html><body><h1 id="titreOeuvre">Chainsaw Man</h1><p id="titreAlter">Chenso Man, CSM</p>
        <p class="oe-meta">2022<span>·</span>Série TV<span>·</span>MAPPA<span>·</span>Terminé</p><div class="oe-genres"><a>Action</a><a>Horreur</a></div><p id="synopsisText">Denji…</p>
        <script>/*panneauAnime("nom", "url"); -> exemple*/ panneauAnime("Saison 1", "saison1/vostfr"); panneauAnime("Film", "film/vostfr"); panneauScan("Scans", "scan/vf");</script></body></html>"""

    private fun season(eps: String, list: String = "", langs: String = """["vostfr","vf"]""") = """<html><body>
        <script>$eps var epsMeta = {"1":["ansembed.net"],"2":["ansembed.net",1],"3":["voe.sx"],"4":["video.sibnet.ru"]};</script>
        <script>var languesDispo = $langs; var lecteursInfos = {"ansembed.net":{"nom":"Vidmoly","pub":1},"voe.sx":{"nom":"VOE"},"sibnet.ru":{"nom":"Sibnet","mort":true}};</script>
        <script>function lancer(){ resetListe(); finirListe(1); }</script>
        <script>/* resetListe(); creerListe(debut, fin);newSP(special); finirListe(debut de la fin); */ $list</script></body></html>"""

    private val two = """var eps1 = ["lien:1","lien:2"]; var eps2 = ["lien:3",""]; var eps3 = ["lien:4","lien:4"];"""

    @Test fun detailKeepsSeasonsLanguagesAndLivePlayers() {
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val d = AnimeSama.detail("https://anime-sama.tv/catalogue/chainsaw-man/saison1/vf/") { u -> asked += u; u to if (u == root) work else season(two) }
        assertEquals("Chainsaw Man - Saison 1", d.title)
        assertEquals(root + "saison1/vostfr/", d.url)                      // même fiche quelle que soit la langue ouverte
        assertEquals(listOf("Saison 1", "Film"), d.seasons.map { it.title })
        assertEquals(listOf("VOSTFR", "VF"), d.langs.map { it.lang })
        assertEquals("2022", d.year)
        val vf = d.langs[1].episodes
        assertEquals(listOf("Lecteur 1 · Vidmoly", "Lecteur 2 · VOE"), vf[0].players.map { it.name })   // Sibnet hors service : retiré
        assertEquals(ClickTarget("#selectLecteurs", AnimeSama.SELECT, "0", 1), vf[0].players[1].click)
        assertEquals(root + "saison1/vf/", vf[0].pageUrl)
        assertTrue(vf[1].players.isEmpty()); assertNull(vf[1].pageUrl)      // vidéo supprimée partout
        assertFalse(AnimeSama.isSpecial(d))
        assertEquals(setOf(root, root + "saison1/vostfr/", root + "saison1/vf/"), asked.toSet())
    }

    @Test fun workPageOpensFirstSeasonAndFilmIsSpecial() {
        val get = { u: String -> u to if (u == root) work else season(two) }
        assertEquals(root + "saison1/vostfr/", AnimeSama.detail(root, get).url)
        val film = AnimeSama.detail(root + "film/vostfr/", get)
        assertEquals("Chainsaw Man - Film", film.title); assertTrue(AnimeSama.isSpecial(film))
    }

    @Test fun episodeNames() {
        fun names(list: String, n: Int) = AnimeSama.episodeNames(season("", list), n)
        assertEquals(listOf("Episode 1", "Episode 2", "Episode 3"), names("", 3))
        assertEquals(listOf("Episode 1", "Episode 2", "Episode 2.5", "Episode 3"), names("resetListe(); creerListe(1, 2);newSP(2.5); finirListe(3);".replace("newSP(2.5)", "newSP(\"2.5\")"), 4))
        assertEquals(listOf("Le Film", "L'Île", "RED"), names("""resetListe(); newSPF("Le Film"); newSPF('L\'Île'); newSPF("RED"); finirListe(3);""", 3))
        assertEquals(listOf("Episode 1089", "Episode 1090", "Episode 1091"),
            names("function finirListeOP(debut){ } /*resetListe(); newSPF(\"SP\");*/ resetListe(); creerListe(1089, 1090); finirListeOP(1091);", 3))
    }

    @Test fun listKeepsOnlyVideosAndFindsNextPage() {
        fun card(slug: String, name: String, badge: String) = """<div class="as-carte as-carte-oeuvre" data-nom="$name"><a class="as-carte-lien" href="/catalogue/$slug"><div class="as-carte-image"><img src="https://x/$slug.webp"></div>
            <div class="as-carte-badges"><span class="as-badge as-badge-$badge">x</span><span class="as-drapeau"><img alt="VOSTFR" src="f.png"></span><span class="as-drapeau"><img alt="VF" src="g.png"></span></div></a></div>"""
        val html = card("chainsaw-man", "Chainsaw Man", "anime") + card("choujin-x", "Choujin X", "scan") + """<a href="?type%5B0%5D=Anime&amp;page=2">2</a><a href="?type%5B0%5D=Anime&amp;page=12">12</a>"""
        val u = "https://anime-sama.tv/catalogue/?type%5B%5D=Anime"
        val p = AnimeSama.parseList(html, u)
        assertEquals(listOf(MediaItem(root, "Chainsaw Man", "https://x/chainsaw-man.webp", listOf("VF", "VOSTFR"))), p.items)
        assertEquals("$u&page=2", p.nextPage)
        assertNull(AnimeSama.parseList(html, "$u&page=2").nextPage)
        assertEquals("https://anime-sama.tv/catalogue/?page=2", AnimeSama.parseList(html, "https://anime-sama.tv/catalogue/").nextPage)
    }

    @Test fun homeShowsOneCardPerSeason() {
        fun card(path: String, lang: String) = """<div class="as-carte as-carte-anime" data-nom="${path.substringBefore('/')}"><a class="as-carte-lien" href="/catalogue/$path/"></a><span class="as-badge as-badge-anime">Anime</span><span class="as-drapeau"><img alt="$lang"></span></div>"""
        val html = """<div id="containerAjoutsAnimes">${card("a/saison1/vostfr", "VOSTFR")}${card("a/saison1/vf", "VF")}${card("a/saison2/vf", "VF")}${card("b/saison1/vf", "VF")}</div>"""
        val s = AnimeSama.parseHome(html, "https://anime-sama.tv/").sections.single()
        assertEquals(listOf("a", "a", "b"), s.items.map { it.title }); assertEquals(listOf("VF", "VOSTFR"), s.items[0].badges)
    }
    @Test fun siteAddress() {
        assertTrue(AnimeSama.isSite("https://anime-sama.tv/")); assertTrue(AnimeSama.isSite("https://www.anime-sama.to/catalogue/x/"))
        assertFalse(AnimeSama.isSite("https://anime-sama.evil.com/")); assertFalse(AnimeSama.isSite("https://ww1.french-anime.com/"))
    }
}
