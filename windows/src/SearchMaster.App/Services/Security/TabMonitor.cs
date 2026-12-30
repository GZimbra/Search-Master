using System.Runtime.InteropServices;
using System.Text.Json;
using System.Threading.Channels;
using System.Windows.Threading;
using Microsoft.Web.WebView2.Core;
using SearchMaster.Core.Data;
using SearchMaster.Core.Security;

namespace SearchMaster.App.Services.Security;

/// <summary>
/// Observa uma aba pelo DevTools Protocol, só com o painel de segurança aberto: ligado, o Network.enable faz o
/// Chromium descrever cada pedido, o que quase dobra o tempo de uma página que já está em cache. Os eventos
/// chegam na thread de UI e são interpretados fora dela.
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

    /// <summary>
    /// Conta por servidor o que a página pediu a terceiros. O app compara com a lista de bloqueio para o número do
    /// escudo: o motor barra o pedido sem avisar o app, e perguntar pelo DevTools custaria o que o escudo economiza.
    /// </summary>
    private const string CountScript = """
        (() => {
          const webview = window.chrome && window.chrome.webview;
          if (!webview || !window.PerformanceObserver) return;
          const send = webview.postMessage.bind(webview), later = window.setTimeout.bind(window), Address = window.URL;
          let hosts = new Map(), timer = 0;
          const flush = () => { timer = 0; const list = [...hosts].slice(0, 300); hosts = new Map(); try { send({ sm: "hosts", list }); } catch (_) {} };
          try {
            new PerformanceObserver((entries) => {
              for (const e of entries.getEntries()) {
                let host = "";
                try { host = new Address(e.name).hostname; } catch (_) { continue; }
                if (host && host !== location.hostname && e.transferSize === 0) hosts.set(host, (hosts.get(host) || 0) + 1);
              }
              if (hosts.size && !timer) timer = later(flush, 600);
            }).observe({ type: "resource", buffered: true });
          } catch (_) {}
        })();

        """;

    private readonly CoreWebView2 _core;
    private readonly Dispatcher _dispatcher = Dispatcher.CurrentDispatcher;
    private readonly Channel<(string Name, string Json, string Session)> _queue =
        Channel.CreateUnbounded<(string, string, string)>(new UnboundedChannelOptions { SingleReader = true, SingleWriter = true });
    private readonly HashSet<string> _sessions = [];
    private bool _captureResponses;

    public TrafficLog Log { get; } = new();

    /// <summary>Pedidos da página a outro servidor (nome, quantidade). Vem da página: dado não confiável. Na thread de UI.</summary>
    public event Action<string, int>? HostRequested;

    public TabMonitor(CoreWebView2 core, AppSettings settings, bool captureResponses, bool recording)
    {
        _core = core;
        _captureResponses = captureResponses;
        _ = Task.Run(ReadAsync);
        foreach (var name in Events)
            core.GetDevToolsProtocolEventReceiver(name).DevToolsProtocolEventReceived += (_, e) => _queue.Writer.TryWrite((name, e.ParameterObjectAsJson, e.SessionId ?? ""));
        core.GetDevToolsProtocolEventReceiver("Target.attachedToTarget").DevToolsProtocolEventReceived += (_, e) => OnAttached(e.ParameterObjectAsJson);
        core.GetDevToolsProtocolEventReceiver("Target.detachedFromTarget").DevToolsProtocolEventReceived += (_, e) =>
        {
            using var doc = JsonDocument.Parse(e.ParameterObjectAsJson);
            if (doc.RootElement.TryGetProperty("sessionId", out var id)) _sessions.Remove(id.GetString() ?? "");
        };
        core.WebMessageReceived += (_, e) => OnMessage(e);
        core.FrameCreated += (_, e) => Watch(e.Frame);
        // Sem esperar: as chamadas entram na fila do navegador antes da primeira navegação.
        SetRecording(recording);
        _ = AddScriptAsync((settings.GlobalPrivacyControl ? GpcScript : "") + CountScript + Probe.Value);
    }

    private string EnableArgs => _captureResponses
        ? """{"maxTotalBufferSize":20000000,"maxResourceBufferSize":1000000,"maxPostDataSize":65536}"""
        : """{"maxTotalBufferSize":1000000,"maxResourceBufferSize":100000,"maxPostDataSize":65536}""";

    public void SetRecording(bool on)
    {
        if (on == Log.Recording) return;
        Log.Record(on, _core.Source);
        if (on)
        {
            _ = Send("Network.enable", EnableArgs);
            _ = Send("Target.setAutoAttach", AutoAttach);
            _ = FindMainFrameAsync();
            return;
        }
        _ = Send("Network.disable", "{}");
        // Desanexa dos iframes e workers, e a coleta deles termina junto.
        _ = Send("Target.setAutoAttach", """{"autoAttach":false,"waitForDebuggerOnStart":false,"flatten":true}""");
        _sessions.Clear();
    }

    public void SetCaptureResponses(bool on)
    {
        if (on == _captureResponses) return;
        _captureResponses = on;
        if (!on) Log.DropResponses();
        if (!Log.Recording) return;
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

    /// <summary>Qualquer página pode mandar mensagem: só aceita as contagens dos scripts do app, com limites.</summary>
    private void OnMessage(CoreWebView2WebMessageReceivedEventArgs e)
    {
        var json = e.WebMessageAsJson;
        if (json.Length > 50_000) return;
        using var doc = JsonDocument.Parse(json);
        var root = doc.RootElement;
        if (root.ValueKind != JsonValueKind.Object || !root.TryGetProperty("sm", out var kind) || kind.ValueKind != JsonValueKind.String) return;
        if (!root.TryGetProperty("list", out var list) || list.ValueKind != JsonValueKind.Array) return;
        if (kind.GetString() == "hosts")
        {
            foreach (var pair in list.EnumerateArray().Take(300))
                if (pair.ValueKind == JsonValueKind.Array && pair.GetArrayLength() == 2 && pair[0].ValueKind == JsonValueKind.String
                    && pair[1].ValueKind == JsonValueKind.Number && pair[1].TryGetInt32(out var times))
                    HostRequested?.Invoke(pair[0].GetString()!, Math.Clamp(times, 1, 1000));
            return;
        }
        if (kind.GetString() != "probe") return;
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
