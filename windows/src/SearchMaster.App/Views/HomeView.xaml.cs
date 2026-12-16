using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace SearchMaster.App.Views;

public sealed record QuickLink(string Name, string Url, bool IsAccent)
{
    public string Letter => Name[..1].ToUpperInvariant();
}

/// <summary>Página inicial: logo, título em gradiente e atalhos (mesmos do Android).</summary>
public partial class HomeView : UserControl
{
    private MainWindow? _host;

    public HomeView()
    {
        InitializeComponent();
        Tiles.ItemsSource = new[]
        {
            new QuickLink("Wikipedia", "https://pt.wikipedia.org", false),
            new QuickLink("GitHub", "https://github.com", true),
            new QuickLink("YouTube", "https://www.youtube.com", false),
            new QuickLink("Google", "https://www.google.com", true),
            new QuickLink("G1", "https://g1.globo.com", true),
            new QuickLink("Mapas", "https://www.openstreetmap.org", false),
            new QuickLink("Hacker News", "https://news.ycombinator.com", true),
            new QuickLink("Reddit", "https://www.reddit.com", false),
        };
        BuildTitle("SEARCH MASTER");
        Loaded += (_, _) => { Services.ThemeManager.Changed -= OnThemeChanged; Services.ThemeManager.Changed += OnThemeChanged; };
        Unloaded += (_, _) => Services.ThemeManager.Changed -= OnThemeChanged;
    }

    private void OnThemeChanged() => BuildTitle("SEARCH MASTER");

    public void Attach(MainWindow host) => _host = host;

    public void SetWallpaper(string? path) => Aurora.SetWallpaper(path);

    public void SetPrivate(bool isPrivate) => PrivateNote.Visibility = isPrivate ? Visibility.Visible : Visibility.Collapsed;

    /// <summary>WPF não tem espaçamento entre letras: cada letra é um TextBlock com a cor do gradiente na sua posição.</summary>
    private void BuildTitle(string text)
    {
        var p = Services.ThemeManager.Palette;
        var stops = new[] { Services.ThemeManager.C(p.Primary), Services.ThemeManager.C(p.Secondary), Services.ThemeManager.C(p.TextHigh) };
        var letters = new List<TextBlock>();
        for (var i = 0; i < text.Length; i++)
        {
            var t = text.Length == 1 ? 0 : (double)i / (text.Length - 1);
            var color = t < 0.55 ? Lerp(stops[0], stops[1], t / 0.55) : Lerp(stops[1], stops[2], (t - 0.55) / 0.45);
            letters.Add(new TextBlock
            {
                Text = text[i].ToString(),
                FontFamily = (FontFamily)FindResource("DisplayFont"),
                FontSize = 46,
                FontWeight = FontWeights.Black,
                Foreground = new SolidColorBrush(color),
                Margin = new Thickness(0, 0, text[i] == ' ' ? 22 : 10, 0),
            });
        }
        TitleLetters.ItemsSource = letters;
    }

    private static Color Lerp(Color a, Color b, double t) => Color.FromRgb(
        (byte)(a.R + (b.R - a.R) * t), (byte)(a.G + (b.G - a.G) * t), (byte)(a.B + (b.B - a.B) * t));

    private void Tile_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.Tag is string url) _host?.OpenUrl(url);
    }
}
