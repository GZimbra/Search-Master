using System.IO.Compression;
using System.Text;
using SearchMaster.Core.Importing;

namespace SearchMaster.Core.Tests;

public class ImporterTests
{
    private const string BookmarksHtml = """
        <!DOCTYPE NETSCAPE-Bookmark-file-1>
        <META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
        <TITLE>Bookmarks</TITLE>
        <H1>Bookmarks</H1>
        <DL><p>
            <DT><H3 ADD_DATE="1700000000">Barra de favoritos</H3>
            <DL><p>
                <DT><A HREF="https://github.com/" ADD_DATE="1700000001">GitHub</A>
                <DT><H3>Dev &amp; Docs</H3>
                <DL><p>
                    <DT><A HREF="https://learn.microsoft.com/?a=1&amp;b=2">Learn</A>
                </DL><p>
                <DT><A HREF="javascript:alert(1)">bookmarklet</A>
            </DL><p>
            <DT><A HREF='https://example.com'></A>
        </DL><p>
        """;

    [Fact]
    public void Netscape_parses_folders_entities_and_skips_unsafe()
    {
        var b = NetscapeBookmarkParser.Parse(BookmarksHtml);
        Assert.Equal(3, b.Bookmarks.Count);
        Assert.Equal(1, b.Skipped);
        Assert.Equal(["Barra de favoritos"], b.Bookmarks[0].Folders);
        Assert.Equal(DateTimeOffset.FromUnixTimeSeconds(1700000001), b.Bookmarks[0].AddedAt);
        Assert.Equal("https://learn.microsoft.com/?a=1&b=2", b.Bookmarks[1].Url);
        Assert.Equal(["Barra de favoritos", "Dev & Docs"], b.Bookmarks[1].Folders);
        Assert.Empty(b.Bookmarks[2].Folders);
        Assert.Equal("https://example.com", b.Bookmarks[2].Title);
    }

    [Fact]
    public void Csv_handles_quotes_newlines_and_android_entries()
    {
        const string csv = "\uFEFFname,url,username,password,note\r\n"
            + "site,https://User:x@Exemplo.com:443/login,ana,\"p,\"\"w\nd\",\r\n"
            + "app,android://abc@com.app,bob,123,\r\n"
            + "alt,http://exemplo.com:8080/,carl,s3,obs\r\n";
        var b = PasswordCsvParser.Parse(csv);
        Assert.Equal(2, b.Logins.Count);
        Assert.Equal(1, b.Skipped);
        Assert.Equal(new ImportedLogin("https://exemplo.com", "ana", "p,\"w\nd", null), b.Logins[0]);
        Assert.Equal("http://exemplo.com:8080", b.Logins[1].Origin);
        Assert.Equal("obs", b.Logins[1].Note);
    }

    [Fact]
    public void Takeout_history_reads_number_and_string_timestamps()
    {
        const string json = """{"Browser History":[{"url":"https://a.com","title":"A","time_usec":1700000000000000},{"url":"https://b.com","title":null,"time_usec":"1700000000000000"},{"url":"chrome://x","time_usec":1}]}""";
        var b = TakeoutHistoryParser.Parse(new MemoryStream(Encoding.UTF8.GetBytes(json)));
        Assert.Equal(2, b.Visits.Count);
        Assert.Equal(1, b.Skipped);
        Assert.Equal("", b.Visits[1].Title);
    }

    [Fact]
    public void Reader_detects_zip_and_ignores_unknown_entries()
    {
        using var ms = new MemoryStream();
        using (var zip = new ZipArchive(ms, ZipArchiveMode.Create, leaveOpen: true))
        {
            Write(zip, "Takeout/Chrome/Favoritos.html", BookmarksHtml);
            Write(zip, "Takeout/Chrome/Autofill.json", "{\"Autofill\":[]}");
            Write(zip, "Takeout/Chrome/BrowserHistory.json", """{"Browser History":[{"url":"https://a.com","title":"A","time_usec":1700000000000000}]}""");
        }
        ms.Position = 0;
        var b = new ChromeExportReader().Read(ms);
        Assert.Equal(3, b.Bookmarks.Count);
        Assert.Single(b.Visits);
    }

    [Fact]
    public void Reader_rejects_oversized_entry()
    {
        var big = "name,url,username,password\n" + new string('x', 5000);
        Assert.Throws<ImportTooLargeException>(() => new ChromeExportReader(maxEntryBytes: 1000).Read(new MemoryStream(Encoding.UTF8.GetBytes(big))));
    }

    [Fact]
    public void Reader_rejects_unknown_format()
    {
        Assert.Throws<ImportException>(() => new ChromeExportReader().Read(new MemoryStream("olá"u8.ToArray())));
    }

    [Fact]
    public void Chrome_bookmarks_json_walks_roots_and_converts_webkit_time()
    {
        const string json = """
            {"roots":{
              "bookmark_bar":{"type":"folder","name":"Bookmarks bar","children":[
                {"type":"url","name":"G","url":"https://g.com","date_added":"13345000000000000"},
                {"type":"folder","name":"Pasta","children":[{"type":"url","name":"","url":"https://h.com"}]}]},
              "other":{"type":"folder","children":[{"type":"url","name":"js","url":"javascript:void 0"}]},
              "sync_transaction_version":"1"}}
            """;
        var b = LocalBrowserProfiles.ParseBookmarksJson(Encoding.UTF8.GetBytes(json));
        Assert.Equal(2, b.Bookmarks.Count);
        Assert.Equal(1, b.Skipped);
        Assert.Equal(["Barra de favoritos", "Pasta"], b.Bookmarks[1].Folders);
        Assert.Equal("https://h.com", b.Bookmarks[1].Title);
        Assert.Equal(2023, b.Bookmarks[0].AddedAt!.Value.Year);
    }

    private static void Write(ZipArchive zip, string name, string content)
    {
        using var s = zip.CreateEntry(name).Open();
        s.Write(Encoding.UTF8.GetBytes(content));
    }
}
