package io.github.gzimbra.searchmaster.feature.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressInputTest {
    @Test
    fun keepsExplicitHttpsUrl() =
        assertEquals("https://example.com/a?b=1", AddressInput.toUrl(" https://example.com/a?b=1 "))

    @Test
    fun addsHttpsToBareHost() = assertEquals("https://example.com", AddressInput.toUrl("example.com"))

    @Test
    fun addsHttpsToHostWithPortAndPath() =
        assertEquals("https://192.168.0.10:8080/x", AddressInput.toUrl("192.168.0.10:8080/x"))

    @Test
    fun localhost() = assertEquals("https://localhost:3000", AddressInput.toUrl("localhost:3000"))

    @Test
    fun wordsBecomeSearch() =
        assertEquals("https://www.google.com/search?q=kotlin+gecko", AddressInput.toUrl("kotlin gecko"))

    @Test
    fun singleWordBecomesSearch() =
        assertTrue(AddressInput.toUrl("kotlin").startsWith("https://www.google.com/search?q=kotlin"))

    @Test
    fun javascriptSchemeIsNeverLoaded() =
        assertTrue(AddressInput.toUrl("javascript:alert(1)").startsWith("https://www.google.com/search?q=javascript"))

    @Test
    fun fileSchemeIsNeverLoaded() =
        assertTrue(AddressInput.toUrl("file:///sdcard/x").startsWith("https://www.google.com/search"))

    @Test
    fun emptyIsBlank() = assertEquals("about:blank", AddressInput.toUrl("   "))
}
