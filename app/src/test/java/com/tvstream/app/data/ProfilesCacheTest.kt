package com.tvstream.app.data

import org.junit.Assert.*
import org.junit.Test

/** Les listes gardées en mémoire doivent suivre chaque changement. */
class ProfilesCacheTest {
    private val s = HashMap<String, String?>(); private val sets = HashMap<String, Set<String>>()
    private val store = object : Profiles.Store {
        override fun get(key: String) = s[key]
        override fun put(key: String, value: String?) { s[key] = value }
        override fun getSet(key: String) = sets[key].orEmpty()
        override fun putSet(key: String, value: Set<String>) { sets[key] = value }
        override fun onMain(f: () -> Unit) = f()
    }

    @Test fun listesEtVusAJour() {
        Profiles.init(store)
        val a = Profiles.create("A", 0, "VF"); val b = Profiles.create("B", 0, "VF"); Profiles.select(a)
        assertFalse(Profiles.inList("u1")); Profiles.toggleList("u1", "Un", null); assertTrue(Profiles.inList("u1"))
        Profiles.toggleList("u1", "Un", null); assertFalse(Profiles.inList("u1"))

        assertFalse(Profiles.isFilmSeen("https://x/f-1.html")); Profiles.markSeen("https://x/f-1.html", null, null, "Film", null)
        assertTrue(Profiles.isFilmSeen("https://x/f-1.html")); assertFalse(Profiles.isFilmSeen("https://x/f-1"))
        Profiles.markSeen("https://x/s", "VF", "Episode 1")
        assertTrue(Profiles.isSeen("https://x/s", "VOSTFR", "Episode 1")); assertFalse(Profiles.isSeen("https://x/s", "VF", "Episode 11"))
        assertFalse(Profiles.isFilmSeen("https://x/s"))
        Profiles.unmarkFilm("https://x/f-1.html"); assertFalse(Profiles.isFilmSeen("https://x/f-1.html"))

        val m = WatchMeta("p", "P", null, true, "VF", "Episode 1")
        Profiles.saveProgress(m, 100.0, 1000.0); assertEquals(100.0, Profiles.progressFor("p")!!.position, 0.0)
        Profiles.saveProgress(m, 200.0, 1000.0); assertEquals(200.0, Profiles.progressFor("p")!!.position, 0.0)
        Profiles.select(b); assertNull(Profiles.progressFor("p")); assertFalse(Profiles.isSeen("https://x/s", "VF", "Episode 1"))
        Profiles.select(a); Profiles.removeProgress("p"); assertNull(Profiles.progressFor("p"))
    }
}
