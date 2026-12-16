using System.Globalization;
using System.Net;
using System.Text.RegularExpressions;

namespace SearchMaster.Core.Importing;

/// <summary>
/// Lê o formato "NETSCAPE-Bookmark-file-1" (Chrome, Edge, Firefox, Takeout). Não é HTML válido
/// (tags sem fechamento), então usamos um scanner de tags: &lt;H3&gt; dá nome à próxima pasta,
/// &lt;DL&gt; entra nela, &lt;/DL&gt; sai, &lt;A HREF&gt; é favorito.
/// </summary>
public static partial class NetscapeBookmarkParser
{
    public const string Signature = "NETSCAPE-Bookmark-file-1";

    [GeneratedRegex("<(/?)([a-zA-Z0-9]+)([^>]*)>")]
    private static partial Regex TagRegex();

    [GeneratedRegex("""([a-zA-Z_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")]
    private static partial Regex AttrRegex();

    public static bool LooksLikeBookmarks(string head) => head.Contains(Signature, StringComparison.OrdinalIgnoreCase);

    public static ImportBatch Parse(string html)
    {
        var result = new List<ImportedBookmark>();
        var path = new List<string>();
        var dlOpensFolder = new Stack<bool>();
        string? pendingFolder = null;
        var skipped = 0;
        var pos = 0;

        while (true)
        {
            var tag = TagRegex().Match(html, pos);
            if (!tag.Success) break;
            pos = tag.Index + tag.Length;
            var name = tag.Groups[2].Value.ToLowerInvariant();
            if (tag.Groups[1].Value == "/")
            {
                if (name == "dl" && dlOpensFolder.Count > 0 && dlOpensFolder.Pop() && path.Count > 0)
                    path.RemoveAt(path.Count - 1);
                continue;
            }
            switch (name)
            {
                case "h3":
                    pendingFolder = TextUntilClose(html, ref pos);
                    break;
                case "dl":
                    // O primeiro <DL> (raiz) não tem <H3>; a barra de favoritos é a primeira pasta.
                    if (pendingFolder is not null) path.Add(pendingFolder);
                    dlOpensFolder.Push(pendingFolder is not null);
                    pendingFolder = null;
                    break;
                case "a":
                    var attrs = Attributes(tag.Groups[3].Value);
                    var title = TextUntilClose(html, ref pos);
                    var href = attrs.TryGetValue("href", out var h) ? WebUtility.HtmlDecode(h).Trim() : "";
                    if (!UrlRules.IsImportable(href))
                    {
                        skipped++;
                        break;
                    }
                    DateTimeOffset? added = attrs.TryGetValue("add_date", out var d)
                        && long.TryParse(d, NumberStyles.Integer, CultureInfo.InvariantCulture, out var secs) && secs > 0
                            ? DateTimeOffset.FromUnixTimeSeconds(secs)
                            : null;
                    result.Add(new ImportedBookmark(title.Length == 0 ? href : title, href, [.. path], added));
                    break;
            }
        }
        return ImportBatch.Of(bookmarks: result, skipped: skipped);
    }

    private static string TextUntilClose(string html, ref int pos)
    {
        var end = html.IndexOf("</", pos, StringComparison.Ordinal);
        if (end < 0) end = html.Length;
        var text = WebUtility.HtmlDecode(html[pos..end]).Trim();
        pos = end;
        return text;
    }

    private static Dictionary<string, string> Attributes(string raw)
    {
        var map = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (Match m in AttrRegex().Matches(raw))
        {
            var value = m.Groups[2].Success ? m.Groups[2].Value : m.Groups[3].Success ? m.Groups[3].Value : m.Groups[4].Value;
            map[m.Groups[1].Value.ToLowerInvariant()] = value;
        }
        return map;
    }
}
