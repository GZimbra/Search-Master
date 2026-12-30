using System.IO;
using System.Net.Http;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Windows;
using System.Windows.Interop;
using Microsoft.Web.WebView2.Core;
using SearchMaster.Core.Security;

namespace SearchMaster.App.Services.Security;

/// <summary>
/// Painel de segurança: página embutida no app, numa aba com perfil próprio. O perfil separado é proposital:
/// extensões valem por perfil, então nenhuma extensão instalada consegue ler ou clicar no painel.
/// </summary>
public sealed class SecurityPanel
{
    /// <summary>".invalid" nunca resolve em DNS: fora da aba do painel este endereço não abre nada.</summary>
    public const string Origin = "https://painel.agora.invalid";

    private const string Headers = "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n"
        + "Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; form-action 'none'; base-uri 'none'; frame-ancestors 'none'";

    private static readonly HashSet<string> FetchHosts =
        ["rdap.org", "crt.sh", "cloudflare-dns.com", "archive.org", "web.archive.org", "internetdb.shodan.io", "ipwho.is", "api.pwnedpasswords.com"];

    private static readonly HashSet<string> FetchPaths = ["/robots.txt", "/.well-known/security.txt", "/sitemap.xml"];

    private readonly MainWindow _window;
    private CoreWebView2Controller? _profileHost;
    private Task<CoreWebView2>? _profileTask;

    public ExtensionManager Extensions { get; }
    public bool CaptureResponses { get; private set; }

    private AppServices Services => _window.Services;

    public SecurityPanel(MainWindow window)
    {
        _window = window;
        Extensions = new ExtensionManager(AppServices.CurrentDataDir, window.Services.RuntimeVersion, ProfileAsync, Confirm, ClosePages);
    }

    /// <summary>Com o painel aberto, todas as abas registram o tráfego.</summary>
    public bool IsOpen => _window.Tabs.Any(t => t.IsPanel);

    public void UpdateRecording()
    {
        foreach (var t in _window.Tabs) t.Monitor?.SetRecording(IsOpen);
    }

    public static bool IsPanelUrl(string url) => url.StartsWith(Origin + "/", StringComparison.OrdinalIgnoreCase);

    /// <summary>Abre o painel apontado para a página atual. Só existe uma aba do painel.</summary>
    public void Open(string section = "")
    {
        var page = _window.SelectedTab is { IsPanel: false, IsHome: false } t ? t.Url : "";
        foreach (var old in _window.Tabs.Where(t => t.IsPanel).ToList()) _window.CloseTab(old);
        _window.ShowOverlay(Overlay.None);
        _window.NewTab($"{Origin}/panel.html#u={Uri.EscapeDataString(page)}{(section.Length > 0 ? "&s=" + section : "")}", panel: true);
        UpdateRecording();
    }

    /// <summary>Liga a aba do painel: serve os arquivos embutidos e responde aos comandos.</summary>
    public void Wire(BrowserTab tab)
    {
        var core = tab.Core!;
        core.Settings.AreDevToolsEnabled = false;
        core.Settings.IsPasswordAutosaveEnabled = false;
        core.Settings.IsGeneralAutofillEnabled = false;
        core.AddWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All);
        core.WebResourceRequested += (_, e) => e.Response = Serve(e.Request.Uri);
        core.NavigationStarting += (_, e) =>
        {
            if (IsPanelUrl(e.Uri)) return;
            e.Cancel = true;
            if (e.Uri.StartsWith("http", StringComparison.OrdinalIgnoreCase)) _window.NewTab(e.Uri);
        };
        core.NewWindowRequested += (_, e) =>
        {
            e.Handled = true;
            if (e.Uri.StartsWith("https://", StringComparison.OrdinalIgnoreCase) || e.Uri.StartsWith("http://", StringComparison.OrdinalIgnoreCase)) _window.NewTab(e.Uri);
        };
        core.DocumentTitleChanged += (_, _) => tab.Title = core.DocumentTitle;
        core.NavigationCompleted += (_, _) => tab.IsLoading = false;
        core.WebMessageReceived += async (_, e) =>
        {
            if (!IsPanelUrl(e.Source)) return;
            var answer = await AnswerAsync(e.WebMessageAsJson);
            // A aba pode ter sido fechada enquanto a consulta corria.
            if (ReferenceEquals(tab.Core, core)) core.PostWebMessageAsJson(answer.ToJsonString());
        };
    }

    public void Close()
    {
        _profileHost?.Close();
        _profileHost = null;
        _profileTask = null;
    }

    public void ApplyTrackingPrevention(CoreWebView2 core) => core.Profile.PreferredTrackingPreventionLevel = Services.Settings.TrackingPrevention switch
    {
        "strict" => CoreWebView2TrackingPreventionLevel.Strict,
        "off" => CoreWebView2TrackingPreventionLevel.None,
        _ => CoreWebView2TrackingPreventionLevel.Balanced,
    };

    private CoreWebView2WebResourceResponse Serve(string url)
    {
        var env = Services.Environment;
        var path = Uri.TryCreate(url, UriKind.Absolute, out var u) && IsPanelUrl(url) ? u.AbsolutePath.TrimStart('/') : "";
        return PanelAssets.Open(path) is { } stream
            ? env.CreateWebResourceResponse(stream, 200, "OK", "Content-Type: " + PanelAssets.ContentType(path) + Headers)
            : env.CreateWebResourceResponse(null, 404, "Not Found", "Content-Type: text/plain");
    }

    /// <summary>Cookies, extensões e limpeza são do perfil. Sem aba normal aberta, um WebView2 invisível dá acesso a ele.</summary>
    internal Task<CoreWebView2> ProfileAsync()
    {
        if (_window.Tabs.FirstOrDefault(t => t is { IsPrivate: false, IsPanel: false, Core: not null })?.Core is { } open) return Task.FromResult(open);
        return _profileTask ??= CreateHostAsync();
    }

    private async Task<CoreWebView2> CreateHostAsync()
    {
        var options = Services.Environment.CreateCoreWebView2ControllerOptions();
        options.ProfileName = "default";
        _profileHost = await Services.Environment.CreateCoreWebView2ControllerAsync(new WindowInteropHelper(_window).Handle, options);
        _profileHost.IsVisible = false;
        return _profileHost.CoreWebView2;
    }

    private void ClosePages(string prefix)
    {
        foreach (var t in _window.Tabs.Where(t => t.Url.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)).ToList()) _window.CloseTab(t);
    }

    private bool Confirm(ExtensionManifest manifest, bool update)
    {
        var permissions = ExtensionPermissions.Describe(manifest.Permissions, manifest.Origins);
        var text = (update ? $"{manifest.Name} {manifest.Version} quer mais permissões para atualizar." : $"Instalar {manifest.Name} {manifest.Version}?")
            + "\n\n" + (permissions.Count == 0 ? "Não pede acesso a dados dos sites." : "Ela vai poder:\n• " + string.Join("\n• ", permissions));
        return ConfirmForTest ?? MessageBox.Show(_window, text, "Extensão da Chrome Web Store", MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No) == MessageBoxResult.Yes;
    }

    /// <summary>Só o self-test responde sem diálogo.</summary>
    internal bool? ConfirmForTest { get; set; }

    // ================= Comandos =================

    internal async Task<JsonObject> AnswerAsync(string json)
    {
        JsonNode? id = null;
        try
        {
            var message = JsonNode.Parse(json) as JsonObject ?? throw new InvalidOperationException("Pedido inválido.");
            id = message["id"]?.DeepClone();
            var value = await RunAsync((string?)message["type"] ?? "", message["args"] as JsonObject ?? []);
            return new JsonObject { ["id"] = id, ["value"] = value };
        }
        catch (Exception e) when (e is InvalidOperationException or InvalidDataException or IOException or JsonException or HttpRequestException
                                      or TaskCanceledException or FormatException or KeyNotFoundException or UnauthorizedAccessException || TabMonitor.IsGone(e))
        {
            AppServices.Log("Painel: " + e);
            return new JsonObject { ["id"] = id?.DeepClone(), ["error"] = e is TaskCanceledException ? "O serviço demorou demais para responder." : e.Message };
        }
    }

    private async Task<JsonNode?> RunAsync(string type, JsonObject args)
    {
        switch (type)
        {
            case "tabs": return Tabs();
            case "requests": return Monitor(args)?.Log.Requests((long?)args["since"] ?? 0) ?? new TrafficLog().Requests(0);
            case "request": return Monitor(args)?.Log.Request((string?)args["id"] ?? "");
            case "export": return Monitor(args)?.Log.Export() ?? [];
            case "context": return await ContextAsync(args);
            case "reload": return await ReloadAsync(args);
            case "clear": Monitor(args)?.Log.Clear(); return true;
            case "options": return Options(args);
            case "cookies": return await CookiesAsync();
            case "cookie-remove": return await RemoveCookiesAsync(args);
            case "storage": return await EvaluateAsync(args, "storage");
            case "page": return await EvaluateAsync(args, "page");
            case "clear-storage": return await ClearOriginAsync(args);
            case "fetch": return await FetchAsync((string?)args["url"] ?? "", (string?)args["accept"]);
            case "native": return await NativeAsync((string?)args["command"] ?? "", args["args"] as JsonObject ?? []);
            default: throw new InvalidOperationException("Comando desconhecido.");
        }
    }

    private async Task<JsonNode?> NativeAsync(string command, JsonObject args)
    {
        switch (command)
        {
            case "info":
                return new JsonObject { ["theme"] = new JsonObject { ["accent"] = Hex(ThemeManager.Palette.Primary), ["background"] = Hex(ThemeManager.Palette.Background) } };
            case "protections.get": return Protections();
            case "protections.set": return SetProtection((string?)args["id"] ?? "", args["value"]);
            case "data.summary": return StoredData();
            case "data.clear": return await ClearAsync((string?)args["id"] ?? "", (string?)args["host"] ?? "");
            case "ext.list": return await Extensions.ListAsync();
            case "ext.install": return await Extensions.InstallAsync((string?)args["url"] ?? "");
            case "ext.action":
                if (await Extensions.RunAsync((string?)args["id"] ?? "", (string?)args["action"] ?? "") is { } page) _window.NewTab(page);
                return true;
            case "save": return await SaveAsync((string?)args["name"] ?? "", (string?)args["text"] ?? "");
            default: throw new InvalidOperationException("Comando desconhecido.");
        }
    }

    /// <summary>
    /// Recarrega o site já com a coleta ligada e volta ao painel. A aba do site vai para a frente porque
    /// recarregada escondida ela só começava a carregar quando aparecia.
    /// </summary>
    private async Task<bool> ReloadAsync(JsonObject args)
    {
        if (Tab(args) is not { Core: { } core } site) return false;
        var panel = _window.SelectedTab;
        _window.SelectTab(site);
        var done = new TaskCompletionSource();
        void Finished(object? sender, CoreWebView2NavigationCompletedEventArgs e) => done.TrySetResult();
        core.NavigationCompleted += Finished;
        try
        {
            core.Reload();
            await Task.WhenAny(done.Task, Task.Delay(TimeSpan.FromSeconds(10)));
        }
        finally
        {
            if (ReferenceEquals(site.Core, core)) core.NavigationCompleted -= Finished;
        }
        // Se a pessoa trocou ou fechou a aba no meio, fica onde ela está.
        if (panel is not null && _window.SelectedTab == site && _window.Tabs.Contains(panel)) _window.SelectTab(panel);
        return true;
    }

    private BrowserTab? Tab(JsonObject args)
    {
        var id = (int?)args["tab"];
        return _window.Tabs.FirstOrDefault(t => t.Id == id && !t.IsPanel);
    }

    private TabMonitor? Monitor(JsonObject args) => Tab(args)?.Monitor;

    private JsonArray Tabs() => new([.. _window.Tabs
        .Where(t => !t.IsPanel && t.Monitor is not null && t.Url.StartsWith("http", StringComparison.OrdinalIgnoreCase))
        .Select(JsonNode? (t) => new JsonObject { ["id"] = t.Id, ["url"] = t.Url, ["title"] = t.Title, ["private"] = t.IsPrivate, ["partial"] = t.Monitor!.Log.Partial })]);

    private async Task<JsonNode> ContextAsync(JsonObject args)
    {
        var tab = Tab(args);
        if (tab?.Monitor is not { } monitor) return new TrafficLog().Context();
        var context = monitor.Log.Context();
        if (context["tls"] is JsonObject tls && tab.Core is { } core) tls["sha256"] = await FingerprintAsync(core, "https://" + (string?)tls["host"]);
        return context;
    }

    private static async Task<string> FingerprintAsync(CoreWebView2 core, string origin)
    {
        try
        {
            using var doc = JsonDocument.Parse(await core.CallDevToolsProtocolMethodAsync("Network.getCertificate", JsonSerializer.Serialize(new { origin })));
            var chain = doc.RootElement.GetProperty("tableNames");
            return chain.GetArrayLength() == 0 ? "" : string.Join(':', Convert.ToHexString(SHA256.HashData(Convert.FromBase64String(chain[0].GetString()!))).Chunk(2).Select(c => new string(c)));
        }
        catch (Exception e) when (TabMonitor.IsGone(e) || e is FormatException or KeyNotFoundException)
        {
            return "";
        }
    }

    private JsonObject Options(JsonObject args)
    {
        if (args["responses"] is { } responses)
        {
            CaptureResponses = (bool)responses;
            foreach (var t in _window.Tabs) t.Monitor?.SetCaptureResponses(CaptureResponses);
        }
        return new JsonObject { ["responses"] = CaptureResponses };
    }

    private async Task<JsonNode?> EvaluateAsync(JsonObject args, string action)
    {
        var monitor = Monitor(args) ?? throw new InvalidOperationException("A aba foi fechada.");
        return await monitor.EvaluateAsync(action) is { } json ? JsonNode.Parse(json) : throw new InvalidOperationException("Esta página não deixou ler o conteúdo.");
    }

    // ================= Cookies e dados guardados =================

    private async Task<List<(string Store, CoreWebView2 Core)>> StoresAsync()
    {
        var stores = new List<(string, CoreWebView2)> { ("default", await ProfileAsync()) };
        if (_window.Tabs.FirstOrDefault(t => t is { IsPrivate: true, Core: not null })?.Core is { } hidden) stores.Add(("private", hidden));
        return stores;
    }

    private async Task<JsonArray> CookiesAsync()
    {
        var list = new JsonArray();
        foreach (var (store, core) in await StoresAsync())
            foreach (var c in await RawCookiesAsync(core))
                list.Add(new JsonObject
                {
                    ["name"] = (string?)c["name"],
                    ["value"] = (string?)c["value"],
                    ["domain"] = (string?)c["domain"],
                    ["path"] = (string?)c["path"],
                    ["secure"] = (bool?)c["secure"] ?? false,
                    ["httpOnly"] = (bool?)c["httpOnly"] ?? false,
                    ["sameSite"] = ((string?)c["sameSite"])?.ToLowerInvariant() ?? "unspecified",
                    ["expires"] = (bool?)c["session"] == true ? 0 : (double?)c["expires"] ?? 0,
                    ["store"] = store,
                    ["partition"] = (string?)(c["partitionKey"] as JsonObject)?["topLevelSite"] ?? "",
                });
        return list;
    }

    private static async Task<IEnumerable<JsonObject>> RawCookiesAsync(CoreWebView2 core)
    {
        // CookieManager não informa os cookies isolados por site (CHIPS); o protocolo do DevTools informa.
        var answer = JsonNode.Parse(await core.CallDevToolsProtocolMethodAsync("Network.getAllCookies", "{}"));
        return (answer?["cookies"] as JsonArray)?.OfType<JsonObject>() ?? [];
    }

    private async Task<int> RemoveCookiesAsync(JsonObject args)
    {
        var (domain, name, path, store) = ((string?)args["domain"] ?? "", (string?)args["name"], (string?)args["path"], (string?)args["store"]);
        if (domain.Length == 0) return 0;
        var count = 0;
        foreach (var (id, core) in await StoresAsync())
        {
            if (store is not null && store != id) continue;
            foreach (var c in (await RawCookiesAsync(core)).ToList())
            {
                var owner = (string?)c["domain"] ?? "";
                var hit = name is null
                    ? Belongs(owner, domain)
                    : owner == domain && (string?)c["name"] == name && (string?)c["path"] == path;
                if (!hit) continue;
                var query = new JsonObject { ["name"] = (string?)c["name"], ["domain"] = owner, ["path"] = (string?)c["path"] };
                if (c["partitionKey"] is { } partition) query["partitionKey"] = partition.DeepClone();
                await core.CallDevToolsProtocolMethodAsync("Network.deleteCookies", query.ToJsonString());
                count++;
            }
        }
        return count;
    }

    private static bool Belongs(string cookieDomain, string site)
    {
        var host = cookieDomain.TrimStart('.');
        return host.Equals(site, StringComparison.OrdinalIgnoreCase) || host.EndsWith("." + site, StringComparison.OrdinalIgnoreCase);
    }

    private async Task<bool> ClearOriginAsync(JsonObject args)
    {
        if (Tab(args) is not { Core: { } core } tab || !Uri.TryCreate(tab.Url, UriKind.Absolute, out var u)) return false;
        await core.CallDevToolsProtocolMethodAsync("Storage.clearDataForOrigin", JsonSerializer.Serialize(new { origin = u.GetLeftPart(UriPartial.Authority), storageTypes = "all" }));
        return true;
    }

    private JsonArray StoredData()
    {
        var counts = Services.Database.Counts();
        static JsonObject Item(string id, string label, string text, long? count, bool clearable, string warning = "") =>
            new() { ["id"] = id, ["label"] = label, ["text"] = text, ["count"] = count, ["clearable"] = clearable, ["warning"] = warning };
        return
        [
            Item("history", "Histórico", "Páginas que você abriu fora do modo privado, com data e hora.", counts.History, true, "As sugestões baseadas em visitas também somem."),
            Item("bookmarks", "Favoritos", "Endereços que você salvou. Apague um por um em Favoritos.", counts.Bookmarks, false),
            Item("logins", "Senhas salvas", "Importadas por você. Cifradas pelo Windows: só a sua conta neste computador abre.", counts.Logins, true, "Todas as senhas salvas no navegador são apagadas. Não dá para desfazer."),
            Item("downloads", "Lista de downloads", "Nome, origem e data de cada arquivo. Apagar a lista não apaga os arquivos.", null, true),
            Item("sites", "Cookies e dados de todos os sites", "O que os sites guardaram para lembrar de você. Veja um por um em Cookies.", null, true, "Você sai de todas as contas."),
            Item("cache", "Arquivos temporários", "Cópias de imagens e páginas que deixam a navegação mais rápida.", null, true, "Os sites abrem um pouco mais devagar na próxima visita."),
        ];
    }

    private async Task<bool> ClearAsync(string id, string host)
    {
        switch (id)
        {
            case "history": Services.Database.ClearHistory(); return true;
            case "logins": Services.Database.ClearLogins(); return true;
            case "site": await RemoveCookiesAsync(new JsonObject { ["domain"] = host }); return true;
        }
        var kind = id switch
        {
            "downloads" => CoreWebView2BrowsingDataKinds.DownloadHistory,
            "sites" => CoreWebView2BrowsingDataKinds.AllSite,
            "cache" => CoreWebView2BrowsingDataKinds.DiskCache | CoreWebView2BrowsingDataKinds.CacheStorage,
            _ => throw new InvalidOperationException("Item desconhecido."),
        };
        await (await ProfileAsync()).Profile.ClearBrowsingDataAsync(kind);
        return true;
    }

    // ================= Proteções =================

    private JsonArray Protections()
    {
        var s = Services.Settings;
        static JsonObject Switch(string id, string label, string text, bool value) => new() { ["id"] = id, ["label"] = label, ["text"] = text, ["value"] = value };
        static JsonObject Choice(string value, string label, string text) => new() { ["value"] = value, ["label"] = label, ["text"] = text };
        return
        [
            Switch("ads", "Bloquear anúncios e rastreadores", $"Recusa {Services.AdBlocker.Count:N0} servidores conhecidos antes de qualquer dado sair. É o escudo ao lado do endereço.", s.AdBlockEnabled),
            new JsonObject
            {
                ["id"] = "tracking",
                ["label"] = "Prevenção de rastreamento",
                ["text"] = "Segunda camada, do próprio WebView2: impede que empresas conhecidas leiam cookies em outros sites.",
                ["value"] = s.TrackingPrevention,
                ["options"] = new JsonArray(
                    Choice("strict", "Rigorosa", "Bloqueia a maior parte. Alguns sites podem falhar."),
                    Choice("balanced", "Equilibrada", "Bloqueia rastreadores de sites que você não visita."),
                    Choice("off", "Desligada", "Só a lista acima continua valendo.")),
            },
            Switch("links", "Limpar links", "Retira códigos de rastreamento, como fbclid, dos endereços que você abre.", s.CleanLinks),
            Switch("gpc", "Pedir para não vender meus dados", "Envia o sinal Global Privacy Control a todos os sites.", s.GlobalPrivacyControl),
            Switch("https", "Só HTTPS", "Troca http por https. Sites antigos que só têm HTTP deixam de abrir. A rede local fica de fora.", s.HttpsOnly),
            Switch("phishing", "Alertar sobre sites perigosos", "Microsoft SmartScreen. Protege contra golpes, mas envia à Microsoft os endereços que você abre. Vale depois de reiniciar o navegador.", s.SmartScreen),
        ];
    }

    private bool SetProtection(string id, JsonNode? value)
    {
        var s = Services.Settings;
        switch (id)
        {
            case "ads": s.AdBlockEnabled = (bool)value!; _window.OnProtectionsChanged(); break;
            case "links": s.CleanLinks = (bool)value!; break;
            case "gpc": s.GlobalPrivacyControl = (bool)value!; _window.OnProtectionsChanged(); break;
            case "https": s.HttpsOnly = (bool)value!; break;
            case "phishing": s.SmartScreen = (bool)value!; break;
            case "tracking" when (string?)value is "strict" or "balanced" or "off":
                s.TrackingPrevention = (string)value!;
                foreach (var t in _window.Tabs.Where(t => !t.IsPanel)) if (t.Core is { } core) ApplyTrackingPrevention(core);
                break;
            default: throw new InvalidOperationException("Opção inválida.");
        }
        Services.SaveSettings();
        return true;
    }

    // ================= Arquivos e consultas =================

    private static async Task<bool> SaveAsync(string name, string text)
    {
        var clean = new string([.. name.Select(c => char.IsLetterOrDigit(c) || c is '.' or '-' or '_' ? c : '_')]).TrimStart('.');
        if (clean.Length is 0 or > 120) throw new InvalidOperationException("Nome de arquivo inválido.");
        var folder = Directory.CreateDirectory(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Downloads")).FullName;
        var target = Path.Combine(folder, clean);
        for (var i = 2; File.Exists(target); i++) target = Path.Combine(folder, $"{Path.GetFileNameWithoutExtension(clean)} ({i}){Path.GetExtension(clean)}");
        await File.WriteAllTextAsync(target, text);
        return true;
    }

    private static readonly HttpClient Http = new(new SocketsHttpHandler { UseCookies = false, AutomaticDecompression = System.Net.DecompressionMethods.All })
    {
        Timeout = TimeSpan.FromSeconds(25),
        MaxResponseContentBufferSize = 16 * 1024 * 1024,
        DefaultRequestHeaders = { { "User-Agent", "Mozilla/5.0" } },
    };

    /// <summary>Consultas do OSINT: só estes serviços, ou arquivos públicos padronizados do próprio site.</summary>
    private static async Task<JsonNode> FetchAsync(string url, string? accept)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var u) || u.Scheme != Uri.UriSchemeHttps || !(FetchHosts.Contains(u.Host) || FetchPaths.Contains(u.AbsolutePath)))
            throw new InvalidOperationException("Consulta não permitida.");
        using var request = new HttpRequestMessage(HttpMethod.Get, u);
        if (accept is not null) request.Headers.TryAddWithoutValidation("Accept", accept);
        using var response = await Http.SendAsync(request);
        var text = await response.Content.ReadAsStringAsync();
        return new JsonObject { ["status"] = (int)response.StatusCode, ["url"] = response.RequestMessage?.RequestUri?.ToString() ?? url, ["text"] = text.Length > 4_000_000 ? text[..4_000_000] : text };
    }

    private static string Hex(SearchMaster.Core.Theming.Argb c) => $"#{c.R:X2}{c.G:X2}{c.B:X2}";
}
