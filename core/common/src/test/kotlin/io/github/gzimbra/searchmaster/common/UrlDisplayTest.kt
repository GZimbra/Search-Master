package io.github.gzimbra.searchmaster.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlDisplayTest {
    @Test
    fun hostStripsSchemePathAndWww() {
        assertEquals("pt.wikipedia.org", UrlDisplay.host("https://pt.wikipedia.org/wiki/Brasil?x=1"))
        assertEquals("github.com", UrlDisplay.host("https://www.github.com/"))
    }

    @Test
    fun homeHasNoHost() {
        assertTrue(UrlDisplay.isHome("about:blank"))
        assertEquals("", UrlDisplay.host("about:blank"))
        assertEquals("•", UrlDisplay.monogram(""))
    }

    @Test
    fun malformedUrlFallsBackToRaw() {
        assertEquals("not a url", UrlDisplay.host("not a url"))
    }

    @Test
    fun monogramIsFirstLetterOfHost() {
        assertEquals("W", UrlDisplay.monogram("https://www.wikipedia.org"))
    }

    @Test
    fun localFileShowsFileName() {
        assertEquals(
            "Relatorio final.pdf",
            UrlDisplay.host(
                "content://com.android.providers.downloads.documents/document/" +
                    "raw%3A%2Fstorage%2FDownload%2FRelatorio%20final.pdf"
            )
        )
        assertEquals("index.html", UrlDisplay.host("file:///sdcard/site/index.html"))
        assertTrue(UrlDisplay.isLocalFile("content://x/y"))
    }

    @Test
    fun securityPanelHasName() {
        val panel = "moz-extension://1b2c/panel.html#u=https%3A%2F%2Fa.com"
        assertTrue(UrlDisplay.isPanel(panel))
        assertEquals("Painel de segurança", UrlDisplay.host(panel))
        assertEquals("Página de extensão", UrlDisplay.host("moz-extension://1b2c/options.html"))
    }
}
