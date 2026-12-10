package com.tvstream.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DomainResolverTest {
    @Test fun decodeStandard() =
        assertEquals("https://flemmix.bio", DomainResolver.decodePayload("""<script>var _SAFE_PAYLOAD = "aHR0cHM6Ly9mbGVtbWl4LmJpbw==";</script>"""))

    @Test fun decodeUrlSafeWithoutPadding() =
        assertEquals("https://flemmix.bio", DomainResolver.decodePayload("""_SAFE_PAYLOAD='aHR0cHM6Ly9mbGVtbWl4LmJpbw'"""))

    @Test(expected = IllegalStateException::class)
    fun missingPayload() { DomainResolver.decodePayload("<html>rien</html>") }
}

/** Test réseau réel, seulement si TVSTREAM_NET=1. */
class DomainResolverNetTest {
    @Test fun resolveLive() {
        org.junit.Assume.assumeTrue(System.getenv("TVSTREAM_NET") == "1")
        val url = kotlinx.coroutines.runBlocking { DomainResolver.resolve(DomainResolver.DEFAULT_SOURCE) }
        println("RESOLU=$url")
        org.junit.Assert.assertTrue(url, url.startsWith("https://") && url.endsWith("/"))
    }
}
