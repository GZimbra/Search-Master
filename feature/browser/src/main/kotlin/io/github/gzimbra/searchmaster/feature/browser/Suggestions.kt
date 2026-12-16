package io.github.gzimbra.searchmaster.feature.browser

import com.google.gson.JsonParser
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Item da lista sob a barra de endereço. [url] presente = abre direto (histórico); senão pesquisa [text]. */
data class Suggestion(val text: String, val url: String? = null)

/** Fonte de sugestões; lança ou devolve vazio em falha, quem chama ignora. */
fun interface SuggestionSource {
    suspend fun suggest(query: String): List<Suggestion>
}

/**
 * Sugestões de busca do Google (mesmo endpoint do Firefox, resposta OpenSearch em JSON).
 * Conexão sem cookies: o termo digitado não fica ligado à conta. Cache LRU pequeno para o
 * apagar-e-redigitar não gerar requisição nova.
 */
class GoogleSuggestions(private val language: () -> String, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val cache = object : LinkedHashMap<String, List<String>>(CACHE_SIZE, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>) = size > CACHE_SIZE
    }

    suspend fun fetch(query: String): List<String> {
        val q = query.trim()
        val cached = synchronized(cache) { cache[q] }
        return when {
            q.isEmpty() || q.length > MAX_QUERY -> emptyList()
            cached != null -> cached
            else -> withContext(io) { request(q) }.also { synchronized(cache) { cache[q] = it } }
        }
    }

    private fun request(q: String): List<String> {
        val url = URL(
            "https://www.google.com/complete/search?client=firefox&ie=utf-8&oe=utf-8" +
                "&hl=${enc(language())}&q=${enc(q)}"
        )
        val conn = url.openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${conn.responseCode}")
            val charset = charsetOf(conn.contentType)
            parse(conn.inputStream.use { it.readBytes().toString(charset) })
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val CACHE_SIZE = 32
        private const val LOAD_FACTOR = 0.75f
        private const val TIMEOUT_MS = 2_500
        private const val MAX_QUERY = 200
        const val MAX_RESULTS = 8

        /** Formato `["consulta", ["s1", "s2", ...], ...]`. Qualquer coisa fora disso vira lista vazia. */
        fun parse(body: String): List<String> = runCatching {
            JsonParser.parseString(body).asJsonArray[1].asJsonArray
                .mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() } }
                .distinct()
                .take(MAX_RESULTS)
        }.getOrDefault(emptyList())

        internal fun charsetOf(contentType: String?): Charset = contentType
            ?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("charset=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim('"', ' ')
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charsets.UTF_8

        private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8.name())
    }
}
