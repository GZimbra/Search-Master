namespace SearchMaster.Core.Browsing;

/// <summary>Atalho da página inicial (nome + endereço), editável pelo usuário.</summary>
public sealed class QuickLinkItem
{
    public string Name { get; set; } = "";
    public string Url { get; set; } = "";
}

public static class QuickLinks
{
    public const int Max = 16;

    public static IReadOnlyList<QuickLinkItem> Defaults { get; } =
    [
        new() { Name = "Wikipedia", Url = "https://pt.wikipedia.org" },
        new() { Name = "GitHub", Url = "https://github.com" },
        new() { Name = "YouTube", Url = "https://www.youtube.com" },
        new() { Name = "Google", Url = "https://www.google.com" },
        new() { Name = "G1", Url = "https://g1.globo.com" },
        new() { Name = "Mapas", Url = "https://www.openstreetmap.org" },
        new() { Name = "Hacker News", Url = "https://news.ycombinator.com" },
        new() { Name = "Reddit", Url = "https://www.reddit.com" },
    ];

    /// <summary>Cópia editável: a lista salva ou, se não houver, a padrão.</summary>
    public static List<QuickLinkItem> Load(List<QuickLinkItem>? saved) =>
        (saved ?? Defaults).Where(q => q.Url.Length > 0).Take(Max).Select(q => new QuickLinkItem { Name = q.Name, Url = q.Url }).ToList();

    /// <summary>
    /// Normaliza o que o usuário digitou. Endereço vira URL (github.com → https://github.com); nome vazio
    /// vira o host. Null se o endereço for vazio ou só texto de busca sem domínio.
    /// </summary>
    public static QuickLinkItem? Normalize(string name, string address, SearchEngine engine)
    {
        var raw = address.Trim();
        if (raw.Length == 0) return null;
        var url = AddressInput.ToUrl(raw, engine);
        if (UrlDisplay.IsHome(url)) return null;
        var n = name.Trim();
        if (n.Length == 0)
        {
            var host = UrlDisplay.Host(url);
            n = host.Length == 0 ? raw : char.ToUpperInvariant(host[0]) + host[1..];
        }
        if (n.Length > 40) n = n[..40];
        return new QuickLinkItem { Name = n, Url = url };
    }

    /// <summary>Move o item <paramref name="index"/> em <paramref name="delta"/> posições (limitado às bordas).</summary>
    public static void Move(List<QuickLinkItem> list, int index, int delta)
    {
        if (index < 0 || index >= list.Count) return;
        var target = Math.Clamp(index + delta, 0, list.Count - 1);
        if (target == index) return;
        var item = list[index];
        list.RemoveAt(index);
        list.Insert(target, item);
    }
}
