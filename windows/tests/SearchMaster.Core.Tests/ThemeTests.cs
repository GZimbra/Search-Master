using SearchMaster.Core.Data;
using SearchMaster.Core.Theming;

namespace SearchMaster.Core.Tests;

public class ThemeTests
{
    [Theory]
    [InlineData("#FF1E2D", 255, 255, 30, 45)]
    [InlineData("ff1e2d", 255, 255, 30, 45)]
    [InlineData("#f0a", 255, 255, 0, 170)]
    [InlineData("#80102030", 128, 16, 32, 48)]
    public void Parse_hex(string text, byte a, byte r, byte g, byte b)
    {
        Assert.True(Argb.TryParse(text, out var c));
        Assert.Equal(new Argb(a, r, g, b), c);
    }

    [Theory]
    [InlineData("")]
    [InlineData("#12345")]
    [InlineData("vermelho")]
    public void Parse_rejects(string text) => Assert.False(Argb.TryParse(text, out _));

    [Fact]
    public void Hsv_round_trip()
    {
        foreach (var p in ThemePresets.All)
        {
            var (h, s, v) = p.Primary.ToHsv();
            var back = Argb.FromHsv(h, s, v);
            Assert.InRange(Math.Abs(back.R - p.Primary.R), 0, 1);
            Assert.InRange(Math.Abs(back.G - p.Primary.G), 0, 1);
            Assert.InRange(Math.Abs(back.B - p.Primary.B), 0, 1);
        }
    }

    [Fact]
    public void Every_preset_has_readable_text()
    {
        foreach (var p in ThemePresets.All)
        {
            var pal = ThemePalette.Derive(p.Primary, p.Secondary, p.Background);
            Assert.True(Argb.Contrast(pal.TextHigh, p.Background) >= 7, $"{p.Id}: texto principal");
            Assert.True(Argb.Contrast(pal.TextMid, p.Background) >= 4.5, $"{p.Id}: texto secundário");
            Assert.True(Argb.Contrast(pal.OnPrimary, p.Primary) >= 3, $"{p.Id}: texto sobre a cor principal");
        }
    }

    [Fact]
    public void Light_background_flips_text()
    {
        var dark = ThemePalette.Derive(ThemePresets.Default.Primary, ThemePresets.Default.Secondary, Argb.Rgb(0, 0, 0));
        var light = ThemePalette.Derive(ThemePresets.Default.Primary, ThemePresets.Default.Secondary, Argb.Rgb(250, 250, 250));
        Assert.False(dark.IsLight);
        Assert.True(light.IsLight);
        Assert.True(dark.TextHigh.Luminance > 0.8);
        Assert.True(light.TextHigh.Luminance < 0.05);
    }

    [Fact]
    public void Random_mix_is_valid_and_animated()
    {
        var rng = new Random(42);
        for (var i = 0; i < 50; i++)
        {
            var t = ThemeSettings.Random(rng);
            Assert.True(Argb.TryParse(t.Primary, out _));
            Assert.True(Argb.TryParse(t.Background, out var bg));
            Assert.True(bg.Luminance < 0.2);
            Assert.NotEqual(BackgroundAnimation.Static, t.BackgroundAnimation);
            Assert.InRange(t.GlowIntensity, 70, 130);
        }
    }

    [Fact]
    public void Theme_survives_settings_round_trip()
    {
        var dir = Path.Combine(Path.GetTempPath(), "sm-theme-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(dir);
        try
        {
            var store = new SettingsStore(Path.Combine(dir, "settings.json"));
            var s = new AppSettings { Theme = new ThemeSettings { Primary = "#00E5FF", BackgroundAnimation = BackgroundAnimation.Stars, Speed = AnimationSpeed.Fast } };
            store.Save(s);
            Assert.Contains("\"Stars\"", File.ReadAllText(Path.Combine(dir, "settings.json")), StringComparison.Ordinal);
            var back = store.Load().Theme!;
            Assert.Equal("#00E5FF", back.Primary);
            Assert.Equal(BackgroundAnimation.Stars, back.BackgroundAnimation);
            Assert.Equal(AnimationSpeed.Fast, back.Speed);
        }
        finally
        {
            Directory.Delete(dir, true);
        }
    }
}
