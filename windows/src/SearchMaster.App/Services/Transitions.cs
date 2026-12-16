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
        el.BeginAnimation(UIElement.OpacityProperty, null);
        el.Opacity = 1;
        if (t.Transition == TransitionStyle.None)
        {
            el.RenderTransform = Transform.Identity;
            return;
        }
        var d = TimeSpan.FromMilliseconds(220 * t.DurationScale);
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
        el.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, 1, d) { EasingFunction = ease });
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
}
