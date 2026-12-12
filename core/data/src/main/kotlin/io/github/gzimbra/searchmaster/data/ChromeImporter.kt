package io.github.gzimbra.searchmaster.data

import androidx.room.withTransaction
import io.github.gzimbra.searchmaster.importer.ChromeExportReader
import io.github.gzimbra.searchmaster.importer.ImportBatch
import io.github.gzimbra.searchmaster.importer.ImportException
import java.io.IOException
import java.io.InputStream
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Contagem do que entrou de fato (duplicatas não contam). */
data class ImportReport(val bookmarks: Int, val visits: Int, val logins: Int, val skipped: Int, val duplicates: Int)

class ChromeImporter(
    private val db: SearchMasterDatabase,
    private val bookmarks: BookmarkRepository,
    private val history: HistoryRepository,
    private val logins: LoginRepository,
    private val reader: ChromeExportReader = ChromeExportReader()
) {
    /** @throws ImportException com mensagem pronta para o usuário. */
    suspend fun import(open: () -> InputStream): ImportReport = withContext(Dispatchers.IO) {
        val batch = try {
            open().use(reader::read)
        } catch (e: IOException) {
            throw ImportException("Não foi possível ler o arquivo: ${e.message}", e)
        }
        if (batch.isEmpty) throw ImportException("O arquivo não tem favoritos, histórico nem senhas")
        save(batch)
    }

    private suspend fun save(batch: ImportBatch): ImportReport {
        val now = System.currentTimeMillis()
        // Cifra fora da transação: o Keystore pode levar dezenas de ms por chamada em StrongBox.
        val sealed = batch.logins.map { l ->
            val s = logins.seal(l.origin, l.password)
            LoginEntity(
                origin = l.origin,
                host = URI(l.origin).host,
                username = l.username,
                iv = s.iv,
                ciphertext = s.ciphertext,
                createdAt = now
            )
        }
        return db.withTransaction {
            val b = bookmarks.insertAll(
                batch.bookmarks.map {
                    BookmarkEntity(
                        title = it.title,
                        url = it.url,
                        folder = it.folders.joinToString(BookmarkRepository.FOLDER_SEPARATOR),
                        addedAt = it.addedAtMillis ?: now
                    )
                }
            )
            val v = history.insertAll(
                batch.visits.map {
                    VisitEntity(url = it.url, title = it.title, visitedAt = it.visitedAtMillis)
                }
            )
            logins.upsertAll(sealed)
            ImportReport(
                bookmarks = b,
                visits = v,
                logins = sealed.size,
                skipped = batch.skipped,
                duplicates = (batch.bookmarks.size - b) + (batch.visits.size - v)
            )
        }
    }
}
