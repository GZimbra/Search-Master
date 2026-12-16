using System.Text.Json;
using Microsoft.Data.Sqlite;

namespace SearchMaster.Core.Importing;

/// <summary>Perfil de um navegador Chromium instalado (Chrome, Edge, Brave).</summary>
public sealed record BrowserProfile(string Browser, string Name, string Directory)
{
    public string Label => $"{Browser} — {Name}";

    public override string ToString() => Label;
}

/// <summary>
/// Importação direta do disco: lê <c>Bookmarks</c> (JSON) e <c>History</c> (SQLite) do perfil.
/// Senhas não: desde o Chrome 127 elas usam criptografia vinculada ao app (App-Bound Encryption),
/// que só o próprio Chrome abre. Para senhas, o caminho é o CSV exportado em chrome://password-manager.
/// </summary>
public static class LocalBrowserProfiles
{
    private static readonly (string Browser, string RelativePath)[] Known =
    [
        ("Chrome", @"Google\Chrome\User Data"),
        ("Edge", @"Microsoft\Edge\User Data"),
        ("Brave", @"BraveSoftware\Brave-Browser\User Data"),
    ];

    /// <summary>Microssegundos entre 1601-01-01 (época do WebKit/Windows) e 1970-01-01.</summary>
    private const long WebKitEpochOffsetUs = 11_644_473_600_000_000L;

    public static IReadOnlyList<BrowserProfile> Discover(string? localAppData = null)
    {
        localAppData ??= Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        var result = new List<BrowserProfile>();
        foreach (var (browser, rel) in Known)
        {
            var root = Path.Combine(localAppData, rel);
            if (!System.IO.Directory.Exists(root)) continue;
            var names = ProfileNames(Path.Combine(root, "Local State"));
            foreach (var dir in System.IO.Directory.EnumerateDirectories(root))
            {
                if (!File.Exists(Path.Combine(dir, "Bookmarks")) && !File.Exists(Path.Combine(dir, "History"))) continue;
                var id = Path.GetFileName(dir);
                result.Add(new BrowserProfile(browser, names.GetValueOrDefault(id, id), dir));
            }
        }
        return result;
    }

    private static Dictionary<string, string> ProfileNames(string localStatePath)
    {
        var map = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        try
        {
            using var doc = JsonDocument.Parse(File.ReadAllBytes(localStatePath));
            if (doc.RootElement.TryGetProperty("profile", out var p) && p.TryGetProperty("info_cache", out var cache))
                foreach (var prop in cache.EnumerateObject())
                    if (prop.Value.TryGetProperty("name", out var n) && n.GetString() is { Length: > 0 } name)
                        map[prop.Name] = name;
        }
        catch (Exception e) when (e is IOException or JsonException or UnauthorizedAccessException) { }
        return map;
    }

    public static ImportBatch Read(BrowserProfile profile, int maxVisits = ChromeExportReader.DefaultMaxVisits)
    {
        var batch = ImportBatch.Empty;
        var bookmarks = Path.Combine(profile.Directory, "Bookmarks");
        if (File.Exists(bookmarks)) batch += ParseBookmarksJson(ReadShared(bookmarks));
        var history = Path.Combine(profile.Directory, "History");
        if (File.Exists(history)) batch += ReadHistory(history, maxVisits);
        return batch;
    }

    /// <summary>Lê com compartilhamento total: o navegador pode estar aberto segurando o arquivo.</summary>
    private static byte[] ReadShared(string path)
    {
        try
        {
            using var fs = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            using var ms = new MemoryStream();
            fs.CopyTo(ms);
            return ms.ToArray();
        }
        catch (IOException e)
        {
            throw new ImportException($"Não foi possível ler {Path.GetFileName(path)}. Feche o navegador e tente de novo.", e);
        }
    }

    public static ImportBatch ParseBookmarksJson(byte[] json)
    {
        using var doc = JsonDocument.Parse(json, new JsonDocumentOptions { MaxDepth = 256 });
        if (!doc.RootElement.TryGetProperty("roots", out var roots)) throw new ImportException("Bookmarks sem \"roots\"");
        var result = new List<ImportedBookmark>();
        var skipped = 0;
        foreach (var root in roots.EnumerateObject())
        {
            if (root.Value.ValueKind != JsonValueKind.Object) continue;
            var rootName = root.Name switch
            {
                "bookmark_bar" => "Barra de favoritos",
                "other" => "Outros favoritos",
                "synced" => "Favoritos do celular",
                _ => root.Name,
            };
            Walk(root.Value, [rootName], result, ref skipped);
        }
        return ImportBatch.Of(bookmarks: result, skipped: skipped);
    }

    private static void Walk(JsonElement node, List<string> path, List<ImportedBookmark> result, ref int skipped)
    {
        if (!node.TryGetProperty("children", out var children) || children.ValueKind != JsonValueKind.Array) return;
        foreach (var child in children.EnumerateArray())
        {
            var type = child.TryGetProperty("type", out var t) ? t.GetString() : null;
            var name = child.TryGetProperty("name", out var n) ? n.GetString() ?? "" : "";
            if (type == "folder")
            {
                Walk(child, [.. path, name], result, ref skipped);
                continue;
            }
            var url = child.TryGetProperty("url", out var u) ? u.GetString() ?? "" : "";
            if (!UrlRules.IsImportable(url))
            {
                skipped++;
                continue;
            }
            DateTimeOffset? added = child.TryGetProperty("date_added", out var d)
                && long.TryParse(d.GetString(), out var webkitUs) && webkitUs > WebKitEpochOffsetUs
                    ? DateTimeOffset.FromUnixTimeMilliseconds((webkitUs - WebKitEpochOffsetUs) / 1000)
                    : null;
            result.Add(new ImportedBookmark(name.Length == 0 ? url : name, url, path, added));
        }
    }

    private static ImportBatch ReadHistory(string path, int maxVisits)
    {
        // Cópia temporária: o navegador aberto mantém o banco travado para escrita.
        var temp = Path.Combine(Path.GetTempPath(), $"sm-history-{Guid.NewGuid():N}.db");
        try
        {
            File.WriteAllBytes(temp, ReadShared(path));
            return ReadHistoryDb(temp, maxVisits);
        }
        finally
        {
            SqliteConnection.ClearAllPools();
            try { File.Delete(temp); } catch (IOException) { }
        }
    }

    internal static ImportBatch ReadHistoryDb(string dbPath, int maxVisits)
    {
        var visits = new List<ImportedVisit>();
        var skipped = 0;
        using var conn = new SqliteConnection(new SqliteConnectionStringBuilder
        {
            DataSource = dbPath,
            Mode = SqliteOpenMode.ReadOnly,
            Pooling = false,
        }.ToString());
        conn.Open();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT url, title, last_visit_time FROM urls WHERE hidden = 0 ORDER BY last_visit_time DESC LIMIT $max";
        cmd.Parameters.AddWithValue("$max", maxVisits);
        using var r = cmd.ExecuteReader();
        while (r.Read())
        {
            var url = r.IsDBNull(0) ? "" : r.GetString(0);
            var webkitUs = r.IsDBNull(2) ? 0 : r.GetInt64(2);
            if (!UrlRules.IsImportable(url) || webkitUs <= WebKitEpochOffsetUs)
            {
                skipped++;
                continue;
            }
            visits.Add(new ImportedVisit(url, r.IsDBNull(1) ? "" : r.GetString(1),
                DateTimeOffset.FromUnixTimeMilliseconds((webkitUs - WebKitEpochOffsetUs) / 1000)));
        }
        return ImportBatch.Of(visits: visits, skipped: skipped);
    }
}
