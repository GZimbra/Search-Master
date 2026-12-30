using System.Globalization;
using System.IO;
using System.Security.Cryptography;
using Microsoft.Web.WebView2.Core;
using SearchMaster.Core.Browsing;
using SearchMaster.Core.Data;

namespace SearchMaster.App.Services;

/// <summary>DPAPI no escopo do usuário: só esta conta do Windows decifra as senhas importadas.</summary>
public sealed class DpapiProtector : ISecretProtector
{
    private static readonly byte[] Entropy = "SearchMaster.logins.v1"u8.ToArray();
    public byte[] Protect(byte[] plain) => ProtectedData.Protect(plain, Entropy, DataProtectionScope.CurrentUser);
    public byte[] Unprotect(byte[] cipher) => ProtectedData.Unprotect(cipher, Entropy, DataProtectionScope.CurrentUser);
}

/// <summary>Dependências do app inteiro. Criado uma vez no startup, na thread de UI.</summary>
public sealed class AppServices
{
    public static string DataDir { get; } = Path.Combine(System.Environment.GetFolderPath(System.Environment.SpecialFolder.LocalApplicationData), "SearchMaster");

    public required CoreWebView2Environment Environment { get; init; }
    public required BrowserDatabase Database { get; init; }
    public required SettingsStore SettingsStore { get; init; }
    public required AppSettings Settings { get; init; }
    public required AdBlocker AdBlocker { get; init; }
    public required GoogleSuggestions Suggestions { get; init; }
    public required string RuntimeVersion { get; init; }

    public SearchEngine SearchEngine => SearchEngine.ById(Settings.SearchEngine);

    public static string Version =>
        typeof(AppServices).Assembly.GetName().Version is { } v ? $"{v.Major}.{v.Minor}.{v.Build}" : "0.0.0";

    public static async Task<AppServices> CreateAsync(bool selfTest)
    {
        // Self-test usa um diretório descartável para não sujar o perfil real.
        var dataDir = BenchFlags.Dir ?? (selfTest ? Path.Combine(Path.GetTempPath(), "SearchMaster-selftest-" + Guid.NewGuid().ToString("N")[..8]) : DataDir);
        Directory.CreateDirectory(dataDir);
        CurrentDataDir = dataDir;

        // Em paralelo: o ambiente do WebView2 (sobe o processo do navegador), a lista de bloqueio
        // (~80 mil domínios) e o SQLite. Antes era tudo em série na thread de UI.
        var settingsTask = Task.Run(() =>
        {
            var st = new SettingsStore(Path.Combine(dataDir, "settings.json"));
            return (st, st.Load());
        });
        var adBlockTask = Task.Run(() => AdBlocker.Load(dataDir));
        var dbTask = Task.Run(() => new BrowserDatabase(Path.Combine(dataDir, "searchmaster.db"), new DpapiProtector()));
        var (store, settings) = await settingsTask;
        var options = new CoreWebView2EnvironmentOptions
        {
            Language = CultureInfo.CurrentUICulture.Name,
            AreBrowserExtensionsEnabled = true,
            // SmartScreen consulta a Microsoft a cada URL: só com o pedido do usuário, no painel de segurança.
            AdditionalBrowserArguments = (settings.SmartScreen ? "" : "--disable-features=msSmartScreenProtection") + " " + BenchFlags.Args,
        };
        var env = await CoreWebView2Environment.CreateAsync(null, Path.Combine(dataDir, "WebView2"), options);
        return new AppServices
        {
            Environment = env,
            Database = await dbTask,
            SettingsStore = store,
            Settings = settings,
            AdBlocker = await adBlockTask,
            Suggestions = new GoogleSuggestions(() => CultureInfo.CurrentUICulture.TwoLetterISOLanguageName),
            RuntimeVersion = env.BrowserVersionString,
        };
    }

    public static string CurrentDataDir { get; private set; } = DataDir;

    public void SaveSettings()
    {
        try
        {
            SettingsStore.Save(Settings);
        }
        catch (IOException e)
        {
            Log("Falha ao salvar configurações: " + e.Message);
        }
    }

    private static readonly Lock LogGate = new();

    public static void Log(string message)
    {
        try
        {
            lock (LogGate)
            {
                Directory.CreateDirectory(CurrentDataDir);
                File.AppendAllText(Path.Combine(CurrentDataDir, "searchmaster.log"), $"{DateTime.Now:yyyy-MM-dd HH:mm:ss} {message}{System.Environment.NewLine}");
            }
        }
        catch (IOException)
        {
        }
    }
}
