package com.tvstream.app.data

import com.tvstream.app.player.JumpWatch
import com.tvstream.app.ui.nextPlayers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Suivi des sorties, copie des profils, intro, lecteur suivant. */
class FollowTest {
    private var values = HashMap<String, String>()
    private var sets = HashMap<String, Set<String>>()
    private val soon = "https://flemmix.old/films-prochainement/7-dune.html"
    private val show = "https://flemmix.old/serie-en-streaming/3-dark-saison-1.html"

    /** Un autre appareil : stockage vide. */
    private fun device() {
        val v = HashMap<String, String>(); val s = HashMap<String, Set<String>>()
        values = v; sets = s
        Profiles.init(object : Profiles.Store {
            override fun get(key: String) = v[key]
            override fun put(key: String, value: String?) { if (value == null) v.remove(key) else v[key] = value }
            override fun getSet(key: String) = s[key].orEmpty()
            override fun putSet(key: String, value: Set<String>) { s[key] = value }
            override fun onMain(f: () -> Unit) = f()
        })
    }

    @Before fun setUp() { device(); Profiles.select(Profiles.create("Test", 0, "VF")) }

    private fun detail(url: String, players: Int = 0, vararg langs: Pair<String, Int>) = Detail(url, "Titre", null, emptyList(), null, null, emptyList(), null, emptyList(),
        List(players) { Player("Lecteur $it", "https://x/$it") }, langs.map { (l, n) -> LangGroup(l, (1..n).map { Episode("Episode $it", it, emptyList(), null) }) }, emptyList())

    private fun check(now: List<MediaItem> = emptyList(), all: Boolean = false, load: (String) -> Detail) = runBlocking { Follow.check(now, all) { load(it) } }

    @Test fun awaitedFilmIsAnnouncedOnceWhenItCanBeWatched() {
        Follow.toggle(soon, "Dune", null)
        Profiles.toggleList(soon, "Dune", null)
        assertTrue(check { detail(it) }.isEmpty())                                      // toujours annoncé
        val out = "https://flemmix.old/film-en-streaming/7-dune.html"
        assertTrue(check { detail(out) }.isEmpty())                                     // déplacé mais sans lecteur
        assertTrue(check(listOf(MediaItem(soon, "Dune", null))) { error("page inutile") }.isEmpty())
        assertEquals(listOf(out), check { detail(out, players = 2) }.map { it.item.url })
        assertTrue(check { detail(out, players = 2) }.isEmpty())
        assertEquals(listOf(out), Profiles.watchList().map { it.url })
        assertEquals("Disponible maintenant", Follow.news().single().note)
        Follow.read(out); assertTrue(Follow.news().isEmpty())
    }

    @Test fun everySoonFilmOnlyWhenAsked() {
        val page = listOf(MediaItem(soon, "Dune", null)); val out = "https://flemmix.old/film-en-streaming/7-dune.html"
        check(page) { detail(it) }
        assertTrue(check { detail(out, 1) }.isEmpty())
        check(page, all = true) { detail(it) }
        assertEquals(1, check(all = true) { detail(out, 1) }.size)
    }

    @Test fun newEpisodeInTheLanguageWatched() {
        Profiles.saveProgress(WatchMeta(show, "Dark", null, series = true, lang = "VF", episode = "Episode 2", episodeIndex = 1), 300.0, 3000.0)
        assertTrue(check { detail(it, 0, "VOSTFR" to 4, "VF" to 2) }.isEmpty())         // première visite : rien
        assertTrue(check { detail(it, 0, "VOSTFR" to 5, "VF" to 2) }.isEmpty())         // autre langue
        assertEquals("Épisode 3 · VF", check { detail(it, 0, "VOSTFR" to 5, "VF" to 3) }.single().item.note)
        assertTrue(check { detail(it, 0, "VF" to 1) }.isEmpty())                        // page incomplète…
        assertTrue(check { detail(it, 0, "VF" to 3) }.isEmpty())                        // …puis normale : pas de fausse alerte
        assertEquals("2 nouveaux épisodes · VF", check { detail(it, 0, "VF" to 5) }.single().item.note)
        Profiles.markSeen(show, "VF", "Episode 6")
        assertTrue(check { detail(it, 0, "VF" to 6) }.isEmpty())                        // déjà regardé
        assertTrue(check { error("site en panne") }.isEmpty())
        assertEquals(1, Follow.news().size)
    }

    @Test fun siteAddressChangeKeepsWhatIsFollowed() {
        Follow.toggle(soon, "Dune", null)
        Profiles.rebase(listOf("https://flemmix.new/"))
        assertTrue(Follow.follows(soon.replace(".old", ".new")))
    }

    @Test fun profilesCopiedToAnotherDevice() {
        val id = Profiles.current!!.id
        Profiles.saveProgress(WatchMeta(show, "Dark", null, series = true, lang = "VF", episode = "Episode 2"), 900.0, 3000.0)
        Profiles.toggleList("https://flemmix.old/film-ancien/1-a.html", "A", null)
        Profiles.markSeen("https://flemmix.old/film-ancien/2-b.html", null, null, "B", null)
        val sent = Backup.export()
        // l'autre appareil a déjà un profil du même prénom, avec autre chose dedans
        device()
        Profiles.select(Profiles.create("test", 1, "VF"))
        Profiles.toggleList("https://flemmix.old/film-ancien/9-z.html", "Z", null)
        assertEquals(listOf("test"), Backup.merge(sent))
        assertEquals(1, Profiles.list().size); assertFalse(Profiles.list().single().id == id)
        assertEquals(setOf("A", "Z"), Profiles.watchList().map { it.title }.toSet())
        assertEquals(900.0, Profiles.progressFor(show)!!.position, 0.1)
        assertEquals(listOf("B"), Profiles.seenFilms().map { it.title })
        Backup.merge(sent)                                                              // deux fois : pas de doublon
        assertEquals(2, Profiles.watchList().size)
        assertTrue(runCatching { Backup.merge("""{"type":"autre"}""") }.isFailure)
        assertTrue(runCatching { Backup.merge("bonjour") }.isFailure)
    }

    @Test fun olderCopyDoesNotReplaceANewerPosition() {
        val m = WatchMeta(show, "Dark", null, series = true, lang = "VF", episode = "Episode 2")
        Profiles.saveProgress(m, 900.0, 3000.0); val old = Backup.export()
        Thread.sleep(5); Profiles.saveProgress(m, 1500.0, 3000.0)
        Backup.merge(old)
        assertEquals(1500.0, Profiles.progressFor(show)!!.position, 0.1)
    }

    @Test fun seasonsCutInTwo() {
        val aot = listOf(Intro.Part(16498, 25, "Attack on Titan"), Intro.Part(25777, 12, "Attack on Titan Season 2"), Intro.Part(35760, 12, "Attack on Titan Season 3"),
            Intro.Part(38524, 10, "Attack on Titan Season 3 Part 2"), Intro.Part(40028, 16, "Attack on Titan Final Season"), Intro.Part(48583, 12, "Attack on Titan Final Season Part 2"))
        assertEquals(16498 to 5, Intro.locate(aot, 1, 5))
        assertEquals(35760 to 12, Intro.locate(aot, 3, 12))
        assertEquals(38524 to 1, Intro.locate(aot, 3, 13))
        assertEquals(48583 to 2, Intro.locate(aot, 4, 18))
        assertNull(Intro.locate(aot, 2, 13)); assertNull(Intro.locate(aot, 6, 1)); assertNull(Intro.locate(emptyList(), 1, 1))
    }

    @Test fun introOnlyForTheSameCut() {
        val body = """{"found":true,"results":[{"interval":{"startTime":54.7,"endTime":145.1},"skipType":"op","episodeLength":1435.1}]}"""
        assertEquals(54.7, Intro.parse(body, 1430.0)!!.start, 0.01)
        assertNull(Intro.parse(body, 2700.0)); assertNull(Intro.parse("panne", 1430.0))
    }

    private fun play(w: JumpWatch, vararg pos: Double): List<Intro.Range> = pos.toList().mapIndexedNotNull { i, p -> w.at(p, i * 3.0, 1440.0) }

    @Test fun introSkippedByHandIsProposed() {
        // 60 s, puis +90 s en plusieurs appuis, puis lecture normale
        val r = play(JumpWatch(), 54.0, 57.0, 60.0, 93.0, 126.0, 153.0, 156.0, 159.0, 162.0).single()
        assertEquals(60.0, r.start, 0.1); assertEquals(153.0, r.end, 4.0)
        assertTrue(play(JumpWatch(), 54.0, 57.0, 60.0, 63.0, 69.0, 75.0).isEmpty())                       // lecture normale et x2
        assertTrue(play(JumpWatch(), 60.0, 63.0, 76.0, 79.0, 82.0, 85.0).isEmpty())                       // +10 s seulement
        assertTrue(play(JumpWatch(), 60.0, 63.0, 663.0, 666.0, 669.0, 672.0).isEmpty())                   // trop long
        assertTrue(play(JumpWatch().apply { reset() }, 1.0, 100.0, 103.0, 106.0, 109.0, 112.0).isEmpty()) // reprise par l'app
    }

    @Test fun nextPlayerOrder() {
        assertEquals(listOf(2, 1, 3), nextPlayers(4, setOf("n0")) { if (it == 2) 0.9 else if (it == 3) 0.1 else null })
        assertTrue(nextPlayers(2, setOf("n0", "n1")) { null }.isEmpty())
    }

    @Test fun adviceMatchesTheRightTitle() {
        val s2 = MediaItem("https://f.x/serie-en-streaming/2-dark-saison-2.html", "Dark - Saison 2", null); val s1 = MediaItem("https://f.x/serie-en-streaming/1-dark-saison-1.html", "Dark - Saison 1", null)
        val film = MediaItem("https://f.x/film-ancien/5-dark.html", "Dark", null); val other = MediaItem("https://f.x/serie-en-streaming/6-dark-matter.html", "Dark Matter", null)
        assertEquals(s1, Titles.best(listOf(other, film, s2, s1), "Dark", tv = true))
        assertEquals(film, Titles.best(listOf(other, s1, film), "Dark", tv = false))
        assertNull(Titles.best(listOf(other), "Dark", tv = true))
        assertNotNull(Titles.best(listOf(MediaItem("https://f.x/film-ancien/7-a.html", "L'Arme fatale - Lethal Weapon", null)), "L’Arme fatale", tv = false))
    }
}