package io.github.gzimbra.searchmaster.feature.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class GoogleSuggestionsTest {
    @Test
    fun parsesOpenSearchResponse() {
        val body = """["receita",["receita de bolo","receita de panqueca"," receita de bolo ",""],[],{}]"""
        assertEquals(listOf("receita de bolo", "receita de panqueca"), GoogleSuggestions.parse(body))
    }

    @Test
    fun capsResults() {
        val items = (1..20).joinToString(",") { "\"s$it\"" }
        assertEquals(GoogleSuggestions.MAX_RESULTS, GoogleSuggestions.parse("""["s",[$items]]""").size)
    }

    @Test
    fun malformedBodyIsEmpty() {
        assertEquals(emptyList<String>(), GoogleSuggestions.parse("<html>captcha</html>"))
        assertEquals(emptyList<String>(), GoogleSuggestions.parse("""{"a":1}"""))
        assertEquals(emptyList<String>(), GoogleSuggestions.parse("""["só a consulta"]"""))
    }

    @Test
    fun readsCharsetFromContentType() {
        assertEquals(Charsets.ISO_8859_1, GoogleSuggestions.charsetOf("text/javascript; charset=ISO-8859-1"))
        assertEquals(Charsets.UTF_8, GoogleSuggestions.charsetOf("application/json"))
        assertEquals(Charsets.UTF_8, GoogleSuggestions.charsetOf("text/plain; charset=nao-existe"))
        assertEquals(Charsets.UTF_8, GoogleSuggestions.charsetOf(null))
    }
}
