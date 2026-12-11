package com.tvstream.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchSortTest {
    private fun titles(vararg t: String) = SearchSort.sort(t.map { MediaItem("u/$it", it, null) }).map { it.title }

    @Test fun seasonsInOrder() = assertEquals(
        listOf("Stranger Things - Saison 1", "Stranger Things - Saison 2", "Stranger Things - Saison 3", "Stranger Things - Saison 4"),
        titles("Stranger Things - Saison 4", "Stranger Things - Saison 1", "Stranger Things - Saison 3", "Stranger Things - Saison 2"),
    )

    @Test fun sequelsWithNumbersAndRomans() = assertEquals(
        listOf("Scream", "Scream 2", "Scream 3", "Scream VI", "Scream 7"),
        titles("Scream 7", "Scream VI", "Scream", "Scream 3", "Scream 2"),
    )

    @Test fun groupsKeepRelevanceOrder() = assertEquals(
        listOf("Saw 2", "Saw 10", "One Piece Saison 1", "One Piece Saison 2"),
        titles("Saw 10", "One Piece Saison 2", "Saw 2", "One Piece Saison 1"),
    )

    @Test fun subtitleAndParts() = assertEquals(
        listOf("Hunger Games", "Hunger Games : La Révolte partie 1", "Hunger Games : La Révolte partie 2"),
        titles("Hunger Games : La Révolte partie 2", "Hunger Games", "Hunger Games : La Révolte partie 1"),
    )

    @Test fun yearsAreNotSequelNumbers() {
        val k = SearchSort.key("Dune 2021")
        assertEquals("dune", k.base); assertEquals(0, k.num); assertEquals(2021, k.year)
    }

    @Test fun seasonFromSubtitle() =
        assertEquals(3, SearchSort.key("The Boys", "Saison 3 French · Episode 02").num)

    @Test fun seriesSeparatedFromFilms() {
        val items = listOf(
            MediaItem("a", "Scream", null, subtitle = "TrueFrench · HDLight"),
            MediaItem("b", "Scream (2015)", null, subtitle = "Saison 2 French · Episode 13"),
            MediaItem("c", "Scream 2", null, subtitle = "TrueFrench · HDLight"),
            MediaItem("d", "Scream", null, subtitle = "Saison 3 VOSTFR · Episode 06"),
            MediaItem("e", "Scream (2015)", null, subtitle = "Saison 1 French · Episode 10"),
        )
        assertEquals(listOf("a", "c", "e", "b", "d"), SearchSort.sort(items).map { it.url })
    }
}
