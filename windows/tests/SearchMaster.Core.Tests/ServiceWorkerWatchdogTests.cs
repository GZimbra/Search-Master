using SearchMaster.Core.Browsing;

namespace SearchMaster.Core.Tests;

public class ServiceWorkerWatchdogTests
{
    private static readonly DateTimeOffset T0 = new(2026, 12, 16, 12, 0, 0, TimeSpan.Zero);

    private static string Ev(string id, string running, string status) =>
        $$"""{"versions":[{"versionId":"{{id}}","registrationId":"1","scriptURL":"https://mail.google.com/mail/sw.js","runningStatus":"{{running}}","status":"{{status}}"}]}""";

    [Fact]
    public void Activated_worker_stuck_starting_is_stopped_after_threshold()
    {
        var dog = new ServiceWorkerWatchdog();
        dog.OnVersionsUpdated(Ev("7", "starting", "activated"), T0);
        Assert.Equal(1, dog.StartingCount);
        Assert.Empty(dog.TakeStuck(T0.AddSeconds(3)));
        Assert.Equal(["7"], dog.TakeStuck(T0.AddSeconds(4)));
        // Não repete antes de outro intervalo.
        Assert.Empty(dog.TakeStuck(T0.AddSeconds(5)));
    }

    [Fact]
    public void Healthy_worker_is_left_alone()
    {
        var dog = new ServiceWorkerWatchdog();
        dog.OnVersionsUpdated(Ev("7", "starting", "activated"), T0);
        dog.OnVersionsUpdated(Ev("7", "running", "activated"), T0.AddMilliseconds(300));
        Assert.Equal(0, dog.StartingCount);
        Assert.Empty(dog.TakeStuck(T0.AddSeconds(10)));
    }

    [Fact]
    public void Installing_worker_is_not_touched()
    {
        var dog = new ServiceWorkerWatchdog();
        dog.OnVersionsUpdated(Ev("8", "starting", "installing"), T0);
        Assert.Empty(dog.TakeStuck(T0.AddSeconds(10)));
    }

    [Fact]
    public void Gives_up_after_max_attempts()
    {
        var dog = new ServiceWorkerWatchdog();
        var t = T0;
        var stops = 0;
        for (var i = 0; i < 10; i++)
        {
            dog.OnVersionsUpdated(Ev("9", "starting", "activated"), t);
            t = t.AddSeconds(5);
            stops += dog.TakeStuck(t).Count;
        }
        Assert.Equal(ServiceWorkerWatchdog.MaxAttempts, stops);
    }

    [Theory]
    [InlineData("")]
    [InlineData("not json")]
    [InlineData("[]")]
    [InlineData("""{"versions":{}}""")]
    [InlineData("""{"versions":[1,{"runningStatus":"starting"}]}""")]
    public void Garbage_is_ignored(string json)
    {
        var dog = new ServiceWorkerWatchdog();
        dog.OnVersionsUpdated(json, T0);
        Assert.Equal(0, dog.StartingCount);
    }
}
