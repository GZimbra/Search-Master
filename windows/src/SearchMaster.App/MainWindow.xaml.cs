using System.Collections.ObjectModel;
using System.Net.Http;
using System.ComponentModel;
using System.Runtime.CompilerServices;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;
using Microsoft.Web.WebView2.Core;
using SearchMaster.App.Services;
using SearchMaster.App.Services.Security;
using SearchMaster.Core.Security;
using SearchMaster.Core.Browsing;
using SearchMaster.App.Views;
using SearchMaster.Core.Importing;

namespace SearchMaster.App;

public enum Overlay { None, Tabs, Library, Settings }

public sealed class SuggestionVm : INotifyPropertyChanged
{
    public required Suggestion Item { get; init; }
    public string Detail => Item.Url is { } u ? UrlDisplay.Host(u) : "";
    private bool _isActive;
    public bool IsActive
    {
        get => _isActive;
        set
        {
            _isActive = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsActive)));
        }
    }
    public event PropertyChangedEventHandler? PropertyChanged;
}

public sealed record BookmarkBarItem(long Id, string Title, string Url, long? FolderId)
{
    public string Monogram => UrlDisplay.Monogram(Url);
}

/// <summary>Pasta na barra de favoritos: abre um menu com os favoritos dela.</summary>
public sealed record BookmarkBarFolder(long Id, string Name, IReadOnlyList<BookmarkBarItem> Items)
{
    public string Tooltip => Items.Count == 1 ? $"{Name} (1 favorito)" : $"{Name} ({Items.Count} favoritos)";
}

public partial class MainWindow : Window, INotifyPropertyChanged
{
    public AppServices Services { get; }
    public SecurityPanel Security { get; }
    public Shield Shield { get; }
    public ObservableCollection<BrowserTab> Tabs { get; } = [];

    private BrowserTab? _selected;
    public BrowserTab? SelectedTab
    {
        get => _selected;
        private set
        {
            if (_selected == value) return;
            if (_selected is not null)
            {
                _selected.IsSelected = false;
                _selected.PropertyChanged -= Selected_PropertyChanged;
            }
            _selected = value;
            if (_selected is not null)
            {
                _selected.IsSelected = true;
                _selected.PropertyChanged += Selected_PropertyChanged;
            }
            OnPropertyChanged();
            RefreshChrome();
        }
    }

    public double TabStripMaxWidth => Math.Max(200, ActualWidth - 260);

    public Overlay CurrentOverlay { get; private set; } = Overlay.None;

    private readonly string? _selfTestDir;
    private readonly IReadOnlyList<string> _startupUrls;
    private readonly DispatcherTimer _suggestTimer;
    private readonly ObservableCollection<SuggestionVm> _suggestions = [];
    private CancellationTokenSource? _suggestCts;
    private int _activeSuggestion = -1;
    private string _typedText = "";
    private bool _settingAddress;
    private WindowState _stateBeforeFullscreen;
    private bool _isFullscreen;

    public MainWindow(AppServices services, IReadOnlyList<string> startupUrls, string? selfTestDir)
    {
        Services = services;
        Security = new SecurityPanel(this);
        Shield = new Shield(AppServices.CurrentDataDir, services.AdBlocker, services.Settings, () => Tabs.Any(t => t.IsLoading));
        Shield.Changed += () => { foreach (var t in Tabs) UpdateRequestFilter(t); };
        _startupUrls = startupUrls;
        _selfTestDir = selfTestDir;
        InitializeComponent();
        DataContext = this;
        SuggestionList.ItemsSource = _suggestions;

        _suggestTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(120) };
        _suggestTimer.Tick += async (_, _) =>
        {
            _suggestTimer.Stop();
            await UpdateSuggestionsAsync(_typedText);
        };

        var s = services.Settings;
        if (selfTestDir is null)
        {
            Width = Math.Clamp(s.WindowWidth, MinWidth, SystemParameters.VirtualScreenWidth);
            Height = Math.Clamp(s.WindowHeight, MinHeight, SystemParameters.VirtualScreenHeight);
            if (s.WindowMaximized) WindowState = WindowState.Maximized;
        }
        else
        {
            var area = SystemParameters.WorkArea;
            Width = Math.Min(1280, area.Width);
            Height = Math.Min(800, area.Height);
        }

        Home.Attach(this);
        Flight.Moved += p => TabsOverview.ApplyReveal(p, Flight.Tab);
        TabsOverview.Attach(this);
        Library.Attach(this);
        Settings.Attach(this);
        Home.SetWallpaper(s.WallpaperPath);

        Loaded += OnLoaded;
        Closing += OnClosing;
        SourceInitialized += (_, _) => System.Windows.Interop.HwndSource.FromHwnd(new System.Windows.Interop.WindowInteropHelper(this).Handle)?.AddHook(WatchSysClose);
        StateChanged += (_, _) =>
        {
            if (WindowState != WindowState.Minimized) _stateBeforeMinimize = WindowState;
            UpdateMaximizeState();
        };
        SizeChanged += (_, _) => OnPropertyChanged(nameof(TabStripMaxWidth));
        PreviewKeyDown += OnPreviewKeyDown;
        Deactivated += (_, _) => CloseSuggestions();
        ThemeManager.Changed += OnThemeChanged;
        Closed += (_, _) => ThemeManager.Changed -= OnThemeChanged;
        LocationChanged += (_, _) => CloseSuggestions();
    }

    private async void OnLoaded(object sender, RoutedEventArgs e)
    {
        UpdateMaximizeState();
        var restore = Services.Settings.RestoreTabs && _selfTestDir is null ? Services.Settings.OpenTabs : [];
        // Abas restauradas não carregam no startup: cada uma só cria o WebView2 quando é aberta.
        // Antes todas carregavam juntas (N processos de renderização disputando CPU na abertura).
        foreach (var url in restore.Where(IsRestorable)) NewTab(url, select: false, deferLoad: true);
        foreach (var url in _startupUrls) NewTab(AddressInput.ToUrl(url, Services.SearchEngine));
        if (Tabs.Count == 0) NewTab();
        else if (_startupUrls.Count == 0) SelectTab(Tabs[^1]);
        ApplyBookmarksBar();
        _ = WarmUpAsync();
        // Depois do ciclo atual: reabrir o painel fecha a aba antiga e cria outra.
        Tabs.CollectionChanged += (_, _) => Dispatcher.BeginInvoke(Security.UpdateRecording);

        if (BenchFlags.On) await new Bench(this, _selfTestDir!).RunAsync();
        else if (_selfTestDir is not null) await new SelfTest(this, _selfTestDir).RunAsync();
        else if (SelectedTab?.IsHome == true) FocusAddress();
    }

    private void OnClosing(object? sender, CancelEventArgs e)
    {
        // window.close() num popup de login (Google no Figma) faz o WebView2 mandar WM_CLOSE para a
        // janela principal antes de WindowCloseRequested: sem isto o navegador inteiro fechava.
        // Só o usuário (botão X, Alt+F4, barra de tarefas) fecha a janela enquanto houver popup aberto.
        var userClose = _userClose;
        _userClose = false;
        if (!userClose && Tabs.Any(t => t.OpenerId != 0 && t.Core is not null))
        {
            AppServices.Log("Fechamento da janela vindo de popup ignorado");
            e.Cancel = true;
            return;
        }
        var s = Services.Settings;
        s.OpenTabs = Tabs.Where(t => t is { IsPrivate: false, IsPanel: false, IsHome: false } && IsRestorable(t.Url)).Select(t => t.Url).ToList();
        s.WindowMaximized = WindowState == WindowState.Maximized;
        if (WindowState == WindowState.Normal)
        {
            s.WindowWidth = Width;
            s.WindowHeight = Height;
        }
        s.BlockedTotal += Services.AdBlocker.TakeBlocked();
        if (_selfTestDir is null) Services.SaveSettings();
        _closing = true;
        foreach (var t in Tabs) t.Dispose();
        _warm?.Discard(WebHost);
        _warm = null;
        Security.Close();
    }

    private static bool IsRestorable(string url) =>
        UrlRules.IsImportable(url) || (LocalFiles.ToLocalPath(url) is { } path && System.IO.File.Exists(path));

    /// <summary>Links e arquivos vindos de outra execução (Ágora como navegador/leitor de PDF padrão).</summary>
    public void OpenFromOtherInstance(IReadOnlyList<string> args)
    {
        BringToFront();
        ShowOverlay(Overlay.None);
        if (args.Count == 0) NewTab();
        foreach (var a in args) NewTab(AddressInput.ToUrl(a, Services.SearchEngine));
    }

    private void BringToFront()
    {
        if (WindowState == WindowState.Minimized) WindowState = _stateBeforeMinimize;
        Show();
        Activate();
        // Topmost liga/desliga: contorna a trava de foco do Windows quando o pedido vem de outro processo.
        Topmost = true;
        Topmost = false;
        Focus();
    }

    private WindowState _stateBeforeMinimize = WindowState.Normal;

    // ================= Arquivos locais =================

    /// <summary>Ctrl+O: PDF, HTML, imagens, texto, vídeo — tudo que o WebView2 exibe.</summary>
    public void OpenFileDialog()
    {
        var dlg = new Microsoft.Win32.OpenFileDialog
        {
            Title = "Abrir arquivo no Ágora",
            Filter = LocalFiles.OpenDialogFilter,
            Multiselect = true,
        };
        if (dlg.ShowDialog(this) != true) return;
        OpenLocalFiles(dlg.FileNames);
    }

    public void OpenLocalFiles(IEnumerable<string> paths)
    {
        ShowOverlay(Overlay.None);
        var first = true;
        foreach (var p in paths)
        {
            if (!LocalFiles.TryToFileUrl(p, out var url)) continue;
            // O primeiro arquivo reaproveita a aba se ela estiver na página inicial.
            if (first && SelectedTab is { IsHome: true } home) _ = NavigateTabAsync(home, url);
            else NewTab(url);
            first = false;
        }
    }

    private static string DocViewerCacheDir => System.IO.Path.Combine(System.IO.Path.GetTempPath(), "SearchMaster", "docviewer");

    /// <summary>Gera a página do visualizador (fora da UI) e navega a aba para ela.</summary>
    private async Task OpenDocumentAsync(BrowserTab tab, string path)
    {
        try
        {
            var page = await Task.Run(() => DocViewer.Render(path, DocViewerCacheDir));
            if (LocalFiles.TryToFileUrl(page, out var url)) await NavigateTabAsync(tab, url);
        }
        catch (Exception ex) when (ex is System.IO.IOException or UnauthorizedAccessException or InvalidOperationException)
        {
            tab.IsLoading = false;
            ShowToast($"Não foi possível abrir {System.IO.Path.GetFileName(path)}: {ex.Message}");
        }
    }

    private void Window_DragOver(object sender, DragEventArgs e)
    {
        e.Effects = e.Data.GetDataPresent(DataFormats.FileDrop) || e.Data.GetDataPresent(DataFormats.UnicodeText) ? DragDropEffects.Copy : DragDropEffects.None;
        e.Handled = true;
    }

    /// <summary>Arrastar arquivos (ou um link/texto) para a janela abre em abas. Sobre a página, o próprio WebView2 abre o arquivo.</summary>
    private void Window_Drop(object sender, DragEventArgs e)
    {
        if (e.Data.GetData(DataFormats.FileDrop) is string[] files && files.Length > 0)
        {
            OpenLocalFiles(files);
            e.Handled = true;
        }
        else if (e.Data.GetData(DataFormats.UnicodeText) is string text && text.Trim().Length > 0 && !AddressBox.IsKeyboardFocusWithin)
        {
            NewTab(AddressInput.ToUrl(text.Trim(), Services.SearchEngine));
            e.Handled = true;
        }
    }

    // ================= Abas =================

    /// <param name="opener">Aba que abriu esta (link/popup): a nova entra logo depois dela. Sem opener vai para o fim, como no Chrome.</param>
    /// <param name="deferLoad">Só guarda a URL; carrega quando a aba for selecionada.</param>
    /// <param name="popup">Aba criada pelo WebView2 (window.open/target=_blank): quem chama liga o WebView.</param>
    public BrowserTab NewTab(string? url = null, bool isPrivate = false, bool select = true, BrowserTab? opener = null, bool deferLoad = false, bool popup = false, bool panel = false)
    {
        var tab = new BrowserTab(isPrivate, panel);
        var hasUrl = url is not null && !UrlDisplay.IsHome(url);
        if (hasUrl) tab.Url = url!;
        if (deferLoad && hasUrl) tab.DeferredUrl = url;
        var index = Tabs.Count;
        if (opener is not null && Tabs.IndexOf(opener) is >= 0 and var oi)
        {
            index = oi + 1;
            // Várias abas abertas pela mesma aba ficam na ordem em que foram abertas.
            while (index < Tabs.Count && Tabs[index].OpenerId == opener.Id) index++;
        }
        tab.OpenerId = opener?.Id ?? 0;
        Tabs.Insert(index, tab);
        if (select || SelectedTab is null) SelectTab(tab);
        if (hasUrl && !popup && tab.DeferredUrl is null && tab.WebView is null) _ = NavigateTabAsync(tab, url!);
        else if (!hasUrl && !popup && select) FocusAddress();
        return tab;
    }

    public void SelectTab(BrowserTab tab)
    {
        // Trocou de aba com outra ainda crescendo até a tela: encerra o voo da anterior.
        if (CurrentOverlay == Overlay.None && !_landed && Flight.Tab != tab) LandFlight();
        if (SelectedTab is { } old && old != tab && old.Core is not null && CurrentOverlay == Overlay.None && !old.IsHome)
            _ = old.CaptureThumbnailAsync();
        SelectedTab = tab;
        foreach (var t in Tabs)
        {
            if (t.WebView is null) continue;
            t.WebView.Visibility = t == tab ? Visibility.Visible : Visibility.Hidden;
            t.SetBackground(t != tab);
        }
        if (tab.DeferredUrl is { } deferred)
        {
            tab.DeferredUrl = null;
            _ = NavigateTabAsync(tab, deferred);
        }
        UpdateContentVisibility();
        ScrollTabIntoView(tab);
    }

    public void CloseTab(BrowserTab tab)
    {
        var index = Tabs.IndexOf(tab);
        if (index < 0) return;
        Tabs.RemoveAt(index);
        if (tab.WebView is not null) WebHost.Children.Remove(tab.WebView);
        tab.Dispose();
        if (Tabs.Count == 0)
        {
            if (CurrentOverlay == Overlay.Tabs) { NewTab(select: true); return; }
            NewTab();
            return;
        }
        if (SelectedTab != tab) return;
        // Fechou uma aba aberta por link: volta para a aba de origem (como no Chrome).
        var opener = tab.OpenerId != 0 ? Tabs.FirstOrDefault(t => t.Id == tab.OpenerId) : null;
        SelectTab(opener ?? Tabs[Math.Min(index, Tabs.Count - 1)]);
    }

    public void CloseAllTabs(bool privateOnly)
    {
        foreach (var t in Tabs.Where(t => !privateOnly || t.IsPrivate).ToList()) CloseTab(t);
    }

    private void ScrollTabIntoView(BrowserTab tab)
    {
        Dispatcher.BeginInvoke(DispatcherPriority.Loaded, () =>
        {
            if (TabStripItems.ItemContainerGenerator.ContainerFromItem(tab) is FrameworkElement fe && fe.IsLoaded)
                fe.BringIntoView();
        });
    }

    // ================= Navegação =================

    /// <summary>Abre uma URL já resolvida na aba atual (ou nova). Usado pela página inicial, biblioteca e configurações.</summary>
    public void OpenUrl(string url, bool newTab = false, bool isPrivate = false)
    {
        ShowOverlay(Overlay.None);
        // A aba do painel só mostra o painel: endereço novo abre ao lado.
        if (newTab || SelectedTab is null or { IsPanel: true }) NewTab(url, isPrivate);
        else _ = NavigateTabAsync(SelectedTab, url);
    }

    public void Navigate(string input)
    {
        CloseSuggestions();
        var url = AddressInput.ToUrl(input, Services.SearchEngine);
        if (UrlDisplay.IsHome(url))
        {
            GoHome();
            return;
        }
        OpenUrl(url);
    }

    public async Task NavigateTabAsync(BrowserTab tab, string url)
    {
        tab.DeferredUrl = null;
        tab.Url = url;
        tab.IsLoading = true;
        await EnsureWebViewAsync(tab);
        await Shield.Installing;
        if (tab.Core is null) return;
        try
        {
            tab.Core.Navigate(url);
        }
        catch (ArgumentException)
        {
            tab.Core.Navigate(Services.SearchEngine.SearchUrl(url));
        }
        if (tab == SelectedTab) tab.WebView?.Focus();
    }

    public void GoHome()
    {
        ShowOverlay(Overlay.None);
        var tab = SelectedTab;
        if (tab is null) { NewTab(); return; }
        if (tab.WebView is not null)
        {
            // Volta à página inicial descartando o WebView: libera o processo de renderização.
            WebHost.Children.Remove(tab.WebView);
            tab.Dispose();
            var fresh = new BrowserTab(tab.IsPrivate);
            var i = Tabs.IndexOf(tab);
            Tabs[i] = fresh;
            SelectTab(fresh);
        }
        else
        {
            tab.Url = UrlDisplay.HomeUrl;
            tab.IsLoading = false;
            UpdateContentVisibility();
        }
        FocusAddress();
    }

    private async Task EnsureWebViewAsync(BrowserTab tab)
    {
        if (tab.Initializing is null)
        {
            var warm = tab.IsPrivate || tab.IsPanel ? null : TakeWarm();
            await tab.EnsureWebViewAsync(Services.Environment, warm, t =>
            {
                t.WebView!.Visibility = t == SelectedTab ? Visibility.Visible : Visibility.Hidden;
                if (warm is null) WebHost.Children.Add(t.WebView);
                UpdateContentVisibility();
            });
            if (tab.Core is null) return;
            if (tab is { IsPrivate: false, IsPanel: false }) await Shield.AttachAsync(tab.Core.Profile);
            if (tab.Core is null) return;
            if (tab.IsPanel) Security.Wire(tab);
            else WireWebView(tab);
        }
        else
        {
            await tab.Initializing;
        }
    }

    private WarmWebView? _warm;
    private bool _warming;
    private bool _closing;

    private WarmWebView? TakeWarm()
    {
        var warm = _warm;
        _warm = null;
        return warm is { Ready.IsFaulted: false } ? warm : null;
    }

    /// <summary>Deixa um WebView2 pronto para a próxima aba, quando nada está carregando.</summary>
    private async Task WarmUpAsync()
    {
        if (!BenchFlags.Warm || _warm is not null || _warming || _closing || GC.GetGCMemoryInfo().TotalAvailableMemoryBytes < 4L << 30) return;
        _warming = true;
        try
        {
            do await Task.Delay(300);
            while (!_closing && Tabs.Any(t => t.IsLoading));
            if (_closing) return;
            var warm = _warm = WarmWebView.Start(Services.Environment, WebHost);
            await warm.Ready;
            if (warm.View.CoreWebView2 is { } core) await Shield.AttachAsync(core.Profile);
        }
        catch (Exception e) when (TabMonitor.IsGone(e))
        {
            AppServices.Log("Aba de reserva não abriu: " + e.Message);
            _warm?.Discard(WebHost);
            _warm = null;
        }
        finally
        {
            _warming = false;
        }
    }

    private void WireWebView(BrowserTab tab)
    {
        var core = tab.Core!;
        var s = core.Settings;
        s.IsStatusBarEnabled = true;
        s.AreDevToolsEnabled = true;
        s.IsZoomControlEnabled = true;
        s.IsPasswordAutosaveEnabled = !tab.IsPrivate;
        s.IsGeneralAutofillEnabled = !tab.IsPrivate;
        s.IsReputationCheckingRequired = Services.Settings.SmartScreen;
        core.Profile.PreferredColorScheme = Services.Settings.PreferDarkPages ? CoreWebView2PreferredColorScheme.Dark : CoreWebView2PreferredColorScheme.Auto;
        Security.ApplyTrackingPrevention(core);
        var monitor = tab.Monitor = new TabMonitor(core, Services.Settings, Security.CaptureResponses, Security.IsOpen || BenchFlags.Record);
        monitor.HostRequested += (host, count) =>
        {
            // Com o filtro por pedido ligado, quem conta é ele.
            if (tab.HasRequestFilter || !Services.Settings.AdBlockEnabled || !Services.AdBlocker.IsBlockedHost(host)) return;
            if (tab.PendingSite is { } site && SiteOf(host).Equals(site, StringComparison.Ordinal)) return;
            tab.AddBlocked(count);
            Services.AdBlocker.CountBlocked(count);
        };

        core.SourceChanged += (_, _) =>
        {
            tab.Url = core.Source;
            if (tab == SelectedTab) RefreshChrome();
        };
        core.DocumentTitleChanged += (_, _) =>
        {
            tab.Title = core.DocumentTitle;
            if (!tab.IsPrivate)
            {
                var (u, t) = (core.Source, core.DocumentTitle);
                _ = Task.Run(() => Services.Database.UpdateTitle(u, t));
            }
        };
        core.NavigationStarting += (_, e) =>
        {
            // file: precisa passar: é assim que PDFs e HTMLs do computador abrem. Páginas da web não
            // conseguem navegar para file: (o Chromium bloqueia antes deste evento), então só o usuário chega aqui.
            if (!IsBrowserScheme(e.Uri))
            {
                // Esquemas externos (mailto:, ms-settings:, apps) só com confirmação.
                e.Cancel = true;
                ConfirmExternal(e.Uri);
                return;
            }
            // .docx/.pptx/.odt/.md locais: o WebView2 baixaria ou mostraria texto cru. Vira a página do visualizador.
            if (LocalFiles.ToLocalPath(e.Uri) is { } docPath && DocViewer.IsDocument(docPath))
            {
                e.Cancel = true;
                _ = OpenDocumentAsync(tab, docPath);
                return;
            }
            if (SaferAddress(e) is { } safer)
            {
                e.Cancel = true;
                // Fora do callback: navegar aqui dentro reentra no WebView2.
                Dispatcher.BeginInvoke(() => tab.Core?.Navigate(safer));
                return;
            }
            monitor.Log.Navigating(e.Uri);
            tab.PendingHost = Uri.TryCreate(e.Uri, UriKind.Absolute, out var u) ? u.Host : null;
            tab.PendingSite = tab.PendingHost is { Length: > 0 } ph ? SiteOf(ph.ToLowerInvariant()) : null;
            tab.IsLoading = true;
            tab.ThumbnailAt = default;
            tab.ResetBlocked();
            if (tab == SelectedTab) RefreshChrome();
        };
        // Documento baixado da web (Word, PowerPoint, ODT, Markdown): ao terminar, abre no visualizador numa aba nova.
        core.DownloadStarting += (_, e) =>
        {
            var op = e.DownloadOperation;
            op.StateChanged += (_, _) =>
            {
                if (op.State == CoreWebView2DownloadState.Completed && DocViewer.IsDocument(op.ResultFilePath)
                    && LocalFiles.TryToFileUrl(op.ResultFilePath, out var docUrl))
                {
                    NewTab(docUrl, tab.IsPrivate, opener: tab);
                }
            };
        };
        core.NavigationCompleted += (_, e) =>
        {
            tab.IsLoading = false;
            _ = WarmUpAsync();
            tab.CanGoBack = core.CanGoBack;
            tab.CanGoForward = core.CanGoForward;
            if (tab == SelectedTab) RefreshChrome();
            // Miniatura enquanto a aba está visível: depois de escondida, CapturePreview sai em branco.
            if (e.IsSuccess) _ = Dispatcher.InvokeAsync(async () =>
            {
                await Task.Delay(1200);
                if (tab == SelectedTab && CurrentOverlay == Overlay.None && _landed && !tab.IsLoading) await tab.CaptureThumbnailAsync();
            });
            if (e.IsSuccess && !tab.IsPrivate)
            {
                var (url, title) = (core.Source, core.DocumentTitle);
                _ = Task.Run(() => Services.Database.RecordVisit(url, title, DateTimeOffset.UtcNow));
            }
        };
        core.HistoryChanged += (_, _) =>
        {
            tab.CanGoBack = core.CanGoBack;
            tab.CanGoForward = core.CanGoForward;
        };
        core.NewWindowRequested += async (_, e) =>
        {
            var deferral = e.GetDeferral();
            BrowserTab? child = null;
            // Nunca deixa o WebView2 abrir janela própria fora das abas; sem NewWindow o window.open devolve null.
            e.Handled = true;
            try
            {
                child = NewTab(e.Uri, tab.IsPrivate, select: e.IsUserInitiated, opener: tab, popup: true);
                child.IsLoading = true;
                await EnsureWebViewAsync(child);
                // Popup de login fechado (ou aba de origem fechada) enquanto o WebView2 subia: não entrega
                // um CoreWebView2 já descartado ao Chromium.
                if (child.Core is null || !Tabs.Contains(child) || !Tabs.Contains(tab)) return;
                // Bug do WebView2 (WebView2Feedback #4181): sem uma chamada CDP antes de NewWindow, o
                // WebResourceRequested da aba nova perde as primeiras requisições e PDFs abertos em
                // nova aba (target=_blank) podem ficar em branco.
                try
                {
                    await child.Core.CallDevToolsProtocolMethodAsync("Runtime.enable", "{}");
                }
                catch (Exception ex) when (ex is System.Runtime.InteropServices.COMException or InvalidOperationException)
                {
                }
                if (child.Core is null || !Tabs.Contains(child)) return;
                e.NewWindow = child.Core;
            }
            catch (Exception ex) when (ex is System.Runtime.InteropServices.COMException or InvalidOperationException or ArgumentException or ObjectDisposedException)
            {
                // Sem aba nova o Chromium cancela o window.open; o site (Figma, Google) segue de pé.
                AppServices.Log($"Popup não pôde virar aba ({e.Uri}): {ex}");
                if (child is not null && Tabs.Contains(child)) CloseTab(child);
            }
            finally
            {
                deferral.Complete();
            }
        };
        // window.close() de popup de login (Google, Microsoft, Apple) chega aqui de dentro do próprio
        // WebView2. Descartar o controle dentro do callback dele derruba o processo: fecha no próximo ciclo.
        core.WindowCloseRequested += (_, _) => Dispatcher.BeginInvoke(() => CloseTab(tab));
        core.ContainsFullScreenElementChanged += (_, _) => SetFullscreen(core.ContainsFullScreenElement);
        core.ProcessFailed += (_, e) =>
        {
            AppServices.Log($"Processo do WebView2 falhou: {e.ProcessFailedKind} {e.Reason}");
            if (e.ProcessFailedKind is CoreWebView2ProcessFailedKind.RenderProcessExited or CoreWebView2ProcessFailedKind.RenderProcessUnresponsive)
                ShowToast("A página travou. Pressione F5 para recarregar.");
        };

        UpdateRequestFilter(tab);
        core.WebResourceRequested += (_, e) =>
        {
            if (Services.Settings.GlobalPrivacyControl && e.Request.Uri.StartsWith("http", StringComparison.Ordinal)) e.Request.Headers.SetHeader("Sec-GPC", "1");
            if (!Services.Settings.AdBlockEnabled) return;
            // Roda na thread de UI para cada requisição da página: tem que ser barato (sem Uri, sem LINQ).
            var host = HostOf(e.Request.Uri);
            if (host.Length == 0) return;
            // Primeira parte nunca é bloqueada: o usuário digitou/clicou nesse site.
            if (tab.PendingSite is { } site && SiteOf(host).Equals(site, StringComparison.Ordinal)) return;
            if (!Services.AdBlocker.IsBlockedHost(host)) return;
            e.Response = Services.Environment.CreateWebResourceResponse(null, 403, "Blocked", "Content-Type: text/plain");
            tab.AddBlocked();
            monitor.Log.Blocked(e.Request.Uri, "Bloqueado pelo escudo do navegador");
            Services.AdBlocker.CountBlocked();
        };
    }

    /// <summary>
    /// Bloqueio por pedido, só onde o escudo do motor não alcança: aba privada, ou enquanto ele é instalado.
    /// Com o filtro ligado cada pedido da página (inclusive iframes e workers) espera a thread de UI.
    /// </summary>
    private void UpdateRequestFilter(BrowserTab tab)
    {
        if (tab.Core is not { } core || tab.IsPanel) return;
        var wanted = BenchFlags.Filter ?? (tab.IsPrivate || !Shield.Active);
        if (wanted == tab.HasRequestFilter) return;
        tab.HasRequestFilter = wanted;
        if (wanted && !tab.WatchesServiceWorkers)
        {
            tab.WatchesServiceWorkers = true;
            _ = WatchServiceWorkersAsync(tab, core);
        }
        try
        {
            if (wanted) core.AddWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All, CoreWebView2WebResourceRequestSourceKinds.All);
            else core.RemoveWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All, CoreWebView2WebResourceRequestSourceKinds.All);
        }
        catch (Exception e) when (e is NotImplementedException or System.Runtime.InteropServices.COMException or ArgumentException)
        {
            // Runtime antigo sem filtro por origem (iframes/workers): fica só o documento principal e subrecursos.
            if (wanted) core.AddWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All);
            else core.RemoveWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All);
        }
    }

    /// <summary>
    /// Bug do WebView2 (WebView2Feedback #5764): com o filtro de WebResourceRequested acima, service workers
    /// com static routing (Gmail: /mail/sw.js) travam em "starting" e a página carrega pela metade (sem ícones,
    /// "Não conectado", loading eterno). Remover o filtro não resolve; parar o worker preso via CDP resolve.
    /// </summary>
    private static async Task WatchServiceWorkersAsync(BrowserTab tab, CoreWebView2 core)
    {
        var dog = new ServiceWorkerWatchdog();
        var checking = false;
        try
        {
            var receiver = core.GetDevToolsProtocolEventReceiver("ServiceWorker.workerVersionUpdated");
            receiver.DevToolsProtocolEventReceived += (_, e) =>
            {
                dog.OnVersionsUpdated(e.ParameterObjectAsJson, DateTimeOffset.UtcNow);
                if (dog.StartingCount == 0 || checking) return;
                checking = true;
                _ = CheckLaterAsync();
            };
            await core.CallDevToolsProtocolMethodAsync("ServiceWorker.enable", "{}");
        }
        catch (Exception e) when (e is System.Runtime.InteropServices.COMException or InvalidOperationException or ObjectDisposedException)
        {
            AppServices.Log($"Vigia de service worker indisponível: {e.Message}");
        }

        // Eventos e continuações rodam na thread de UI: sem concorrência no watchdog.
        async Task CheckLaterAsync()
        {
            try
            {
                while (dog.StartingCount > 0)
                {
                    await Task.Delay(dog.Threshold + TimeSpan.FromMilliseconds(250));
                    if (!ReferenceEquals(tab.Core, core)) return; // aba fechada ou WebView descartado
                    foreach (var id in dog.TakeStuck(DateTimeOffset.UtcNow))
                    {
                        AppServices.Log($"Service worker {id} preso em starting (WebView2 #5764): parando para destravar a página.");
                        try
                        {
                            await core.CallDevToolsProtocolMethodAsync("ServiceWorker.stopWorker", JsonSerializer.Serialize(new { versionId = id }));
                        }
                        catch (Exception e) when (e is System.Runtime.InteropServices.COMException or InvalidOperationException or ObjectDisposedException or ArgumentException)
                        {
                            AppServices.Log($"stopWorker falhou: {e.Message}");
                        }
                    }
                }
            }
            finally
            {
                checking = false;
            }
        }
    }

    private static readonly HashSet<string> BrowserSchemes = new(StringComparer.OrdinalIgnoreCase)
    {
        "http", "https", "file", "about", "blob", "data", "edge", "chrome-extension", "view-source",
    };

    /// <summary>Esquemas que o próprio navegador abre; o resto (mailto:, ms-settings:, apps) pede confirmação.</summary>
    private static bool IsBrowserScheme(string uri)
    {
        var i = uri.IndexOf(':');
        return i > 0 && BrowserSchemes.Contains(uri[..i]);
    }

    /// <summary>Endereço sem rastreamento ou em HTTPS, conforme as proteções. Só navegação nova: redirecionamento de login não é tocado.</summary>
    private string? SaferAddress(CoreWebView2NavigationStartingEventArgs e)
    {
        if (e.IsRedirected || !IsPlainGet(e)) return null;
        var url = Services.Settings.CleanLinks ? LinkRules.Clean(e.Uri) : null;
        return Services.Settings.HttpsOnly && LinkRules.ToHttps(url ?? e.Uri) is { } https ? https : url;
    }

    /// <summary>Formulário enviado (POST) traz Content-Type; navegar de novo perderia o corpo.</summary>
    private static bool IsPlainGet(CoreWebView2NavigationStartingEventArgs e) => !e.RequestHeaders.Contains("Content-Type");

    private static string HostOf(string url) => Core.Browsing.HostNames.HostOf(url);

    private static string SiteOf(string host) => Core.Browsing.HostNames.SiteOf(host);

    private void ConfirmExternal(string uri)
    {
        var scheme = uri.Split(':', 2)[0];
        if (scheme is "javascript" or "file" or "vbscript") return;
        var r = MessageBox.Show(this, $"Abrir este link em outro aplicativo?\n\n{uri[..Math.Min(uri.Length, 200)]}", "Ágora",
            MessageBoxButton.YesNo, MessageBoxImage.Question);
        if (r != MessageBoxResult.Yes) return;
        try
        {
            System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(uri) { UseShellExecute = true });
        }
        catch (System.ComponentModel.Win32Exception ex)
        {
            ShowToast("Nenhum aplicativo abre esse link: " + ex.Message);
        }
    }

    // ================= Interface =================

    private void Selected_PropertyChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(BrowserTab.IsLoading)) UpdateProgress();
        if (e.PropertyName is nameof(BrowserTab.Url) or nameof(BrowserTab.IsHome)) RefreshChrome();
        if (e.PropertyName is nameof(BrowserTab.Blocked)) UpdateBlockedCount();
    }

    private void RefreshChrome()
    {
        var tab = SelectedTab;
        if (tab is null) return;
        if (!AddressBox.IsKeyboardFocusWithin) SetAddressText(tab.IsHome || tab.IsPanel ? "" : tab.IsLocal ? LocalFiles.ToLocalPath(tab.Url) ?? tab.Url : tab.Url);
        PrivateBadge.Visibility = tab.IsPrivate ? Visibility.Visible : Visibility.Collapsed;
        (SecurityIcon.Text, SecurityIcon.Foreground, SecurityIcon.ToolTip) = tab.IsHome || AddressBox.IsKeyboardFocusWithin
            ? ("", (Brush)FindResource("Red"), "Pesquisa")
            : tab.IsPanel
                ? ("\uEA18", (Brush)FindResource("Red"), "Painel de segurança do Ágora")
            : tab.IsLocal
                ? ("", (Brush)FindResource("TextHigh"), "Arquivo do computador")
                : tab.IsSecure
                    ? ("", (Brush)FindResource("TextHigh"), "Conexão segura. Clique para ver tráfego, cookies e rastreadores.")
                    : ("", (Brush)FindResource("Warning"), "Conexão não segura. Clique para ver tráfego, cookies e rastreadores.");
        ReloadButton.Content = tab.IsLoading ? "" : "";
        ReloadButton.ToolTip = tab.IsLoading ? "Parar (Esc)" : "Recarregar (F5)";
        UpdateStar();
        UpdateKeyButton();
        StoreButton.Visibility = !tab.IsPanel && CrxPackage.IdFrom(tab.Url) is not null ? Visibility.Visible : Visibility.Collapsed;
        UpdateBlockedCount();
        UpdateProgress();
        UpdateContentVisibility();
        Title = tab.IsHome ? "Ágora" : $"{tab.DisplayTitle} — Ágora";
    }

    private void UpdateContentVisibility()
    {
        var tab = SelectedTab;
        var showWeb = CurrentOverlay == Overlay.None && _landed && tab is { IsHome: false, WebView: not null };
        // Overlays escondem o WebView2 inteiro: ele é uma janela nativa e ficaria por cima do WPF.
        WebHost.Visibility = showWeb ? Visibility.Visible : Visibility.Collapsed;
        // Em voo a página inicial fica embaixo da grade, que é WPF e se dissolve sobre ela.
        var homeVisible = (CurrentOverlay == Overlay.None || Flight.Tab is not null) && (tab is null || tab.IsHome || tab.WebView is null);
        if (homeVisible && Home.Visibility != Visibility.Visible)
        {
            if (_landed) Transitions.Enter(Home);
            else Transitions.Reset(Home);
        }
        Home.Visibility = homeVisible ? Visibility.Visible : Visibility.Collapsed;
        Home.SetPrivate(tab?.IsPrivate == true);
    }

    private void UpdateProgress()
    {
        var loading = SelectedTab?.IsLoading == true;
        ReloadButton.Content = loading ? "" : "";
        if (loading == _progressShown) return;
        _progressShown = loading;
        if (loading)
        {
            Progress.BeginAnimation(OpacityProperty, null);
            Progress.Opacity = 1;
            ProgressScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(0.08, 0.85, TimeSpan.FromSeconds(6)) { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut } });
        }
        else
        {
            ProgressScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(1, TimeSpan.FromMilliseconds(180)) { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut } });
            Progress.BeginAnimation(OpacityProperty, new DoubleAnimation(0, TimeSpan.FromMilliseconds(300)) { BeginTime = TimeSpan.FromMilliseconds(180) });
        }
    }

    private bool _progressShown;

    private void UpdateBlockedCount()
    {
        var on = Services.Settings.AdBlockEnabled;
        BlockedCount.Text = on ? (SelectedTab?.Blocked ?? 0).ToString(System.Globalization.CultureInfo.InvariantCulture) : "off";
        ShieldIcon.Foreground = (Brush)FindResource(on ? "Red" : "TextLow");
        ShieldButton.ToolTip = on
            ? $"Bloqueio de anúncios ativo: {SelectedTab?.Blocked ?? 0} bloqueados nesta página. Clique para desativar."
            : "Bloqueio de anúncios desativado. Clique para ativar.";
    }

    private void UpdateStar()
    {
        var tab = SelectedTab;
        if (tab is null || tab.IsHome || tab.IsPrivate || tab.IsPanel)
        {
            StarButton.Visibility = Visibility.Collapsed;
            return;
        }
        StarButton.Visibility = Visibility.Visible;
        var url = tab.Url;
        _ = Task.Run(() => Services.Database.IsBookmarked(url)).ContinueWith(t =>
        {
            if (SelectedTab?.Url != url) return;
            StarButton.Content = t.Result ? "" : "";
            StarButton.Foreground = (Brush)FindResource(t.Result ? "Red" : "TextHigh");
        }, TaskScheduler.FromCurrentSynchronizationContext());
    }

    private void UpdateKeyButton()
    {
        var tab = SelectedTab;
        KeyButton.Visibility = Visibility.Collapsed;
        if (tab is null || tab.IsHome || tab.IsPrivate || tab.IsPanel) return;
        var origin = UrlRules.Origin(tab.Url);
        if (origin is null) return;
        _ = Task.Run(() => Services.Database.LoginsForOrigin(origin)).ContinueWith(t =>
        {
            if (SelectedTab != tab || UrlRules.Origin(tab.Url) != origin) return;
            KeyButton.Visibility = t.Result.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
            KeyButton.Tag = t.Result;
        }, TaskScheduler.FromCurrentSynchronizationContext());
    }

    /// <summary>Troca de tela. <paramref name="origin"/>: de onde a aba cresce ao sair da grade (padrão: o card dela).</summary>
    public void ShowOverlay(Overlay overlay, Rect? origin = null)
    {
        if (overlay == CurrentOverlay) return;
        CloseSuggestions();
        var previous = CurrentOverlay;
        CurrentOverlay = overlay;
        if (ThemeManager.Settings.Transition != Core.Theming.TransitionStyle.None && SelectedTab is { } tab)
        {
            if (previous == Overlay.None && overlay == Overlay.Tabs) { FlyToGrid(tab); return; }
            if (previous == Overlay.Tabs && overlay == Overlay.None) { FlyToPage(tab, origin); return; }
        }
        LandFlight();
        if (overlay == Overlay.Tabs)
        {
            TabsOverview.OnShown(SelectedTab);
            TabsOverview.ApplyReveal(1, null);
        }
        if (overlay == Overlay.Settings) Settings.OnShown();
        UpdateContentVisibility();
        // Sobre o WebView2 (janela nativa, sempre por cima) não há como a tela sair animada.
        var overWeb = WebHost.Visibility == Visibility.Visible;
        foreach (var (kind, view) in new (Overlay, FrameworkElement)[] { (Overlay.Tabs, TabsOverview), (Overlay.Library, Library), (Overlay.Settings, Settings) })
        {
            if (kind == overlay) Transitions.Enter(view);
            else if (kind == previous && !overWeb) Transitions.Leave(view);
            else view.Visibility = Visibility.Collapsed;
        }
    }

    /// <summary>A página encolhe até o card dela e a grade se abre em volta.</summary>
    private void FlyToGrid(BrowserTab tab)
    {
        Library.Visibility = Settings.Visibility = Visibility.Collapsed;
        Transitions.Reset(TabsOverview);
        // Reaberta no meio do fechamento: a mesma foto volta de onde está.
        if (_landed || Flight.Tab != tab)
        {
            Flight.Snap(0);
            TabsOverview.OnShown(tab);
            TabsOverview.ApplyReveal(0, tab);
            Flight.Carry(tab, tab.IsHome ? SnapshotHome(tab) : tab.FullShot ?? tab.Thumbnail, CardRect(tab));
        }
        _landed = false;
        UpdateContentVisibility();
        Flight.FlyTo(1, () =>
        {
            Flight.Release();
            TabsOverview.ApplyReveal(1, null);
            UpdateContentVisibility();
        });
    }

    /// <summary>O card da aba escolhida cresce até virar a página.</summary>
    private void FlyToPage(BrowserTab tab, Rect? origin)
    {
        if (Flight.Tab != tab)
        {
            // Outra aba escolhida com a grade ainda chegando: a grade termina de chegar neste quadro.
            Flight.Snap(1);
            Flight.Carry(tab, origin is null ? tab.FullShot ?? tab.Thumbnail : null, origin ?? CardRect(tab));
        }
        TabsOverview.IsHitTestVisible = false;
        _landed = false;
        UpdateContentVisibility();
        Flight.FlyTo(0, LandFlight);
    }

    private bool _landed = true;

    /// <summary>Fim do voo até a página (ou troca de tela no meio dele): mostra o conteúdo real.</summary>
    private void LandFlight()
    {
        if (_landed) return;
        _landed = true;
        Flight.Snap(CurrentOverlay == Overlay.None ? 0 : 1);
        if (CurrentOverlay == Overlay.None) TabsOverview.Visibility = Visibility.Collapsed;
        foreach (var t in Tabs) t.FullShot = null;
        UpdateContentVisibility();
        // O WebView2 leva alguns quadros para reaparecer: a foto fica embaixo dele até lá.
        var flown = Flight.Tab;
        if (WebHost.Visibility != Visibility.Visible) Flight.Release();
        else _ = DropLaterAsync(flown);
    }

    private async Task DropLaterAsync(BrowserTab? flown)
    {
        await Task.Delay(250);
        if (_landed && Flight.Tab == flown) Flight.Release();
    }

    private Rect CardRect(BrowserTab tab) => TabsOverview.PreviewRect(tab, ContentArea)
        ?? new Rect(ContentArea.ActualWidth / 4, ContentArea.ActualHeight / 4, ContentArea.ActualWidth / 2, ContentArea.ActualHeight / 2);

    /// <summary>Foto da página inicial (WPF): também vira a miniatura do card.</summary>
    private System.Windows.Media.Imaging.BitmapSource? SnapshotHome(BrowserTab tab)
    {
        if (Home.Visibility != Visibility.Visible || Home.ActualWidth < 1 || Home.ActualHeight < 1) return tab.Thumbnail;
        var bmp = new System.Windows.Media.Imaging.RenderTargetBitmap((int)Home.ActualWidth, (int)Home.ActualHeight, 96, 96, PixelFormats.Pbgra32);
        bmp.Render(Home);
        bmp.Freeze();
        tab.Thumbnail = bmp;
        return bmp;
    }

    public async Task ShowTabsOverviewAsync()
    {
        // Foto nova para a página encolher sem salto; demorou, vai com a última miniatura.
        if (SelectedTab is { IsHome: false, Core: not null } t && CurrentOverlay == Overlay.None && !Flight.IsFlying)
        {
            using var late = new CancellationTokenSource();
            await Task.WhenAny(t.CaptureThumbnailAsync(full: true, late.Token), Task.Delay(160));
            await late.CancelAsync();
            if (CurrentOverlay != Overlay.None) return;
        }
        ShowOverlay(Overlay.Tabs);
    }

    public void ShowLibrary(LibrarySection section)
    {
        ShowOverlay(Overlay.Library);
        Library.Show(section);
    }

    public void ShowToast(string text)
    {
        ToastText.Text = text;
        var anim = new DoubleAnimationUsingKeyFrames();
        anim.KeyFrames.Add(new LinearDoubleKeyFrame(1, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(150))));
        anim.KeyFrames.Add(new LinearDoubleKeyFrame(1, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(3200))));
        anim.KeyFrames.Add(new LinearDoubleKeyFrame(0, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(3600))));
        Toast.BeginAnimation(OpacityProperty, anim);
    }

    private void SetFullscreen(bool on)
    {
        if (on == _isFullscreen) return;
        _isFullscreen = on;
        if (on)
        {
            _stateBeforeFullscreen = WindowState;
            TitleRow.Height = new GridLength(0);
            ToolbarRow.Height = new GridLength(0);
            BookmarksRow.Height = new GridLength(0);
            WindowState = WindowState.Normal;
            WindowState = WindowState.Maximized;
        }
        else
        {
            TitleRow.Height = new GridLength(42);
            ToolbarRow.Height = new GridLength(56);
            BookmarksRow.Height = GridLength.Auto;
            WindowState = _stateBeforeFullscreen;
        }
        UpdateMaximizeState();
    }

    private void UpdateMaximizeState()
    {
        // Com WindowChrome, a janela maximizada vaza ~7 px para fora da tela.
        Root.Margin = WindowState == WindowState.Maximized && !_isFullscreen ? new Thickness(7) : new Thickness(0);
        MaxButton.Content = WindowState == WindowState.Maximized ? "" : "";
        MaxButton.ToolTip = WindowState == WindowState.Maximized ? "Restaurar" : "Maximizar";
    }

    // ================= Barra de endereço e sugestões =================

    public void FocusAddress()
    {
        Dispatcher.BeginInvoke(DispatcherPriority.Input, () =>
        {
            AddressBox.Focus();
            Keyboard.Focus(AddressBox);
            AddressBox.SelectAll();
        });
    }

    private void SetAddressText(string text)
    {
        _settingAddress = true;
        AddressBox.Text = text;
        _settingAddress = false;
        AddressHint.Visibility = text.Length == 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private void AddressBox_GotFocus(object sender, KeyboardFocusChangedEventArgs e)
    {
        AddressBox.SelectAll();
        RefreshChrome();
    }

    private void AddressBox_PreviewMouseDown(object sender, MouseButtonEventArgs e)
    {
        // Primeiro clique seleciona tudo (como em qualquer navegador).
        if (!AddressBox.IsKeyboardFocusWithin)
        {
            AddressBox.Focus();
            e.Handled = true;
        }
    }

    private void AddressBox_LostFocus(object sender, KeyboardFocusChangedEventArgs e)
    {
        if (SuggestionPopup.IsMouseOver) return;
        CloseSuggestions();
        RefreshChrome();
    }

    private void AddressBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        AddressHint.Visibility = AddressBox.Text.Length == 0 ? Visibility.Visible : Visibility.Collapsed;
        if (_settingAddress || !AddressBox.IsKeyboardFocusWithin) return;
        _typedText = AddressBox.Text;
        _activeSuggestion = -1;
        _suggestTimer.Stop();
        _suggestTimer.Start();
    }

    private async Task UpdateSuggestionsAsync(string text)
    {
        _suggestCts?.Cancel();
        _suggestCts = new CancellationTokenSource();
        var ct = _suggestCts.Token;
        if (text.Trim().Length == 0)
        {
            CloseSuggestions();
            return;
        }
        var isPrivate = SelectedTab?.IsPrivate == true;
        var history = isPrivate ? [] : await Task.Run(() => Services.Database.SuggestHistory(text, 3), ct);
        IReadOnlyList<string> remote = [];
        if (Services.Settings.SearchSuggestions && !isPrivate)
        {
            try
            {
                remote = await Services.Suggestions.FetchAsync(text, ct);
            }
            catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or OperationCanceledException)
            {
                // Sem rede ou digitação mais nova: fica só com o histórico.
            }
        }
        if (ct.IsCancellationRequested || _typedText != text || !AddressBox.IsKeyboardFocusWithin) return;
        _suggestions.Clear();
        foreach (var h in history)
            _suggestions.Add(new SuggestionVm { Item = new Suggestion(h.Title.Length > 0 ? h.Title : UrlDisplay.Host(h.Url), h.Url, FromHistory: true) });
        foreach (var r in remote.Where(r => !r.Equals(text.Trim(), StringComparison.OrdinalIgnoreCase)).Take(GoogleSuggestions.MaxResults - history.Count))
            _suggestions.Add(new SuggestionVm { Item = new Suggestion(r) });
        if (_suggestions.Count == 0)
            _suggestions.Add(new SuggestionVm { Item = new Suggestion(text.Trim()) });
        SuggestionPopup.IsOpen = true;
    }

    public void CloseSuggestions()
    {
        _suggestCts?.Cancel();
        _suggestTimer.Stop();
        SuggestionPopup.IsOpen = false;
        _suggestions.Clear();
        _activeSuggestion = -1;
    }

    private void MoveSuggestion(int delta)
    {
        if (!SuggestionPopup.IsOpen || _suggestions.Count == 0) return;
        if (_activeSuggestion >= 0) _suggestions[_activeSuggestion].IsActive = false;
        _activeSuggestion = (_activeSuggestion + delta + _suggestions.Count + 1) % (_suggestions.Count + 1);
        if (_activeSuggestion == _suggestions.Count) _activeSuggestion = -1;
        _settingAddress = true;
        if (_activeSuggestion >= 0)
        {
            var s = _suggestions[_activeSuggestion];
            s.IsActive = true;
            AddressBox.Text = s.Item.Url ?? s.Item.Text;
        }
        else
        {
            AddressBox.Text = _typedText;
        }
        AddressBox.CaretIndex = AddressBox.Text.Length;
        _settingAddress = false;
    }

    private void AddressBox_PreviewKeyDown(object sender, KeyEventArgs e)
    {
        switch (e.Key)
        {
            case Key.Down: MoveSuggestion(1); e.Handled = true; break;
            case Key.Up: MoveSuggestion(-1); e.Handled = true; break;
            case Key.Enter:
                e.Handled = true;
                if (_activeSuggestion >= 0 && _suggestions[_activeSuggestion].Item.Url is { } url)
                {
                    CloseSuggestions();
                    OpenUrl(url);
                }
                else
                {
                    // Alt+Enter abre em nova aba.
                    var text = AddressBox.Text;
                    if (Keyboard.Modifiers.HasFlag(ModifierKeys.Alt)) { CloseSuggestions(); NewTab(AddressInput.ToUrl(text, Services.SearchEngine)); }
                    else Navigate(text);
                }
                break;
            case Key.Escape:
                e.Handled = true;
                if (SuggestionPopup.IsOpen) CloseSuggestions();
                else
                {
                    RefreshChrome();
                    SelectedTab?.WebView?.Focus();
                }
                break;
        }
    }

    private void Suggestion_Click(object sender, MouseButtonEventArgs e)
    {
        if ((sender as FrameworkElement)?.Tag is not SuggestionVm vm) return;
        CloseSuggestions();
        if (vm.Item.Url is { } url) OpenUrl(url);
        else Navigate(vm.Item.Text);
    }

    // ================= Atalhos =================

    private void OnPreviewKeyDown(object sender, KeyEventArgs e)
    {
        var ctrl = Keyboard.Modifiers.HasFlag(ModifierKeys.Control);
        var shift = Keyboard.Modifiers.HasFlag(ModifierKeys.Shift);
        var alt = Keyboard.Modifiers.HasFlag(ModifierKeys.Alt);
        var key = e.Key == Key.System ? e.SystemKey : e.Key;
        var handled = true;
        switch (key)
        {
            case Key.T when ctrl && !shift: ShowOverlay(Overlay.None); NewTab(); break;
            case Key.N when ctrl && shift: ShowOverlay(Overlay.None); NewTab(isPrivate: true); break;
            case Key.W when ctrl: if (SelectedTab is { } t) CloseTab(t); break;
            case Key.F4 when ctrl: if (SelectedTab is { } t4) CloseTab(t4); break;
            case Key.L when ctrl: ShowOverlay(Overlay.None); FocusAddress(); break;
            case Key.E when ctrl: ShowOverlay(Overlay.None); FocusAddress(); break;
            case Key.F6: ShowOverlay(Overlay.None); FocusAddress(); break;
            case Key.Tab when ctrl: CycleTab(shift ? -1 : 1); break;
            case Key.PageDown when ctrl: CycleTab(1); break;
            case Key.PageUp when ctrl: CycleTab(-1); break;
            case >= Key.D1 and <= Key.D9 when ctrl:
                var n = key - Key.D1;
                if (Tabs.Count > 0) SelectTab(key == Key.D9 ? Tabs[^1] : Tabs[Math.Min(n, Tabs.Count - 1)]);
                break;
            case Key.F5: Reload(ignoreCache: ctrl); break;
            case Key.R when ctrl: Reload(ignoreCache: shift); break;
            case Key.Left when alt: SelectedTab?.Core?.GoBack(); break;
            case Key.Right when alt: SelectedTab?.Core?.GoForward(); break;
            case Key.BrowserBack: SelectedTab?.Core?.GoBack(); break;
            case Key.BrowserForward: SelectedTab?.Core?.GoForward(); break;
            case Key.Home when alt: GoHome(); break;
            case Key.D when ctrl: ToggleBookmark(); break;
            case Key.J when ctrl: SelectedTab?.Core?.OpenDefaultDownloadDialog(); break;
            case Key.H when ctrl: ShowLibrary(LibrarySection.History); break;
            case Key.O when ctrl && shift: ShowLibrary(LibrarySection.Bookmarks); break;
            case Key.O when ctrl && !shift: OpenFileDialog(); break;
            case Key.B when ctrl && shift: ToggleBookmarksBar(); break;
            case Key.S when ctrl && shift: Security.Open(); break;
            case Key.A when ctrl && shift: _ = ShowTabsOverviewAsync(); break;
            case Key.F when alt: OpenMenu(); break;
            case Key.F11: ToggleWindowFullscreen(); break;
            case Key.Escape when CurrentOverlay != Overlay.None: ShowOverlay(Overlay.None); break;
            case Key.Escape when SelectedTab?.IsLoading == true && !AddressBox.IsKeyboardFocusWithin: SelectedTab.Core?.Stop(); break;
            case Key.OemPlus or Key.Add when ctrl: Zoom(0.1); break;
            case Key.OemMinus or Key.Subtract when ctrl: Zoom(-0.1); break;
            case Key.D0 or Key.NumPad0 when ctrl: if (SelectedTab?.WebView is { } w) w.ZoomFactor = 1; break;
            default: handled = false; break;
        }
        if (handled) e.Handled = true;
    }

    private void CycleTab(int delta)
    {
        if (Tabs.Count < 2 || SelectedTab is null) return;
        var i = (Tabs.IndexOf(SelectedTab) + delta + Tabs.Count) % Tabs.Count;
        SelectTab(Tabs[i]);
    }

    private void Reload(bool ignoreCache)
    {
        var core = SelectedTab?.Core;
        if (core is null) return;
        if (ignoreCache) _ = core.CallDevToolsProtocolMethodAsync("Page.reload", "{\"ignoreCache\":true}");
        else core.Reload();
    }

    private void Zoom(double delta)
    {
        if (SelectedTab?.WebView is not { } w) return;
        w.ZoomFactor = Math.Clamp(Math.Round(w.ZoomFactor + delta, 2), 0.25, 5);
        ShowToast($"Zoom {w.ZoomFactor:P0}");
    }

    private void ToggleWindowFullscreen()
    {
        if (SelectedTab?.Core?.ContainsFullScreenElement == true) return;
        SetFullscreen(!_isFullscreen);
    }

    internal void ToggleBookmarkForTest() => ToggleBookmark();

    private void ToggleBookmark()
    {
        var tab = SelectedTab;
        if (tab is null || tab.IsHome || tab.IsPrivate || tab.IsPanel) return;
        var added = Services.Database.ToggleBookmark(tab.Url, tab.Title);
        ShowToast(added ? "Adicionado aos favoritos" : "Removido dos favoritos");
        UpdateStar();
        RefreshBookmarksBar();
    }

    // ================= Handlers de botões =================

    private void Minimize_Click(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;
    private void Maximize_Click(object sender, RoutedEventArgs e) => WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
    private void Close_Click(object sender, RoutedEventArgs e)
    {
        _userClose = true;
        Close();
    }

    /// <summary>Fechamento pedido pelo usuário (X, Alt+F4, barra de tarefas); ver OnClosing.</summary>
    private bool _userClose;

    private const int WmSysCommand = 0x0112;
    private const int ScClose = 0xF060;

    private IntPtr WatchSysClose(IntPtr hwnd, int msg, IntPtr wParam, IntPtr lParam, ref bool handled)
    {
        if (msg == WmSysCommand && (wParam.ToInt64() & 0xFFF0) == ScClose) _userClose = true;
        return IntPtr.Zero;
    }
    private void NewTab_Click(object sender, RoutedEventArgs e) { ShowOverlay(Overlay.None); NewTab(); }
    private void Back_Click(object sender, RoutedEventArgs e) => SelectedTab?.Core?.GoBack();
    private void Forward_Click(object sender, RoutedEventArgs e) => SelectedTab?.Core?.GoForward();
    private void Home_Click(object sender, RoutedEventArgs e) => GoHome();
    private void Star_Click(object sender, RoutedEventArgs e) => ToggleBookmark();
    private void TabsOverview_Click(object sender, RoutedEventArgs e)
    {
        if (CurrentOverlay == Overlay.Tabs) ShowOverlay(Overlay.None);
        else _ = ShowTabsOverviewAsync();
    }

    private void Reload_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedTab?.IsLoading == true) SelectedTab.Core?.Stop();
        else Reload(ignoreCache: false);
    }

    private async void Shield_Click(object sender, RoutedEventArgs e)
    {
        Services.Settings.AdBlockEnabled = !Services.Settings.AdBlockEnabled;
        Services.SaveSettings();
        UpdateBlockedCount();
        ShowToast(Services.Settings.AdBlockEnabled ? "Bloqueio de anúncios ativado" : "Bloqueio de anúncios desativado");
        await Shield.ApplyAsync();
        if (SelectedTab?.Core is { } core) core.Reload();
    }

    /// <summary>O painel mudou o bloqueio: o escudo da barra acompanha.</summary>
    public void OnProtectionsChanged()
    {
        UpdateBlockedCount();
        _ = Shield.ApplyAsync();
    }

    private void SecurityIcon_Click(object sender, MouseButtonEventArgs e)
    {
        e.Handled = true;
        if (SelectedTab is { IsPanel: false }) Security.Open();
    }

    private async void StoreButton_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedTab is not { } tab) return;
        StoreButton.IsEnabled = false;
        try
        {
            ShowToast("Baixando a extensão…");
            if (await Security.Extensions.InstallAsync(tab.Url) is not { } name) return;
            Security.Open("extensoes");
            ShowToast(name + " instalada");
        }
        catch (Exception ex) when (ex is InvalidOperationException or System.IO.IOException or System.IO.InvalidDataException or UnauthorizedAccessException
                                       or TaskCanceledException or System.Runtime.InteropServices.COMException)
        {
            AppServices.Log("Extensão não instalada: " + ex);
            ShowToast(ex is TaskCanceledException ? "A loja demorou demais para responder." : ex.Message);
        }
        finally
        {
            StoreButton.IsEnabled = true;
        }
    }

    private void TabStrip_Click(object sender, MouseButtonEventArgs e)
    {
        if ((sender as FrameworkElement)?.Tag is not BrowserTab tab) return;
        if (e.OriginalSource is DependencyObject d && FindParent<Button>(d) is not null) return;
        ShowOverlay(Overlay.None);
        SelectTab(tab);
    }

    private void TabStrip_MouseUp(object sender, MouseButtonEventArgs e)
    {
        // Botão do meio fecha a aba.
        if (e.ChangedButton == MouseButton.Middle && (sender as FrameworkElement)?.Tag is BrowserTab tab) CloseTab(tab);
    }

    private void TabStripClose_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.Tag is BrowserTab tab) CloseTab(tab);
    }

    private void TabStrip_MouseWheel(object sender, MouseWheelEventArgs e)
    {
        TabStripScroll.ScrollToHorizontalOffset(TabStripScroll.HorizontalOffset - e.Delta);
        e.Handled = true;
    }

    private void Menu_Click(object sender, RoutedEventArgs e) => OpenMenu();

    private void OpenMenu()
    {
        var menu = new ContextMenu { PlacementTarget = MenuButton, Placement = System.Windows.Controls.Primitives.PlacementMode.Bottom };
        MenuItem Item(string glyph, string text, string? gesture, Action action, bool enabled = true)
        {
            var mi = new MenuItem
            {
                Header = text,
                InputGestureText = gesture ?? "",
                IsEnabled = enabled,
                Icon = new TextBlock { Text = glyph, FontFamily = (FontFamily)FindResource("IconFont"), FontSize = 14, Foreground = (Brush)FindResource("Red") },
            };
            mi.Click += (_, _) => action();
            return mi;
        }
        var web = SelectedTab?.Core;
        menu.Items.Add(Item("", "Nova aba", "Ctrl+T", () => { ShowOverlay(Overlay.None); NewTab(); }));
        menu.Items.Add(Item("", "Nova aba privada", "Ctrl+Shift+N", () => { ShowOverlay(Overlay.None); NewTab(isPrivate: true); }));
        menu.Items.Add(Item("", "Abrir arquivo…", "Ctrl+O", OpenFileDialog));
        menu.Items.Add(new Separator());
        menu.Items.Add(Item("", "Favoritos", "Ctrl+Shift+O", () => ShowLibrary(LibrarySection.Bookmarks)));
        var current = SelectedTab;
        menu.Items.Add(Item("", "Adicionar à página inicial", null, () =>
        {
            if (current is null) return;
            ShowToast(Home.AddLink(current.Title, current.Url) ? "Atalho adicionado à página inicial" : "A página inicial já tem 16 atalhos");
        }, current is { IsHome: false, IsPrivate: false }));
        var bar = Item("", "Mostrar barra de favoritos", "Ctrl+Shift+B", ToggleBookmarksBar);
        bar.IsCheckable = true;
        bar.IsChecked = Services.Settings.ShowBookmarksBar;
        menu.Items.Add(bar);
        menu.Items.Add(Item("", "Histórico", "Ctrl+H", () => ShowLibrary(LibrarySection.History)));
        menu.Items.Add(Item("", "Senhas", null, () => ShowLibrary(LibrarySection.Logins)));
        menu.Items.Add(Item("", "Downloads", "Ctrl+J", () => web?.OpenDefaultDownloadDialog(), web is not null));
        menu.Items.Add(new Separator());
        menu.Items.Add(Item("", "Localizar na página", "Ctrl+F", () => { SelectedTab?.WebView?.Focus(); SendKeysCtrlF(); }, web is not null));
        menu.Items.Add(Item("", "Imprimir…", "Ctrl+P", () => web?.ShowPrintUI(CoreWebView2PrintDialogKind.Browser), web is not null));
        menu.Items.Add(Item("", "Aumentar zoom", "Ctrl++", () => Zoom(0.1), web is not null));
        menu.Items.Add(Item("", "Diminuir zoom", "Ctrl+-", () => Zoom(-0.1), web is not null));
        menu.Items.Add(Item("", "Tela cheia", "F11", ToggleWindowFullscreen));
        menu.Items.Add(new Separator());
        menu.Items.Add(Item("\uEA18", "Painel de segurança", "Ctrl+Shift+S", () => Security.Open()));
        menu.Items.Add(Item("\uEA86", "Extensões", null, () => Security.Open("extensoes")));
        menu.Items.Add(Item("", "Importar do Chrome", null, () => { ShowOverlay(Overlay.Settings); Settings.ScrollToImport(); }));
        menu.Items.Add(Item("", "Configurações", null, () => ShowOverlay(Overlay.Settings)));
        menu.Items.Add(Item("", "Ferramentas do desenvolvedor", "F12", () => web?.OpenDevToolsWindow(), web is not null));
        menu.IsOpen = true;
    }

    /// <summary>O WebView2 abre a própria barra de localizar com Ctrl+F; aqui só repassamos o atalho.</summary>
    private void SendKeysCtrlF()
    {
        Dispatcher.BeginInvoke(DispatcherPriority.Input, () => NativeMethods.SendCtrlF());
    }

    private void KeyButton_Click(object sender, RoutedEventArgs e)
    {
        if (KeyButton.Tag is not IReadOnlyList<(string Username, long Id)> logins || SelectedTab is not { } tab) return;
        var menu = new ContextMenu { PlacementTarget = KeyButton, Placement = System.Windows.Controls.Primitives.PlacementMode.Bottom };
        foreach (var (user, id) in logins)
        {
            var mi = new MenuItem { Header = user.Length > 0 ? user : "(sem usuário)" };
            mi.Click += async (_, _) => await FillLoginAsync(tab, user, id);
            menu.Items.Add(mi);
        }
        menu.IsOpen = true;
    }

    /// <summary>
    /// Preenche usuário e senha no formulário da página. Só roda se a origem atual ainda for a mesma
    /// da senha salva (evita preencher em outro site depois de um redirecionamento).
    /// </summary>
    private async Task FillLoginAsync(BrowserTab tab, string user, long id)
    {
        if (tab.Core is null) return;
        var origin = UrlRules.Origin(tab.Url);
        var password = Services.Database.RevealPassword(id);
        var script = $$"""
            (() => {
              if (location.origin !== {{JsonSerializer.Serialize(origin)}}) return false;
              const pw = [...document.querySelectorAll('input[type=password]')].find(i => i.offsetParent !== null);
              if (!pw) return false;
              const set = (el, v) => { const d = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value'); d.set.call(el, v);
                el.dispatchEvent(new Event('input', { bubbles: true })); el.dispatchEvent(new Event('change', { bubbles: true })); };
              const inputs = [...(pw.form || document).querySelectorAll('input')].filter(i => i.offsetParent !== null);
              const idx = inputs.indexOf(pw);
              const userEl = inputs.slice(0, idx).reverse().find(i => ['text','email','tel',''].includes(i.type));
              if (userEl) set(userEl, {{JsonSerializer.Serialize(user)}});
              set(pw, {{JsonSerializer.Serialize(password)}});
              return true;
            })()
            """;
        var result = await tab.Core.ExecuteScriptAsync(script);
        ShowToast(result == "true" ? "Senha preenchida" : "Nenhum campo de senha visível nesta página");
    }

    // ================= Tema =================

    /// <summary>Partes pintadas em código (ícone de segurança, estrela, fundo dos WebViews) acompanham o tema.</summary>
    private void OnThemeChanged()
    {
        RefreshChrome();
        var bg = ThemeManager.Palette.Background;
        foreach (var t in Tabs)
            if (t.WebView is { } wv) wv.DefaultBackgroundColor = System.Drawing.Color.FromArgb(255, bg.R, bg.G, bg.B);
        if (_warm is { } warm) warm.View.DefaultBackgroundColor = System.Drawing.Color.FromArgb(255, bg.R, bg.G, bg.B);
    }

    // ================= Barra de favoritos =================

    public void ToggleBookmarksBar()
    {
        Services.Settings.ShowBookmarksBar = !Services.Settings.ShowBookmarksBar;
        Services.SaveSettings();
        ApplyBookmarksBar();
    }

    public void ApplyBookmarksBar()
    {
        BookmarksBar.Visibility = Services.Settings.ShowBookmarksBar ? Visibility.Visible : Visibility.Collapsed;
        RefreshBookmarksBar();
    }

    private void BookmarksBar_MouseWheel(object sender, MouseWheelEventArgs e)
    {
        BookmarksScroll.ScrollToHorizontalOffset(BookmarksScroll.HorizontalOffset - e.Delta);
        e.Handled = true;
    }

    private static T? FindParent<T>(DependencyObject d) where T : DependencyObject
    {
        while (d is not null)
        {
            if (d is T t) return t;
            d = VisualTreeHelper.GetParent(d);
        }
        return null;
    }

    public event PropertyChangedEventHandler? PropertyChanged;
    private void OnPropertyChanged([CallerMemberName] string? name = null) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));
}
