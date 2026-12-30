using System.Net;
using System.Text.RegularExpressions;

namespace SearchMaster.Core.Security;

/// <summary>Ajustes no endereço antes de abrir a página.</summary>
public static partial class LinkRules
{
    /// <summary>Só códigos de clique e campanha que nenhum site usa para funcionar.</summary>
    [GeneratedRegex(@"^(utm_\w+|fbclid|gclid|gbraid|wbraid|dclid|msclkid|yclid|ttclid|twclid|igshid|mc_eid|_hsenc|_hsmi|mkt_tok|vero_id|oly_enc_id|oly_anon_id|srsltid|wickedid)$", RegexOptions.IgnoreCase)]
    private static partial Regex TrackingParam();

    /// <summary>Endereço sem rastreamento, ou null se já está limpo.</summary>
    public static string? Clean(string url)
    {
        if (!url.StartsWith("http", StringComparison.OrdinalIgnoreCase)) return null;
        var start = url.IndexOf('?', StringComparison.Ordinal);
        if (start < 0) return null;
        var end = url.IndexOf('#', start);
        if (end < 0) end = url.Length;
        // Trabalha no texto original: remontar com Uri mudaria a codificação dos outros parâmetros.
        var parts = url[(start + 1)..end].Split('&');
        var kept = parts.Where(p => !TrackingParam().IsMatch(p.Split('=', 2)[0])).ToArray();
        if (kept.Length == parts.Length) return null;
        return url[..start] + (kept.Length > 0 ? "?" + string.Join('&', kept) : "") + url[end..];
    }

    /// <summary>Versão https de um endereço http público, ou null. Rede local fica de fora: roteador não tem HTTPS.</summary>
    public static string? ToHttps(string url)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var u) || u.Scheme != Uri.UriSchemeHttp || !u.IsDefaultPort) return null;
        if (u.IsLoopback || !u.Host.Contains('.', StringComparison.Ordinal) || IPAddress.TryParse(u.Host.Trim('[', ']'), out _)
            || u.Host.EndsWith(".local", StringComparison.OrdinalIgnoreCase)) return null;
        return "https" + url[4..];
    }
}
