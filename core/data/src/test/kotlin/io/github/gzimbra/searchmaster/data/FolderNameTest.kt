package io.github.gzimbra.searchmaster.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderNameTest {
    @Test
    fun `colapsa espaços e remove separador interno`() {
        assertEquals("Trabalho diário", BookmarkRepository.cleanFolderName("  Trabalho \t  diário "))
        assertEquals("a b", BookmarkRepository.cleanFolderName("a${BookmarkRepository.FOLDER_SEPARATOR}b"))
    }

    @Test
    fun `vazio é inválido`() {
        assertNull(BookmarkRepository.cleanFolderName("   "))
        assertNull(BookmarkRepository.cleanFolderName(""))
    }

    @Test
    fun `corta no limite sem espaço no fim`() {
        val long = "x".repeat(BookmarkRepository.MAX_FOLDER_NAME - 1) + " yyyy"
        val clean = BookmarkRepository.cleanFolderName(long)!!
        assertEquals(BookmarkRepository.MAX_FOLDER_NAME - 1, clean.length)
    }
}
