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
        AppDomain.CurrentDomain.ProcessExit += (_, _) => AppServices.Log("DIAG ProcessExit");
        // Exceções fora da thread de UI derrubam o processo sem passar pelo Dispatcher: ao menos ficam no log.
        AppDomain.CurrentDomain.UnhandledException += (_, a) => AppServices.Log("Exceção fatal: " + a.ExceptionObject);
        TaskScheduler.UnobservedTaskException += (_, a) =>
        {
            AppServices.Log("Task não observada: " + a.Exception);
            a.SetObserved();
        };

        var (urls, selfTestDir) = ParseArgs(e.Args);
        SelfTestMode = selfTestDir is not null;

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
        // Tema antes da janela: todos os pincéis já existem quando o XAML resolve os DynamicResource.
        // Primeira execução com "efeitos de animação" desligados no Windows começa sem animação.
        ThemeManager.Apply(services.Settings.Theme ?? (SystemParameters.ClientAreaAnimation
            ? new Core.Theming.ThemeSettings()
            : new Core.Theming.ThemeSettings
            {
                BackgroundAnimation = Core.Theming.BackgroundAnimation.Static,
                LogoAnimation = Core.Theming.LogoAnimation.Static,
                Transition = Core.Theming.TransitionStyle.None,
            }));
        var window = new MainWindow(services, urls, selfTestDir);
        MainWindow = window;
        window.Show();
        _instance?.Listen(args => Dispatcher.BeginInvoke(() => window.OpenFromOtherInstance(args)));
    }

    private SingleInstance? _instance;

    /// <summary>
    /// O registro do Windows chama <c>SearchMaster.exe --single-argument "%1"</c>: tudo depois da flag é
    /// um único link/arquivo, nunca uma opção (evita que uma URL maliciosa injete "--selftest" etc.).
    /// Caminhos relativos viram absolutos aqui, porque a instância principal tem outro diretório atual.
    /// </summary>
    internal static (List<string> Urls, string? SelfTestDir) ParseArgs(string[] args)
    {
        string? selfTestDir = null;
        var urls = new List<string>();
        for (var i = 0; i < args.Length; i++)
        {
            var a = args[i];
            if (a == "--single-argument")
            {
                var rest = string.Join(' ', args.Skip(i + 1)).Trim();
                if (rest.Length > 0) urls.Add(Normalize(rest));
                break;
            }
            if (a == "--selftest" && i + 1 < args.Length) selfTestDir = args[++i];
            else if (!a.StartsWith("--", StringComparison.Ordinal) && a.Trim().Length > 0) urls.Add(Normalize(a));
        }
        return (urls, selfTestDir);

        static string Normalize(string a)
        {
            try
            {
                if (!a.Contains("://", StringComparison.Ordinal) && System.IO.Path.Exists(a)) return System.IO.Path.GetFullPath(a);
            }
            catch (Exception ex) when (ex is ArgumentException or NotSupportedException or System.IO.PathTooLongException)
            {
            }
            return a;
        }
    }

    protected override void OnExit(ExitEventArgs e)
    {
        AppServices.Log($"DIAG OnExit {e.ApplicationExitCode}");
        _instance?.Dispose();
        base.OnExit(e);
    }

    /// <summary>Exceções que chegaram ao handler global (o self-test falha se houver alguma).</summary>
    internal static int UnhandledCount;

    private static bool SelfTestMode;

    private static void OnUnhandled(object sender, DispatcherUnhandledExceptionEventArgs e)
    {
        Interlocked.Increment(ref UnhandledCount);
        AppServices.Log("Exceção não tratada: " + e.Exception);
        if (!SelfTestMode) MessageBox.Show(e.Exception.Message, "Search Master — erro", MessageBoxButton.OK, MessageBoxImage.Error);
        e.Handled = true;
    }
}
