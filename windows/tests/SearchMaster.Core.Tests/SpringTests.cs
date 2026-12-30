using SearchMaster.Core.Motion;

namespace SearchMaster.Core.Tests;

public class SpringTests
{
    private const double Frame = 1 / 60.0;

    [Fact]
    public void Reaches_target_without_overshoot()
    {
        var s = new Spring(0) { Target = 1 };
        for (var i = 0; i < 60; i++)
        {
            s.Step(Frame, 20);
            Assert.InRange(s.Value, 0, 1);
        }
        Assert.True(s.AtRest);
        Assert.Equal(1, s.Value);
    }

    [Fact]
    public void Same_path_at_any_frame_rate()
    {
        var slow = new Spring(0) { Target = 1 };
        var fast = new Spring(0) { Target = 1 };
        for (var i = 0; i < 6; i++) slow.Step(1 / 30.0, 20);
        for (var i = 0; i < 24; i++) fast.Step(1 / 120.0, 20);
        Assert.Equal(slow.Value, fast.Value, 9);
    }

    [Fact]
    public void Reversing_keeps_momentum()
    {
        var s = new Spring(0) { Target = 1 };
        for (var i = 0; i < 5; i++) s.Step(Frame, 20);
        var turn = s.Value;
        s.Target = 0;
        s.Step(Frame / 4, 20);
        Assert.True(s.Value > turn, "o embalo ainda avança antes de voltar");
        for (var i = 0; i < 60; i++) s.Step(Frame, 20);
        Assert.Equal(0, s.Value);
    }
}
