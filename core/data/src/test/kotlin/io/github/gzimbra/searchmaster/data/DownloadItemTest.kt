package io.github.gzimbra.searchmaster.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadItemTest {
    private fun item(total: Long, bytes: Long) = DownloadItem(
        DownloadEntity(
            url = "https://a.com/x.zip",
            fileName = "x.zip",
            mimeType = "application/zip",
            totalBytes = total,
            startedAt = 0
        ),
        bytes
    )

    @Test
    fun `fração do progresso`() {
        assertEquals(0.25f, item(400, 100).fraction!!, 0.0001f)
    }

    @Test
    fun `tamanho desconhecido não tem fração`() {
        assertNull(item(-1, 100).fraction)
        assertNull(item(0, 100).fraction)
    }

    @Test
    fun `servidor que mente no tamanho não passa de 100 por cento`() {
        assertEquals(1f, item(100, 250).fraction!!, 0.0001f)
    }
}
