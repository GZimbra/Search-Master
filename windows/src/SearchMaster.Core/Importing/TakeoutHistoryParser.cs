using System.Text.Json;

namespace SearchMaster.Core.Importing;

/// <summary>
/// <c>Chrome/BrowserHistory.json</c> do Google Takeout: <c>{"Browser History": [{"title","url","time_usec"}]}</c>.
/// </summary>
public static class TakeoutHistoryParser
{
    private const string Key = "Browser History";

    public static bool LooksLikeHistory(string head) =>
        head.TrimStart().StartsWith('{') && head.Contains($"\"{Key}\"", StringComparison.Ordinal);

    public static ImportBatch Parse(Stream json, int limit = int.MaxValue)
    {
        JsonDocument doc;
        try
        {
            doc = JsonDocument.Parse(json, new JsonDocumentOptions { AllowTrailingCommas = true, MaxDepth = 16 });
        }
        catch (JsonException e)
        {
            throw new ImportException($"Histórico corrompido: {e.Message}", e);
        }
        using (doc)
        {
            if (doc.RootElement.ValueKind != JsonValueKind.Object
                || !doc.RootElement.TryGetProperty(Key, out var list)
                || list.ValueKind != JsonValueKind.Array)
                throw new ImportException($"JSON sem a lista \"{Key}\"");

            var visits = new List<ImportedVisit>();
            var skipped = 0;
            foreach (var e in list.EnumerateArray())
            {
                var visit = ReadVisit(e);
                if (visit is not null && visits.Count < limit) visits.Add(visit);
                else skipped++;
            }
            return ImportBatch.Of(visits: visits, skipped: skipped);
        }
    }

    private static ImportedVisit? ReadVisit(JsonElement e)
    {
        if (e.ValueKind != JsonValueKind.Object) return null;
        var url = e.TryGetProperty("url", out var u) && u.ValueKind == JsonValueKind.String ? u.GetString() : null;
        var title = e.TryGetProperty("title", out var t) && t.ValueKind == JsonValueKind.String ? t.GetString() ?? "" : "";
        long usec = 0;
        if (e.TryGetProperty("time_usec", out var ts))
        {
            if (ts.ValueKind == JsonValueKind.Number) ts.TryGetInt64(out usec);
            else if (ts.ValueKind == JsonValueKind.String) _ = long.TryParse(ts.GetString(), out usec);
        }
        if (url is null || usec <= 0 || !UrlRules.IsImportable(url)) return null;
        return new ImportedVisit(url, title, DateTimeOffset.FromUnixTimeMilliseconds(usec / 1000));
    }
}
