using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;

namespace SearchMaster.App.Views;

/// <summary>Caixa de texto modal no visual do tema (vidro, cantos arredondados). Usada para nome de pasta.</summary>
internal static class TextPrompt
{
    /// <summary>Retorna o texto confirmado ou null se cancelou. <paramref name="validate"/> devolve a mensagem de erro ou null.</summary>
    public static string? Show(Window owner, string title, string placeholder, string initial, Func<string, string?> validate)
    {
        var box = new TextBox { Text = initial, MinWidth = 320, MaxLength = 80 };
        box.SetResourceReference(FrameworkElement.StyleProperty, "FieldBox");
        box.ToolTip = placeholder;

        var error = new TextBlock { Margin = new Thickness(6, 8, 0, 0), Visibility = Visibility.Collapsed, FontSize = 12.5 };
        error.SetResourceReference(TextBlock.ForegroundProperty, "Warning");

        var heading = new TextBlock { Text = title, Margin = new Thickness(2, 0, 0, 14) };
        heading.SetResourceReference(FrameworkElement.StyleProperty, "SectionTitle");
        heading.FontSize = 15;

        var ok = new Button { Content = "Salvar", IsDefault = true, Margin = new Thickness(8, 0, 0, 0) };
        ok.SetResourceReference(FrameworkElement.StyleProperty, "PrimaryButton");
        var cancel = new Button { Content = "Cancelar", IsCancel = true };
        cancel.SetResourceReference(FrameworkElement.StyleProperty, "GlassButton");

        var buttons = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 18, 0, 0) };
        buttons.Children.Add(cancel);
        buttons.Children.Add(ok);

        var panel = new StackPanel();
        panel.Children.Add(heading);
        panel.Children.Add(box);
        panel.Children.Add(error);
        panel.Children.Add(buttons);

        var card = new Border { Child = panel, CornerRadius = new CornerRadius(20), Padding = new Thickness(22), BorderThickness = new Thickness(1) };
        card.SetResourceReference(Border.BackgroundProperty, "PanelHigh");
        card.SetResourceReference(Border.BorderBrushProperty, "GlassStroke");

        var win = new Window
        {
            Owner = owner,
            Title = title,
            Content = card,
            WindowStyle = WindowStyle.None,
            AllowsTransparency = true,
            Background = Brushes.Transparent,
            ResizeMode = ResizeMode.NoResize,
            SizeToContent = SizeToContent.WidthAndHeight,
            WindowStartupLocation = WindowStartupLocation.CenterOwner,
            ShowInTaskbar = false,
        };
        win.SetResourceReference(Control.FontFamilyProperty, "UiFont");
        card.MouseLeftButtonDown += (_, e) => { if (e.OriginalSource is Border) win.DragMove(); };

        string? result = null;
        void Validate()
        {
            var msg = validate(box.Text);
            error.Text = msg ?? "";
            error.Visibility = msg is null || box.Text.Length == 0 ? Visibility.Collapsed : Visibility.Visible;
            ok.IsEnabled = msg is null;
        }
        box.TextChanged += (_, _) => Validate();
        ok.Click += (_, _) =>
        {
            if (validate(box.Text) is not null) return;
            result = box.Text;
            win.DialogResult = true;
        };
        win.Loaded += (_, _) =>
        {
            Validate();
            box.Focus();
            box.SelectAll();
            Keyboard.Focus(box);
        };
        win.ShowDialog();
        return result;
    }
}
