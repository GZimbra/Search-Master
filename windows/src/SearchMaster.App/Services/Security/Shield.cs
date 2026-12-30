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
public sealed class Shield(string dataDir, AdBlocker blocker, AppSettings settings, Func<bool> loading, Func<Task<CoreWebView2>> anyTab)
{
    private readonly string _root = Path.Combine(dataDir, "Shield");
    private readonly SemaphoreSlim _gate = new(1, 1);
    private bool _attached;

    public bool Active { get; private set; }

    /// <summary>
    /// Instalar uma extensão troca o caminho de rede do perfil: uma navegação que comece no meio morre com
    /// ConnectionAborted e a aba fica em branco (14 de 14 vezes na medição).
    /// Quem vai navegar espera esta tarefa; ela dura no máximo <see cref="InstallLimit"/>.
    /// </summary>
    public Task Installing { get; private set; } = Task.CompletedTask;

    private static readonly TimeSpan InstallLimit = TimeSpan.FromSeconds(4);

    /// <summary>O WebView2 responde antes de as regras valerem: sem esta folga o filtro de reserva sairia cedo demais.</summary>
    private static readonly TimeSpan SettleTime = TimeSpan.FromSeconds(1);

    /// <summary>Página que nunca termina de carregar não adia a instalação para sempre.</summary>
    private static readonly TimeSpan LoadingLimit = TimeSpan.FromSeconds(15);

    /// <summary>As abas abertas precisam ligar ou desligar o filtro de reserva.</summary>
    public event Action? Changed;

    /// <summary>
    /// Primeira aba do perfil: numa abertura comum as regras já estão no perfil e isto é só uma consulta. Na
    /// primeira vez (ou lista nova) a instalação segue em segundo plano, sem segurar a navegação.
    /// </summary>
    public async Task AttachAsync(CoreWebView2Profile profile)
    {
        if (_attached) return;
        _attached = true;
        await Task.WhenAny(ApplyAsync(profile), Task.Delay(400));
    }

    /// <summary>Chamar quando a lista de bloqueio ou as proteções mudarem.</summary>
    public Task ApplyAsync() => _attached ? ApplyAsync(null) : Task.CompletedTask;

    private async Task ApplyAsync(CoreWebView2Profile? profile)
    {
        await _gate.WaitAsync();
        try
        {
            // O perfil obtido de uma aba morre com ela: a cada mudança pega o de uma aba viva.
            profile ??= (await anyTab()).Profile;
            var installed = await profile.GetBrowserExtensionsAsync();
            var ads = await SyncAsync(profile, installed, ShieldExtension.Ads(blocker.List, blocker.Version), settings.AdBlockEnabled && blocker.Count > 0);
            var gpc = await SyncAsync(profile, installed, ShieldExtension.Gpc(), settings.GlobalPrivacyControl);
            if (ads || gpc) await Task.Delay(SettleTime);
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

    /// <summary>True se mudou alguma coisa no perfil.</summary>
    private async Task<bool> SyncAsync(CoreWebView2Profile profile, IReadOnlyList<CoreWebView2BrowserExtension> installed, ShieldExtension wanted, bool on)
    {
        var current = installed.FirstOrDefault(e => e.Id == wanted.Id);
        var changed = false;
        if (on && current?.Name != wanted.Name)
        {
            var folder = await Task.Run(() => wanted.Write(_root));
            var start = Environment.TickCount64;
            while (loading() && Environment.TickCount64 - start < LoadingLimit.TotalMilliseconds) await Task.Delay(200);
            var adding = profile.AddBrowserExtensionAsync(folder);
            Hold(adding);
            current = await adding;
            changed = true;
            await Task.Run(() => wanted.Prune(_root, folder));
        }
        if (current is not null && current.IsEnabled != on)
        {
            var switching = current.EnableAsync(on);
            Hold(switching);
            await switching;
            changed = true;
        }
        return changed;
    }

    private void Hold(Task change) => Installing = Task.WhenAny(change, Task.Delay(InstallLimit));

    private void Set(bool active)
    {
        if (Active == active) return;
        Active = active;
        Changed?.Invoke();
    }
}
