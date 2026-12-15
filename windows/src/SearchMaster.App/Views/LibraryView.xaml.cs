using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Threading;
using SearchMaster.Core.Browsing;

namespace SearchMaster.App.Views;

public enum LibrarySection { Bookmarks, History, Logins }

public sealed record LibraryRow(long Id, string Title, string Detail, string? Url, string Monogram, LibrarySection Section)
{
    public string CopyTip => Section == LibrarySection.Logins ? "Copiar senha" : "Copiar endereço";
}

/// <summary>Favoritos, histórico e senhas (equivalente ao LibraryScreen do Android).</summary>
public partial class LibraryView : UserControl
{
    private MainWindow? _host;
    private LibrarySection _section = LibrarySection.Bookmarks;
    private readonly DispatcherTimer _debounce = new() { Interval = TimeSpan.FromMilliseconds(180) };
    private int _generation;

    public LibraryView()
    {
        InitializeComponent();
        _debounce.Tick += (_, _) =>
        {
            _debounce.Stop();
            _ = ReloadAsync();
        };
    }

    public void Attach(MainWindow host) => _host = host;

    public void Show(LibrarySection section)
    {
        _section = section;
        (section switch { LibrarySection.History => TabHistory, LibrarySection.Logins => TabLogins, _ => TabBookmarks }).IsChecked = true;
        Query.Text = "";
        _ = ReloadAsync();
        Dispatcher.BeginInvoke(DispatcherPriority.Input, () => Query.Focus());
    }

    private async Task ReloadAsync()
    {
        if (_host is null) return;
        var db = _host.Services.Database;
        var q = Query.Text;
        var section = _section;
        var gen = ++_generation;
        var culture = CultureInfo.CurrentCulture;
        var rows = await Task.Run(() => section switch
        {
            LibrarySection.History => db.History(q).Select(h => new LibraryRow(h.Id, h.Title.Length > 0 ? h.Title : h.Url,
                $"{h.LastVisit.ToLocalTime().ToString("g", culture)} · {UrlDisplay.Host(h.Url)}", h.Url, UrlDisplay.Monogram(h.Url), section)).ToList(),
            LibrarySection.Logins => db.Logins(q).Select(l => new LibraryRow(l.Id, UrlDisplay.Host(l.Origin),
                (l.Username.Length > 0 ? l.Username : "(sem usuário)") + (l.Note is { } n ? " · " + n : ""), l.Origin, UrlDisplay.Monogram(l.Origin), section)).ToList(),
            _ => db.Bookmarks(q).Select(b => new LibraryRow(b.Id, b.Title,
                (b.Folder.Length > 0 ? b.Folder + " · " : "") + UrlDisplay.Host(b.Url), b.Url, UrlDisplay.Monogram(b.Url), section)).ToList(),
        });
        if (gen != _generation) return;
        List.ItemsSource = rows;
        Empty.Visibility = rows.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        Empty.Text = q.Length > 0 ? "Nada encontrado." : section switch
        {
            LibrarySection.History => "Histórico vazio.",
            LibrarySection.Logins => "Nenhuma senha salva. Importe o CSV do Chrome em Configurações.",
            _ => "Nenhum favorito. Use a estrela na barra de endereço ou importe do Chrome.",
        };
        ClearButton.Content = section switch { LibrarySection.History => "Apagar histórico", LibrarySection.Logins => "Apagar senhas", _ => "Apagar favoritos" };
    }

    private void Section_Checked(object sender, RoutedEventArgs e)
    {
        _section = sender == TabHistory ? LibrarySection.History : sender == TabLogins ? LibrarySection.Logins : LibrarySection.Bookmarks;
        _ = ReloadAsync();
    }

    private void Query_TextChanged(object sender, TextChangedEventArgs e)
    {
        QueryHint.Visibility = Query.Text.Length == 0 ? Visibility.Visible : Visibility.Collapsed;
        _debounce.Stop();
        _debounce.Start();
    }

    private void Back_Click(object sender, RoutedEventArgs e) => _host?.ShowOverlay(Overlay.None);

    private void Row_Click(object sender, MouseButtonEventArgs e)
    {
        if (e.OriginalSource is DependencyObject d && IsInsideButton(d)) return;
        if ((sender as FrameworkElement)?.Tag is LibraryRow { Url: { } url }) _host?.OpenUrl(url, newTab: Keyboard.Modifiers.HasFlag(ModifierKeys.Control));
    }

    private void Row_MouseUp(object sender, MouseButtonEventArgs e)
    {
        if (e.ChangedButton == MouseButton.Middle && (sender as FrameworkElement)?.Tag is LibraryRow { Url: { } url }) _host?.OpenUrl(url, newTab: true);
    }

    private void Copy_Click(object sender, RoutedEventArgs e)
    {
        if (_host is null || (sender as FrameworkElement)?.Tag is not LibraryRow row) return;
        if (row.Section == LibrarySection.Logins)
        {
            try
            {
                Clipboard.SetText(_host.Services.Database.RevealPassword(row.Id));
                _host.ShowToast("Senha copiada. A área de transferência é limpa em 30 s.");
                // Limpa só se ainda for a senha (o usuário pode ter copiado outra coisa).
                var copied = Clipboard.GetText();
                var timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(30) };
                timer.Tick += (_, _) =>
                {
                    timer.Stop();
                    try { if (Clipboard.GetText() == copied) Clipboard.Clear(); } catch (System.Runtime.InteropServices.COMException) { }
                };
                timer.Start();
            }
            catch (System.Security.Cryptography.CryptographicException)
            {
                _host.ShowToast("Esta senha foi salva por outro usuário do Windows e não pode ser lida.");
            }
        }
        else if (row.Url is { } url)
        {
            Clipboard.SetText(url);
            _host.ShowToast("Endereço copiado");
        }
    }

    private void Delete_Click(object sender, RoutedEventArgs e)
    {
        if (_host is null || (sender as FrameworkElement)?.Tag is not LibraryRow row) return;
        var db = _host.Services.Database;
        switch (row.Section)
        {
            case LibrarySection.History: db.DeleteHistory(row.Id); break;
            case LibrarySection.Logins: db.DeleteLogin(row.Id); break;
            default: db.DeleteBookmark(row.Id); break;
        }
        if (row.Section == LibrarySection.Bookmarks) _host.RefreshBookmarksBar();
        _ = ReloadAsync();
    }

    private void Clear_Click(object sender, RoutedEventArgs e)
    {
        if (_host is null) return;
        var label = _section switch { LibrarySection.History => "o histórico", LibrarySection.Logins => "todas as senhas", _ => "todos os favoritos" };
        if (MessageBox.Show(Window.GetWindow(this), $"Apagar {label}? Não dá para desfazer.", "Search Master", MessageBoxButton.YesNo, MessageBoxImage.Warning) != MessageBoxResult.Yes)
            return;
        var db = _host.Services.Database;
        switch (_section)
        {
            case LibrarySection.History: db.ClearHistory(); break;
            case LibrarySection.Logins: db.ClearLogins(); break;
            default: db.ClearBookmarks(); break;
        }
        _host.RefreshBookmarksBar();
        _ = ReloadAsync();
    }

    private static bool IsInsideButton(DependencyObject d)
    {
        while (d is not null)
        {
            if (d is Button) return true;
            d = System.Windows.Media.VisualTreeHelper.GetParent(d);
        }
        return false;
    }
}
