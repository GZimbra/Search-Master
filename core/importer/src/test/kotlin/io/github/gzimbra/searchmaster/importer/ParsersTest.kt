package io.github.gzimbra.searchmaster.importer

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsersTest {
    private val bookmarksHtml = """
        <!DOCTYPE NETSCAPE-Bookmark-file-1>
        <!-- This is an automatically generated file. -->
        <META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
        <TITLE>Bookmarks</TITLE>
        <H1>Bookmarks</H1>
        <DL><p>
            <DT><H3 ADD_DATE="1700000000" PERSONAL_TOOLBAR_FOLDER="true">Barra de favoritos</H3>
            <DL><p>
                <DT><A HREF="https://kotlinlang.org/" ADD_DATE="1700000001" ICON="data:image/png;base64,AAA">Kotlin &amp; Co</A>
                <DT><H3>Trabalho</H3>
                <DL><p>
                    <DT><A HREF="https://github.com/">GitHub</A>
                    <DT><A HREF="javascript:alert(1)">Bookmarklet</A>
                </DL><p>
                <DT><A HREF="https://example.com/?a=1&amp;b=2">Exemplo</A>
            </DL><p>
            <DT><H3>Outros favoritos</H3>
            <DL><p>
                <DT><A HREF="http://intranet.local/">Intranet</A>
            </DL><p>
        </DL><p>
    """.trimIndent()

    @Test
    fun bookmarksKeepFolderTree() {
        val batch = NetscapeBookmarkParser.parse(bookmarksHtml)
        assertEquals(1, batch.skipped)
        assertEquals(
            listOf(
                ImportedBookmark(
                    "Kotlin & Co",
                    "https://kotlinlang.org/",
                    listOf("Barra de favoritos"),
                    1_700_000_001_000
                ),
                ImportedBookmark("GitHub", "https://github.com/", listOf("Barra de favoritos", "Trabalho"), null),
                ImportedBookmark("Exemplo", "https://example.com/?a=1&b=2", listOf("Barra de favoritos"), null),
                ImportedBookmark("Intranet", "http://intranet.local/", listOf("Outros favoritos"), null)
            ),
            batch.bookmarks
        )
    }

    @Test
    @Suppress("StringShouldBeRawString") // \r\n explícito é o ponto do teste.
    fun passwordsCsvWithQuotesAndAndroidEntries() {
        val csv = "name,url,username,password,note\r\n" +
            "github.com,https://github.com/login,ana,\"p,a\"\"ss\",\"linha1\nlinha2\"\r\n" +
            "app,android://hash@com.app/,ana,x,\r\n" +
            "Exemplo,https://Exemplo.com:443/x,bob,123,\r\n"
        val batch = PasswordCsvParser.parse(csv)
        assertEquals(1, batch.skipped)
        assertEquals(
            listOf(
                ImportedLogin("https://github.com", "ana", "p,a\"ss", "linha1\nlinha2"),
                ImportedLogin("https://exemplo.com", "bob", "123", null)
            ),
            batch.logins
        )
    }

    @Test
    fun takeoutHistory() {
        val json = """{"Browser History":[
            {"favicon_url":"x","page_transition":"LINK","title":"Wiki","url":"https://pt.wikipedia.org/","client_id":"c","time_usec":1700000000123456},
            {"title":"chrome","url":"chrome://settings","time_usec":1},
            {"title":"sem hora","url":"https://a.com"}
        ], "Outro": {"x": [1,2]}}"""
        val batch = TakeoutHistoryParser.parse(json.reader())
        assertEquals(listOf(ImportedVisit("https://pt.wikipedia.org/", "Wiki", 1_700_000_000_123)), batch.visits)
        assertEquals(2, batch.skipped)
    }

    @Test
    fun takeoutZipIsDetectedByContent() {
        val zip = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { z ->
                z.putNextEntry(ZipEntry("Takeout/Chrome/Favoritos.html"))
                z.write(bookmarksHtml.toByteArray())
                z.putNextEntry(ZipEntry("Takeout/Chrome/Histórico.json"))
                z.write("""{"Browser History":[{"title":"A","url":"https://a.com/","time_usec":5000}]}""".toByteArray())
                z.putNextEntry(ZipEntry("Takeout/Chrome/Autofill.json"))
                z.write("""{"Autofill Profile":[]}""".toByteArray())
                z.putNextEntry(ZipEntry("Takeout/arquivo_browser.html"))
                z.write("<html>índice</html>".toByteArray())
            }
        }.toByteArray()
        val batch = ChromeExportReader().read(zip.inputStream())
        assertEquals(4, batch.bookmarks.size)
        assertEquals(listOf(ImportedVisit("https://a.com/", "A", 5)), batch.visits)
    }

    @Test(expected = ImportTooLargeException::class)
    fun oversizedFileIsRejected() {
        ChromeExportReader(maxEntryBytes = 100).read(bookmarksHtml.toByteArray().inputStream())
    }

    @Test(expected = ImportException::class)
    fun unknownFormatIsRejected() {
        ChromeExportReader().read("qualquer coisa".toByteArray().inputStream())
    }

    @Test
    fun originNormalization() {
        assertEquals("http://a.com:8080", UrlRules.origin("http://user@A.com:8080/x"))
        assertTrue(UrlRules.origin("ftp://a.com") == null)
    }
}
