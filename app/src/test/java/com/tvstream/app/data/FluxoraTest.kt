package com.tvstream.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vérifie la construction des adresses d'embed Fluxora (moteur Zenix) et la reconnaissance par nom. */
class FluxoraTest {

    private fun info(id: Int, tv: Boolean) = Tmdb.Info(
        id = id, tv = tv, title = "T", overview = null,
        poster = null, backdrop = null, logo = null,
        rating = 0.0, year = null, genres = emptyList(), cast = emptyList(),
    )

    @Test fun urlFilm() {
        assertEquals(
            "https://fluxora.sbs/embed/zenix?tmdb=550&type=movie&lang=vf",
            Tmdb.fluxoraUrl(info(550, false), 1, null, "vf"),
        )
        assertEquals(
            "https://fluxora.sbs/embed/zenix?tmdb=550&type=movie&lang=vo",
            Tmdb.fluxoraUrl(info(550, false), 1, null, "vo"),
        )
    }

    @Test fun urlSerie() {
        assertEquals(
            "https://fluxora.sbs/embed/zenix?tmdb=71712&type=tv&season=2&episode=5&lang=vf",
            Tmdb.fluxoraUrl(info(71712, true), 2, 5, "vf"),
        )
    }

    @Test fun serieSansEpisode() {
        // une série sans numéro d'épisode ne donne aucune adresse (on ne devine pas l'épisode)
        assertNull(Tmdb.fluxoraUrl(info(71712, true), 1, null, "vf"))
    }

    @Test fun reconnaissanceParNom() {
        assertTrue(Tmdb.isFluxoraName(Tmdb.FLUXORA_VF_NAME))
        assertTrue(Tmdb.isFluxoraName(Tmdb.FLUXORA_VO_NAME))
        assertEquals(false, Tmdb.isFluxoraName(Tmdb.VIDORA_NAME))
        assertEquals(false, Tmdb.isFluxoraName(null))
    }
}
