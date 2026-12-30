using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using SearchMaster.App.Services;
using SearchMaster.Core.Theming;

namespace SearchMaster.App.Controls;

/// <summary>Grade em que os cards deslizam para o novo lugar quando uma aba abre ou fecha.</summary>
public sealed class ReflowWrapPanel : WrapPanel
{
    private readonly Reflow _reflow = new(fadeNew: false);

    /// <summary>Mudanças feitas com a grade escondida não animam quando ela reaparece.</summary>
    public ReflowWrapPanel() => IsVisibleChanged += (_, _) => _reflow.Forget();

    protected override Size ArrangeOverride(Size finalSize) => _reflow.Arrange(this, finalSize, base.ArrangeOverride);
}

/// <summary>Faixa de abas: as vizinhas deslizam e a aba nova aparece crescendo.</summary>
public sealed class ReflowStackPanel : StackPanel
{
    private readonly Reflow _reflow = new(fadeNew: true);

    protected override Size ArrangeOverride(Size arrangeSize) => _reflow.Arrange(this, arrangeSize, base.ArrangeOverride);
}

/// <summary>Depois de cada arranjo, anima quem mudou de lugar a partir de onde estava na tela.</summary>
internal sealed class Reflow(bool fadeNew)
{
    private Dictionary<UIElement, Point> _places = [];

    public void Forget() => _places = [];

    public Size Arrange(Panel panel, Size finalSize, Func<Size, Size> arrange)
    {
        var size = arrange(finalSize);
        var places = new Dictionary<UIElement, Point>(panel.Children.Count);
        foreach (UIElement child in panel.Children)
        {
            var offset = VisualTreeHelper.GetOffset(child);
            places[child] = new Point(offset.X, offset.Y);
        }
        // Só abrir, fechar ou mover aba anima; redimensionar a janela segue o cursor sem atraso.
        var changed = _places.Count > 0 && (places.Count != _places.Count || places.Keys.Any(c => !_places.ContainsKey(c)));
        if (changed && ThemeManager.Settings.Transition != TransitionStyle.None)
        {
            foreach (var (child, to) in places)
            {
                if (_places.TryGetValue(child, out var before)) Slide(child, before - to);
                else if (fadeNew) Appear(child);
            }
        }
        _places = places;
        return size;
    }

    private static DoubleAnimation Tween(double from, double to) => new(from, to, TimeSpan.FromMilliseconds(260 * ThemeManager.Settings.DurationScale))
    {
        EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut },
    };

    private static void Slide(UIElement child, Vector delta)
    {
        if (delta.Length < 0.5) return;
        // Ainda deslizando da mudança anterior: soma o que faltava, sem salto.
        if (child.RenderTransform is TranslateTransform { IsFrozen: false } move) delta += new Vector(move.X, move.Y);
        else child.RenderTransform = move = new TranslateTransform();
        move.BeginAnimation(TranslateTransform.XProperty, Tween(delta.X, 0));
        move.BeginAnimation(TranslateTransform.YProperty, Tween(delta.Y, 0));
    }

    private static void Appear(UIElement child)
    {
        var move = new TranslateTransform();
        child.RenderTransform = move;
        move.BeginAnimation(TranslateTransform.XProperty, Tween(-24, 0));
        child.BeginAnimation(UIElement.OpacityProperty, Tween(0, 1));
    }
}
