package io.github.gzimbra.searchmaster.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentFormatsTest {
    @Test
    fun `reconhece pelo tipo MIME`() {
        val pptx = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        assertTrue(DocumentFormats.isDocument(pptx, "x"))
        assertTrue(DocumentFormats.isDocument("text/markdown; charset=utf-8", null))
    }

    @Test
    fun `tipo generico usa a extensao`() {
        assertTrue(DocumentFormats.isDocument("application/octet-stream", "Relatorio.DOCX"))
        assertTrue(DocumentFormats.isDocument("text/plain", "README.md"))
        assertTrue(DocumentFormats.isDocument(null, "texto.odt"))
    }

    @Test
    fun `pdf e html ficam com o motor`() {
        assertFalse(DocumentFormats.isDocument("application/pdf", "a.pdf"))
        assertFalse(DocumentFormats.isDocument("text/html", "index.html"))
        assertFalse(DocumentFormats.isDocument("text/plain", "notas.txt"))
        assertFalse(DocumentFormats.isDocument(null, "md"))
    }
}
