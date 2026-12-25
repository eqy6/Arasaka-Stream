package com.tvstream.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pages de recherche des deux sites (structure réelle, réduite). */
class SearchPageTest {
    private val base = "https://flemmix.channel/"
    private fun mov(title: String) = """<div class="mov clearfix"><div class="mov-i img-box"><img src="/checkimg.php?urli=${title.hashCode()}.jpg" alt="$title flemmix"></div>
        <a class="mov-t nowrap" href="/film-ancien/${title.lowercase().replace(Regex("[^a-z0-9]+"), "-")}.html">$title</a></div>"""
    private val suggestions = listOf("Super Mario Galaxy Le Film", "Le Réveil de la Momie", "La Vie scolaire", "Harry Potter : Le retour des héros").joinToString("") { mov(it) }

    private fun film(results: List<String>, info: String) = """<html><body><div class="content"><div class="full-wrap">
        <form id="fullsearch"><h1>Recherche</h1><div class="berrors">$info</div>$suggestions</form>${results.joinToString("") { mov(it) }}</div></div></body></html>"""

    private fun search(html: String, q: String, url: String = base) = SiteParser.parseSearch(html, url, q).items.map { it.title }

    @Test fun oneResultWithCommonWords() {
        val html = film(listOf("Le Silence des Agneaux"), "Résultats de la recherche : Trouvé 1 résultat(s) (Résultats de la recherche 1 - 1) :")
        for (q in listOf("Le Silence des Agneaux", "le silence des agneaux", "LE SILENCE DES AGNEAUX", "silence"))
            assertEquals(listOf("Le Silence des Agneaux"), search(html, q))
    }

    @Test fun originalTitleKeepsSiteResults() {
        val html = film(listOf("Le Parrain", "Le Parrain, 2e partie"), "Résultats de la recherche : Trouvé 2 résultat(s)")
        assertEquals(listOf("Le Parrain", "Le Parrain, 2e partie"), search(html, "the godfather"))
    }

    @Test fun noResultShowsNoSuggestions() {
        assertEquals(emptyList<String>(), search(film(emptyList(), "Malheureusement, la recherche sur le site n'a donné aucun résultat."), "le zzqxw"))
    }

    @Test fun animeSiteIgnoresSidebar() {
        val html = """<html><body><div class="content"><div class="berrors">Resultats de la recherche Trouvé 2 réponses</div><div class="full-wrap"><div id="dle-content">
            ${mov("L'attaque des Titans")}${mov("Shingeki no Kyojin 4")}</div></div></div><aside class="sidebar"><div class="side-b">${mov("One Piece")}${mov("Bleach des titans")}</div></aside></body></html>"""
        assertEquals(listOf("L'attaque des Titans", "Shingeki no Kyojin 4"), search(html, "l attaque des titans"))
    }

    /** Page d'un autre site, sans annonce de résultats : le bon titre l'emporte sur les mots courants. */
    @Test fun unknownPageIgnoresCommonWords() {
        val html = """<html><body><div><h2>Populaires</h2><div>$suggestions</div></div><div><h2>Films</h2><div>${mov("Le Silence des Agneaux")}${mov("Hannibal")}</div></div></body></html>"""
        assertEquals("Le Silence des Agneaux", search(html, "Le Silence des Agneaux").first())
    }

    /** Affiche nommée « …-vostfr.jpg » : ce n'est pas un drapeau, la fiche doit rester. */
    @Test fun posterNamedLikeAFlagIsKept() {
        fun card(n: Int, img: String) = """<div class="mov clearfix"><div class="mov-i"><img src="/images/$img" alt="Jujutsu Kaisen wiflix"></div><a class="mov-t" href="/animes-vf/$n-jjk.html">Jujutsu Kaisen</a></div>"""
        val html = """<html><body><div class="berrors">Trouvé 3 réponses</div><div><div id="dle-content">${card(1, "1600898717_jujutsu-kaisen-vostfr.jpg")}${card(2, "1606169869_jujutsu_kaisen_vf.jpg")}${card(3, "a.jpg")}</div></div></body></html>"""
        assertEquals(3, search(html, "jujutsu kaisen", "https://ww1.french-anime.com/").size)
    }
}