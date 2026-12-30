using System.IO;
using System.Net.Http;
using SearchMaster.Core.AdBlock;

namespace SearchMaster.App.Services;

/// <summary>
/// Bloqueio de anúncios e rastreadores por domínio, aplicado no WebResourceRequested do WebView2.
/// Ordem de carga: lista atualizada pelo usuário (%LOCALAPPDATA%) → lista do build → lista mínima.
/// </summary>
public sealed class AdBlocker
{
    public const string SourceUrl = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts";

    // Domínios que quebram sites comuns se bloqueados (login, CDNs de vídeo).
    private static readonly string[] Allow = ["accounts.google.com", "www.googleapis.com", "youtubei.googleapis.com", "login.microsoftonline.com"];

    private volatile HostBlocklist _list;

    private AdBlocker(HostBlocklist list, string source, string dataDir, string version)
    {
        Version = version;
        _list = list;
        Source = source;
        _dataDir = dataDir;
    }

    private readonly string _dataDir;

    public string Source { get; private set; }
    public int Count => _list.Count;
    private long _blocked;
    public long BlockedThisSession => Interlocked.Read(ref _blocked);
    public void CountBlocked(int count = 1) => Interlocked.Add(ref _blocked, count);
    public long TakeBlocked() => Interlocked.Exchange(ref _blocked, 0);

    /// <summary>Identifica o conteúdo da lista: muda quando a lista muda.</summary>
    public string Version { get; private set; }
    public HostBlocklist List => _list;

    public bool IsBlockedHost(string host) => _list.IsBlocked(host);

    public static AdBlocker Load(string dataDir)
    {
        var appDir = AppContext.BaseDirectory;
        foreach (var (path, source) in new[]
                 {
                     (Path.Combine(dataDir, "blocklist.txt"), "Atualizada pelo usuário"),
                     (Path.Combine(appDir, "Assets", "blocklist.txt"), "StevenBlack/hosts (empacotada)"),
                     (Path.Combine(appDir, "Assets", "blocklist-base.txt"), "Lista mínima embutida"),
                 })
        {
            if (!File.Exists(path)) continue;
            try
            {
                var text = File.ReadAllText(path);
                var list = HostBlocklist.Parse(new StringReader(text), Allow);
                if (list.Count > 0) return new AdBlocker(list, source, dataDir, VersionOf(text));
            }
            catch (IOException e)
            {
                AppServices.Log($"Lista de bloqueio ilegível ({path}): {e.Message}");
            }
        }
        return new AdBlocker(HostBlocklist.Empty, "Nenhuma", dataDir, "0");
    }

    private static string VersionOf(string text) =>
        Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(System.Runtime.InteropServices.MemoryMarshal.AsBytes(text.AsSpan())))[..12];

    /// <summary>Baixa a lista mais recente, valida e troca em memória sem reiniciar.</summary>
    public async Task<int> UpdateAsync(CancellationToken ct = default)
    {
        using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(60) };
        var text = await http.GetStringAsync(new Uri(SourceUrl), ct).ConfigureAwait(false);
        var list = HostBlocklist.Parse(new StringReader(text), Allow);
        if (list.Count < 1000) throw new InvalidDataException($"Lista suspeita: só {list.Count} domínios");
        var target = Path.Combine(_dataDir, "blocklist.txt");
        await File.WriteAllTextAsync(target + ".tmp", text, ct).ConfigureAwait(false);
        File.Move(target + ".tmp", target, overwrite: true);
        _list = list;
        Version = VersionOf(text);
        Source = "Atualizada pelo usuário";
        return list.Count;
    }
}
