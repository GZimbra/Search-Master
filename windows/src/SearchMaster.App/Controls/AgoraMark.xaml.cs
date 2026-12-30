using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using SearchMaster.App.Services;
using SearchMaster.Core.Theming;

namespace SearchMaster.App.Controls;

/// <summary>Símbolo da Ágora animado, nas cores, no estilo e na velocidade do tema.</summary>
public partial class AgoraMark : UserControl
{
    private const double Center = 50;
    private const double SpokeTip = 17.2;
    private const double SpokeBase = 8.8;
    private const double PacketRadius = 1.25;
    private const double GlowRest = 0.45;

    // Momentos do ciclo (0–1): os pacotes chegam, o núcleo pulsa, a onda passa pelo escudo.
    private const double Arrive = 0.42;
    private const double CoreEnd = 0.66;
    private const double WaveStart = 0.5;
    private const double WaveEnd = 0.96;

    private readonly List<Ellipse> _packets = [];
    private readonly List<Path> _tail = [];
    private LogoAnimation? _running;
    private double _runningScale;

    public AgoraMark()
    {
        InitializeComponent();
        BuildRadar();
        BuildPackets();
        ApplyColors();
        IsVisibleChanged += (_, _) => Restart();
        Loaded += (_, _) => { ThemeManager.Changed -= OnThemeChanged; ThemeManager.Changed += OnThemeChanged; };
        Unloaded += (_, _) => ThemeManager.Changed -= OnThemeChanged;
    }

    /// <summary>Ângulo atual do radar (o self-test confere que ele avança sem travar).</summary>
    internal double RadarAngle => ((RotateTransform)Radar.RenderTransform).Angle;

    private void OnThemeChanged()
    {
        ApplyColors();
        Restart();
    }

    /// <summary>O WPF não tem gradiente angular: a cauda são fatias com opacidade crescente até a ponta.</summary>
    private void BuildRadar()
    {
        const int slices = 25;
        const double step = 4;
        for (var i = 0; i < slices; i++)
        {
            var from = (i - slices) * step;
            var figure = new PathFigure { StartPoint = new Point(Center, Center), IsClosed = true };
            figure.Segments.Add(new LineSegment(OnCircle(from), false));
            figure.Segments.Add(new LineSegment(OnCircle(from + step), false));
            var slice = new Path { Data = new PathGeometry([figure]), Opacity = (i + 1d) / slices };
            _tail.Add(slice);
            Radar.Children.Add(slice);
        }
    }

    private static Point OnCircle(double degrees)
    {
        var rad = degrees * Math.PI / 180;
        return new Point(Center + Center * Math.Cos(rad), Center + Center * Math.Sin(rad));
    }

    private void BuildPackets()
    {
        foreach (var degrees in new double[] { 180, -45, 90 })
        {
            var dot = new Ellipse { Width = PacketRadius * 2, Height = PacketRadius * 2, Opacity = 0, RenderTransform = new TranslateTransform(SpokeTip, 0) };
            Canvas.SetLeft(dot, Center - PacketRadius);
            Canvas.SetTop(dot, Center - PacketRadius);
            var spoke = new Canvas { Width = 100, Height = 100, RenderTransform = new RotateTransform(degrees, Center, Center) };
            spoke.Children.Add(dot);
            Packets.Children.Add(spoke);
            _packets.Add(dot);
        }
    }

    private void ApplyColors()
    {
        var p = ThemeManager.Palette;
        var glow = Math.Clamp(ThemeManager.Settings.Glow, 0, 1.5);
        var main = new SolidColorBrush(ThemeManager.C(p.Primary));
        var lit = new SolidColorBrush(ThemeManager.C(p.Primary.Mix(Argb.Rgb(255, 255, 255), 0.35)));
        var ink = new SolidColorBrush(ThemeManager.C(p.Ink));
        main.Freeze();
        lit.Freeze();
        ink.Freeze();
        GlowIn.Color = ThemeManager.C(p.Primary.WithAlpha((byte)Math.Min(255, 0x6B * glow)));
        GlowOut.Color = ThemeManager.C(p.Primary.WithAlpha(0));
        Shield.Fill = Letter.Fill = Core.Fill = main;
        ShieldLit.Fill = ShieldLit.Stroke = lit;
        Globe.Fill = Hub.Fill = ink;
        foreach (var slice in _tail) slice.Fill = main;
        foreach (var dot in _packets) dot.Fill = main;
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
        StopAll();
        switch (style)
        {
            case LogoAnimation.Orbit:
                SpinRadar(6 * k);
                Cycle(3 * k, packets: true);
                break;
            case LogoAnimation.Spin:
                SpinRadar(2.4 * k);
                Cycle(1.6 * k, packets: true);
                break;
            case LogoAnimation.Pulse:
                Cycle(3 * k, packets: false);
                break;
        }
    }

    private void StopAll()
    {
        Radar.RenderTransform.BeginAnimation(RotateTransform.AngleProperty, null);
        RadarClip.Visibility = Visibility.Collapsed;
        CoreScale.BeginAnimation(ScaleTransform.ScaleXProperty, null);
        CoreScale.BeginAnimation(ScaleTransform.ScaleYProperty, null);
        ShieldLit.BeginAnimation(OpacityProperty, null);
        Glow.BeginAnimation(OpacityProperty, null);
        foreach (var dot in _packets)
        {
            dot.BeginAnimation(OpacityProperty, null);
            dot.RenderTransform.BeginAnimation(TranslateTransform.XProperty, null);
        }
    }

    private void SpinRadar(double seconds)
    {
        RadarClip.Visibility = Visibility.Visible;
        Radar.RenderTransform.BeginAnimation(RotateTransform.AngleProperty,
            new DoubleAnimation(0, 360, TimeSpan.FromSeconds(seconds)) { RepeatBehavior = RepeatBehavior.Forever });
    }

    private void Cycle(double seconds, bool packets)
    {
        var core = Bump(seconds, 1, 1.55, Arrive, CoreEnd);
        CoreScale.BeginAnimation(ScaleTransform.ScaleXProperty, core);
        CoreScale.BeginAnimation(ScaleTransform.ScaleYProperty, core);
        ShieldLit.BeginAnimation(OpacityProperty, Bump(seconds, 0, 1, WaveStart, WaveEnd));
        Glow.BeginAnimation(OpacityProperty, Bump(seconds, GlowRest, 1, Arrive, WaveEnd));
        if (!packets) return;

        var move = Loop(seconds);
        move.KeyFrames.Add(new DiscreteDoubleKeyFrame(SpokeTip, KeyTime.FromPercent(0)));
        move.KeyFrames.Add(new EasingDoubleKeyFrame(SpokeBase, KeyTime.FromPercent(Arrive), new QuadraticEase { EasingMode = EasingMode.EaseIn }));
        var fade = Loop(seconds);
        fade.KeyFrames.Add(new DiscreteDoubleKeyFrame(0, KeyTime.FromPercent(0)));
        fade.KeyFrames.Add(new LinearDoubleKeyFrame(1, KeyTime.FromPercent(Arrive * 0.2)));
        fade.KeyFrames.Add(new LinearDoubleKeyFrame(1, KeyTime.FromPercent(Arrive * 0.85)));
        fade.KeyFrames.Add(new LinearDoubleKeyFrame(0, KeyTime.FromPercent(Arrive)));
        foreach (var dot in _packets)
        {
            dot.RenderTransform.BeginAnimation(TranslateTransform.XProperty, move);
            dot.BeginAnimation(OpacityProperty, fade);
        }
    }

    private static DoubleAnimationUsingKeyFrames Loop(double seconds) =>
        new() { Duration = TimeSpan.FromSeconds(seconds), RepeatBehavior = RepeatBehavior.Forever };

    /// <summary>Fica em <paramref name="rest"/>, sobe até <paramref name="peak"/> no meio do intervalo e volta.</summary>
    private static DoubleAnimationUsingKeyFrames Bump(double seconds, double rest, double peak, double from, double to)
    {
        var a = Loop(seconds);
        a.KeyFrames.Add(new DiscreteDoubleKeyFrame(rest, KeyTime.FromPercent(0)));
        a.KeyFrames.Add(new DiscreteDoubleKeyFrame(rest, KeyTime.FromPercent(from)));
        a.KeyFrames.Add(new EasingDoubleKeyFrame(peak, KeyTime.FromPercent((from + to) / 2), new SineEase { EasingMode = EasingMode.EaseOut }));
        a.KeyFrames.Add(new EasingDoubleKeyFrame(rest, KeyTime.FromPercent(to), new SineEase { EasingMode = EasingMode.EaseIn }));
        return a;
    }
}
