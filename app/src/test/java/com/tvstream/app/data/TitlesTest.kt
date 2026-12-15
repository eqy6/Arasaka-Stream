package com.tvstream.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitlesTest {
    private val bases = listOf("https://flemmix.channel/", "https://french-anime.com/")

    @Test fun filmOuSerie() {
        assertEquals(false, Tmdb.tvFromUrl("https://flemmix.channel/film-ancien/4397-larme-fatale.html"))
        assertEquals(true, Tmdb.tvFromUrl("https://flemmix.channel/serie-en-streaming/37272-tulsa-king-saison-4.html"))
        assertNull(Tmdb.tvFromUrl("https://french-anime.com/exclue/12-naruto.html"))
    }

    @Test fun saisonEtAnnee() {
        assertEquals(3, Tmdb.seasonIn("L'Arme fatale", "Saison 3 French", "x"))
        assertEquals(4, Tmdb.seasonIn("Tulsa King", null, "https://a.b/serie/1-tulsa-king-saison-4.html"))
        assertNull(Tmdb.seasonIn("Clayface", null, "https://a.b/film/1-clayface.html"))
        assertEquals("2026", Tmdb.yearIn("L'Odyssée (2026)", "x"))
        assertEquals("1980", Tmdb.yearIn("Le bar du téléphone", "https://a.b/film-ancien/38055-le-bar-du-telephone-1980.html"))
    }

    @Test fun ancienneAdresseDuSite() {
        assertEquals("https://flemmix.channel/film/1-a.html", Profiles.rebaseText("https://flemmix.bio/film/1-a.html", bases))
        assertEquals("""{"u":"https:\/\/flemmix.channel\/a"}""", Profiles.rebaseText("""{"u":"https:\/\/www.flemmix.bio\/a"}""", bases))
        assertEquals("https://flemmix.channel/a||", Profiles.rebaseText("https://flemmix.channel/a||", bases))
        assertEquals("https://vidora.ac/movie/1", Profiles.rebaseText("https://vidora.ac/movie/1", bases))
    }
}
