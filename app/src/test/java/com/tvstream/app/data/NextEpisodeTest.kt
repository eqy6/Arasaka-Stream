package com.tvstream.app.data

import com.tvstream.app.ui.nextOfferAt
import org.junit.Assert.assertEquals
import org.junit.Test

class NextEpisodeTest {
    private val body = """{"found":true,"results":[
        {"interval":{"startTime":60.0,"endTime":150.0},"skipType":"op","episodeLength":1420.0},
        {"interval":{"startTime":1290.5,"endTime":1380.5},"skipType":"ed","episodeLength":1420.0}]}"""

    @Test fun leGeneriqueDeFinNestPasLintro() {
        assertEquals(1290.5, Intro.parse(body, 1420.0, listOf("ed", "mixed-ed"))!!.start, 0.01)
        assertEquals(60.0, Intro.parse(body, 1420.0)!!.start, 0.01)
    }

    @Test fun leBoutonArriveAuGenerique() {
        assertEquals(1290.5, nextOfferAt(1420.0, 1290.5), 0.01)
        assertEquals(1330.0, nextOfferAt(1420.0, null), 0.01)      // inconnu : 1 min 30 avant la fin
    }
}
