using System.Windows;
using System.Windows.Media;
using SearchMaster.App.Services;
using SearchMaster.Core.Motion;

namespace SearchMaster.App.Controls;

/// <summary>
/// Página "voando" entre a tela cheia e o card na grade de abas. <see cref="Reveal"/> (0 = página,
/// 1 = grade) é o único progresso: a grade inteira segue <see cref="Moved"/>, então inverter no meio
/// não corta. A foto é WPF; o WebView2 (janela nativa) fica escondido durante o voo.
/// </summary>
public sealed class TabFlightLayer : FrameworkElement
{
    private const double Stiffness = 20;
    private const double CornerRadius = 14;

    /// <summary>Máquina lenta perde quadros, mas a transição dura o mesmo; só uma travada longa é cortada.</summary>
    private const double MaxFrameSeconds = 0.1;

    /// <summary>Os primeiros quadros carregam o layout da grade: contam como normais, para não começar com um salto.</summary>
    private const int WarmupFrames = 2;
    private const double WarmupFrameSeconds = 1 / 60.0;

    private Spring _spring = new(0);
    private TimeSpan _last;
    private bool _running;

    /// <summary>Quadros desenhados no voo atual ou no último.</summary>
    public int Frames { get; private set; }
    private Action? _done;
    private Brush? _brush;
    private Rect _card;

    public TabFlightLayer() => IsHitTestVisible = false;

    public double Reveal => _spring.Value;

    /// <summary>Aba em voo; null com a grade ou a página parada.</summary>
    public BrowserTab? Tab { get; private set; }

    public bool IsFlying => _running || Frozen;

    /// <summary>Congela o progresso (self-test: foto do meio da transição).</summary>
    public bool Frozen { get; private set; }

    public event Action<double>? Moved;

    /// <summary>Define o que voa. Sem foto, um painel liso que se dissolve sobre a página.</summary>
    public void Carry(BrowserTab tab, ImageSource? image, Rect card)
    {
        Tab = tab;
        _card = card;
        _brush = image is null ? null : new ImageBrush(image) { Stretch = Stretch.UniformToFill, AlignmentX = AlignmentX.Center, AlignmentY = AlignmentY.Top };
        InvalidateVisual();
    }

    public void Release()
    {
        Tab = null;
        _brush = null;
        InvalidateVisual();
    }

    public void Snap(double reveal)
    {
        Stop();
        _spring.Snap(reveal);
        Moved?.Invoke(reveal);
        InvalidateVisual();
    }

    /// <summary>Vai até <paramref name="target"/> a partir da posição e da velocidade atuais.</summary>
    public void FlyTo(double target, Action done)
    {
        _spring.Target = target;
        _done = done;
        Frozen = false;
        if (_running) return;
        _running = true;
        _last = TimeSpan.Zero;
        Frames = 0;
        CompositionTarget.Rendering += OnFrame;
    }

    /// <summary>Termina já o voo em curso.</summary>
    public void Finish()
    {
        if (!IsFlying) return;
        var done = _done;
        Snap(_spring.Target);
        done?.Invoke();
    }

    public void Freeze(double reveal)
    {
        var done = _done;
        var target = _spring.Target;
        Snap(reveal);
        _spring.Target = target;
        _done = done;
        Frozen = true;
    }

    public void Resume()
    {
        if (Frozen && _done is { } done) FlyTo(_spring.Target, done);
    }

    private void Stop()
    {
        if (_running) CompositionTarget.Rendering -= OnFrame;
        _running = false;
        Frozen = false;
        _done = null;
    }

    private void OnFrame(object? sender, EventArgs e)
    {
        // O WPF pode disparar mais de uma vez para o mesmo quadro.
        var now = ((RenderingEventArgs)e).RenderingTime;
        if (now == _last) return;
        var seconds = _last == TimeSpan.Zero ? 0 : Math.Min((now - _last).TotalSeconds, Frames <= WarmupFrames ? WarmupFrameSeconds : MaxFrameSeconds);
        _last = now;
        Frames++;
        _spring.Step(seconds, Stiffness / ThemeManager.Settings.DurationScale);
        Moved?.Invoke(_spring.Value);
        InvalidateVisual();
        if (seconds == 0 || !_spring.AtRest) return;
        var done = _done;
        Stop();
        done?.Invoke();
    }

    protected override void OnRender(DrawingContext drawingContext)
    {
        if (Tab is null || ActualWidth <= 0 || ActualHeight <= 0) return;
        var p = _spring.Value;
        var rect = new Rect(
            _card.X * p, _card.Y * p,
            Math.Max(1, ActualWidth + (_card.Width - ActualWidth) * p),
            Math.Max(1, ActualHeight + (_card.Height - ActualHeight) * p));
        var radius = CornerRadius * p;
        if (_brush is not null)
        {
            drawingContext.DrawRoundedRectangle(_brush, null, rect, radius, radius);
            return;
        }
        drawingContext.PushOpacity(Math.Clamp(p / 0.6, 0, 1));
        drawingContext.DrawRoundedRectangle((Brush)FindResource("PanelHigh"), null, rect, radius, radius);
        drawingContext.Pop();
    }
}
