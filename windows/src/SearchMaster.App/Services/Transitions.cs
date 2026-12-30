using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Animation;
using SearchMaster.Core.Theming;

namespace SearchMaster.App.Services;

/// <summary>Entrada de telas (abas, biblioteca, configurações, página inicial) no estilo do tema.</summary>
public static class Transitions
{
    public static void Enter(FrameworkElement el)
    {
        var t = ThemeManager.Settings;
        // Voltou no meio da saída: continua da opacidade atual em vez de piscar do zero.
        var from = el.Visibility == Visibility.Visible && !el.IsHitTestVisible ? el.Opacity : 0;
        Reset(el);
        if (t.Transition == TransitionStyle.None)
        {
            el.RenderTransform = Transform.Identity;
            return;
        }
        var d = TimeSpan.FromMilliseconds(220 * t.DurationScale);
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
        el.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(from, 1, d) { EasingFunction = ease });
        switch (t.Transition)
        {
            case TransitionStyle.Slide:
                var move = new TranslateTransform();
                el.RenderTransform = move;
                move.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(28, 0, d) { EasingFunction = ease });
                break;
            case TransitionStyle.Zoom:
                var scale = new ScaleTransform();
                el.RenderTransformOrigin = new Point(0.5, 0.5);
                el.RenderTransform = scale;
                var z = new DoubleAnimation(0.95, 1, d) { EasingFunction = ease };
                scale.BeginAnimation(ScaleTransform.ScaleXProperty, z);
                scale.BeginAnimation(ScaleTransform.ScaleYProperty, z);
                break;
            default:
                el.RenderTransform = Transform.Identity;
                break;
        }
    }

    /// <summary>Visível e parado, sem animação pendente.</summary>
    public static void Reset(FrameworkElement el)
    {
        el.BeginAnimation(UIElement.OpacityProperty, null);
        el.Opacity = 1;
        el.RenderTransform = Transform.Identity;
        el.IsHitTestVisible = true;
        el.Visibility = Visibility.Visible;
    }

    /// <summary>Some por cima da tela que entra; já não recebe cliques.</summary>
    public static void Leave(FrameworkElement el)
    {
        var t = ThemeManager.Settings;
        if (t.Transition == TransitionStyle.None || el.Visibility != Visibility.Visible)
        {
            el.Visibility = Visibility.Collapsed;
            return;
        }
        el.IsHitTestVisible = false;
        var fade = new DoubleAnimation(0, TimeSpan.FromMilliseconds(180 * t.DurationScale)) { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut } };
        // Enter no meio da saída religa os cliques: nesse caso a tela fica.
        fade.Completed += (_, _) =>
        {
            if (!el.IsHitTestVisible) el.Visibility = Visibility.Collapsed;
        };
        el.BeginAnimation(UIElement.OpacityProperty, fade);
    }
}
