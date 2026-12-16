using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using SearchMaster.App.Views;
using SearchMaster.Core.Browsing;
using SearchMaster.Core.Data;

namespace SearchMaster.App;

/// <summary>Barra de favoritos: itens soltos e pastas criadas pelo usuário.</summary>
public partial class MainWindow
{
    private const string GlyphFolder = "";
    private const string GlyphNewFolder = "";
    private const string GlyphOpen = "";
    private const string GlyphRename = "";
    private const string GlyphMove = "";
    private const string GlyphDelete = "";
    private const string GlyphCopy = "";
    private const string GlyphPrivate = "";
    private const string GlyphHide = "";
    private const string GlyphStar = "";

    private IReadOnlyList<BookmarkBarFolder> _barFolders = [];

    /// <summary>Recarrega os itens (depois de adicionar/remover/importar favoritos). Leitura do SQLite fora da UI.</summary>
    public void RefreshBookmarksBar()
    {
        if (!Services.Settings.ShowBookmarksBar) return;
        _ = Task.Run(() => Services.Database.BookmarkBarContents()).ContinueWith(t =>
        {
            if (t.IsFaulted) return;
            var bar = t.Result;
            _barFolders = bar.Folders
                .Select(f => new BookmarkBarFolder(f.Folder.Id, f.Folder.Name, f.Items.Select(b => ToBarItem(b, f.Folder.Id)).ToList()))
                .ToList();
            var items = new List<object>(_barFolders);
            items.AddRange(bar.Loose.Select(b => ToBarItem(b, null)));
            BookmarksItems.ItemsSource = items;
            BookmarksEmpty.Visibility = items.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        }, TaskScheduler.FromCurrentSynchronizationContext());
    }

    private static BookmarkBarItem ToBarItem(Bookmark b, long? folderId) =>
        new(b.Id, b.Title.Length > 0 ? b.Title : UrlDisplay.Host(b.Url), b.Url, folderId);

    private void AfterBookmarksChanged()
    {
        RefreshBookmarksBar();
        UpdateStar();
        if (Library.IsVisible) Library.Show(LibrarySection.Bookmarks);
    }

    // ---------- Itens ----------

    private void BookmarkBar_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.Tag is not BookmarkBarItem b) return;
        OpenBookmark(b, Keyboard.Modifiers.HasFlag(ModifierKeys.Control));
    }

    private void OpenBookmark(BookmarkBarItem b, bool background)
    {
        if (background) NewTab(b.Url, select: false, opener: SelectedTab);
        else OpenUrl(b.Url);
    }

    private void BookmarkBar_MouseUp(object sender, MouseButtonEventArgs e)
    {
        if (e.ChangedButton != MouseButton.Middle || (sender as FrameworkElement)?.Tag is not BookmarkBarItem b) return;
        NewTab(b.Url, select: false, opener: SelectedTab);
        e.Handled = true;
    }

    private void BookmarkBar_ContextMenuOpening(object sender, ContextMenuEventArgs e)
    {
        if (sender is not Button { Tag: BookmarkBarItem b, ContextMenu: { } menu }) return;
        FillBookmarkMenu(menu, b);
    }

    private void FillBookmarkMenu(ContextMenu menu, BookmarkBarItem b)
    {
        menu.Items.Clear();
        menu.Items.Add(MenuEntry(GlyphOpen, "Abrir", () => OpenUrl(b.Url)));
        menu.Items.Add(MenuEntry(GlyphOpen, "Abrir em nova aba", () => NewTab(b.Url, opener: SelectedTab)));
        menu.Items.Add(MenuEntry(GlyphPrivate, "Abrir em aba privada", () => NewTab(b.Url, isPrivate: true)));
        menu.Items.Add(new Separator());
        menu.Items.Add(MenuEntry(GlyphMove, "Mover para pasta…", () => ShowMoveMenu(b)));
        menu.Items.Add(MenuEntry(GlyphCopy, "Copiar endereço", () => Clipboard.SetText(b.Url)));
        menu.Items.Add(MenuEntry(GlyphDelete, "Remover dos favoritos", () =>
        {
            Services.Database.DeleteBookmark(b.Id);
            AfterBookmarksChanged();
        }));
        menu.Items.Add(new Separator());
        menu.Items.Add(MenuEntry(GlyphNewFolder, "Nova pasta…", () => PromptNewFolder(null)));
        menu.Items.Add(MenuEntry(GlyphHide, "Ocultar barra de favoritos", ToggleBookmarksBar));
    }

    /// <summary>Menu de destino: barra (sem pasta), cada pasta e "Nova pasta…".</summary>
    private void ShowMoveMenu(BookmarkBarItem b)
    {
        var menu = new ContextMenu { Placement = PlacementMode.MousePoint };
        menu.Items.Add(MenuEntry(GlyphStar, "Barra de favoritos (sem pasta)", () => MoveBookmark(b, null), b.FolderId is not null));
        foreach (var f in _barFolders)
            menu.Items.Add(MenuEntry(GlyphFolder, f.Name, () => MoveBookmark(b, f.Id), f.Id != b.FolderId));
        menu.Items.Add(new Separator());
        menu.Items.Add(MenuEntry(GlyphNewFolder, "Nova pasta…", () => PromptNewFolder(b)));
        menu.IsOpen = true;
    }

    private void MoveBookmark(BookmarkBarItem b, long? folderId)
    {
        try
        {
            Services.Database.MoveBookmark(b.Id, folderId);
        }
        catch (KeyNotFoundException)
        {
            ShowToast("A pasta não existe mais.");
        }
        AfterBookmarksChanged();
    }

    // ---------- Pastas ----------

    private void BookmarkFolder_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: BookmarkBarFolder f } button) OpenFolderMenu(f, button);
    }

    /// <summary>Lista suspensa da pasta. Clique direito num favorito abre o menu dele.</summary>
    internal void OpenFolderMenu(BookmarkBarFolder f, UIElement anchor)
    {
        var menu = new ContextMenu { PlacementTarget = anchor, Placement = PlacementMode.Bottom, MaxHeight = 520 };
        if (f.Items.Count == 0)
        {
            menu.Items.Add(new MenuItem { Header = "Pasta vazia. Use \"Mover para pasta…\" num favorito.", IsEnabled = false });
        }
        foreach (var b in f.Items)
        {
            var mi = MenuEntry(UrlDisplay.Monogram(b.Url), b.Title, () => OpenBookmark(b, Keyboard.Modifiers.HasFlag(ModifierKeys.Control)));
            mi.ToolTip = b.Url;
            ((TextBlock)mi.Icon).FontFamily = (FontFamily)FindResource("UiFont");
            ((TextBlock)mi.Icon).FontWeight = FontWeights.Bold;
            mi.PreviewMouseUp += (_, e) =>
            {
                if (e.ChangedButton == MouseButton.Middle)
                {
                    menu.IsOpen = false;
                    NewTab(b.Url, select: false, opener: SelectedTab);
                    e.Handled = true;
                }
                else if (e.ChangedButton == MouseButton.Right)
                {
                    menu.IsOpen = false;
                    var itemMenu = new ContextMenu { Placement = PlacementMode.MousePoint };
                    FillBookmarkMenu(itemMenu, b);
                    itemMenu.IsOpen = true;
                    e.Handled = true;
                }
            };
            menu.Items.Add(mi);
        }
        if (f.Items.Count > 1)
        {
            menu.Items.Add(new Separator());
            menu.Items.Add(MenuEntry(GlyphOpen, $"Abrir todos ({f.Items.Count}) em novas abas", () =>
            {
                foreach (var b in f.Items) NewTab(b.Url, select: false, opener: SelectedTab);
            }));
        }
        menu.IsOpen = true;
    }

    private void BookmarkFolder_ContextMenuOpening(object sender, ContextMenuEventArgs e)
    {
        if (sender is not Button { Tag: BookmarkBarFolder f, ContextMenu: { } menu }) return;
        menu.Items.Clear();
        menu.Items.Add(MenuEntry(GlyphOpen, "Abrir todos em novas abas", () =>
        {
            foreach (var b in f.Items) NewTab(b.Url, select: false, opener: SelectedTab);
        }, f.Items.Count > 0));
        menu.Items.Add(new Separator());
        menu.Items.Add(MenuEntry(GlyphRename, "Renomear pasta…", () => PromptRenameFolder(f)));
        menu.Items.Add(MenuEntry(GlyphDelete, "Excluir pasta (favoritos voltam para a barra)", () =>
        {
            Services.Database.DeleteBookmarkFolder(f.Id, keepBookmarks: true);
            AfterBookmarksChanged();
        }));
        menu.Items.Add(MenuEntry(GlyphDelete, f.Items.Count == 0 ? "Excluir pasta e favoritos" : $"Excluir pasta e {f.Items.Count} favorito(s)…", () =>
        {
            if (f.Items.Count > 0 && MessageBox.Show(this, $"Excluir a pasta \"{f.Name}\" e os {f.Items.Count} favoritos dela? Não dá para desfazer.", "Search Master",
                    MessageBoxButton.YesNo, MessageBoxImage.Warning) != MessageBoxResult.Yes) return;
            Services.Database.DeleteBookmarkFolder(f.Id, keepBookmarks: false);
            AfterBookmarksChanged();
        }));
        menu.Items.Add(new Separator());
        menu.Items.Add(MenuEntry(GlyphNewFolder, "Nova pasta…", () => PromptNewFolder(null)));
    }

    /// <summary>Clique direito no espaço livre da barra.</summary>
    private void BookmarksBar_ContextMenuOpening(object sender, ContextMenuEventArgs e)
    {
        if (sender is not FrameworkElement { ContextMenu: { } menu }) return;
        menu.Items.Clear();
        menu.Items.Add(MenuEntry(GlyphNewFolder, "Nova pasta…", () => PromptNewFolder(null)));
        menu.Items.Add(MenuEntry(GlyphHide, "Ocultar barra de favoritos", ToggleBookmarksBar));
    }

    /// <summary>Cria pasta; se <paramref name="moveHere"/> vier, já move o favorito para ela.</summary>
    private void PromptNewFolder(BookmarkBarItem? moveHere)
    {
        var name = TextPrompt.Show(this, "Nova pasta", "Nome da pasta", "", text =>
        {
            if (BrowserDatabase.CleanFolderName(text) is not { } n) return "Digite um nome.";
            return _barFolders.Any(f => string.Equals(f.Name, n, StringComparison.OrdinalIgnoreCase)) ? $"Já existe uma pasta \"{n}\"." : null;
        });
        if (name is null) return;
        try
        {
            var folder = Services.Database.CreateBookmarkFolder(name);
            if (moveHere is not null) Services.Database.MoveBookmark(moveHere.Id, folder.Id);
            ShowToast($"Pasta \"{folder.Name}\" criada");
        }
        catch (ArgumentException ex)
        {
            ShowToast(ex.Message);
        }
        AfterBookmarksChanged();
    }

    private void PromptRenameFolder(BookmarkBarFolder f)
    {
        var name = TextPrompt.Show(this, "Renomear pasta", "Nome da pasta", f.Name, text =>
        {
            if (BrowserDatabase.CleanFolderName(text) is not { } n) return "Digite um nome.";
            return _barFolders.Any(o => o.Id != f.Id && string.Equals(o.Name, n, StringComparison.OrdinalIgnoreCase)) ? $"Já existe uma pasta \"{n}\"." : null;
        });
        if (name is null) return;
        try
        {
            Services.Database.RenameBookmarkFolder(f.Id, name);
        }
        catch (Exception ex) when (ex is ArgumentException or KeyNotFoundException)
        {
            ShowToast(ex is ArgumentException ? ex.Message : "A pasta não existe mais.");
        }
        AfterBookmarksChanged();
    }

    private MenuItem MenuEntry(string glyph, string text, Action action, bool enabled = true)
    {
        var mi = new MenuItem
        {
            Header = new TextBlock { Text = text, MaxWidth = 340, TextTrimming = TextTrimming.CharacterEllipsis },
            IsEnabled = enabled,
            Icon = new TextBlock { Text = glyph, FontFamily = (FontFamily)FindResource("IconFont"), FontSize = 14, Foreground = (Brush)FindResource("Red") },
        };
        mi.Click += (_, _) => action();
        return mi;
    }

    // ---------- Self-test ----------

    internal BookmarkBarFolder? BarFolderForTest(string name) => _barFolders.FirstOrDefault(f => f.Name == name);

    internal UIElement? BarFolderButtonForTest(BookmarkBarFolder f) =>
        BookmarksItems.ItemContainerGenerator.ContainerFromItem(f) is ContentPresenter cp && VisualTreeHelper.GetChildrenCount(cp) > 0
            ? VisualTreeHelper.GetChild(cp, 0) as UIElement
            : null;
}
