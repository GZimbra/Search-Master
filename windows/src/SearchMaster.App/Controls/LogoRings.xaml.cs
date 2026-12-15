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
        Loaded += (_, _) =>
        {
            if (!SystemParameters.ClientAreaAnimation) return;
            Spin(ArcOuter, 24, clockwise: true);
            Spin(ArcMid, 16, clockwise: false);
            Spin(ArcInner, 10, clockwise: true);
        };
    }

    private static void Spin(Path path, double seconds, bool clockwise)
    {
        var rotate = (RotateTransform)path.RenderTransform;
        rotate.BeginAnimation(RotateTransform.AngleProperty,
            new DoubleAnimation(0, clockwise ? 360 : -360, TimeSpan.FromSeconds(seconds)) { RepeatBehavior = RepeatBehavior.Forever });
    }
}
