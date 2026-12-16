package io.github.gzimbra.searchmaster.feature.browser

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

@Immutable
data class QuickLink(val label: String, val url: String)

/**
 * Atalhos da página inicial, editáveis pelo usuário (adicionar, editar, remover, reordenar).
 * Gravados em SharedPreferences como JSON (org.json: sem reflexão, nada a configurar no R8).
 */
class QuickLinksStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _links = MutableStateFlow(load())
    val links: StateFlow<List<QuickLink>> = _links.asStateFlow()

    fun add(label: String, url: String) = edit { if (it.size < MAX_LINKS) it + QuickLink(label, url) else it }

    fun update(index: Int, label: String, url: String) = edit { list ->
        list.mapIndexed { i, l -> if (i == index) QuickLink(label, url) else l }
    }

    fun remove(index: Int) = edit { list -> list.filterIndexed { i, _ -> i != index } }

    /** Move o atalho [index] em [delta] posições (−1 = para trás, +1 = para frente). */
    fun move(index: Int, delta: Int) = edit { list ->
        val target = index + delta
        if (index !in list.indices || target !in list.indices) {
            list
        } else {
            list.toMutableList().apply { add(target, removeAt(index)) }
        }
    }

    fun reset() = edit { Defaults }

    fun contains(url: String) = _links.value.any { it.url == url }

    private fun edit(transform: (List<QuickLink>) -> List<QuickLink>) {
        val next = transform(_links.value)
        if (next == _links.value) return
        _links.value = next
        prefs.edit().putString(KEY, encode(next)).apply()
    }

    private fun load(): List<QuickLink> = prefs.getString(KEY, null)?.let(::decode) ?: Defaults

    companion object {
        const val MAX_LINKS = 16
        private const val PREFS = "home"
        private const val KEY = "quick_links"

        val Defaults = listOf(
            QuickLink("Wikipedia", "https://pt.wikipedia.org"),
            QuickLink("GitHub", "https://github.com"),
            QuickLink("YouTube", "https://m.youtube.com"),
            QuickLink("Google", "https://www.google.com"),
            QuickLink("G1", "https://g1.globo.com"),
            QuickLink("Mapas", "https://www.openstreetmap.org"),
            QuickLink("Hacker News", "https://news.ycombinator.com"),
            QuickLink("Reddit", "https://www.reddit.com")
        )

        internal fun encode(links: List<QuickLink>): String = JSONArray().apply {
            links.forEach { put(JSONObject().put("label", it.label).put("url", it.url)) }
        }.toString()

        /** JSON inválido = volta ao padrão, em vez de derrubar a página inicial. */
        internal fun decode(json: String): List<QuickLink>? = try {
            val array = JSONArray(json)
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                QuickLink(o.getString("label"), o.getString("url"))
            }
        } catch (_: JSONException) {
            null
        }
    }
}
