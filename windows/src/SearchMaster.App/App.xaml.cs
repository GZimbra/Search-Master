using System.Windows;
using System.Windows.Threading;
using Microsoft.Web.WebView2.Core;
using SearchMaster.App.Services;

namespace SearchMaster.App;

public partial class App : Application
{
    protected override async void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        DispatcherUnhandledException += OnUnhandled;

        string? selfTestDir = null;
        var urls = new List<string>();
        for (var i = 0; i < e.Args.Length; i++)
        {
            if (e.Args[i] == "--selftest" && i + 1 < e.Args.Length) selfTestDir = e.Args[++i];
            else if (!e.Args[i].StartsWith("--", StringComparison.Ordinal)) urls.Add(e.Args[i]);
        }

        if (selfTestDir is null)
        {
            _instance = SingleInstance.TryAcquire(urls);
            if (_instance is null)
            {
                Shutdown(0);
                return;
            }
        }

        string? runtime;
        try
        {
            runtime = CoreWebView2Environment.GetAvailableBrowserVersionString();
        }
        catch (WebView2RuntimeNotFoundException)
        {
            runtime = null;
        }
        if (runtime is null)
        {
            var r = MessageBox.Show(
                "O Search Master usa o Microsoft Edge WebView2 Runtime, que não foi encontrado neste computador.\n\n" +
                "Ele já vem no Windows 11 e em Windows 10 atualizados. Abrir a página de download agora?",
                "Search Master", MessageBoxButton.YesNo, MessageBoxImage.Warning);
            if (r == MessageBoxResult.Yes)
                System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo("https://go.microsoft.com/fwlink/p/?LinkId=2124703") { UseShellExecute = true });
            Shutdown(2);
            return;
        }

        var services = await AppServices.CreateAsync(selfTestDir is not null);
        var window = new MainWindow(services, urls, selfTestDir);
        MainWindow = window;
        window.Show();
        _instance?.Listen(args => Dispatcher.BeginInvoke(() => window.OpenFromOtherInstance(args)));
    }

    private SingleInstance? _instance;

    protected override void OnExit(ExitEventArgs e)
    {
        _instance?.Dispose();
        base.OnExit(e);
    }

    private static void OnUnhandled(object sender, DispatcherUnhandledExceptionEventArgs e)
    {
        AppServices.Log("Exceção não tratada: " + e.Exception);
        MessageBox.Show(e.Exception.Message, "Search Master — erro", MessageBoxButton.OK, MessageBoxImage.Error);
        e.Handled = true;
    }
}
