package com.tvstream.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** « Films vus » dans Ma liste. */
class SeenFilmsTest {
    private val values = HashMap<String, String>()
    private val sets = HashMap<String, Set<String>>()
    private val film = "https://site.bio/films/18532-le-silence-des-agneaux.html"

    @Before fun setUp() {
        Profiles.init(object : Profiles.Store {
            override fun get(key: String) = values[key]
            override fun put(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
            override fun getSet(key: String) = sets[key].orEmpty()
            override fun putSet(key: String, value: Set<String>) { sets[key] = value }
            override fun onMain(f: () -> Unit) = f()
        })
        Profiles.select(Profiles.create("Test", 0, "VF"))
    }

    @Test fun markedAndFinishedFilmsAreListedNotEpisodes() {
        Profiles.markSeen(film, null, null, "Le Silence des Agneaux", "https://x/a.jpg")
        Profiles.saveProgress(WatchMeta("https://site.bio/films/2-dune.html", "Dune", null, series = false), 9000.0, 9300.0)
        Profiles.saveProgress(WatchMeta("https://site.bio/series/3-dark.html", "Dark", null, series = true, lang = "VF", episode = "Episode 1"), 3000.0, 3100.0)
        assertEquals(setOf("Le Silence des Agneaux", "Dune"), Profiles.seenFilms().map { it.title }.toSet())
        assertEquals("https://x/a.jpg", Profiles.seenFilms().first { it.url == film }.poster)
        Profiles.unmarkFilm(film)
        assertEquals(listOf("Dune"), Profiles.seenFilms().map { it.title })
        assertFalse(Profiles.isFilmSeen(film))
    }

    @Test fun filmsMarkedBeforeThisVersionKeepAReadableTitle() {
        Profiles.markSeen(film, null, null)
        assertEquals("Le silence des agneaux", Profiles.seenFilms().single().title)
    }

    @Test fun siteAddressChangeKeepsSeenFilms() {
        Profiles.markSeen("https://flemmix.old/1-dune.html", null, null, "Dune", null)
        Profiles.rebase(listOf("https://flemmix.new/"))
        val f = Profiles.seenFilms().single()
        assertEquals("https://flemmix.new/1-dune.html", f.url); assertEquals("Dune", f.title)
        assertTrue(Profiles.isFilmSeen(f.url))
    }
}
