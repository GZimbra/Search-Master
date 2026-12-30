using System.Text.Json;
using System.Text.Json.Serialization;

namespace SearchMaster.Core.Data;

public sealed class AppSettings
{
    public string SearchEngine { get; set; } = "google";
    public bool AdBlockEnabled { get; set; } = true;
    /// <summary>Prevenção de rastreamento do WebView2, além da lista de bloqueio: strict, balanced ou off.</summary>
    public string TrackingPrevention { get; set; } = "balanced";
    public bool CleanLinks { get; set; } = true;
    public bool GlobalPrivacyControl { get; set; } = true;
    public bool HttpsOnly { get; set; }

    /// <summary>SmartScreen confere cada endereço com a Microsoft; por isso só liga se o usuário pedir.</summary>
    public bool SmartScreen { get; set; }
    public bool SearchSuggestions { get; set; } = true;
    public bool PreferDarkPages { get; set; } = true;
    public bool RestoreTabs { get; set; } = true;
    public bool ShowBookmarksBar { get; set; } = true;
    public string? WallpaperPath { get; set; }
    public List<string> OpenTabs { get; set; } = [];
    public double WindowWidth { get; set; } = 1280;
    public double WindowHeight { get; set; } = 820;
    public bool WindowMaximized { get; set; }
    public long BlockedTotal { get; set; }

    /// <summary>Null = primeira execução (o app escolhe o padrão conforme as animações do Windows).</summary>
    public Theming.ThemeSettings? Theme { get; set; }

    /// <summary>Atalhos da página inicial. Null = lista padrão.</summary>
    public List<Browsing.QuickLinkItem>? QuickLinks { get; set; }
}

[JsonSerializable(typeof(AppSettings))]
[JsonSourceGenerationOptions(WriteIndented = true, UseStringEnumConverter = true)]
internal sealed partial class SettingsJsonContext : JsonSerializerContext;

/// <summary>settings.json com gravação atômica (arquivo temporário + rename).</summary>
public sealed class SettingsStore(string path)
{
    public AppSettings Load()
    {
        try
        {
            return File.Exists(path)
                ? JsonSerializer.Deserialize(File.ReadAllText(path), SettingsJsonContext.Default.AppSettings) ?? new AppSettings()
                : new AppSettings();
        }
        catch (Exception e) when (e is IOException or JsonException or UnauthorizedAccessException)
        {
            return new AppSettings();
        }
    }

    public void Save(AppSettings settings)
    {
        var tmp = path + ".tmp";
        File.WriteAllText(tmp, JsonSerializer.Serialize(settings, SettingsJsonContext.Default.AppSettings));
        File.Move(tmp, path, overwrite: true);
    }
}
