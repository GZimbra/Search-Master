using System.Collections.Specialized;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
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

    /// <summary>Entrada suave: cards crescem de 92% com fade, em cascata.</summary>
    public void OnShown()
    {
        UpdateCount();
        if (ThemeManager.Settings.Transition == Core.Theming.TransitionStyle.None) return;
        var k = ThemeManager.Settings.DurationScale;
        Dispatcher.BeginInvoke(System.Windows.Threading.DispatcherPriority.Loaded, () =>
        {
            for (var i = 0; i < Cards.Items.Count; i++)
            {
                if (Cards.ItemContainerGenerator.ContainerFromIndex(i) is not ContentPresenter cp || VisualTreeHelper.GetChildrenCount(cp) == 0) continue;
                if (VisualTreeHelper.GetChild(cp, 0) is not Border card) continue;
                // A ScaleTransform declarada no DataTemplate é compartilhada e congelada: animar ela lançava
                // "object is sealed or frozen". Cada card ganha a sua.
                if (card.RenderTransform is not ScaleTransform { IsFrozen: false } scale)
                {
                    scale = new ScaleTransform();
                    card.RenderTransform = scale;
                }
                var delay = TimeSpan.FromMilliseconds(Math.Min(i, 12) * 25 * k);
                var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
                scale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(0.92, 1, TimeSpan.FromMilliseconds(220 * k)) { BeginTime = delay, EasingFunction = ease });
                scale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(0.92, 1, TimeSpan.FromMilliseconds(220 * k)) { BeginTime = delay, EasingFunction = ease });
                card.BeginAnimation(OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(220 * k)) { BeginTime = delay });
            }
        });
    }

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

    private void NewTab_Click(object sender, RoutedEventArgs e)
    {
        _host?.ShowOverlay(Overlay.None);
        _host?.NewTab();
    }

    private void NewPrivate_Click(object sender, RoutedEventArgs e)
    {
        _host?.ShowOverlay(Overlay.None);
        _host?.NewTab(isPrivate: true);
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
