using System.IO;
using System.Net.Http;
using System.Text.Json.Nodes;
using Microsoft.Web.WebView2.Core;
using SearchMaster.Core.AdBlock;
using SearchMaster.Core.Security;

namespace SearchMaster.App.Services.Security;

/// <summary>
/// Extensões da Chrome Web Store no WebView2. O WebView2 só carrega pasta descompactada e a usa enquanto a
/// extensão existir, então cada versão fica em Extensions\id\versão, no diretório de dados.
/// </summary>
public sealed class ExtensionManager(string dataDir, string runtimeVersion, Func<Task<CoreWebView2>> profile, Func<ExtensionManifest, bool, bool> confirm, Action<string> closePages)
{
    private const int MaxDownload = 200 * 1024 * 1024;

    private readonly string _root = Path.Combine(dataDir, "Extensions");

    public async Task<JsonArray> ListAsync()
    {
        var list = new JsonArray();
        foreach (var e in await (await profile()).Profile.GetBrowserExtensionsAsync())
        {
            // O escudo do próprio navegador liga e desliga em Proteções.
            if (ShieldExtension.IsOwn(e.Id)) continue;
            var manifest = Folder(e.Id) is { } folder ? ExtensionManifest.Load(folder) : null;
            list.Add(new JsonObject
            {
                ["id"] = e.Id,
                ["name"] = manifest?.Name ?? e.Name,
                ["version"] = manifest?.Version ?? "",
                ["description"] = manifest?.Description ?? "Componente do WebView2.",
                ["creator"] = manifest?.Author ?? "",
                ["enabled"] = e.IsEnabled,
                ["builtin"] = manifest is null,
                ["popup"] = manifest?.Popup is not null,
                ["options"] = manifest?.Options is not null,
                ["canPrivate"] = false,
                ["private"] = false,
                ["canUpdate"] = true,
                ["permissions"] = new JsonArray([.. (manifest is null ? [] : ExtensionPermissions.Describe(manifest.Permissions, manifest.Origins)).Select(JsonNode? (p) => p)]),
            });
        }
        return list;
    }

    /// <summary>Nome da extensão instalada, ou null se o usuário recusou.</summary>
    public async Task<string?> InstallAsync(string linkOrId)
    {
        var id = CrxPackage.IdFrom(linkOrId) ?? throw new InvalidOperationException("Cole o link de uma extensão da Chrome Web Store.");
        var crx = await DownloadAsync(id);
        var staging = Path.Combine(_root, "staging-" + Guid.NewGuid().ToString("N"));
        try
        {
            await Task.Run(() => CrxPackage.Extract(crx, id, Directory.CreateDirectory(staging).FullName));
            var manifest = ExtensionManifest.Load(staging) ?? throw new InvalidDataException("A extensão não tem manifesto.");
            if (manifest.ManifestVersion < 3)
                throw new InvalidOperationException($"{manifest.Name} usa o formato antigo (Manifest V2), que o Chromium não aceita mais. Procure a versão nova dela.");
            var current = Folder(id) is { } old ? ExtensionManifest.Load(old) : null;
            if (current?.Version == manifest.Version) throw new InvalidOperationException($"{manifest.Name} já está na versão mais recente.");
            if (NeedsConfirmation(current, manifest) && !confirm(manifest, current is not null)) return null;

            var target = Path.Combine(_root, id, SafeName(manifest.Version));
            if (Directory.Exists(target)) Directory.Delete(target, recursive: true);
            Directory.CreateDirectory(Path.GetDirectoryName(target)!);
            Directory.Move(staging, target);
            try
            {
                await (await profile()).Profile.AddBrowserExtensionAsync(target);
            }
            catch (Exception e) when (TabMonitor.IsGone(e) || e is IOException)
            {
                AppServices.Log($"Extensão {id} recusada: {e}");
                Delete(target);
                throw new InvalidOperationException($"O WebView2 recusou {manifest.Name}. Ela depende de recursos que só existem no Chrome.");
            }
            foreach (var other in Directory.GetDirectories(Path.Combine(_root, id)).Where(d => !d.Equals(target, StringComparison.OrdinalIgnoreCase))) Delete(other);
            return manifest.Name;
        }
        finally
        {
            Delete(staging);
        }
    }

    /// <summary>Endereço a abrir numa aba, quando a ação pede um.</summary>
    public async Task<string?> RunAsync(string id, string action)
    {
        var manifest = Folder(id) is { } folder ? ExtensionManifest.Load(folder) : null;
        if (action is "open" or "options")
            return (action == "open" ? manifest?.Popup : manifest?.Options) is { } page ? $"chrome-extension://{id}/{page.TrimStart('/')}" : null;
        if (action == "update")
        {
            await InstallAsync(id);
            return null;
        }
        var extension = (await (await profile()).Profile.GetBrowserExtensionsAsync()).FirstOrDefault(e => e.Id == id)
            ?? throw new InvalidOperationException("Extensão não encontrada.");
        switch (action)
        {
            case "enable": await extension.EnableAsync(true); break;
            case "disable": await extension.EnableAsync(false); break;
            case "remove":
                await RemoveAsync(extension);
                Delete(Path.Combine(_root, id));
                break;
            default: throw new InvalidOperationException("Ação desconhecida.");
        }
        return null;
    }

    /// <summary>
    /// Com uma página da extensão aberta o RemoveAsync do WebView2 não responde. As abas dela fecham antes,
    /// e o resultado é conferido na lista em vez de esperar a resposta para sempre.
    /// </summary>
    private async Task RemoveAsync(CoreWebView2BrowserExtension extension)
    {
        var id = extension.Id;
        closePages($"chrome-extension://{id}/");
        var removal = extension.RemoveAsync();
        if (await Task.WhenAny(removal, Task.Delay(TimeSpan.FromSeconds(10))) == removal)
        {
            await removal;
            return;
        }
        AppServices.Log($"RemoveAsync da extensão {id} não respondeu em 10 s");
        if ((await (await profile()).Profile.GetBrowserExtensionsAsync()).Any(e => e.Id == id))
            throw new InvalidOperationException("O WebView2 não respondeu. Reinicie o navegador e tente remover de novo.");
    }

    private static bool NeedsConfirmation(ExtensionManifest? current, ExtensionManifest next)
    {
        if (current is null) return true;
        var before = ExtensionPermissions.Describe(current.Permissions, current.Origins);
        return ExtensionPermissions.Describe(next.Permissions, next.Origins).Any(p => !before.Contains(p));
    }

    private async Task<byte[]> DownloadAsync(string id)
    {
        using var http = new HttpClient { Timeout = TimeSpan.FromMinutes(3), MaxResponseContentBufferSize = MaxDownload };
        byte[] crx;
        try
        {
            crx = await http.GetByteArrayAsync(CrxPackage.DownloadUrl(id, runtimeVersion.Split(' ')[0]));
        }
        catch (HttpRequestException e)
        {
            throw new InvalidOperationException("A Chrome Web Store não entregou a extensão: " + e.Message);
        }
        // 204 sem corpo: item removido da loja ou incompatível com esta versão do Chromium.
        return crx.Length > 0 ? crx : throw new InvalidOperationException("A loja não oferece esta extensão para esta versão do navegador.");
    }

    private string? Folder(string id)
    {
        var folder = Path.Combine(_root, id);
        return CrxPackage.IdFrom(id) is not null && Directory.Exists(folder)
            ? Directory.GetDirectories(folder).OrderByDescending(Directory.GetCreationTimeUtc).FirstOrDefault()
            : null;
    }

    private static string SafeName(string version)
    {
        var name = new string([.. version.Where(c => char.IsAsciiLetterOrDigit(c) || c == '.')]).Trim('.');
        return name.Length > 0 ? name : "0";
    }

    private static void Delete(string folder)
    {
        try
        {
            if (Directory.Exists(folder)) Directory.Delete(folder, recursive: true);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            AppServices.Log($"Pasta de extensão em uso ({folder}): {e.Message}");
        }
    }
}
