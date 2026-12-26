package com.tvstream.app.data

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

class TrailerTest {
    private fun v(key: String, lang: String, name: String = "", type: String = "Trailer", site: String = "YouTube") =
        """{"key":"$key","iso_639_1":"$lang","name":"$name","type":"$type","site":"$site","official":true}"""

    @Test fun ordre() {
        val arr = JSONArray("[" + listOf(v("anglaise", "en"), v("japonaise", "ja"), v("vostfr", "fr", "Bande-annonce VOSTFR"),
            v("vf_teaser", "fr", "Teaser VF", "Teaser"), v("vf_trailer", "fr", "Bande-annonce VF"), v("coulisses", "fr", type = "Featurette"),
            v("vimeo_1", "fr", site = "Vimeo"), v("x');alert(", "fr")).joinToString(",") + "]")
        assertEquals(listOf("vf_trailer", "vf_teaser", "vostfr", "japonaise", "anglaise"), Tmdb.trailers(arr, "ja"))
    }

    @Test fun vide() = assertEquals(emptyList<String>(), Tmdb.trailers(JSONArray(), "en"))
}