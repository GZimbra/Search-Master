using System.Windows;
using System.Windows.Media;
using SearchMaster.Core.Theming;

namespace SearchMaster.App.Services;

/// <summary>
/// Tema ao vivo. Cada cor da interface é um recurso do Application (referenciado com DynamicResource
/// no XAML): trocar o tema substitui os pincéis e tudo se repinta sem reiniciar. Pincéis congelados
/// (Freeze) para a composição não precisar observar mudanças neles.
/// </summary>
public static class ThemeManager
{
    public static ThemeSettings Settings { get; private set; } = new();
    public static ThemePalette Palette { get; private set; } = new ThemeSettings().Palette();

    /// <summary>Disparado depois de aplicar (controles com cores em código se redesenham).</summary>
    public static event Action? Changed;

    public static Color C(Argb a) => Color.FromArgb(a.A, a.R, a.G, a.B);

    private static Color C(Argb a, byte alpha) => Color.FromArgb(alpha, a.R, a.G, a.B);

    public static void Apply(ThemeSettings settings)
    {
        Settings = settings.Clone();
        var p = Palette = settings.Palette();
        var r = Application.Current.Resources;

        void Solid(string key, Color c) => r[key] = Frozen(new SolidColorBrush(c));
        Solid("Void", C(p.Background));
        Solid("Deep", C(p.Deep));
        Solid("Panel", C(p.Panel));
        Solid("PanelHigh", C(p.PanelHigh));
        Solid("Red", C(p.Primary));
        Solid("Crimson", C(p.Crimson));
        Solid("Ember", C(p.Secondary));
        Solid("Warning", C(p.Warning));
        Solid("TextHigh", C(p.TextHigh));
        Solid("TextMid", C(p.TextMid));
        Solid("TextLow", C(p.TextLow));
        Solid("OnPrimary", C(p.OnPrimary));
        Solid("OnAccent", C(p.OnAccentGradient));
        Solid("GlassStroke", C(p.Ink, 0x40));
        Solid("GlassStrokeFaint", C(p.Ink, 0x14));
        Solid("Hover", C(p.Ink, 0x1F));
        Solid("HoverCard", C(p.Ink, 0x22));
        Solid("RedStroke", C(p.Primary, 0x99));
        Solid("AccentSoft", C(p.Primary, 0x33));
        Solid("AccentSofter", C(p.Primary, 0x26));
        Solid("PrivateSoft", C(p.Crimson, 0x33));

        r["GlassFill"] = Frozen(Linear(new Point(0, 0), new Point(0, 1), (C(p.Ink, 0x24), 0), (C(p.Ink, 0x0A), 1)));
        r["Accent"] = Frozen(Linear(new Point(0, 0), new Point(1, 0), (C(p.Primary), 0), (C(p.Secondary), 0.55), (C(p.IsLight ? p.Secondary.Mix(p.Ink, 0.3) : p.Ink), 1)));
        r["AccentBorder"] = Frozen(Linear(new Point(0, 0), new Point(1, 1), (C(p.Primary), 0), (C(p.Crimson), 0.5), (C(p.Ink, 0xCC), 1)));
        r["FieldFill"] = Frozen(Linear(new Point(0, 0), new Point(0, 1), (C(p.PanelHigh), 0), (C(p.Background.Mix(p.Ink, p.IsLight ? 0 : 0.07)), 1)));
        r["PreviewFill"] = Frozen(Linear(new Point(0, 0), new Point(1, 1), (C(p.Primary.Mix(p.Background, 0.7)), 0), (C(p.Primary.Mix(p.Background, 0.86)), 1)));
        var tile = new RadialGradientBrush { Center = new Point(0.5, 0.3), GradientOrigin = new Point(0.5, 0.2), RadiusX = 0.9, RadiusY = 0.9 };
        tile.GradientStops.Add(new GradientStop(C(p.Primary.Mix(p.Panel, 0.78)), 0));
        tile.GradientStops.Add(new GradientStop(C(p.Panel), 1));
        r["TileFill"] = Frozen(tile);
        r["GridBrush"] = Frozen(GridBrush(C(p.Ink)));

        Changed?.Invoke();
    }

    private static LinearGradientBrush Linear(Point a, Point b, params (Color C, double O)[] stops)
    {
        var g = new LinearGradientBrush { StartPoint = a, EndPoint = b };
        foreach (var (c, o) in stops) g.GradientStops.Add(new GradientStop(c, o));
        return g;
    }

    private static DrawingBrush GridBrush(Color ink) => new(new GeometryDrawing(null, new Pen(new SolidColorBrush(ink), 1), Geometry.Parse("M0,0 L48,0 M0,0 L0,48")))
    {
        TileMode = TileMode.Tile,
        Viewport = new Rect(0, 0, 48, 48),
        ViewportUnits = BrushMappingMode.Absolute,
        Opacity = 0.06,
    };

    private static T Frozen<T>(T f) where T : Freezable
    {
        f.Freeze();
        return f;
    }
}
