using System.IO;
using System.Net.Http;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media.Imaging;
using Microsoft.Web.WebView2.Core;
using Microsoft.Win32;
using SearchMaster.App.Services;
using SearchMaster.Core.Browsing;
using SearchMaster.Core.Data;
using SearchMaster.Core.Importing;

namespace SearchMaster.App.Views;

public partial class SettingsView : UserControl
{
    private MainWindow? _host;
    private bool _loading;

    public SettingsView()
    {
        InitializeComponent();
        InitThemeControls();
    }

    public void Attach(MainWindow host) => _host = host;

    private AppServices S => _host!.Services;

    public void OnShown()
    {
        if (_host is null) return;
        _loading = true;
        var s = S.Settings;
        Engines.ItemsSource = SearchEngine.All;
        Engines.SelectedItem = S.SearchEngine;
        SuggestToggle.IsChecked = s.SearchSuggestions;
        AdBlockToggle.IsChecked = s.AdBlockEnabled;
        DarkPagesToggle.IsChecked = s.PreferDarkPages;
        RestoreToggle.IsChecked = s.RestoreTabs;
        BookmarksBarToggle.IsChecked = s.ShowBookmarksBar;
        VersionText.Text = $"Ágora {AppServices.Version} (Windows)";
        EngineText.Text = $"Microsoft Edge WebView2 {S.RuntimeVersion}";
        UpdateAdBlockInfo();
        UpdateWallpaperPreview();
        LoadTheme();
        _loading = false;
        _ = LoadProfilesAsync();
    }

    public void ScrollToImport() => Dispatcher.BeginInvoke(System.Windows.Threading.DispatcherPriority.Loaded, () => ImportTitle.BringIntoView(new Rect(0, 0, 1, 400)));

    private async Task LoadProfilesAsync()
    {
        var profiles = await Task.Run(() => LocalBrowserProfiles.Discover());
        Profiles.ItemsSource = profiles;
        Profiles.SelectedIndex = profiles.Count > 0 ? 0 : -1;
        ImportProfileButton.IsEnabled = profiles.Count > 0;
        if (profiles.Count == 0) Profiles.ItemsSource = new[] { new BrowserProfile("Nenhum navegador", "Chrome, Edge ou Brave não encontrados", "") };
    }

    private void UpdateAdBlockInfo()
    {
        var a = S.AdBlocker;
        var total = S.Settings.BlockedTotal + a.BlockedThisSession;
        AdBlockInfo.Text = $"{a.Count:N0} domínios · {a.Source} · {total:N0} requisições bloqueadas até agora";
    }

    private void UpdateWallpaperPreview()
    {
        var path = S.Settings.WallpaperPath;
        RemoveWallpaperButton.IsEnabled = path is not null;
        if (path is null || !File.Exists(path))
        {
            WallpaperPreview.Source = null;
            return;
        }
        var bmp = new BitmapImage();
        bmp.BeginInit();
        bmp.CacheOption = BitmapCacheOption.OnLoad;
        bmp.CreateOptions = BitmapCreateOptions.IgnoreImageCache;
        bmp.DecodePixelWidth = 320;
        bmp.UriSource = new Uri(path);
        bmp.EndInit();
        WallpaperPreview.Source = bmp;
    }

    private void Back_Click(object sender, RoutedEventArgs e) => _host?.ShowOverlay(Overlay.None);

    private void GoogleSignIn_Click(object sender, RoutedEventArgs e) =>
        _host?.OpenUrl("https://accounts.google.com/ServiceLogin?continue=https://www.google.com/", newTab: true);

    private async void ImportProfile_Click(object sender, RoutedEventArgs e)
    {
        if (Profiles.SelectedItem is not BrowserProfile { Directory.Length: > 0 } p) return;
        await RunImportAsync(() => LocalBrowserProfiles.Read(p), $"{p.Browser}");
    }

    private async void ImportFile_Click(object sender, RoutedEventArgs e)
    {
        var dlg = new OpenFileDialog
        {
            Title = "Importar do Chrome",
            Filter = "Exports do Chrome (*.zip;*.html;*.htm;*.csv;*.json)|*.zip;*.html;*.htm;*.csv;*.json|Todos os arquivos|*.*",
        };
        if (dlg.ShowDialog(Window.GetWindow(this)) != true) return;
        var path = dlg.FileName;
        await RunImportAsync(() => new ChromeExportReader().ReadFile(path), Path.GetFileName(path));
    }

    private async Task RunImportAsync(Func<ImportBatch> read, string source)
    {
        ImportProfileButton.IsEnabled = ImportFileButton.IsEnabled = false;
        ImportStatus.Visibility = Visibility.Visible;
        ImportStatus.Text = "Importando…";
        try
        {
            var db = S.Database;
            var summary = await Task.Run(() =>
            {
                var batch = read();
                if (batch.IsEmpty) throw new ImportException("Nada para importar nesse arquivo.");
                return db.Import(batch);
            });
            ImportStatus.Text = $"Importado de {source}: {summary}.";
            _host?.ShowToast("Importação concluída");
            _host?.RefreshBookmarksBar();
        }
        catch (Exception ex) when (ex is ImportException or IOException or UnauthorizedAccessException or System.Text.Json.JsonException or Microsoft.Data.Sqlite.SqliteException or InvalidDataException)
        {
            ImportStatus.Text = "Falha na importação: " + ex.Message;
            AppServices.Log("Importação falhou: " + ex);
        }
        finally
        {
            ImportFileButton.IsEnabled = true;
            ImportProfileButton.IsEnabled = Profiles.SelectedItem is BrowserProfile { Directory.Length: > 0 };
        }
    }

    private void Engines_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_loading || Engines.SelectedItem is not SearchEngine engine) return;
        S.Settings.SearchEngine = engine.Id;
        S.SaveSettings();
    }

    private void SuggestToggle_Click(object sender, RoutedEventArgs e)
    {
        S.Settings.SearchSuggestions = SuggestToggle.IsChecked == true;
        S.SaveSettings();
    }

    private void AdBlockToggle_Click(object sender, RoutedEventArgs e)
    {
        S.Settings.AdBlockEnabled = AdBlockToggle.IsChecked == true;
        S.SaveSettings();
        _host?.OnProtectionsChanged();
    }

    private async void UpdateList_Click(object sender, RoutedEventArgs e)
    {
        UpdateListButton.IsEnabled = false;
        UpdateListButton.Content = "Baixando…";
        try
        {
            var n = await S.AdBlocker.UpdateAsync();
            _host?.OnProtectionsChanged();
            _host?.ShowToast($"Lista atualizada: {n:N0} domínios");
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or IOException or InvalidDataException)
        {
            _host?.ShowToast("Não foi possível atualizar: " + ex.Message);
        }
        finally
        {
            UpdateListButton.IsEnabled = true;
            UpdateListButton.Content = "Atualizar lista agora";
            UpdateAdBlockInfo();
        }
    }

    private void Wallpaper_Click(object sender, RoutedEventArgs e)
    {
        var dlg = new OpenFileDialog { Title = "Escolher imagem de fundo", Filter = "Imagens|*.jpg;*.jpeg;*.png;*.bmp;*.webp;*.gif" };
        if (dlg.ShowDialog(Window.GetWindow(this)) != true) return;
        try
        {
            // Cópia própria: o original pode ser movido ou apagado depois.
            var target = Path.Combine(AppServices.CurrentDataDir, "wallpaper" + Path.GetExtension(dlg.FileName).ToLowerInvariant());
            if (S.Settings.WallpaperPath is { } old && File.Exists(old)) File.Delete(old);
            File.Copy(dlg.FileName, target, overwrite: true);
            S.Settings.WallpaperPath = target;
            S.SaveSettings();
            _host?.Home.SetWallpaper(target);
            UpdateWallpaperPreview();
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or NotSupportedException)
        {
            _host?.ShowToast("Não foi possível usar esta imagem");
        }
    }

    private void RemoveWallpaper_Click(object sender, RoutedEventArgs e)
    {
        var old = S.Settings.WallpaperPath;
        S.Settings.WallpaperPath = null;
        S.SaveSettings();
        _host?.Home.SetWallpaper(null);
        WallpaperPreview.Source = null;
        RemoveWallpaperButton.IsEnabled = false;
        try { if (old is not null) File.Delete(old); } catch (IOException) { }
    }

    private void DarkPages_Click(object sender, RoutedEventArgs e)
    {
        S.Settings.PreferDarkPages = DarkPagesToggle.IsChecked == true;
        S.SaveSettings();
        var scheme = S.Settings.PreferDarkPages ? CoreWebView2PreferredColorScheme.Dark : CoreWebView2PreferredColorScheme.Auto;
        foreach (var t in _host!.Tabs)
            if (t.Core is { } core) core.Profile.PreferredColorScheme = scheme;
    }

    private void BookmarksBar_Click(object sender, RoutedEventArgs e)
    {
        if (_host is null || (BookmarksBarToggle.IsChecked == true) == S.Settings.ShowBookmarksBar) return;
        _host.ToggleBookmarksBar();
    }

    /// <summary>
    /// O Windows 10/11 não deixa um app se definir como padrão sozinho: abre a página do Ágora em
    /// Configurações &gt; Aplicativos padrão (Windows 11) ou a lista geral (Windows 10).
    /// </summary>
    private void DefaultApps_Click(object sender, RoutedEventArgs e)
    {
        foreach (var uri in new[] { "ms-settings:defaultapps?registeredAppUser=SearchMaster", "ms-settings:defaultapps" })
        {
            try
            {
                System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(uri) { UseShellExecute = true });
                return;
            }
            catch (System.ComponentModel.Win32Exception)
            {
            }
        }
    }

    private void Restore_Click(object sender, RoutedEventArgs e)
    {
        S.Settings.RestoreTabs = RestoreToggle.IsChecked == true;
        S.SaveSettings();
    }

    private async void ClearSiteData_Click(object sender, RoutedEventArgs e)
    {
        if (MessageBox.Show(Window.GetWindow(this), "Apagar cookies, cache e dados de sites? Você sairá das contas logadas.", "Ágora",
                MessageBoxButton.YesNo, MessageBoxImage.Warning) != MessageBoxResult.Yes) return;
        var core = _host!.Tabs.FirstOrDefault(t => t is { IsPrivate: false, Core: not null })?.Core;
        if (core is null)
        {
            // Nenhuma aba normal aberta: cria um WebView2 temporário só para acessar o perfil.
            // Fecha só depois de limpar: fechar antes descartava o WebView2 e a limpeza falhava.
            var tab = _host.NewTab(select: false);
            try
            {
                await _host.NavigateTabAsync(tab, "about:blank");
                if (tab.Core is { } temp) await temp.Profile.ClearBrowsingDataAsync(
                    CoreWebView2BrowsingDataKinds.AllSite | CoreWebView2BrowsingDataKinds.DiskCache | CoreWebView2BrowsingDataKinds.CacheStorage);
            }
            finally
            {
                _host.CloseTab(tab);
            }
            _host.ShowToast("Dados de sites apagados");
            return;
        }
        await core.Profile.ClearBrowsingDataAsync(
            CoreWebView2BrowsingDataKinds.AllSite | CoreWebView2BrowsingDataKinds.DiskCache | CoreWebView2BrowsingDataKinds.CacheStorage);
        _host.ShowToast("Dados de sites apagados");
    }

    private void OpenDataDir_Click(object sender, RoutedEventArgs e) =>
        System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(AppServices.CurrentDataDir) { UseShellExecute = true });
}
