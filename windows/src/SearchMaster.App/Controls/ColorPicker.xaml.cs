using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using SearchMaster.App.Services;
using SearchMaster.Core.Theming;

namespace SearchMaster.App.Controls;

public sealed record Swatch(string Hex, Brush Brush);

public partial class ColorPicker : UserControl
{
    private Argb _color = Argb.Rgb(255, 30, 45);
    private bool _updating;

    public ColorPicker() => InitializeComponent();

    /// <summary>Disparado quando o usuário escolhe uma cor (não quando o código a define).</summary>
    public event Action<Argb>? ColorPicked;

    public string Label
    {
        get => LabelText.Text;
        set => LabelText.Text = value;
    }

    /// <summary>Sugestões rápidas em "#RRGGBB".</summary>
    public IEnumerable<string> Suggestions
    {
        set => Swatches.ItemsSource = value
            .Select(h => Argb.TryParse(h, out var c) ? new Swatch(c.ToString(), Freeze(new SolidColorBrush(ThemeManager.C(c)))) : null)
            .OfType<Swatch>()
            .ToList();
    }

    public Argb Color
    {
        get => _color;
        set
        {
            _color = value.WithAlpha(255);
            _updating = true;
            Preview.Background = new SolidColorBrush(ThemeManager.C(_color));
            if (!Hex.IsKeyboardFocusWithin) Hex.Text = _color.ToString();
            var (h, s, _) = _color.ToHsv();
            // Cinza não tem matiz: deixa o controle onde estava.
            if (s > 0.05) Hue.Value = h;
            _updating = false;
        }
    }

    private void Pick(Argb c)
    {
        Color = c;
        ColorPicked?.Invoke(_color);
    }

    private void Hue_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (_updating) return;
        var (_, s, v) = _color.ToHsv();
        // Cor atual cinza/escura demais: usa saturação e brilho bons para a matiz aparecer.
        if (s < 0.15) s = 0.85;
        if (v < 0.15) v = 0.9;
        Pick(Argb.FromHsv(e.NewValue, s, v));
    }

    private void Swatch_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.Tag is string hex && Argb.TryParse(hex, out var c)) Pick(c);
    }

    private void Hex_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key != Key.Enter) return;
        CommitHex();
        e.Handled = true;
    }

    private void Hex_LostFocus(object sender, KeyboardFocusChangedEventArgs e) => CommitHex();

    private void CommitHex()
    {
        if (Argb.TryParse(Hex.Text, out var c))
        {
            if (c.WithAlpha(255) != _color) Pick(c);
            Hex.Text = _color.ToString();
        }
        else
        {
            Hex.Text = _color.ToString();
        }
    }

    private static Brush Freeze(Brush b)
    {
        b.Freeze();
        return b;
    }
}
