using System.Globalization;

namespace SearchMaster.Core.Theming;

/// <summary>Cor ARGB sem dependência de WPF (o núcleo roda nos testes em Linux).</summary>
public readonly record struct Argb(byte A, byte R, byte G, byte B)
{
    public static Argb Rgb(byte r, byte g, byte b) => new(255, r, g, b);

    public Argb WithAlpha(byte a) => this with { A = a };

    /// <summary>"#RGB", "#RRGGBB" ou "#AARRGGBB" (com ou sem #).</summary>
    public static bool TryParse(string? text, out Argb color)
    {
        color = default;
        var s = text?.Trim().TrimStart('#') ?? "";
        if (s.Length == 3) s = string.Concat(s.Select(c => new string(c, 2)));
        if (s.Length == 6) s = "FF" + s;
        if (s.Length != 8 || !uint.TryParse(s, NumberStyles.HexNumber, CultureInfo.InvariantCulture, out var v)) return false;
        color = new Argb((byte)(v >> 24), (byte)(v >> 16), (byte)(v >> 8), (byte)v);
        return true;
    }

    public static Argb Parse(string text, Argb fallback) => TryParse(text, out var c) ? c : fallback;

    /// <summary>"#RRGGBB" (alfa só quando não for opaco).</summary>
    public override string ToString() => A == 255 ? $"#{R:X2}{G:X2}{B:X2}" : $"#{A:X2}{R:X2}{G:X2}{B:X2}";

    /// <summary>Mistura linear: t=0 → this, t=1 → other (alfa deste).</summary>
    public Argb Mix(Argb other, double t)
    {
        t = Math.Clamp(t, 0, 1);
        static byte L(byte a, byte b, double t) => (byte)Math.Round(a + (b - a) * t);
        return new Argb(A, L(R, other.R, t), L(G, other.G, t), L(B, other.B, t));
    }

    /// <summary>Luminância relativa (WCAG), 0 = preto, 1 = branco.</summary>
    public double Luminance
    {
        get
        {
            static double C(byte v)
            {
                var c = v / 255.0;
                return c <= 0.03928 ? c / 12.92 : Math.Pow((c + 0.055) / 1.055, 2.4);
            }
            return 0.2126 * C(R) + 0.7152 * C(G) + 0.0722 * C(B);
        }
    }

    public static double Contrast(Argb a, Argb b)
    {
        var (l1, l2) = (a.Luminance, b.Luminance);
        return (Math.Max(l1, l2) + 0.05) / (Math.Min(l1, l2) + 0.05);
    }

    public (double H, double S, double V) ToHsv()
    {
        double r = R / 255.0, g = G / 255.0, b = B / 255.0;
        var max = Math.Max(r, Math.Max(g, b));
        var min = Math.Min(r, Math.Min(g, b));
        var d = max - min;
        double h = 0;
        if (d > 0)
        {
            if (max == r) h = 60 * (((g - b) / d) % 6);
            else if (max == g) h = 60 * ((b - r) / d + 2);
            else h = 60 * ((r - g) / d + 4);
        }
        if (h < 0) h += 360;
        return (h, max == 0 ? 0 : d / max, max);
    }

    public static Argb FromHsv(double h, double s, double v)
    {
        h = ((h % 360) + 360) % 360;
        s = Math.Clamp(s, 0, 1);
        v = Math.Clamp(v, 0, 1);
        var c = v * s;
        var x = c * (1 - Math.Abs(h / 60 % 2 - 1));
        var m = v - c;
        var (r, g, b) = (int)(h / 60) switch
        {
            0 => (c, x, 0d),
            1 => (x, c, 0d),
            2 => (0d, c, x),
            3 => (0d, x, c),
            4 => (x, 0d, c),
            _ => (c, 0d, x),
        };
        static byte B8(double v) => (byte)Math.Round(Math.Clamp(v, 0, 1) * 255);
        return Rgb(B8(r + m), B8(g + m), B8(b + m));
    }
}

public enum BackgroundAnimation { Aurora, Pulse, LiveGrid, Stars, Static }

public enum LogoAnimation { Orbit, Pulse, Spin, Static }

public enum TransitionStyle { Fade, Slide, Zoom, None }

public enum AnimationSpeed { Slow, Normal, Fast }

/// <summary>Escolhas do usuário. Cores e animações são independentes: qualquer combinação vale.</summary>
public sealed class ThemeSettings
{
    public string Preset { get; set; } = ThemePresets.Default.Id;
    public string Primary { get; set; } = ThemePresets.Default.Primary.ToString();
    public string Secondary { get; set; } = ThemePresets.Default.Secondary.ToString();
    public string Background { get; set; } = ThemePresets.Default.Background.ToString();
    public BackgroundAnimation BackgroundAnimation { get; set; } = BackgroundAnimation.Aurora;
    public LogoAnimation LogoAnimation { get; set; } = LogoAnimation.Orbit;
    public TransitionStyle Transition { get; set; } = TransitionStyle.Fade;
    public AnimationSpeed Speed { get; set; } = AnimationSpeed.Normal;

    /// <summary>Brilho das manchas e do logo, 0–150 (%).</summary>
    public int GlowIntensity { get; set; } = 100;

    public ThemeSettings Clone() => (ThemeSettings)MemberwiseClone();

    /// <summary>Multiplicador de duração: lenta = mais longa.</summary>
    public double DurationScale => Speed switch { AnimationSpeed.Slow => 1.7, AnimationSpeed.Fast => 0.55, _ => 1.0 };

    public double Glow => Math.Clamp(GlowIntensity, 0, 150) / 100.0;

    public ThemePalette Palette() => ThemePalette.Derive(
        Argb.Parse(Primary, ThemePresets.Default.Primary),
        Argb.Parse(Secondary, ThemePresets.Default.Secondary),
        Argb.Parse(Background, ThemePresets.Default.Background));

    public void ApplyPreset(ThemePreset p)
    {
        Preset = p.Id;
        Primary = p.Primary.ToString();
        Secondary = p.Secondary.ToString();
        Background = p.Background.ToString();
    }

    /// <summary>"Misturar tudo": cores de um preset, secundária de outro, animações sorteadas.</summary>
    public static ThemeSettings Random(Random rng)
    {
        var all = ThemePresets.All;
        var a = all[rng.Next(all.Count)];
        var b = all[rng.Next(all.Count)];
        var bgPool = all.Where(p => p.Background.Luminance < 0.2).ToList();
        var s = new ThemeSettings
        {
            Preset = "mix",
            Primary = a.Primary.ToString(),
            Secondary = (a.Id == b.Id ? b.Secondary : b.Primary).ToString(),
            Background = bgPool[rng.Next(bgPool.Count)].Background.ToString(),
            BackgroundAnimation = (BackgroundAnimation)rng.Next(4), // nunca "estático" no sorteio
            LogoAnimation = (LogoAnimation)rng.Next(3),
            Transition = (TransitionStyle)rng.Next(3),
            Speed = (AnimationSpeed)rng.Next(3),
            GlowIntensity = 70 + rng.Next(61),
        };
        return s;
    }
}

public sealed record ThemePreset(string Id, string Name, Argb Primary, Argb Secondary, Argb Background);

public static class ThemePresets
{
    public static readonly ThemePreset Default = new("vermelho", "Vermelho", Argb.Rgb(0xFF, 0x1E, 0x2D), Argb.Rgb(0xFF, 0x5C, 0x4D), Argb.Rgb(0, 0, 0));

    public static IReadOnlyList<ThemePreset> All { get; } =
    [
        Default,
        new("neon", "Neon", Argb.Rgb(0x00, 0xE5, 0xFF), Argb.Rgb(0xFF, 0x2B, 0xD6), Argb.Rgb(0x05, 0x02, 0x0C)),
        new("oceano", "Oceano", Argb.Rgb(0x2B, 0x8C, 0xFF), Argb.Rgb(0x00, 0xD4, 0xC8), Argb.Rgb(0x02, 0x08, 0x12)),
        new("floresta", "Floresta", Argb.Rgb(0x22, 0xC5, 0x5E), Argb.Rgb(0xA3, 0xE6, 0x35), Argb.Rgb(0x03, 0x0A, 0x05)),
        new("ouro", "Ouro", Argb.Rgb(0xF5, 0xB3, 0x01), Argb.Rgb(0xFF, 0x7A, 0x00), Argb.Rgb(0x0A, 0x08, 0x04)),
        new("roxo", "Roxo", Argb.Rgb(0x8B, 0x5C, 0xF6), Argb.Rgb(0xEC, 0x48, 0x99), Argb.Rgb(0x07, 0x04, 0x0D)),
        new("por-do-sol", "Pôr do sol", Argb.Rgb(0xFF, 0x6B, 0x35), Argb.Rgb(0xFF, 0xC8, 0x57), Argb.Rgb(0x10, 0x05, 0x08)),
        new("gelo", "Gelo", Argb.Rgb(0x7D, 0xD3, 0xFC), Argb.Rgb(0xE0, 0xF2, 0xFE), Argb.Rgb(0x04, 0x0B, 0x14)),
        new("claro", "Claro", Argb.Rgb(0xE1, 0x1D, 0x48), Argb.Rgb(0x25, 0x63, 0xEB), Argb.Rgb(0xF4, 0xF5, 0xF8)),
    ];

    public static ThemePreset? ById(string? id) => All.FirstOrDefault(p => p.Id == id);
}

/// <summary>
/// Paleta completa derivada de 3 cores. Fundo claro inverte os tons de texto e superfície
/// automaticamente; a cor sobre o destaque é preta ou branca, a que tiver mais contraste.
/// </summary>
public sealed record ThemePalette(
    Argb Primary, Argb Secondary, Argb Background, bool IsLight,
    Argb Deep, Argb Panel, Argb PanelHigh, Argb Crimson,
    Argb TextHigh, Argb TextMid, Argb TextLow, Argb Warning,
    Argb OnPrimary, Argb OnAccentGradient, Argb Ink)
{
    public static ThemePalette Derive(Argb primary, Argb secondary, Argb background)
    {
        primary = primary.WithAlpha(255);
        secondary = secondary.WithAlpha(255);
        background = background.WithAlpha(255);
        var light = background.Luminance > 0.4;
        // "Tinta": a cor de contraste do fundo (branco no escuro, quase preto no claro).
        var ink = light ? Argb.Rgb(0x14, 0x14, 0x18) : Argb.Rgb(0xFF, 0xFF, 0xFF);
        var surfaceStep = light ? 0.035 : 0.045;
        var black = Argb.Rgb(0, 0, 0);
        return new ThemePalette(
            primary, secondary, background, light,
            Deep: background.Mix(ink, surfaceStep),
            Panel: background.Mix(ink, surfaceStep * 2),
            PanelHigh: background.Mix(ink, surfaceStep * 3),
            Crimson: primary.Mix(black, 0.22),
            TextHigh: light ? Argb.Rgb(0x14, 0x14, 0x18) : Argb.Rgb(0xF5, 0xF5, 0xF5),
            TextMid: light ? Argb.Rgb(0x4A, 0x4D, 0x55) : Argb.Rgb(0xB3, 0xB3, 0xB3),
            TextLow: light ? Argb.Rgb(0x7C, 0x80, 0x88) : Argb.Rgb(0x7A, 0x7A, 0x7A),
            Warning: light ? Argb.Rgb(0xC6, 0x28, 0x28) : Argb.Rgb(0xFF, 0x8A, 0x80),
            OnPrimary: Best(primary),
            OnAccentGradient: Best(secondary),
            Ink: ink);
    }

    /// <summary>Preto ou branco, o que contrastar mais com <paramref name="bg"/>.</summary>
    public static Argb Best(Argb bg)
    {
        var white = Argb.Rgb(255, 255, 255);
        var black = Argb.Rgb(0, 0, 0);
        return Argb.Contrast(bg, white) >= Argb.Contrast(bg, black) ? white : black;
    }
}
