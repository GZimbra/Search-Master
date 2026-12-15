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
        Loaded += (_, _) => Animate();
    }

    /// <summary>Movimento lento das manchas. Desligado quando o Windows pede animações reduzidas.</summary>
    private void Animate()
    {
        if (!SystemParameters.ClientAreaAnimation) return;
        var a = new PointAnimation(new Point(0.78, 0.3), new Point(0.62, 0.42), TimeSpan.FromSeconds(14))
        {
            AutoReverse = true,
            RepeatBehavior = RepeatBehavior.Forever,
            EasingFunction = new SineEase(),
        };
        Glow1.BeginAnimation(System.Windows.Media.RadialGradientBrush.CenterProperty, a);
        var b = new PointAnimation(new Point(0.2, 0.85), new Point(0.35, 0.7), TimeSpan.FromSeconds(18))
        {
            AutoReverse = true,
            RepeatBehavior = RepeatBehavior.Forever,
            EasingFunction = new SineEase(),
        };
        Glow2.BeginAnimation(System.Windows.Media.RadialGradientBrush.CenterProperty, b);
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
