package io.github.gzimbra.searchmaster.importer

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import java.io.Reader

/**
 * `Chrome/BrowserHistory.json` (antes `History.json`) do Google Takeout:
 * `{"Browser History": [{"title", "url", "time_usec", ...}]}`. Lido em streaming.
 */
object TakeoutHistoryParser {
    private const val KEY = "Browser History"
    private const val USEC_PER_MS = 1000

    fun looksLikeHistory(head: String): Boolean = head.trimStart().startsWith("{") && head.contains("\"$KEY\"")

    fun parse(reader: Reader, limit: Int = Int.MAX_VALUE): ImportBatch = try {
        parseOrThrow(reader, limit)
    } catch (e: IOException) {
        throw ImportException("Histórico corrompido: ${e.message}", e)
    } catch (e: IllegalStateException) {
        throw ImportException("Histórico em formato inesperado: ${e.message}", e)
    }

    private fun parseOrThrow(reader: Reader, limit: Int): ImportBatch {
        val visits = mutableListOf<ImportedVisit>()
        var skipped = 0
        var found = false
        JsonReader(reader).use { json ->
            json.beginObject()
            while (json.hasNext()) {
                if (json.nextName() != KEY) {
                    json.skipValue()
                    continue
                }
                found = true
                json.beginArray()
                while (json.hasNext()) {
                    val visit = readVisit(json)
                    if (visit != null && visits.size < limit) visits += visit else skipped++
                }
                json.endArray()
            }
            json.endObject()
        }
        if (!found) throw ImportException("JSON sem a lista \"$KEY\"")
        return ImportBatch(visits = visits, skipped = skipped)
    }

    private fun readVisit(json: JsonReader): ImportedVisit? {
        var url: String? = null
        var title = ""
        var usec = 0L
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "url" -> url = json.stringOrNull()

                "title" -> title = json.stringOrNull().orEmpty()

                "time_usec" -> usec = when (json.peek()) {
                    JsonToken.NUMBER -> json.nextLong()
                    else -> json.stringOrNull()?.toLongOrNull() ?: 0
                }

                else -> json.skipValue()
            }
        }
        json.endObject()
        val valid = url?.takeIf { usec > 0 && UrlRules.isImportable(it) }
        return valid?.let { ImportedVisit(it, title, usec / USEC_PER_MS) }
    }

    private fun JsonReader.stringOrNull(): String? = if (peek() == JsonToken.NULL) {
        nextNull()
        null
    } else {
        nextString()
    }
}
