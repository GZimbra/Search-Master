namespace SearchMaster.Core.Importing;

/// <summary>
/// Só http/https entram. Bookmarklets (javascript:), chrome://, file: e data: são descartados:
/// a barra de endereço também nunca os abre.
/// </summary>
public static class UrlRules
{
    private const int MaxUrlLength = 8192;

    public static bool IsImportable(string url) => url.Length <= MaxUrlLength && WebUri(url) is not null;

    /// <summary><c>https://user:x@Exemplo.com:443/login?a=1</c> → <c>https://exemplo.com</c>. Null se não for http(s).</summary>
    public static string? Origin(string url)
    {
        var uri = WebUri(url.Trim());
        if (uri is null) return null;
        var port = uri.IsDefaultPort ? "" : $":{uri.Port}";
        return $"{uri.Scheme.ToLowerInvariant()}://{uri.Host.ToLowerInvariant()}{port}";
    }

    private static Uri? WebUri(string url) =>
        Uri.TryCreate(url, UriKind.Absolute, out var uri)
        && (uri.Scheme == Uri.UriSchemeHttp || uri.Scheme == Uri.UriSchemeHttps)
        && !string.IsNullOrEmpty(uri.Host)
            ? uri
            : null;
}
