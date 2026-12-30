namespace SearchMaster.Core.Security;

/// <summary>Permissões de extensão em linguagem comum, das mais sensíveis para as menos. Mesmos textos do Android.</summary>
public static class ExtensionPermissions
{
    private const string AllSites = "Ler e alterar dados em todos os sites, inclusive senhas digitadas";
    private const int MaxHosts = 5;

    private static readonly (string Name, string Text)[] Texts =
    [
        ("nativeMessaging", "Trocar mensagens com programas do computador"),
        ("debugger", "Controlar páginas como um depurador, com acesso total a elas"),
        ("webRequestBlocking", "Bloquear ou alterar o tráfego dos sites"),
        ("declarativeNetRequest", "Bloquear conteúdo em qualquer página"),
        ("webRequest", "Ver os endereços que as páginas acessam"),
        ("proxy", "Desviar o tráfego do navegador por outro servidor"),
        ("cookies", "Ler e alterar cookies, inclusive os de login"),
        ("history", "Ler o histórico de navegação"),
        ("browsingData", "Apagar dados de navegação"),
        ("tabs", "Ver o endereço e o título das abas abertas"),
        ("webNavigation", "Acompanhar cada página que você abre"),
        ("scripting", "Inserir código nas páginas permitidas"),
        ("clipboardRead", "Ler a área de transferência"),
        ("clipboardWrite", "Escrever na área de transferência"),
        ("geolocation", "Saber sua localização"),
        ("downloads", "Baixar arquivos e ver os downloads"),
        ("management", "Ver e controlar outras extensões"),
        ("privacy", "Mudar configurações de privacidade"),
        ("bookmarks", "Ler e alterar favoritos"),
        ("notifications", "Mostrar notificações"),
        ("unlimitedStorage", "Guardar dados sem limite de espaço"),
    ];

    /// <summary>Permissões inofensivas (storage, alarms, menus…) ficam de fora para não esconder as que importam.</summary>
    public static IReadOnlyList<string> Describe(IReadOnlyCollection<string> permissions, IReadOnlyCollection<string> origins)
    {
        var all = permissions.Where(IsHost).Concat(origins).Distinct().ToList();
        var hosts = all.Select(HostPart).Select(h => h.StartsWith("*.", StringComparison.Ordinal) ? h[2..] : h).Where(h => h.Length > 0).Distinct().ToList();
        var result = new List<string>();
        if (all.Any(p => p == "<all_urls>" || HostPart(p) == "*"))
        {
            result.Add(AllSites);
        }
        else if (hosts.Count > 0)
        {
            var more = hosts.Count > MaxHosts ? $" e mais {hosts.Count - MaxHosts}" : "";
            result.Add($"Ler e alterar dados em {string.Join(", ", hosts.Take(MaxHosts))}{more}");
        }
        result.AddRange(Texts.Where(t => permissions.Contains(t.Name)).Select(t => t.Text));
        return result;
    }

    private static bool IsHost(string value) => value == "<all_urls>" || value.Contains("://", StringComparison.Ordinal);

    private static string HostPart(string pattern)
    {
        var start = pattern.IndexOf("://", StringComparison.Ordinal);
        if (start < 0) return "";
        start += 3;
        var end = pattern.IndexOf('/', start);
        return end < 0 ? pattern[start..] : pattern[start..end];
    }
}
