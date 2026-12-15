using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;

namespace SearchMaster.App.Controls;

public partial class AuroraBackground : UserControl
{
    public AuroraBackground()
    {
        InitializeComponent();
        // Só anima enquanto está na tela: antes as 4 instâncias (início, abas, biblioteca, configurações)
        // animavam para sempre, mesmo escondidas atrás da página.
        IsVisibleChanged += (_, _) => UpdateAnimation();
        SizeChanged += (_, e) =>
        {
            var m = new Thickness(-0.25 * e.NewSize.Width, -0.25 * e.NewSize.Height, -0.25 * e.NewSize.Width, -0.25 * e.NewSize.Height);
            Glow1Rect.Margin = Glow2Rect.Margin = m;
            if (_running) { _running = false; UpdateAnimation(); }
            else UpdateAnimation();
        };
    }

    private bool _running;

    /// <summary>Movimento lento das manchas a 30 fps. Desligado quando o Windows pede animações reduzidas.</summary>
    private void UpdateAnimation()
    {
        var run = IsVisible && SystemParameters.ClientAreaAnimation && ActualWidth > 0;
        if (run == _running) return;
        _running = run;
        if (!run)
        {
            foreach (var t in new[] { Glow1Move, Glow2Move })
            {
                t.BeginAnimation(System.Windows.Media.TranslateTransform.XProperty, null);
                t.BeginAnimation(System.Windows.Media.TranslateTransform.YProperty, null);
            }
            return;
        }
        Drift(Glow1Move, -0.16 * ActualWidth, 0.12 * ActualHeight, 14);
        Drift(Glow2Move, 0.15 * ActualWidth, -0.15 * ActualHeight, 18);
    }

    private static void Drift(System.Windows.Media.TranslateTransform t, double dx, double dy, double seconds)
    {
        DoubleAnimation Make(double to)
        {
            var a = new DoubleAnimation(0, to, TimeSpan.FromSeconds(seconds))
            {
                AutoReverse = true,
                RepeatBehavior = RepeatBehavior.Forever,
                EasingFunction = new SineEase { EasingMode = EasingMode.EaseInOut },
            };
            Timeline.SetDesiredFrameRate(a, 30);
            return a;
        }
        t.BeginAnimation(System.Windows.Media.TranslateTransform.XProperty, Make(dx));
        t.BeginAnimation(System.Windows.Media.TranslateTransform.YProperty, Make(dy));
    }

    /// <summary>Imagem de fundo do usuário (null remove). Carregada sem travar o arquivo.</summary>
    public void SetWallpaper(string? path)
    {
        if (path is null || !File.Exists(path))
        {
            Wallpaper.Source = null;
            Wallpaper.Visibility = WallpaperScrim.Visibility = Visibility.Collapsed;
            return;
        }
        try
        {
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            bmp.CreateOptions = BitmapCreateOptions.IgnoreImageCache;
            bmp.DecodePixelWidth = 2560;
            bmp.UriSource = new Uri(path);
            bmp.EndInit();
            bmp.Freeze();
            Wallpaper.Source = bmp;
            Wallpaper.Visibility = WallpaperScrim.Visibility = Visibility.Visible;
        }
        catch (Exception e) when (e is IOException or NotSupportedException or UriFormatException or FileFormatException)
        {
            Services.AppServices.Log("Fundo inválido: " + e.Message);
            Wallpaper.Visibility = WallpaperScrim.Visibility = Visibility.Collapsed;
        }
    }
}
