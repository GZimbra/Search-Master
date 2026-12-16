using SearchMaster.Core.Data;
using SearchMaster.Core.Importing;

namespace SearchMaster.Core.Tests;

public sealed class DatabaseTests : IDisposable
{
    private readonly string _path = Path.Combine(Path.GetTempPath(), $"smtest-{Guid.NewGuid():N}.db");

    private sealed class XorProtector : ISecretProtector
    {
        public byte[] Protect(byte[] plain) => plain.Select(b => (byte)(b ^ 0x5A)).ToArray();
        public byte[] Unprotect(byte[] cipher) => Protect(cipher);
    }

    [Fact]
    public void History_upserts_and_suggests_prefix_first()
    {
        var db = new BrowserDatabase(_path, new XorProtector());
        var t = DateTimeOffset.UtcNow;
        db.RecordVisit("https://www.github.com/", "GitHub", t);
        db.RecordVisit("https://www.github.com/", "", t.AddMinutes(1));
        db.RecordVisit("https://example.com/?q=github", "busca", t);
        db.RecordVisit("javascript:alert(1)", "x", t);
        var all = db.History();
        Assert.Equal(2, all.Count);
        var gh = all.Single(h => h.Url.Contains("github.com/"));
        Assert.Equal(2, gh.VisitCount);
        Assert.Equal("GitHub", gh.Title);
        Assert.Equal("https://www.github.com/", db.SuggestHistory("github")[0].Url);
        Assert.Empty(db.History("100%_"));
    }

    [Fact]
    public void Bookmark_toggle_and_import_dedupe()
    {
        var db = new BrowserDatabase(_path, new XorProtector());
        Assert.True(db.ToggleBookmark("https://a.com", "A"));
        Assert.True(db.IsBookmarked("https://a.com"));
        Assert.False(db.ToggleBookmark("https://a.com", "A"));
        var batch = ImportBatch.Of(
            bookmarks: [new ImportedBookmark("B", "https://b.com", ["X", "Y"], null), new ImportedBookmark("B", "https://b.com", ["X", "Y"], null)],
            logins: [new ImportedLogin("https://b.com", "ana", "segredo", null)]);
        var summary = db.Import(batch);
        Assert.Equal(1, summary.Bookmarks);
        Assert.Equal("X / Y", db.Bookmarks().Single().Folder);
        var login = db.Logins().Single();
        Assert.Equal("segredo", db.RevealPassword(login.Id));
        db.Import(ImportBatch.Of(logins: [new ImportedLogin("https://b.com", "ana", "nova", "n")]));
        Assert.Equal("nova", db.RevealPassword(db.Logins().Single().Id));
    }

    [Fact]
    public void Settings_roundtrip()
    {
        var store = new SettingsStore(_path + ".json");
        store.Save(new AppSettings { SearchEngine = "ddg", OpenTabs = ["https://a.com"] });
        var s = store.Load();
        Assert.Equal("ddg", s.SearchEngine);
        Assert.Equal(["https://a.com"], s.OpenTabs);
        File.Delete(_path + ".json");
    }

    public void Dispose()
    {
        Microsoft.Data.Sqlite.SqliteConnection.ClearAllPools();
        foreach (var f in new[] { _path, _path + "-wal", _path + "-shm" })
            if (File.Exists(f)) File.Delete(f);
    }
}
