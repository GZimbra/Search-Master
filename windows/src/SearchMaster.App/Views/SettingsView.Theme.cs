using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Threading;
using SearchMaster.App.Services;
using SearchMaster.Core.Theming;

namespace SearchMaster.App.Views;

public sealed record PresetVm(string Id, string Name, Brush Swatch, bool IsSelected);

/// <summary>Seção "Personalização": cada controle muda uma parte do tema e aplica na hora.</summary>
public partial class SettingsView
{
    private ThemeSettings _theme = new();
    private DispatcherTimer? _saveTimer;

    private static readonly string[] PrimarySuggestions =
        ["#FF1E2D", "#FF2BD6", "#8B5CF6", "#2B8CFF", "#00E5FF", "#22C55E", "#A3E635", "#F5B301", "#FF6B35", "#E11D48", "#F5F5F5"];
    private static readonly string[] BackgroundSuggestions =
        ["#000000", "#0A0A0A", "#05020C", "#020812", "#030A05", "#0A0804", "#100508", "#07040D", "#1A1A1E", "#F4F5F8", "#FFFFFF"];

    private void InitThemeControls()
    {
        PrimaryPicker.Suggestions = PrimarySuggestions;
        SecondaryPicker.Suggestions = PrimarySuggestions;
        BackgroundPicker.Suggestions = BackgroundSuggestions;
        PrimaryPicker.ColorPicked += c => ChangeTheme(t => t.Primary = c.ToString(), custom: true);
        SecondaryPicker.ColorPicked += c => ChangeTheme(t => t.Secondary = c.ToString(), custom: true);
        BackgroundPicker.ColorPicked += c => ChangeTheme(t => t.Background = c.ToString(), custom: true);

        Options(BackgroundAnimPanel, "bg", [
            ("Aurora", BackgroundAnimation.Aurora, "Manchas de luz que flutuam devagar"),
            ("Pulso", BackgroundAnimation.Pulse, "O brilho respira"),
            ("Grade viva", BackgroundAnimation.LiveGrid, "A grade desliza em diagonal"),
            ("Estrelas", BackgroundAnimation.Stars, "Céu estrelado subindo"),
            ("Estático", BackgroundAnimation.Static, "Sem movimento"),
        ], (t, v) => t.BackgroundAnimation = v);
        Options(LogoAnimPanel, "logo", [
            ("Radar", LogoAnimation.Orbit, "Radar varre o globo e pacotes chegam ao nó"),
            ("Pulso", LogoAnimation.Pulse, "Núcleo e escudo pulsando"),
            ("Rápido", LogoAnimation.Spin, "O mesmo movimento, acelerado"),
            ("Parado", LogoAnimation.Static, "Símbolo sem animação"),
        ], (t, v) => t.LogoAnimation = v);
        Options(TransitionPanel, "tr", [
            ("Suave", TransitionStyle.Fade, "Aparece com fade"),
            ("Deslizar", TransitionStyle.Slide, "Sobe deslizando"),
            ("Zoom", TransitionStyle.Zoom, "Cresce do centro"),
            ("Nenhuma", TransitionStyle.None, "Troca instantânea"),
        ], (t, v) => t.Transition = v);
        Options(SpeedPanel, "speed", [
            ("Lenta", AnimationSpeed.Slow, null),
            ("Normal", AnimationSpeed.Normal, null),
            ("Rápida", AnimationSpeed.Fast, null),
        ], (t, v) => t.Speed = v);
    }

    /// <summary>Linha de pílulas (RadioButton) para um enum; o Tag guarda o valor.</summary>
    private void Options<T>(Panel panel, string group, (string Label, T Value, string? Tip)[] items, Action<ThemeSettings, T> set) where T : struct, Enum
    {
        foreach (var (label, value, tip) in items)
        {
            var rb = new RadioButton { Style = (Style)FindResource("PillRadio"), Content = label, GroupName = group, Tag = value, ToolTip = tip, Margin = new Thickness(0, 0, 8, 8) };
            rb.Checked += (_, _) =>
            {
                if (_loading) return;
                ChangeTheme(t => set(t, value), custom: false);
            };
            panel.Children.Add(rb);
        }
    }

    private void LoadTheme()
    {
        var was = _loading;
        _loading = true;
        _theme = ThemeManager.Settings.Clone();
        PrimaryPicker.Color = Argb.Parse(_theme.Primary, ThemePresets.Default.Primary);
        SecondaryPicker.Color = Argb.Parse(_theme.Secondary, ThemePresets.Default.Secondary);
        BackgroundPicker.Color = Argb.Parse(_theme.Background, ThemePresets.Default.Background);
        Select(BackgroundAnimPanel, _theme.BackgroundAnimation);
        Select(LogoAnimPanel, _theme.LogoAnimation);
        Select(TransitionPanel, _theme.Transition);
        Select(SpeedPanel, _theme.Speed);
        GlowSlider.Value = _theme.GlowIntensity;
        GlowText.Text = $"{_theme.GlowIntensity}%";
        PresetList.ItemsSource = ThemePresets.All.Select(p =>
        {
            var b = new LinearGradientBrush(ThemeManager.C(p.Primary), ThemeManager.C(p.Secondary), 45);
            b.Freeze();
            return new PresetVm(p.Id, p.Name, b, p.Id == _theme.Preset);
        }).ToList();
        _loading = was;
    }

    private static void Select<T>(Panel panel, T value) where T : struct, Enum
    {
        foreach (var rb in panel.Children.OfType<RadioButton>())
            rb.IsChecked = rb.Tag is T v && EqualityComparer<T>.Default.Equals(v, value);
    }

    /// <summary>Aplica uma mudança ao vivo e salva com atraso (arrastar o slider não grava o arquivo a cada passo).</summary>
    private void ChangeTheme(Action<ThemeSettings> change, bool custom)
    {
        if (_loading || _host is null) return;
        change(_theme);
        if (custom && _theme.Preset != "personalizado")
        {
            _theme.Preset = "personalizado";
            // Desmarca o preset (as cores já não são as dele).
            var was = _loading;
            _loading = true;
            PresetList.ItemsSource = ((IEnumerable<PresetVm>)PresetList.ItemsSource).Select(p => p with { IsSelected = false }).ToList();
            _loading = was;
        }
        CommitTheme();
    }

    private void CommitTheme()
    {
        ThemeManager.Apply(_theme);
        S.Settings.Theme = _theme.Clone();
        _saveTimer ??= new DispatcherTimer(TimeSpan.FromMilliseconds(500), DispatcherPriority.Background, (_, _) =>
        {
            _saveTimer!.Stop();
            S.SaveSettings();
        }, Dispatcher);
        _saveTimer.Stop();
        _saveTimer.Start();
    }

    private void Preset_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.Tag is not string id || ThemePresets.ById(id) is not { } preset || _host is null) return;
        // Só as cores: as animações escolhidas continuam (é assim que se mistura).
        _theme.ApplyPreset(preset);
        CommitTheme();
        LoadTheme();
    }

    private void MixTheme_Click(object sender, RoutedEventArgs e)
    {
        if (_host is null) return;
        _theme = ThemeSettings.Random(Random.Shared);
        CommitTheme();
        LoadTheme();
        _host.ShowToast("Tema misturado. Clique de novo para outra combinação.");
    }

    private void ResetTheme_Click(object sender, RoutedEventArgs e)
    {
        if (_host is null) return;
        _theme = new ThemeSettings();
        CommitTheme();
        LoadTheme();
    }

    private void Glow_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        var v = (int)Math.Round(e.NewValue);
        if (GlowText is not null) GlowText.Text = $"{v}%";
        if (v == _theme.GlowIntensity) return;
        ChangeTheme(t => t.GlowIntensity = v, custom: false);
    }
}
