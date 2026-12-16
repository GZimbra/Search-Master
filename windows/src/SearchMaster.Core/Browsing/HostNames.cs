namespace SearchMaster.Core.Browsing;

/// <summary>Parsing de host barato para o caminho quente do bloqueio de anúncios (uma chamada por requisição).</summary>
public static class HostNames
{
    /// <summary>Host de "https://user@Host:443/x" em minúsculas, sem alocar Uri. Vazio se não houver host.</summary>
    public static string HostOf(string url)
    {
        var start = url.IndexOf("://", StringComparison.Ordinal);
        if (start <= 0 || start > 6) return "";
        start += 3;
        var end = url.IndexOfAny(['/', '?', '#'], start);
        if (end < 0) end = url.Length;
        if (end <= start) return "";
        var at = url.LastIndexOf('@', end - 1, end - start);
        if (at >= 0) start = at + 1;
        if (start >= end || url[start] == '[') return ""; // IPv6 literal: nunca está em lista de hosts
        var colon = url.IndexOf(':', start, end - start);
        if (colon >= 0) end = colon;
        return end > start ? url[start..end].ToLowerInvariant() : "";
    }

    /// <summary>
    /// "img.g1.globo.com" → "globo.com"; "a.b.com.br" → "b.com.br". Heurística sem Public Suffix List:
    /// 3 rótulos quando o TLD tem 2 letras e o segundo nível até 3 (com.br, co.uk).
    /// </summary>
    public static string SiteOf(string host)
    {
        var last = host.LastIndexOf('.');
        if (last <= 0) return host;
        var second = host.LastIndexOf('.', last - 1);
        if (second < 0) return host;
        var tldLen = host.Length - last - 1;
        var sldLen = last - second - 1;
        if (tldLen == 2 && sldLen <= 3)
        {
            var third = second > 0 ? host.LastIndexOf('.', second - 1) : -1;
            return third < 0 ? host : host[(third + 1)..];
        }
        return host[(second + 1)..];
    }
}
