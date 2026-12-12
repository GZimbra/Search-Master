package io.github.gzimbra.searchmaster.importer

/**
 * Lê o formato "NETSCAPE-Bookmark-file-1" exportado pelo Chrome, Edge, Firefox e pelo Takeout.
 * Não é HTML válido (tags sem fechamento), então em vez de um parser DOM usamos um scanner de
 * tags: `<H3>` dá nome à próxima pasta, `<DL>` entra nela, `</DL>` sai, `<A HREF>` é favorito.
 */
object NetscapeBookmarkParser {
    const val SIGNATURE = "NETSCAPE-Bookmark-file-1"

    private val tagRegex = Regex("""<(/?)([a-zA-Z0-9]+)([^>]*)>""")
    private val attrRegex = Regex("""([a-zA-Z_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
    private const val SECONDS_TO_MS = 1000
    private const val ATTRS_GROUP = 3

    fun looksLikeBookmarks(head: String): Boolean = head.contains(SIGNATURE, ignoreCase = true)

    fun parse(html: String): ImportBatch = Scanner(html).run()

    private class Scanner(private val html: String) {
        private val result = mutableListOf<ImportedBookmark>()
        private val path = ArrayDeque<String>()

        // Paralela aos <DL> abertos: true se aquele <DL> abriu uma pasta nomeada (e deve sair do path).
        private val dlOpensFolder = ArrayDeque<Boolean>()
        private var pendingFolder: String? = null
        private var skipped = 0
        private var pos = 0

        fun run(): ImportBatch {
            while (true) {
                val tag = tagRegex.find(html, pos) ?: break
                pos = tag.range.last + 1
                val name = tag.groupValues[2].lowercase()
                if (tag.groupValues[1] == "/") {
                    if (name == "dl") closeList()
                } else {
                    when (name) {
                        "h3" -> pendingFolder = textUntilClose()
                        "dl" -> openList()
                        "a" -> bookmark(tag.groups[ATTRS_GROUP]!!.value)
                    }
                }
            }
            return ImportBatch(bookmarks = result, skipped = skipped)
        }

        private fun openList() {
            // O primeiro <DL> (raiz) não tem <H3>; a barra de favoritos é a primeira pasta.
            val folder = pendingFolder
            if (folder != null) path.addLast(folder)
            dlOpensFolder.addLast(folder != null)
            pendingFolder = null
        }

        private fun closeList() {
            if (dlOpensFolder.removeLastOrNull() == true) path.removeLastOrNull()
        }

        private fun bookmark(rawAttrs: String) {
            val attrs = attributes(rawAttrs)
            val title = textUntilClose()
            val href = attrs["href"]?.let(HtmlText::decode)?.trim().orEmpty()
            if (!UrlRules.isImportable(href)) {
                skipped++
                return
            }
            val added = attrs["add_date"]?.toLongOrNull()?.takeIf { it > 0 }?.let { it * SECONDS_TO_MS }
            result += ImportedBookmark(title.ifEmpty { href }, href, path.toList(), added)
        }

        private fun textUntilClose(): String {
            val end = html.indexOf("</", pos).takeIf { it >= 0 } ?: html.length
            return HtmlText.decode(html.substring(pos, end)).trim().also { pos = end }
        }
    }

    private fun attributes(raw: String): Map<String, String> = attrRegex.findAll(raw).associate { m ->
        // Valor entre aspas duplas, simples ou sem aspas: só um dos grupos casa.
        m.groupValues[1].lowercase() to m.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty()
    }
}

internal object HtmlText {
    private const val HEX = 16
    private val entityRegex = Regex("""&(#[xX][0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);""")
    private val named = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")

    fun decode(text: String): String = entityRegex.replace(text) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x", ignoreCase = true) -> e.substring(2).toIntOrNull(HEX)?.let(::codePoint)
            e.startsWith("#") -> e.substring(1).toIntOrNull()?.let(::codePoint)
            else -> named[e.lowercase()]
        } ?: m.value
    }

    private fun codePoint(cp: Int): String? =
        if (Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else null
}
