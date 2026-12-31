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

    @Test fun passagesDuneSerie() {
        val body = """{"tmdb_id":1405,"intro":[{"start_ms":103000,"end_ms":209317}],"recap":[{"start_ms":0,"end_ms":100767}],"credits":[{"start_ms":3115999,"end_ms":null}]}"""
        val k = Intro.parseSeries(body, 3180.0)
        assertEquals(100.767, k.recap!!.end, 0.01); assertEquals(103.0, k.intro!!.start, 0.01); assertEquals(3115.999, k.credits!!, 0.01)
        // vidéo plus courte que le générique, ou beaucoup plus longue : autre montage
        assertEquals(Intro.Marks(), Intro.parseSeries(body, 2900.0)); assertEquals(Intro.Marks(), Intro.parseSeries(body, 4000.0))
        // résumé vide (0 → 0), début absent, panne
        val odd = Intro.parseSeries("""{"recap":[{"start_ms":0,"end_ms":0}],"intro":[{"start_ms":null,"end_ms":40000}]}""", 3000.0)
        assertEquals(null, odd.recap); assertEquals(Intro.Range(0.0, 40.0), odd.intro)
        assertEquals(Intro.Marks(), Intro.parseSeries("panne", 3000.0))
    }

    @Test fun leBoutonArriveAuGenerique() {
        assertEquals(1290.5, nextOfferAt(1420.0, 1290.5), 0.01)
        assertEquals(1330.0, nextOfferAt(1420.0, null), 0.01)      // inconnu : 1 min 30 avant la fin
    }

    @Test fun leCompteAReboursFinitAvantLaFin() {
        val start = com.tvstream.app.ui.nextCountdownAt(1420.0)
        // position reçue toutes les 3 s : départ au plus tard 3 s après, puis 10 s
        assert(start + 3 + 10 < 1420.0)
    }

    @Test fun leDefilementPartDoucementEtSArretePile() {
        var left = 700f; var speed = 0f; val moves = ArrayList<Float>()
        repeat(120) { val (m, v) = com.tvstream.app.ui.components.springStep(left, speed, 1f / 60); left -= m; speed = v; moves += m }
        assertEquals(0f, left, 0.5f)
        assert(moves[0] < 20f) { "départ brusque : ${moves[0]}" }
        assert(moves.max() < 80f) { "saut : ${moves.max()}" }
        assert(moves.all { it >= -0.01f }) { "rebond" }
    }
}