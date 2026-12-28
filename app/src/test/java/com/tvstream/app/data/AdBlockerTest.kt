package com.tvstream.app.data

import com.tvstream.app.adblock.AdBlocker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockerTest {
    @Test fun laVideoDuLecteurNestPasUnePub() {
        assertTrue(AdBlocker.isMediaRequest(mapOf("Range" to "bytes=0-")))
        assertTrue(AdBlocker.isMediaRequest(mapOf("Accept" to "*/*", "accept-encoding" to "identity;q=1, *;q=0")))
    }

    @Test fun lesAutresDemandesRestentFiltrees() {
        assertFalse(AdBlocker.isMediaRequest(emptyMap()))
        assertFalse(AdBlocker.isMediaRequest(mapOf("Accept" to "image/avif,image/webp,*/*", "Accept-Encoding" to "gzip, deflate, br")))
        assertFalse(AdBlocker.isMediaRequest(mapOf("Accept" to "*/*", "Referer" to "https://playmogo.com/")))
    }
}
