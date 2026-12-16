package io.github.gzimbra.searchmaster.importer

import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Ponto de entrada único: recebe o arquivo escolhido pelo usuário e descobre o formato pelo
 * conteúdo, não pela extensão (o SAF muitas vezes entrega MIME genérico e o Takeout localiza os
 * nomes das pastas). Aceita:
 *  - zip do Google Takeout (procura favoritos e histórico dentro);
 *  - HTML de favoritos (Chrome → Gerenciador de favoritos → Exportar);
 *  - CSV de senhas (Gerenciador de Senhas do Google → Exportar);
 *  - JSON de histórico do Takeout avulso.
 *
 * Limites contra arquivo malicioso (zip bomb): [maxEntryBytes] por arquivo descompactado e
 * [maxZipEntries] entradas lidas.
 */
class ChromeExportReader(
    private val maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
    private val maxZipEntries: Int = DEFAULT_MAX_ZIP_ENTRIES,
    private val maxVisits: Int = DEFAULT_MAX_VISITS
) {
    fun read(input: InputStream): ImportBatch = input.use {
        val stream = BufferedInputStream(it, BUFFER)
        if (peek(stream, ZIP_MAGIC.size).contentEquals(ZIP_MAGIC)) readZip(stream) else readSingle(stream, "arquivo")
    }

    private fun readZip(input: InputStream): ImportBatch {
        val zip = ZipInputStream(input)
        val parts = generateSequence { zip.nextEntry }
            .onEachIndexed { i, _ -> if (i >= maxZipEntries) throw ImportException("Zip com entradas demais") }
            .filter { !it.isDirectory && it.name.lowercase().substringAfterLast('.') in ZIP_CANDIDATES }
            .mapNotNull { entry -> readZipEntry(zip, entry.name) }
            .toList()
        if (parts.isEmpty()) throw ImportException("Nenhum favorito, histórico ou senha encontrado no zip")
        return parts.reduce(ImportBatch::plus)
    }

    /** Arquivos do Takeout que não são favoritos/histórico/senhas (Autofill.json etc.) viram null. */
    private fun readZipEntry(zip: ZipInputStream, name: String): ImportBatch? = try {
        readSingle(BufferedInputStream(NonClosing(zip), BUFFER), name)
    } catch (e: ImportTooLargeException) {
        throw e
    } catch (_: ImportException) {
        null
    }

    /** Despacha pelo conteúdo. Histórico é lido em streaming; os outros formatos cabem em memória. */
    private fun readSingle(input: BufferedInputStream, name: String): ImportBatch {
        val head = peek(input, SNIFF_BYTES).toString(Charsets.UTF_8)
        val limited = LimitedInputStream(input, maxEntryBytes, name)
        return when {
            // Streaming: o teto de tamanho não se aplica, o de visitas sim.
            TakeoutHistoryParser.looksLikeHistory(head) ->
                TakeoutHistoryParser.parse(input.reader(Charsets.UTF_8).buffered(), maxVisits)

            NetscapeBookmarkParser.looksLikeBookmarks(head) -> NetscapeBookmarkParser.parse(limited.readText())

            PasswordCsvParser.looksLikePasswords(head) -> PasswordCsvParser.parse(limited.readText())

            else -> throw ImportException("Formato não reconhecido: $name")
        }
    }

    private fun peek(input: BufferedInputStream, size: Int): ByteArray {
        input.mark(size)
        val buf = ByteArray(size)
        var n = 0
        while (n < size) {
            val r = input.read(buf, n, size - n)
            if (r < 0) break
            n += r
        }
        input.reset()
        return buf.copyOf(n)
    }

    private fun InputStream.readText(): String = readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")

    private class NonClosing(input: InputStream) : FilterInputStream(input) {
        override fun close() = Unit
    }

    private class LimitedInputStream(input: InputStream, private val max: Long, private val name: String) :
        FilterInputStream(input) {
        private var total = 0L

        override fun read(): Int = super.read().also { if (it >= 0) count(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
            if (it >
                0
            ) {
                count(it)
            }
        }

        private fun count(n: Int) {
            total += n
            if (total > max) throw ImportTooLargeException("$name passa de ${max / MB} MB")
        }
    }

    companion object {
        private const val MB = 1024L * 1024
        const val DEFAULT_MAX_ENTRY_BYTES = 64 * MB
        const val DEFAULT_MAX_ZIP_ENTRIES = 10_000
        const val DEFAULT_MAX_VISITS = 200_000
        private const val BUFFER = 64 * 1024
        private const val SNIFF_BYTES = 4096
        private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val ZIP_CANDIDATES = setOf("html", "json", "csv")
    }
}
