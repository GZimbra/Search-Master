using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using SearchMaster.Core.Browsing;

namespace SearchMaster.App.Views;

public sealed class QuickLink : System.ComponentModel.INotifyPropertyChanged
{
    public required int Index { get; init; }
    public required string Name { get; init; }
    public required string Url { get; init; }
    public bool IsAccent { get; init; }
    public bool IsAdd { get; init; }
    public string Letter => IsAdd ? "\uE710" : (Name.Length > 0 ? Name[..1].ToUpperInvariant() : "•");
    public string Tip => IsAdd ? "Adicionar atalho" : $"{Url}\nBotão direito: editar, mover ou remover. Arraste para reordenar.";

    private bool _isDropTarget;
    public bool IsDropTarget
    {
        get => _isDropTarget;
        set
        {
            _isDropTarget = value;
            PropertyChanged?.Invoke(this, new System.ComponentModel.PropertyChangedEventArgs(nameof(IsDropTarget)));
        }
    }

    public event System.ComponentModel.PropertyChangedEventHandler? PropertyChanged;
}

/// <summary>Página inicial: logo, título em gradiente e atalhos (mesmos do Android).</summary>
public partial class HomeView : UserControl
{
    private MainWindow? _host;

    public HomeView()
    {
        InitializeComponent();
        BuildTitle("SEARCH MASTER");
        Loaded += (_, _) => { Services.ThemeManager.Changed -= OnThemeChanged; Services.ThemeManager.Changed += OnThemeChanged; };
        Unloaded += (_, _) => Services.ThemeManager.Changed -= OnThemeChanged;
    }

    private void OnThemeChanged() => BuildTitle("SEARCH MASTER");

    public void Attach(MainWindow host)
    {
        _host = host;
        _links = QuickLinks.Load(host.Services.Settings.QuickLinks);
        RefreshTiles();
    }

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

    // ================= Atalhos =================

    private List<QuickLinkItem> _links = [];
    private int _editing = -1;

    internal IReadOnlyList<QuickLinkItem> Links => _links;

    private void RefreshTiles()
    {
        var items = _links.Select((q, i) => new QuickLink { Index = i, Name = q.Name, Url = q.Url, IsAccent = i % 2 == 1 }).ToList();
        if (_links.Count < QuickLinks.Max) items.Add(new QuickLink { Index = -1, Name = "Adicionar", Url = "", IsAdd = true });
        Tiles.ItemsSource = items;
    }

    private void Save()
    {
        if (_host is null) return;
        _host.Services.Settings.QuickLinks = _links.Select(q => new QuickLinkItem { Name = q.Name, Url = q.Url }).ToList();
        _host.Services.SaveSettings();
        RefreshTiles();
    }

    /// <summary>Adiciona um atalho (menu "Adicionar à página inicial" ou self-test). False se a lista está cheia.</summary>
    public bool AddLink(string name, string address)
    {
        if (_host is null || _links.Count >= QuickLinks.Max) return false;
        if (QuickLinks.Normalize(name, address, _host.Services.SearchEngine) is not { } q) return false;
        _links.Add(q);
        Save();
        return true;
    }

    public void ResetLinks()
    {
        _links = QuickLinks.Load(null);
        if (_host is not null) _host.Services.Settings.QuickLinks = null;
        _host?.Services.SaveSettings();
        RefreshTiles();
    }

    private void Tile_Click(object sender, RoutedEventArgs e)
    {
        if (_dragged) return;
        if ((sender as FrameworkElement)?.Tag is not QuickLink q) return;
        if (q.IsAdd) OpenEditor(-1);
        else if (Keyboard.Modifiers.HasFlag(ModifierKeys.Control)) _host?.NewTab(q.Url, select: false);
        else _host?.OpenUrl(q.Url);
    }

    private void Tile_ContextMenuOpening(object sender, ContextMenuEventArgs e)
    {
        if (sender is not Button { Tag: QuickLink q, ContextMenu: { } menu }) return;
        menu.Items.Clear();
        void Add(string text, Action action, bool enabled = true)
        {
            var mi = new MenuItem { Header = text, IsEnabled = enabled };
            mi.Click += (_, _) => action();
            menu.Items.Add(mi);
        }
        if (!q.IsAdd)
        {
            Add("Abrir em nova aba", () => _host?.NewTab(q.Url));
            Add("Editar…", () => OpenEditor(q.Index));
            Add("Mover para a esquerda", () => { QuickLinks.Move(_links, q.Index, -1); Save(); }, q.Index > 0);
            Add("Mover para a direita", () => { QuickLinks.Move(_links, q.Index, 1); Save(); }, q.Index < _links.Count - 1);
            Add("Remover", () => { _links.RemoveAt(q.Index); Save(); });
            menu.Items.Add(new Separator());
        }
        Add("Adicionar atalho…", () => OpenEditor(-1), _links.Count < QuickLinks.Max);
        Add("Restaurar atalhos padrão", ResetLinks);
    }

    // ----- Editor -----

    private void OpenEditor(int index)
    {
        _editing = index;
        var editing = index >= 0 && index < _links.Count;
        EditorTitle.Text = editing ? "Editar atalho" : "Novo atalho";
        EditorName.Text = editing ? _links[index].Name : "";
        EditorUrl.Text = editing ? _links[index].Url : "";
        EditorDelete.Visibility = editing ? Visibility.Visible : Visibility.Collapsed;
        EditorError.Visibility = Visibility.Collapsed;
        Editor.Visibility = Visibility.Visible;
        Services.Transitions.Enter(Editor);
        Dispatcher.BeginInvoke(System.Windows.Threading.DispatcherPriority.Input, () =>
        {
            var box = editing ? EditorName : EditorUrl;
            box.Focus();
            box.SelectAll();
        });
    }

    private void CloseEditor()
    {
        Editor.Visibility = Visibility.Collapsed;
        _editing = -1;
    }

    private void EditorSave_Click(object sender, RoutedEventArgs e)
    {
        if (_host is null) return;
        if (QuickLinks.Normalize(EditorName.Text, EditorUrl.Text, _host.Services.SearchEngine) is not { } q)
        {
            EditorError.Visibility = Visibility.Visible;
            return;
        }
        if (_editing >= 0 && _editing < _links.Count) _links[_editing] = q;
        else if (_links.Count < QuickLinks.Max) _links.Add(q);
        CloseEditor();
        Save();
    }

    private void EditorDelete_Click(object sender, RoutedEventArgs e)
    {
        if (_editing >= 0 && _editing < _links.Count) _links.RemoveAt(_editing);
        CloseEditor();
        Save();
    }

    private void EditorCancel_Click(object sender, RoutedEventArgs e) => CloseEditor();

    private void Editor_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter) { EditorSave_Click(sender, e); e.Handled = true; }
        else if (e.Key == Key.Escape) { CloseEditor(); e.Handled = true; }
    }

    // ----- Arrastar para reordenar -----

    private Point _downAt;
    private QuickLink? _dragSource;
    private bool _dragged;

    private void Tile_MouseDown(object sender, MouseButtonEventArgs e)
    {
        _dragged = false;
        _dragSource = (sender as FrameworkElement)?.Tag is QuickLink { IsAdd: false } q ? q : null;
        _downAt = e.GetPosition(this);
    }

    private void Tile_MouseMove(object sender, MouseEventArgs e)
    {
        if (_dragSource is null || e.LeftButton != MouseButtonState.Pressed) return;
        var d = e.GetPosition(this) - _downAt;
        if (Math.Abs(d.X) < SystemParameters.MinimumHorizontalDragDistance && Math.Abs(d.Y) < SystemParameters.MinimumVerticalDragDistance) return;
        var source = _dragSource;
        _dragSource = null;
        _dragged = true;
        DragDrop.DoDragDrop((DependencyObject)sender, new DataObject(typeof(QuickLink), source), DragDropEffects.Move);
        foreach (var t in Tiles.Items.OfType<QuickLink>()) t.IsDropTarget = false;
        // O clique que encerra o arraste não deve abrir o site.
        Dispatcher.BeginInvoke(System.Windows.Threading.DispatcherPriority.Background, () => _dragged = false);
    }

    private void Tile_MouseUp(object sender, MouseButtonEventArgs e)
    {
        // Botão do meio abre em nova aba em segundo plano.
        if (e.ChangedButton == MouseButton.Middle && (sender as FrameworkElement)?.Tag is QuickLink { IsAdd: false } q)
        {
            _host?.NewTab(q.Url, select: false);
            e.Handled = true;
        }
        _dragSource = null;
    }

    private void Tile_DragOver(object sender, DragEventArgs e)
    {
        var ok = e.Data.GetDataPresent(typeof(QuickLink)) && (sender as FrameworkElement)?.Tag is QuickLink { IsAdd: false };
        e.Effects = ok ? DragDropEffects.Move : DragDropEffects.None;
        foreach (var t in Tiles.Items.OfType<QuickLink>()) t.IsDropTarget = ok && t == (sender as FrameworkElement)?.Tag;
        e.Handled = true;
    }

    private void Tile_Drop(object sender, DragEventArgs e)
    {
        if (e.Data.GetData(typeof(QuickLink)) is not QuickLink from || (sender as FrameworkElement)?.Tag is not QuickLink { IsAdd: false } to) return;
        e.Handled = true;
        if (from.Index == to.Index) return;
        QuickLinks.Move(_links, from.Index, to.Index - from.Index);
        Save();
    }
}
