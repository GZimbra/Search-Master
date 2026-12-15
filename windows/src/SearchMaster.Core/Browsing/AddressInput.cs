using System.Text.RegularExpressions;

namespace SearchMaster.Core.Browsing;

/// <summary>
/// Converte o que o usuário digitou em URL carregável: URL explícita, host sem esquema (vira https)
/// ou termo de busca. Caminhos locais (C:\pasta\doc.pdf, \\servidor\x.html, file:///...) viram file://.
/// Esquemas perigosos (javascript:, data:, vbscript:) nunca saem da barra de endereço.
/// </summary>
public static partial class AddressInput
{
    private static readonly HashSet<string> AllowedSchemes = ["http", "https", "about"];

    [GeneratedRegex("^([a-zA-Z][a-zA-Z0-9+.-]*):")]
    private static partial Regex SchemeRegex();

    [GeneratedRegex(@"^(localhost|[\w-]+(\.[\w-]+)+|\[[0-9a-fA-F:]+])(:\d{1,5})?(/.*)?$")]
    private static partial Regex HostRegex();

    public static string ToUrl(string raw, SearchEngine engine)
    {
        var input = raw.Trim();
        if (input.Length == 0) return UrlDisplay.HomeUrl;
        if (LocalFiles.TryToFileUrl(input, out var fileUrl)) return fileUrl;
        var m = SchemeRegex().Match(input);
        var scheme = m.Success ? m.Groups[1].Value.ToLowerInvariant() : null;
        if (scheme is not null && AllowedSchemes.Contains(scheme) && !input.Contains(' ')) return input;
        // "exemplo.com:8080" casa com o regex de esquema; o de host decide.
        if (!input.Contains(' ') && HostRegex().IsMatch(input)) return "https://" + input;
        return engine.SearchUrl(input);
    }
}

public sealed record SearchEngine(string Id, string Name, string Template, string HomeUrl)
{
    public static readonly SearchEngine Google = new("google", "Google", "https://www.google.com/search?q={searchTerms}", "https://www.google.com");
    public static readonly SearchEngine DuckDuckGo = new("ddg", "DuckDuckGo", "https://duckduckgo.com/?q={searchTerms}", "https://duckduckgo.com");
    public static readonly SearchEngine Bing = new("bing", "Bing", "https://www.bing.com/search?q={searchTerms}", "https://www.bing.com");

    public static IReadOnlyList<SearchEngine> All { get; } = [Google, DuckDuckGo, Bing];

    public static SearchEngine ById(string? id) => All.FirstOrDefault(e => e.Id == id) ?? Google;

    public override string ToString() => Name;

    public string SearchUrl(string terms) => Template.Replace("{searchTerms}", Uri.EscapeDataString(terms), StringComparison.Ordinal);
}
