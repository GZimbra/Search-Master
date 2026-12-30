using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using SearchMaster.App.Services;

namespace SearchMaster.App.Views;

/// <summary>Grade de abas com miniatura (equivalente ao TabsScreen do Android).</summary>
public partial class TabsView : UserControl
{
    private MainWindow? _host;

    public TabsView() => InitializeComponent();

    public void Attach(MainWindow host)
    {
        _host = host;
        Cards.ItemsSource = host.Tabs;
        host.Tabs.CollectionChanged += (_, _) => UpdateCount();
        UpdateCount();
    }

    private void UpdateCount()
    {
        if (_host is null) return;
        var n = _host.Tabs.Count;
        CountText.Text = n == 1 ? "1  ATIVA" : $"{n}  ATIVAS";
        ClosePrivateButton.Visibility = _host.Tabs.Any(t => t.IsPrivate) ? Visibility.Visible : Visibility.Collapsed;
    }

    /// <summary>Prepara a grade para a transição: contagem certa e a aba atual dentro da área visível.</summary>
    public void OnShown(BrowserTab? selected)
    {
        UpdateCount();
        UpdateLayout();
        if (selected is null || Container(selected) is not { } item) return;
        item.BringIntoView();
        UpdateLayout();
    }

    /// <summary>
    /// Posiciona tudo no progresso <paramref name="reveal"/> (0 = página, 1 = grade), em onda a partir
    /// da aba atual. O card de <paramref name="airborne"/> fica no tamanho final, sem a miniatura: a
    /// página em voo pousa nele.
    /// </summary>
    public void ApplyReveal(double reveal, BrowserTab? airborne)
    {
        Backdrop.Opacity = Math.Clamp(reveal / 0.7, 0, 1);
        Header.Opacity = ActionBar.Opacity = Math.Clamp(reveal, 0, 1);
        HeaderMove.Y = (reveal - 1) * 40;
        ActionBarMove.Y = (1 - reveal) * 40;
        var center = _host?.SelectedTab is { } s ? Cards.Items.IndexOf(s) : 0;
        for (var i = 0; i < Cards.Items.Count; i++)
        {
            if (Cards.Items[i] is not BrowserTab tab || Part(tab, "Card") is not { } card) continue;
            var delay = Math.Min(Math.Abs(i - center), 6) * 0.05;
            var p = Math.Max(0, (reveal - delay) / (1 - delay));
            // A ScaleTransform declarada no DataTemplate é compartilhada e congelada: cada card ganha a sua.
            if (card.RenderTransform is not ScaleTransform { IsFrozen: false } scale) card.RenderTransform = scale = new ScaleTransform();
            scale.ScaleX = scale.ScaleY = tab == airborne ? 1 : 0.86 + 0.14 * p;
            card.Opacity = Math.Min(1, p);
            if (Part(tab, "Preview") is { } preview) preview.Opacity = tab == airborne ? 0 : 1;
        }
    }

    /// <summary>Área da miniatura da aba em coordenadas de <paramref name="root"/>; null se não está na tela.</summary>
    public Rect? PreviewRect(BrowserTab tab, Visual root) => Part(tab, "Preview") is { ActualWidth: > 0 } p ? RectOf(p, root) : null;

    private static Rect RectOf(FrameworkElement el, Visual root) => el.TransformToVisual(root).TransformBounds(new Rect(el.RenderSize));

    private ContentPresenter? Container(BrowserTab tab) => Cards.ItemContainerGenerator.ContainerFromItem(tab) as ContentPresenter;

    private FrameworkElement? Part(BrowserTab tab, string name) =>
        Container(tab) is { } cp && VisualTreeHelper.GetChildrenCount(cp) > 0 ? cp.ContentTemplate?.FindName(name, cp) as FrameworkElement : null;

    private void Back_Click(object sender, RoutedEventArgs e) => _host?.ShowOverlay(Overlay.None);

    private void Card_Click(object sender, MouseButtonEventArgs e)
    {
        if (_host is null || (sender as FrameworkElement)?.Tag is not BrowserTab tab) return;
        if (e.OriginalSource is DependencyObject d && IsInsideButton(d)) return;
        _host.SelectTab(tab);
        _host.ShowOverlay(Overlay.None);
    }

    private void Card_MouseUp(object sender, MouseButtonEventArgs e)
    {
        if (e.ChangedButton == MouseButton.Middle && (sender as FrameworkElement)?.Tag is BrowserTab tab) _host?.CloseTab(tab);
    }

    private void Close_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.Tag is BrowserTab tab) _host?.CloseTab(tab);
        UpdateCount();
    }

    private void NewTab_Click(object sender, RoutedEventArgs e) => OpenFrom((FrameworkElement)sender, isPrivate: false);

    private void NewPrivate_Click(object sender, RoutedEventArgs e) => OpenFrom((FrameworkElement)sender, isPrivate: true);

    /// <summary>A aba nova cresce a partir do botão.</summary>
    private void OpenFrom(FrameworkElement button, bool isPrivate)
    {
        if (_host is null) return;
        var origin = RectOf(button, _host.ContentArea);
        _host.NewTab(isPrivate: isPrivate);
        _host.ShowOverlay(Overlay.None, origin);
    }

    private void ClosePrivate_Click(object sender, RoutedEventArgs e)
    {
        _host?.CloseAllTabs(privateOnly: true);
        UpdateCount();
    }

    private static bool IsInsideButton(DependencyObject d)
    {
        while (d is not null)
        {
            if (d is Button) return true;
            d = VisualTreeHelper.GetParent(d);
        }
        return false;
    }
}
