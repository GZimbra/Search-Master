using System.IO;
using Microsoft.Web.WebView2.Core;
using SearchMaster.Core.AdBlock;
using SearchMaster.Core.Data;

namespace SearchMaster.App.Services.Security;

/// <summary>
/// Mantém o escudo (anúncios e Sec-GPC) instalado no perfil normal e ligado conforme as configurações.
/// Enquanto <see cref="Active"/> for false, e sempre nas abas privadas (extensões não valem no InPrivate),
/// as abas usam o WebResourceRequested, que protege igual mas atrasa cada pedido.
/// </summary>
public sealed class Shield(string dataDir, AdBlocker blocker, AppSettings settings, Func<bool> loading)
{
    private readonly string _root = Path.Combine(dataDir, "Shield");
    private readonly SemaphoreSlim _gate = new(1, 1);
    private CoreWebView2Profile? _profile;

    public bool Active { get; private set; }

    /// <summary>
    /// Instalar uma extensão troca o caminho de rede do perfil, e uma navegação que comece no meio pode não
    /// terminar. Quem vai navegar espera esta tarefa; ela dura no máximo <see cref="InstallLimit"/>.
    /// </summary>
    public Task Installing { get; private set; } = Task.CompletedTask;

    private static readonly TimeSpan InstallLimit = TimeSpan.FromSeconds(4);

    /// <summary>As abas abertas precisam ligar ou desligar o filtro de reserva.</summary>
    public event Action? Changed;

    /// <summary>
    /// Primeira aba do perfil: numa abertura comum as regras já estão no perfil e isto é só uma consulta. Na
    /// primeira vez (ou lista nova) a instalação segue em segundo plano, sem segurar a navegação.
    /// </summary>
    public async Task AttachAsync(CoreWebView2Profile profile)
    {
        if (_profile is not null) return;
        _profile = profile;
        await Task.WhenAny(ApplyAsync(), Task.Delay(400));
    }

    /// <summary>Chamar quando a lista de bloqueio ou as proteções mudarem.</summary>
    public async Task ApplyAsync()
    {
        if (!BenchFlags.Shield || _profile is not { } profile) return;
        await _gate.WaitAsync();
        try
        {
            var installed = await profile.GetBrowserExtensionsAsync();
            await SyncAsync(profile, installed, ShieldExtension.Ads(blocker.List, blocker.Version), settings.AdBlockEnabled && blocker.Count > 0);
            await SyncAsync(profile, installed, ShieldExtension.Gpc(), settings.GlobalPrivacyControl);
            Set(true);
        }
        catch (Exception e) when (TabMonitor.IsGone(e) || e is IOException or UnauthorizedAccessException)
        {
            AppServices.Log("Escudo no motor indisponível, usando o filtro por pedido: " + e.Message);
            Set(false);
        }
        finally
        {
            _gate.Release();
        }
    }

    private async Task SyncAsync(CoreWebView2Profile profile, IReadOnlyList<CoreWebView2BrowserExtension> installed, ShieldExtension wanted, bool on)
    {
        var current = installed.FirstOrDefault(e => e.Id == wanted.Id);
        if (on && current?.Name != wanted.Name)
        {
            var folder = await Task.Run(() => wanted.Write(_root));
            while (BenchFlags.Gate && loading()) await Task.Delay(200);
            var adding = profile.AddBrowserExtensionAsync(folder);
            if (BenchFlags.Gate) Installing = Task.WhenAny(adding, Task.Delay(InstallLimit));
            current = await adding;
            await Task.Run(() => wanted.Prune(_root, folder));
        }
        if (current is not null && current.IsEnabled != on) await current.EnableAsync(on);
    }

    private void Set(bool active)
    {
        if (Active == active) return;
        Active = active;
        Changed?.Invoke();
    }
}
