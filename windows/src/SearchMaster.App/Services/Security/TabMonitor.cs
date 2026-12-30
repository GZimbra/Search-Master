using System.Runtime.InteropServices;
using System.Text.Json;
using System.Threading.Channels;
using System.Windows.Threading;
using Microsoft.Web.WebView2.Core;
using SearchMaster.Core.Data;
using SearchMaster.Core.Security;

namespace SearchMaster.App.Services.Security;

/// <summary>
/// Observa uma aba pelo DevTools Protocol. Os eventos chegam na thread de UI e são interpretados fora dela:
/// uma página pesada gera centenas por segundo.
/// </summary>
public sealed class TabMonitor
{
    private static readonly string[] Events =
    [
        "Network.requestWillBeSent", "Network.requestWillBeSentExtraInfo", "Network.responseReceived", "Network.responseReceivedExtraInfo",
        "Network.loadingFinished", "Network.loadingFailed", "Network.webSocketCreated", "Network.webSocketFrameSent",
        "Network.webSocketFrameReceived", "Network.webSocketClosed",
    ];

    // Iframes de outros sites e workers rodam em outro processo e só aparecem anexando a eles. Service workers
    // ficam de fora: o WebView2 já trava alguns ao iniciar (ver WatchServiceWorkersAsync).
    private const string AutoAttach = """{"autoAttach":true,"waitForDebuggerOnStart":false,"flatten":true,"filter":[{"type":"service_worker","exclude":true},{"type":"shared_worker","exclude":true},{}]}""";

    private static readonly Lazy<string> Probe = new(() => PanelAssets.Text("shared/probe.js"));

    private const string GpcScript = "try{Object.defineProperty(Navigator.prototype,'globalPrivacyControl',{get(){return true},configurable:true,enumerable:true})}catch(_){}\n";

    private readonly CoreWebView2 _core;
    private readonly Dispatcher _dispatcher = Dispatcher.CurrentDispatcher;
    private readonly Channel<(string Name, string Json, string Session)> _queue =
        Channel.CreateUnbounded<(string, string, string)>(new UnboundedChannelOptions { SingleReader = true, SingleWriter = true });
    private readonly HashSet<string> _sessions = [];
    private bool _captureResponses;

    public TrafficLog Log { get; } = new();

    /// <summary>Uma regra de extensão (o escudo, na maioria das vezes) recusou o pedido. Na thread de UI.</summary>
    public event Action? BlockedByEngine;

    public TabMonitor(CoreWebView2 core, AppSettings settings, bool captureResponses)
    {
        _core = core;
        _captureResponses = captureResponses;
        _ = Task.Run(ReadAsync);
        var events = BenchFlags.Monitor switch { "off" => [], "light" => ["Network.loadingFailed"], _ => Events };
        foreach (var name in events)
            core.GetDevToolsProtocolEventReceiver(name).DevToolsProtocolEventReceived += (_, e) => _queue.Writer.TryWrite((name, e.ParameterObjectAsJson, e.SessionId ?? ""));
        core.GetDevToolsProtocolEventReceiver("Network.loadingFailed").DevToolsProtocolEventReceived += (_, e) =>
        {
            if (e.ParameterObjectAsJson.Contains("ERR_BLOCKED_BY_CLIENT", StringComparison.Ordinal)) BlockedByEngine?.Invoke();
        };
        core.GetDevToolsProtocolEventReceiver("Target.attachedToTarget").DevToolsProtocolEventReceived += (_, e) => OnAttached(e.ParameterObjectAsJson);
        core.GetDevToolsProtocolEventReceiver("Target.detachedFromTarget").DevToolsProtocolEventReceived += (_, e) =>
        {
            using var doc = JsonDocument.Parse(e.ParameterObjectAsJson);
            if (doc.RootElement.TryGetProperty("sessionId", out var id)) _sessions.Remove(id.GetString() ?? "");
        };
        core.WebMessageReceived += (_, e) => OnMessage(e);
        core.FrameCreated += (_, e) => Watch(e.Frame);
        // Sem esperar: as chamadas entram na fila do navegador antes da primeira navegação.
        if (events.Length > 0) _ = Send("Network.enable", EnableArgs);
        if (events.Length > 0) _ = Send("Target.setAutoAttach", AutoAttach);
        _ = FindMainFrameAsync();
        _ = AddScriptAsync((settings.GlobalPrivacyControl ? GpcScript : "") + Probe.Value);
    }

    private string EnableArgs => _captureResponses
        ? """{"maxTotalBufferSize":20000000,"maxResourceBufferSize":1000000,"maxPostDataSize":65536}"""
        : """{"maxTotalBufferSize":1000000,"maxResourceBufferSize":100000,"maxPostDataSize":65536}""";

    public void SetCaptureResponses(bool on)
    {
        if (on == _captureResponses) return;
        _captureResponses = on;
        if (!on) Log.DropResponses();
        _ = Send("Network.enable", EnableArgs);
        foreach (var session in _sessions) _ = Send("Network.enable", EnableArgs, session);
    }

    public void Stop() => _queue.Writer.TryComplete();

    /// <summary>Lê a página num mundo isolado: scripts do site não veem nem alteram a leitura.</summary>
    public async Task<string?> EvaluateAsync(string action)
    {
        using var tree = JsonDocument.Parse(await _core.CallDevToolsProtocolMethodAsync("Page.getFrameTree", "{}"));
        var frame = tree.RootElement.GetProperty("frameTree").GetProperty("frame").GetProperty("id").GetString();
        using var world = JsonDocument.Parse(await _core.CallDevToolsProtocolMethodAsync("Page.createIsolatedWorld", JsonSerializer.Serialize(new { frameId = frame, worldName = "agora-painel" })));
        var args = new
        {
            expression = PanelAssets.Text("page.js").Replace("ACTION", action, StringComparison.Ordinal),
            contextId = world.RootElement.GetProperty("executionContextId").GetInt32(),
            awaitPromise = true,
            returnByValue = true,
        };
        using var result = JsonDocument.Parse(await _core.CallDevToolsProtocolMethodAsync("Runtime.evaluate", JsonSerializer.Serialize(args)));
        return result.RootElement.GetProperty("result").TryGetProperty("value", out var value) ? value.GetRawText() : null;
    }

    private async Task ReadAsync()
    {
        await foreach (var (name, json, session) in _queue.Reader.ReadAllAsync().ConfigureAwait(false))
        {
            try
            {
                if (Log.OnEvent(name, json, session) is { } finished && _captureResponses)
                    _ = _dispatcher.InvokeAsync(() => ReadBodyAsync(session, finished));
            }
            catch (Exception e) when (e is JsonException or KeyNotFoundException or InvalidOperationException)
            {
                AppServices.Log($"Evento {name} fora do formato: {e.Message}");
            }
        }
    }

    private async Task ReadBodyAsync(string session, string requestId)
    {
        if (await Send("Network.getResponseBody", JsonSerializer.Serialize(new { requestId }), session) is not { } json) return;
        using var doc = JsonDocument.Parse(json);
        if (doc.RootElement.TryGetProperty("base64Encoded", out var b) && b.GetBoolean()) return;
        Log.SetResponse(session, requestId, doc.RootElement.GetProperty("body").GetString() ?? "");
    }

    private void OnAttached(string json)
    {
        using var doc = JsonDocument.Parse(json);
        if (!doc.RootElement.TryGetProperty("sessionId", out var id) || id.GetString() is not { Length: > 0 } session) return;
        _sessions.Add(session);
        _ = Send("Network.enable", EnableArgs, session);
        _ = Send("Target.setAutoAttach", AutoAttach, session);
    }

    private async Task FindMainFrameAsync()
    {
        if (await Send("Page.getFrameTree", "{}") is not { } json) return;
        using var doc = JsonDocument.Parse(json);
        Log.SetMainFrame(doc.RootElement.GetProperty("frameTree").GetProperty("frame").GetProperty("id").GetString() ?? "");
    }

    private async Task AddScriptAsync(string script)
    {
        try
        {
            await _core.AddScriptToExecuteOnDocumentCreatedAsync(script);
        }
        catch (Exception e) when (IsGone(e))
        {
        }
    }

    private void Watch(CoreWebView2Frame frame)
    {
        frame.WebMessageReceived += (_, e) => OnMessage(e);
        frame.FrameCreated += (_, e) => Watch(e.Frame);
    }

    /// <summary>Qualquer página pode mandar mensagem: só aceita a contagem do probe, com limites.</summary>
    private void OnMessage(CoreWebView2WebMessageReceivedEventArgs e)
    {
        var json = e.WebMessageAsJson;
        if (json.Length > 50_000) return;
        using var doc = JsonDocument.Parse(json);
        var root = doc.RootElement;
        if (root.ValueKind != JsonValueKind.Object || !root.TryGetProperty("sm", out var kind) || kind.ValueKind != JsonValueKind.String || kind.GetString() != "probe") return;
        if (!root.TryGetProperty("list", out var list) || list.ValueKind != JsonValueKind.Array) return;
        foreach (var item in list.EnumerateArray().Take(40))
        {
            if (item.ValueKind != JsonValueKind.Object || !item.TryGetProperty("api", out var api) || api.ValueKind != JsonValueKind.String) continue;
            var count = item.TryGetProperty("count", out var c) && c.ValueKind == JsonValueKind.Number && c.TryGetInt64(out var n) ? n : 1;
            var by = item.TryGetProperty("by", out var b) && b.ValueKind == JsonValueKind.String ? b.GetString()! : "";
            Log.CountApi(api.GetString()!, count, by);
        }
    }

    private async Task<string?> Send(string method, string args, string session = "")
    {
        try
        {
            return session.Length == 0
                ? await _core.CallDevToolsProtocolMethodAsync(method, args)
                : await _core.CallDevToolsProtocolMethodForSessionAsync(session, method, args);
        }
        catch (Exception e) when (IsGone(e))
        {
            return null; // aba fechada, alvo encerrado ou método ausente neste runtime
        }
    }

    internal static bool IsGone(Exception e) => e is COMException or InvalidOperationException or ArgumentException or NotImplementedException;
}
