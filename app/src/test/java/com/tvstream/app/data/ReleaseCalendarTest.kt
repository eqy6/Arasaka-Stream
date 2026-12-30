package com.tvstream.app.data

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ReleaseCalendarTest {
    private val today = LocalDate.of(2026, 12, 30)
    private fun ep(n: Int, date: String, name: String = "Titre $n") = """{"season_number":2,"episode_number":$n,"air_date":"$date","name":"$name"}"""
    private fun item(url: String, title: String) = Profiles.ListItem(url, title, null, 0)

    @Test fun seulementLesDatesAVenir() {
        val arr = JSONArray("[${ep(4, "2026-12-29")},${ep(5, "2026-12-30")},${ep(6, "2027-01-06", "Épisode 6")},{\"season_number\":2,\"episode_number\":7,\"air_date\":null}]")
        assertEquals(listOf(Tmdb.Airing(2, 5, "2026-12-30", "Titre 5"), Tmdb.Airing(2, 6, "2027-01-06", null)), Tmdb.parseAirings(arr, today.toString()))
    }

    @Test fun toutLeMemeJourFaitUneSeuleCarte() {
        val airs = (1..8).map { Tmdb.Airing(2, it, "2027-01-02", "Titre $it") } + Tmdb.Airing(2, 9, "2027-06-01", null)
        val e = ReleaseCalendar.episodes(listOf(item("https://x/a-saison-1.html", "A - Saison 1"), item("https://x/a-saison-2.html", "A - Saison 2")), airs, today, today.plusDays(60))
        assertEquals(1, e.size)
        assertEquals("Saison 2 · Épisodes 1 à 8", e[0].label)
        assertEquals("https://x/a-saison-2.html", e[0].item.url)
        assertEquals("A", e[0].item.title)
    }

    @Test fun nomDesJours() {
        assertEquals("Aujourd'hui", ReleaseCalendar.dayName(today, today))
        assertEquals("Demain", ReleaseCalendar.dayName(today.plusDays(1), today))
        assertEquals("Vendredi", ReleaseCalendar.dayName(today.plusDays(2), today))
        assertEquals("dans 2 jours", ReleaseCalendar.inDays(today.plusDays(2), today))
    }
}
