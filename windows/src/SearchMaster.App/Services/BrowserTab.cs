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

    public BrowserTab(bool isPrivate)
    {
        IsPrivate = isPrivate;
        Id = Interlocked.Increment(ref _seq);
    }

    public int Id { get; }
    public bool IsPrivate { get; }
    public WebView2? WebView { get; private set; }
    public CoreWebView2? Core => WebView?.CoreWebView2;
    public Task? Initializing { get; private set; }

    /// <summary>Host do documento principal em navegação: requisições dele nunca são bloqueadas.</summary>
    public string? PendingHost { get; set; }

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

    private int _blocked;
    public int Blocked { get => _blocked; set => Set(ref _blocked, value); }

    public bool IsHome => UrlDisplay.IsHome(Url);
    public bool IsSecure => UrlDisplay.IsSecure(Url);
    public string Host => IsHome ? "Início" : UrlDisplay.Host(Url);
    public string Monogram => IsHome ? "•" : UrlDisplay.Monogram(Url);
    public string DisplayTitle => IsHome ? (IsPrivate ? "Nova aba privada" : "Nova aba") : (Title.Length > 0 ? Title : Host);

    /// <summary>Cria e inicializa o WebView2. Chamadas concorrentes recebem a mesma Task.</summary>
    public Task EnsureWebViewAsync(CoreWebView2Environment env, Action<BrowserTab> onCreated)
    {
        if (Initializing is not null) return Initializing;
        var wv = new WebView2 { DefaultBackgroundColor = System.Drawing.Color.Black };
        WebView = wv;
        onCreated(this);
        var options = env.CreateCoreWebView2ControllerOptions();
        if (IsPrivate)
        {
            options.IsInPrivateModeEnabled = true;
            options.ProfileName = "private";
        }
        else
        {
            options.ProfileName = "default";
        }
        Initializing = wv.EnsureCoreWebView2Async(env, options);
        return Initializing;
    }

    /// <summary>Miniatura para a grade de abas. Só a aba visível pode ser fotografada.</summary>
    public async Task CaptureThumbnailAsync()
    {
        if (Core is null || IsHome) return;
        try
        {
            using var ms = new MemoryStream();
            await Core.CapturePreviewAsync(CoreWebView2CapturePreviewImageFormat.Jpeg, ms);
            ms.Position = 0;
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            bmp.DecodePixelWidth = 480;
            bmp.StreamSource = ms;
            bmp.EndInit();
            bmp.Freeze();
            Thumbnail = bmp;
        }
        catch (Exception e) when (e is InvalidOperationException or System.Runtime.InteropServices.COMException or NotSupportedException)
        {
            // Aba fechada ou ainda sem conteúdo: segue sem miniatura.
        }
    }

    public void Dispose()
    {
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
