using System.Windows;
using System.Windows.Controls;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.Wpf;

namespace SearchMaster.App.Services;

/// <summary>
/// Um WebView2 vazio já aberto, do perfil normal: a próxima aba navega na hora em vez de esperar o controle
/// e o processo de renderização subirem. Custa a memória de uma página em branco.
/// </summary>
public sealed class WarmWebView
{
    private WarmWebView(WebView2 view, Task ready)
    {
        View = view;
        Ready = ready;
    }

    public WebView2 View { get; }
    public Task Ready { get; }

    public static WarmWebView Start(CoreWebView2Environment env, Panel host)
    {
        var view = BrowserTab.NewView();
        view.Visibility = Visibility.Hidden;
        host.Children.Add(view);
        var options = env.CreateCoreWebView2ControllerOptions();
        options.ProfileName = "default";
        return new WarmWebView(view, view.EnsureCoreWebView2Async(env, options));
    }

    public void Discard(Panel host)
    {
        host.Children.Remove(View);
        View.Dispose();
    }
}
