using System.ComponentModel;
using System.IO;
using System.Runtime.CompilerServices;
using System.Windows.Media.Imaging;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.Wpf;
using SearchMaster.Core.Browsing;

namespace SearchMaster.App.Services;

/// <summary>
/// Uma aba. O WebView2 só é criado na primeira navegação: aba na página inicial não gasta
/// processo de renderização. Aba privada usa perfil InPrivate separado (nada vai para disco).
/// </summary>
public sealed class BrowserTab : INotifyPropertyChanged
{
    private static int _seq;

    public BrowserTab(bool isPrivate, bool isPanel = false)
    {
        IsPrivate = isPrivate;
        IsPanel = isPanel;
        Id = Interlocked.Increment(ref _seq);
    }

    public int Id { get; }
    public bool IsPrivate { get; }

    /// <summary>Aba do painel de segurança: página do próprio app, com perfil separado.</summary>
    public bool IsPanel { get; }

    /// <summary>Coletor do painel. Null no painel e enquanto a aba não carregou nada.</summary>
    public Security.TabMonitor? Monitor { get; set; }
    public WebView2? WebView { get; private set; }
    public CoreWebView2? Core => WebView?.CoreWebView2;
    public Task? Initializing { get; private set; }

    /// <summary>O filtro por pedido está ligado nesta aba (ver MainWindow.UpdateRequestFilter).</summary>
    public bool HasRequestFilter { get; set; }

    public bool WatchesServiceWorkers { get; set; }

    /// <summary>Host do documento principal em navegação: requisições dele nunca são bloqueadas.</summary>
    public string? PendingHost { get; set; }

    /// <summary>"Site" (domínio registrável) do documento principal, calculado uma vez por navegação.</summary>
    public string? PendingSite { get; set; }

    /// <summary>Id da aba que abriu esta (0 = aberta pelo usuário). Usado para posicionar abas filhas.</summary>
    public int OpenerId { get; set; }

    private string _url = UrlDisplay.HomeUrl;
    public string Url
    {
        get => _url;
        set
        {
            if (Set(ref _url, value))
            {
                OnPropertyChanged(nameof(IsHome));
                OnPropertyChanged(nameof(Host));
                OnPropertyChanged(nameof(Monogram));
                OnPropertyChanged(nameof(DisplayTitle));
                OnPropertyChanged(nameof(IsSecure));
                OnPropertyChanged(nameof(IsLocal));
            }
        }
    }

    private string _title = "";
    public string Title
    {
        get => _title;
        set
        {
            if (Set(ref _title, value)) OnPropertyChanged(nameof(DisplayTitle));
        }
    }

    private bool _isLoading;
    public bool IsLoading { get => _isLoading; set => Set(ref _isLoading, value); }

    private bool _canGoBack;
    public bool CanGoBack { get => _canGoBack; set => Set(ref _canGoBack, value); }

    private bool _canGoForward;
    public bool CanGoForward { get => _canGoForward; set => Set(ref _canGoForward, value); }

    private bool _isSelected;
    public bool IsSelected { get => _isSelected; set => Set(ref _isSelected, value); }

    private BitmapSource? _thumbnail;
    public BitmapSource? Thumbnail { get => _thumbnail; set => Set(ref _thumbnail, value); }

    /// <summary>Foto em resolução cheia, só enquanto a grade de abas abre ou está aberta.</summary>
    public BitmapSource? FullShot { get; set; }

    private int _blocked;
    public int Blocked { get => _blocked; private set => Set(ref _blocked, value); }

    // O contador real sobe a cada requisição bloqueada (dezenas por segundo em sites de notícia);
    // a interface só é atualizada a cada 250 ms em vez de um PropertyChanged por requisição.
    private int _blockedRaw;
    private bool _blockedFlushPending;

    public void AddBlocked(int count = 1)
    {
        _blockedRaw += count;
        if (_blockedFlushPending) return;
        _blockedFlushPending = true;
        _ = FlushBlockedAsync();
    }

    private async Task FlushBlockedAsync()
    {
        await Task.Delay(250);
        _blockedFlushPending = false;
        Blocked = _blockedRaw;
    }

    public void ResetBlocked()
    {
        _blockedRaw = 0;
        Blocked = 0;
    }

    /// <summary>URL restaurada da sessão anterior: só carrega quando a aba for aberta (startup rápido).</summary>
    public string? DeferredUrl { get; set; }

    /// <summary>Quando a miniatura foi tirada; navegação nova invalida.</summary>
    public DateTime ThumbnailAt { get; set; }

    /// <summary>
    /// Página inicial = aba sem WebView na URL inicial. Um popup em about:blank (window.open('')) tem
    /// WebView e precisa aparecer; antes a página inicial cobria o popup.
    /// </summary>
    public bool IsHome => WebView is null && UrlDisplay.IsHome(Url);
    public bool IsLocal => UrlDisplay.IsLocal(Url);
    public bool IsSecure => UrlDisplay.IsSecure(Url);
    public string Host => IsPanel ? "Painel de segurança" : IsHome ? "Início" : UrlDisplay.Host(Url);
    public string Monogram => IsHome ? "•" : UrlDisplay.Monogram(Url);
    public string DisplayTitle => IsHome ? (IsPrivate ? "Nova aba privada" : "Nova aba") : (Title.Length > 0 ? Title : Host);

    /// <summary>Cria e inicializa o WebView2. Chamadas concorrentes recebem a mesma Task.</summary>
    /// <param name="warm">WebView2 já aberto à espera de uma aba normal (ver <see cref="WarmWebView"/>).</param>
    public Task EnsureWebViewAsync(CoreWebView2Environment env, WarmWebView? warm, Action<BrowserTab> onCreated)
    {
        if (Initializing is not null) return Initializing;
        var wv = warm?.View ?? NewView();
        WebView = wv;
        OnPropertyChanged(nameof(IsHome));
        OnPropertyChanged(nameof(DisplayTitle));
        onCreated(this);
        if (warm is not null) return Initializing = warm.Ready;
        var options = env.CreateCoreWebView2ControllerOptions();
        if (IsPrivate)
        {
            options.IsInPrivateModeEnabled = true;
            options.ProfileName = "private";
        }
        else
        {
            options.ProfileName = IsPanel ? "panel" : "default";
        }
        Initializing = wv.EnsureCoreWebView2Async(env, options);
        return Initializing;
    }

    internal static WebView2 NewView()
    {
        var bg = ThemeManager.Palette.Background;
        return new WebView2 { DefaultBackgroundColor = System.Drawing.Color.FromArgb(255, bg.R, bg.G, bg.B) };
    }

    /// <summary>Miniatura para a grade de abas. Só a aba visível pode ser fotografada.</summary>
    public async Task CaptureThumbnailAsync(bool full = false, CancellationToken late = default)
    {
        if (Core is null || IsHome) return;
        try
        {
            using var ms = new MemoryStream();
            await Core.CapturePreviewAsync(CoreWebView2CapturePreviewImageFormat.Jpeg, ms);
            // Atrasada: a página já foi escondida e a foto pode ter saído em branco.
            if (late.IsCancellationRequested) return;
            ms.Position = 0;
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            // 800: o card cresce até a tela cheia sem borrar demais (~1,6 MB por aba).
            if (!full) bmp.DecodePixelWidth = 800;
            bmp.StreamSource = ms;
            bmp.EndInit();
            bmp.Freeze();
            if (full)
            {
                FullShot = bmp;
                var k = Math.Min(1, 800.0 / bmp.PixelWidth);
                var small = new CachedBitmap(new TransformedBitmap(bmp, new System.Windows.Media.ScaleTransform(k, k)), BitmapCreateOptions.None, BitmapCacheOption.OnLoad);
                small.Freeze();
                Thumbnail = small;
            }
            else
            {
                Thumbnail = bmp;
            }
            ThumbnailAt = DateTime.UtcNow;
        }
        catch (Exception e) when (e is InvalidOperationException or System.Runtime.InteropServices.COMException or NotSupportedException)
        {
            // Aba fechada ou ainda sem conteúdo: segue sem miniatura.
        }
    }

    /// <summary>
    /// Aba escondida pede ao WebView2 para liberar memória (cache de imagens, GPU); a visível volta ao normal.
    /// </summary>
    public void SetBackground(bool background)
    {
        if (Core is null) return;
        try
        {
            Core.MemoryUsageTargetLevel = background ? CoreWebView2MemoryUsageTargetLevel.Low : CoreWebView2MemoryUsageTargetLevel.Normal;
        }
        catch (Exception e) when (e is NotImplementedException or System.Runtime.InteropServices.COMException or InvalidOperationException)
        {
        }
    }

    public void Dispose()
    {
        Monitor?.Stop();
        Monitor = null;
        WebView?.Dispose();
        WebView = null;
    }

    public event PropertyChangedEventHandler? PropertyChanged;

    private void OnPropertyChanged([CallerMemberName] string? name = null) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));

    private bool Set<T>(ref T field, T value, [CallerMemberName] string? name = null)
    {
        if (EqualityComparer<T>.Default.Equals(field, value)) return false;
        field = value;
        OnPropertyChanged(name);
        return true;
    }
}
