namespace SearchMaster.Core.Motion;

/// <summary>
/// Mola sem quique (amortecimento crítico), passo exato: o resultado não depende da taxa de quadros.
/// Trocar o alvo no meio mantém posição e velocidade, então uma animação continua na outra.
/// </summary>
public struct Spring(double value)
{
    private const double RestDistance = 0.001;
    private const double RestVelocity = 0.02;

    public double Value { get; private set; } = value;
    public double Velocity { get; private set; }
    public double Target { get; set; } = value;

    public readonly bool AtRest => Value == Target && Velocity == 0;

    /// <summary>Avança <paramref name="seconds"/>. <paramref name="stiffness"/> em rad/s: 20 chega em ~0,35 s.</summary>
    public void Step(double seconds, double stiffness)
    {
        var decay = Math.Exp(-stiffness * seconds);
        var distance = Value - Target;
        var push = (Velocity + stiffness * distance) * seconds;
        Value = Target + (distance + push) * decay;
        Velocity = (Velocity - stiffness * push) * decay;
        if (Math.Abs(Value - Target) < RestDistance && Math.Abs(Velocity) < RestVelocity) Snap(Target);
    }

    public void Snap(double value)
    {
        Value = Target = value;
        Velocity = 0;
    }
}
