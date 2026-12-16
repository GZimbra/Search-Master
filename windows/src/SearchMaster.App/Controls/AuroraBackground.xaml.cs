using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media.Animation;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using SearchMaster.App.Services;
using SearchMaster.Core.Theming;

namespace SearchMaster.App.Controls;

public partial class AuroraBackground : UserControl
{
    public AuroraBackground()
    {
        InitializeComponent();
        StarsRect.Fill = StarField;
        ApplyColors();
        // Só anima enquanto está na tela: as 4 instâncias (início, abas, biblioteca, configurações)
        // ficariam animando escondidas atrás da página.
        IsVisibleChanged += (_, _) => Restart();
        SizeChanged += (_, e) =>
        {
            var m = new Thickness(-0.25 * e.NewSize.Width, -0.25 * e.NewSize.Height, -0.25 * e.NewSize.Width, -0.25 * e.NewSize.Height);
            Glow1Rect.Margin = Glow2Rect.Margin = m;
            Restart();
        };
        // Evento estático: desinscreve ao sair da árvore para não segurar a instância.
        Loaded += (_, _) => { ThemeManager.Changed -= OnThemeChanged; ThemeManager.Changed += OnThemeChanged; };
        Unloaded += (_, _) => ThemeManager.Changed -= OnThemeChanged;
    }

    private BackgroundAnimation? _running;
    private double _runningScale;
    private Size _runningSize;

    private void OnThemeChanged()
    {
        ApplyColors();
        Restart();
    }

    /// <summary>Cores das manchas a partir do tema (principal e secundária) e da intensidade do brilho.</summary>
    private void ApplyColors()
    {
        var p = ThemeManager.Palette;
        var glow = ThemeManager.Settings.Glow;
        // Em fundo claro o brilho precisa ser mais fraco para não lavar o texto.
        var k = glow * (p.IsLight ? 0.55 : 1);
        static byte A(double v) => (byte)Math.Clamp(Math.Round(v), 0, 255);
        G1a.Color = ThemeManager.C(p.Crimson.WithAlpha(A(0x66 * k)));
        G1b.Color = ThemeManager.C(p.Crimson.WithAlpha(A(0x22 * k)));
        G1c.Color = ThemeManager.C(p.Crimson.WithAlpha(0));
        G2a.Color = ThemeManager.C(p.Secondary.WithAlpha(A(0x55 * k)));
        G2b.Color = ThemeManager.C(p.Primary.WithAlpha(A(0x18 * k)));
        G2c.Color = ThemeManager.C(p.Primary.WithAlpha(0));
        var bg = p.Background;
        S1.Color = ThemeManager.C(bg.WithAlpha(0x99));
        S2.Color = ThemeManager.C(bg.WithAlpha(0x55));
        S3.Color = ThemeManager.C(bg.WithAlpha(0xCC));
        StarField.Opacity = p.IsLight ? 0.5 : 0.9;
        if (StarField.Drawing is DrawingGroup g && g.Children.Count > 0 && g.Children[0] is GeometryDrawing gd)
        {
            // Estrelas na cor da "tinta" (branco no escuro), algumas na cor principal.
            g.Children[0] = new GeometryDrawing(new SolidColorBrush(ThemeManager.C(p.Ink)), null, gd.Geometry);
            g.Children[1] = new GeometryDrawing(new SolidColorBrush(ThemeManager.C(p.Primary)), null, ((GeometryDrawing)g.Children[1]).Geometry);
        }
    }

    /// <summary>Reinicia a animação se o estilo, a velocidade ou o tamanho mudaram.</summary>
    private void Restart()
    {
        var t = ThemeManager.Settings;
        var style = IsVisible && ActualWidth > 0 ? t.BackgroundAnimation : (BackgroundAnimation?)null;
        var size = new Size(ActualWidth, ActualHeight);
        if (style == _running && t.DurationScale == _runningScale && size == _runningSize) return;
        _running = style;
        _runningScale = t.DurationScale;
        _runningSize = size;
        StopAll();
        GridRect.Visibility = t.BackgroundAnimation == BackgroundAnimation.Stars ? Visibility.Collapsed : Visibility.Visible;
        StarsRect.Visibility = t.BackgroundAnimation == BackgroundAnimation.Stars ? Visibility.Visible : Visibility.Collapsed;
        if (style is null) return;
        var k = t.DurationScale;
        switch (style)
        {
            case BackgroundAnimation.Aurora:
                Loop(Glow1Move, TranslateTransform.XProperty, 0, -0.16 * ActualWidth, 14 * k, true, 30);
                Loop(Glow1Move, TranslateTransform.YProperty, 0, 0.12 * ActualHeight, 14 * k, true, 30);
                Loop(Glow2Move, TranslateTransform.XProperty, 0, 0.15 * ActualWidth, 18 * k, true, 30);
                Loop(Glow2Move, TranslateTransform.YProperty, 0, -0.15 * ActualHeight, 18 * k, true, 30);
                break;
            case BackgroundAnimation.Pulse:
                // Respiração: as manchas crescem e somem de leve, fora de fase.
                Loop(Glow1Scale, ScaleTransform.ScaleXProperty, 0.9, 1.12, 4.5 * k, true, 30);
                Loop(Glow1Scale, ScaleTransform.ScaleYProperty, 0.9, 1.12, 4.5 * k, true, 30);
                Loop(Glow1Rect, OpacityProperty, 0.55, 1, 4.5 * k, true, 30);
                Loop(Glow2Scale, ScaleTransform.ScaleXProperty, 1.1, 0.92, 6 * k, true, 30);
                Loop(Glow2Scale, ScaleTransform.ScaleYProperty, 1.1, 0.92, 6 * k, true, 30);
                Loop(Glow2Rect, OpacityProperty, 1, 0.5, 6 * k, true, 30);
                break;
            case BackgroundAnimation.LiveGrid:
                Loop(GridMove, TranslateTransform.XProperty, 0, 48, 3.2 * k, false, 60);
                Loop(GridMove, TranslateTransform.YProperty, 0, 48, 3.2 * k, false, 60);
                Loop(Glow1Rect, OpacityProperty, 0.7, 1, 5 * k, true, 30);
                break;
            case BackgroundAnimation.Stars:
                Loop(StarsMove, TranslateTransform.YProperty, 0, -512, 46 * k, false, 60);
                Loop(Glow2Move, TranslateTransform.XProperty, 0, 0.08 * ActualWidth, 20 * k, true, 30);
                break;
        }
    }

    private void StopAll()
    {
        foreach (var (o, dp) in new (Animatable, DependencyProperty)[]
                 {
                     (Glow1Move, TranslateTransform.XProperty), (Glow1Move, TranslateTransform.YProperty),
                     (Glow2Move, TranslateTransform.XProperty), (Glow2Move, TranslateTransform.YProperty),
                     (Glow1Scale, ScaleTransform.ScaleXProperty), (Glow1Scale, ScaleTransform.ScaleYProperty),
                     (Glow2Scale, ScaleTransform.ScaleXProperty), (Glow2Scale, ScaleTransform.ScaleYProperty),
                     (GridMove, TranslateTransform.XProperty), (GridMove, TranslateTransform.YProperty),
                     (StarsMove, TranslateTransform.YProperty),
                 })
            o.BeginAnimation(dp, null);
        Glow1Rect.BeginAnimation(OpacityProperty, null);
        Glow2Rect.BeginAnimation(OpacityProperty, null);
    }

    private static void Loop(IAnimatable target, DependencyProperty dp, double from, double to, double seconds, bool reverse, int fps)
    {
        var a = new DoubleAnimation(from, to, TimeSpan.FromSeconds(seconds))
        {
            AutoReverse = reverse,
            RepeatBehavior = RepeatBehavior.Forever,
            EasingFunction = reverse ? new SineEase { EasingMode = EasingMode.EaseInOut } : null,
        };
        Timeline.SetDesiredFrameRate(a, fps);
        target.BeginAnimation(dp, a);
    }

    /// <summary>Ladrilho 512×512 com ~70 estrelas em posições fixas (semente constante: sempre o mesmo céu).</summary>
    private static readonly DrawingBrush StarField = CreateStarField();

    private static DrawingBrush CreateStarField()
    {
        var rng = new Random(20261216);
        var white = new GeometryGroup();
        var accent = new GeometryGroup();
        for (var i = 0; i < 70; i++)
        {
            var r = rng.NextDouble() < 0.85 ? 0.6 + rng.NextDouble() * 0.9 : 1.6 + rng.NextDouble() * 0.8;
            var e = new EllipseGeometry(new Point(rng.NextDouble() * 512, rng.NextDouble() * 512), r, r);
            (i % 6 == 0 ? accent : white).Children.Add(e);
        }
        // Retângulo transparente fixa o tamanho do ladrilho em 512×512.
        var group = new DrawingGroup();
        group.Children.Add(new GeometryDrawing(Brushes.White, null, white));
        group.Children.Add(new GeometryDrawing(Brushes.Red, null, accent));
        group.Children.Add(new GeometryDrawing(Brushes.Transparent, null, new RectangleGeometry(new Rect(0, 0, 512, 512))));
        return new DrawingBrush(group)
        {
            TileMode = TileMode.Tile,
            Viewport = new Rect(0, 0, 512, 512),
            ViewportUnits = BrushMappingMode.Absolute,
            Stretch = Stretch.None,
        };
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
            AppServices.Log("Fundo inválido: " + e.Message);
            Wallpaper.Visibility = WallpaperScrim.Visibility = Visibility.Collapsed;
        }
    }
}
