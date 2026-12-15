using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;

namespace SearchMaster.App.Controls;

public partial class LogoRings : UserControl
{
    public LogoRings()
    {
        InitializeComponent();
        IsVisibleChanged += (_, _) => UpdateAnimation();
    }

    private bool _running;

    /// <summary>Gira só enquanto a página inicial está visível.</summary>
    private void UpdateAnimation()
    {
        var run = IsVisible && SystemParameters.ClientAreaAnimation;
        if (run == _running) return;
        _running = run;
        Spin(ArcOuter, 24, clockwise: true, run);
        Spin(ArcMid, 16, clockwise: false, run);
        Spin(ArcInner, 10, clockwise: true, run);
    }

    private static void Spin(Path path, double seconds, bool clockwise, bool run)
    {
        var rotate = (RotateTransform)path.RenderTransform;
        if (!run)
        {
            // Para onde está (sem pulo ao voltar).
            var angle = rotate.Angle;
            rotate.BeginAnimation(RotateTransform.AngleProperty, null);
            rotate.Angle = angle;
            return;
        }
        var from = rotate.Angle % 360;
        rotate.BeginAnimation(RotateTransform.AngleProperty,
            new DoubleAnimation(from, from + (clockwise ? 360 : -360), TimeSpan.FromSeconds(seconds)) { RepeatBehavior = RepeatBehavior.Forever });
    }
}
