package io.github.gzimbra.searchmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionPermissionsTest {
    @Test
    fun allSitesHidesIndividualHosts() {
        val text = ExtensionPermissions.describe(listOf("tabs"), listOf("*://*/*", "https://a.com/*"))
        assertEquals(2, text.size)
        assertTrue(text[0].contains("todos os sites"))
    }

    @Test
    fun listsHostsAndIgnoresHarmless() {
        val text = ExtensionPermissions.describe(listOf("storage", "alarms"), listOf("https://*.exemplo.com/*"))
        assertEquals(listOf("Ler e alterar dados em exemplo.com"), text)
    }

    @Test
    fun hostInsidePermissionsCounts() {
        assertTrue(ExtensionPermissions.describe(listOf("<all_urls>"), emptyList()).single().contains("todos"))
    }
}
