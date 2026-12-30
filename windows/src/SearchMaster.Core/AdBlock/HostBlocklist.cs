namespace SearchMaster.Core.AdBlock;

/// <summary>
/// Bloqueio por domínio (formato hosts / lista de domínios). Casa o host e todos os sufixos:
/// "a.b.doubleclick.net" bate com "doubleclick.net". Lookup O(rótulos) em HashSet, sem regex,
/// porque roda para cada requisição da página.
/// </summary>
public sealed class HostBlocklist
{
    private readonly HashSet<string> _domains;
    private readonly HashSet<string> _allow;

    public HostBlocklist(IEnumerable<string> domains, IEnumerable<string>? allow = null)
    {
        _domains = new HashSet<string>(domains, StringComparer.OrdinalIgnoreCase);
        _allow = new HashSet<string>(allow ?? [], StringComparer.OrdinalIgnoreCase);
    }

    public int Count => _domains.Count;

    public IReadOnlyCollection<string> AllowedDomains => _allow;

    /// <summary>Domínios sem os que já estão cobertos por um pai na lista: "ads.x.com" sobra se "x.com" está lá.</summary>
    public IEnumerable<string> TopDomains() =>
        _domains.Where(d => d.IndexOf('.', StringComparison.Ordinal) is var dot && (dot < 0 || !Matches(_domains, d[(dot + 1)..])));

    public static HostBlocklist Empty { get; } = new([]);

    /// <summary>Aceita "0.0.0.0 dominio", "127.0.0.1 dominio", "dominio" e "||dominio^" (Adblock simples). Comentários com #/!.</summary>
    public static HostBlocklist Parse(TextReader reader, IEnumerable<string>? allow = null)
    {
        var set = new List<string>(capacity: 200_000);
        string? line;
        while ((line = reader.ReadLine()) is not null)
        {
            var s = line.AsSpan().Trim();
            if (s.IsEmpty || s[0] is '#' or '!' or '[') continue;
            var hash = s.IndexOf('#');
            if (hash >= 0) s = s[..hash].TrimEnd();
            if (s.StartsWith("||") && s.EndsWith("^")) s = s[2..^1];
            else
            {
                var space = s.IndexOfAny(' ', '\t');
                if (space >= 0)
                {
                    var ip = s[..space];
                    if (ip is not ("0.0.0.0" or "127.0.0.1" or "::" or "::1")) continue;
                    s = s[(space + 1)..].Trim();
                }
            }
            if (s.IsEmpty || s.IndexOfAny('/', '*', ' ') >= 0) continue;
            var host = s.ToString();
            if (host is "localhost" or "localhost.localdomain" or "local" or "broadcasthost" or "0.0.0.0") continue;
            set.Add(host);
        }
        return new HostBlocklist(set, allow);
    }

    public bool IsBlocked(string host)
    {
        if (host.Length == 0) return false;
        if (Matches(_allow, host)) return false;
        return Matches(_domains, host);
    }

    public bool IsBlockedUrl(string url) =>
        Uri.TryCreate(url, UriKind.Absolute, out var u) && (u.Scheme == Uri.UriSchemeHttp || u.Scheme == Uri.UriSchemeHttps) && IsBlocked(u.IdnHost);

    private static bool Matches(HashSet<string> set, string host)
    {
        if (set.Count == 0) return false;
        var lookup = set.GetAlternateLookup<ReadOnlySpan<char>>();
        var span = host.AsSpan().TrimEnd('.');
        while (true)
        {
            if (lookup.Contains(span)) return true;
            var dot = span.IndexOf('.');
            if (dot < 0) return false;
            span = span[(dot + 1)..];
        }
    }
}
