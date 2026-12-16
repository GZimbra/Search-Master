package io.github.gzimbra.searchmaster.importer

/**
 * CSV do Gerenciador de Senhas do Google: `name,url,username,password[,note]`.
 * As colunas são achadas pelo cabeçalho (o Firefox e o Edge usam ordens diferentes).
 * RFC 4180: aspas duplas, `""` como escape, quebras de linha dentro de campo entre aspas.
 */
object PasswordCsvParser {
    fun looksLikePasswords(head: String): Boolean {
        val header = head.lineSequence().firstOrNull()?.lowercase() ?: return false
        return "password" in header && "url" in header
    }

    fun parse(csv: String): ImportBatch {
        val rows = parseRows(csv.removePrefix(""))
        if (rows.isEmpty()) return ImportBatch()
        val header = rows.first().map { it.trim().lowercase() }
        val url = header.indexOf("url")
        val user = header.indexOf("username")
        val pass = header.indexOf("password")
        val note = header.indexOfFirst { it == "note" || it == "notes" }
        if (url < 0 || user < 0 || pass < 0) throw ImportException("CSV sem as colunas url, username e password")

        var skipped = 0
        val logins = rows.drop(1).mapNotNull { row ->
            val origin = row.getOrNull(url)?.let(UrlRules::origin)
            val password = row.getOrNull(pass).orEmpty()
            if (origin == null || password.isEmpty()) {
                // Entradas android:// (senhas de apps) também caem aqui: não servem para a web.
                if (row.any { it.isNotBlank() }) skipped++
                null
            } else {
                ImportedLogin(origin, row.getOrNull(user).orEmpty(), password, row.getOrNull(note)?.ifBlank { null })
            }
        }
        return ImportBatch(logins = logins, skipped = skipped)
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    internal fun parseRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (text.getOrNull(i + 1) == '"') {
                        field.append('"')
                        i++
                    } else {
                        quoted = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> quoted = true

                    ',' -> {
                        row += field.toString()
                        field.clear()
                    }

                    '\r' -> Unit

                    '\n' -> {
                        row += field.toString()
                        field.clear()
                        rows += row
                        row = mutableListOf()
                    }

                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row
        }
        return rows
    }
}
