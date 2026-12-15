namespace SearchMaster.Core.Browsing;

/// <summary>Formatação de URL para exibição. Nunca usar o resultado para navegar.</summary>
public static class UrlDisplay
{
    public const string HomeUrl = "about:blank";

    public static bool IsHome(string? url) => string.IsNullOrWhiteSpace(url) || url == HomeUrl;

    /// <summary>Host sem "www." (ex.: "pt.wikipedia.org"); URL crua se não houver host.</summary>
    public static string Host(string? url)
    {
        if (IsHome(url)) return "";
        return Uri.TryCreate(url, UriKind.Absolute, out var u) && u.Host.Length > 0
            ? (u.Host.StartsWith("www.", StringComparison.OrdinalIgnoreCase) ? u.Host[4..] : u.Host)
            : url!;
    }

    /// <summary>Primeira letra do host, para o monograma da aba.</summary>
    public static string Monogram(string? url)
    {
        foreach (var c in Host(url))
            if (char.IsLetterOrDigit(c)) return char.ToUpperInvariant(c).ToString();
        return "•";
    }

    public static bool IsSecure(string? url) => url?.StartsWith("https://", StringComparison.OrdinalIgnoreCase) == true;
}
