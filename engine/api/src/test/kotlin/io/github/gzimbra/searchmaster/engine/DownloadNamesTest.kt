package io.github.gzimbra.searchmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNamesTest {
    @Test
    fun quotedFilename() = assertEquals(
        "Relatório final.pdf",
        DownloadNames.fileName(
            "https://x.test/d?id=1",
            "application/pdf",
            "attachment; filename=\"Relatório final.pdf\""
        )
    )

    @Test
    fun extendedFilenameWins() = assertEquals(
        "nota fiscal.pdf",
        DownloadNames.fileName(
            "https://x.test/d",
            "application/pdf",
            "attachment; filename=\"x.pdf\"; filename*=UTF-8''nota%20fiscal.pdf"
        )
    )

    @Test
    fun fallsBackToUrlAndAddsExtension() =
        assertEquals("boleto.pdf", DownloadNames.fileName("https://x.test/files/boleto", "application/pdf", null))

    @Test
    fun stripsPathSeparators() {
        val name = DownloadNames.fileName("https://x.test/", "text/plain", "attachment; filename=\"/../etc/passwd\"")
        assertFalse('/' in name || '\\' in name)
        assertEquals("_.._etc_passwd", name)
    }

    @Test
    fun emptyNameBecomesDownload() =
        assertEquals("download.pdf", DownloadNames.fileName("https://x.test/", "application/pdf; charset=binary", null))

    @Test
    fun pdfDetection() {
        assertTrue(DownloadNames.isPdf("application/octet-stream", "a.PDF"))
        assertTrue(DownloadNames.isPdf("application/pdf; q=1", "a"))
        assertFalse(DownloadNames.isPdf("application/zip", "a.zip"))
    }
}
