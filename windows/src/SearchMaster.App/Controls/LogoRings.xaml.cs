using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using SearchMaster.App.Services;
using SearchMaster.Core.Theming;

namespace SearchMaster.App.Controls;

public partial class LogoRings : UserControl
{
    public LogoRings()
    {
        InitializeComponent();
        ApplyColors();
        IsVisibleChanged += (_, _) => Restart();
        Loaded += (_, _) => { ThemeManager.Changed -= OnThemeChanged; ThemeManager.Changed += OnThemeChanged; };
        Unloaded += (_, _) => ThemeManager.Changed -= OnThemeChanged;
    }

    private LogoAnimation? _running;
    private double _runningScale;

    private void OnThemeChanged()
    {
        ApplyColors();
        Restart();
    }

    private void ApplyColors()
    {
        var p = ThemeManager.Palette;
        var glow = Math.Clamp(ThemeManager.Settings.Glow, 0, 1.5);
        var black = Argb.Rgb(0, 0, 0);
        CoreA.Color = ThemeManager.C(p.Primary.Mix(black, 0.3));
        CoreB.Color = ThemeManager.C(p.Primary.Mix(black, 0.6));
        CoreC.Color = ThemeManager.C(p.Primary.Mix(black, 0.75).WithAlpha(0));
        CoreGlow.Color = ThemeManager.C(p.Primary);
        CoreGlow.Opacity = 0.7 * glow;
        ArcA.Color = ThemeManager.C(p.Ink);
        ArcB.Color = ThemeManager.C(p.Secondary);
        ArcC.Color = ThemeManager.C(p.Primary);
        ArcMid.Stroke = new SolidColorBrush(ThemeManager.C(p.Primary));
        ArcInner.Stroke = new SolidColorBrush(ThemeManager.C(p.Ink.WithAlpha(0xE6)));
        OuterRing.Stroke = new SolidColorBrush(ThemeManager.C(p.Ink.WithAlpha(0x14)));
        InnerRing.Stroke = new SolidColorBrush(ThemeManager.C(p.Ink.WithAlpha(0x22)));
        // O ponto central fica branco mesmo no tema claro: está sobre o núcleo escuro.
        Dot.Fill = Brushes.White;
        DotGlow.Opacity = 0.8 * glow;
    }

    /// <summary>Anima só enquanto a página inicial está visível, no estilo e velocidade do tema.</summary>
    private void Restart()
    {
        var t = ThemeManager.Settings;
        var style = IsVisible ? t.LogoAnimation : (LogoAnimation?)null;
        if (style == _running && t.DurationScale == _runningScale) return;
        _running = style;
        _runningScale = t.DurationScale;
        var k = t.DurationScale;
        CoreScale.BeginAnimation(ScaleTransform.ScaleXProperty, null);
        CoreScale.BeginAnimation(ScaleTransform.ScaleYProperty, null);
        switch (style)
        {
            case LogoAnimation.Orbit:
                Spin(ArcOuter, 24 * k, true);
                Spin(ArcMid, 16 * k, false);
                Spin(ArcInner, 10 * k, true);
                break;
            case LogoAnimation.Spin:
                // Todos no mesmo sentido e rápidos, como um "carregando".
                Spin(ArcOuter, 3.2 * k, true);
                Spin(ArcMid, 2.2 * k, true);
                Spin(ArcInner, 1.5 * k, true);
                break;
            case LogoAnimation.Pulse:
                Stop(ArcOuter);
                Stop(ArcMid);
                Spin(ArcInner, 30 * k, true);
                var a = new DoubleAnimation(0.92, 1.08, TimeSpan.FromSeconds(1.6 * k))
                {
                    AutoReverse = true,
                    RepeatBehavior = RepeatBehavior.Forever,
                    EasingFunction = new SineEase { EasingMode = EasingMode.EaseInOut },
                };
                CoreScale.BeginAnimation(ScaleTransform.ScaleXProperty, a);
                CoreScale.BeginAnimation(ScaleTransform.ScaleYProperty, a);
                break;
            default:
                Stop(ArcOuter);
                Stop(ArcMid);
                Stop(ArcInner);
                break;
        }
    }

    private static void Stop(Path path)
    {
        var rotate = (RotateTransform)path.RenderTransform;
        var angle = rotate.Angle;
        rotate.BeginAnimation(RotateTransform.AngleProperty, null);
        rotate.Angle = angle;
    }

    private static void Spin(Path path, double seconds, bool clockwise)
    {
        var rotate = (RotateTransform)path.RenderTransform;
        var from = rotate.Angle % 360;
        rotate.BeginAnimation(RotateTransform.AngleProperty,
            new DoubleAnimation(from, from + (clockwise ? 360 : -360), TimeSpan.FromSeconds(seconds)) { RepeatBehavior = RepeatBehavior.Forever });
    }
}
