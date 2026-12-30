using System.Text.Json;
using System.Text.Json.Nodes;

namespace SearchMaster.Core.Security;

/// <summary>
/// Pedidos de rede de uma aba, montados a partir dos eventos Network.* do DevTools Protocol.
/// Fica só em memória e recomeça a cada página, como a aba Rede do DevTools. Os registros saem com
/// os mesmos campos do coletor do Android; quem é a empresa e a categoria é decidido no painel (core.js).
/// </summary>
public sealed class TrafficLog
{
    public const int MaxRequests = 1500;
    public const int MaxBody = 64 * 1024;
    public const int MaxResponse = 256 * 1024;

    private readonly Lock _gate = new();
    private readonly List<Entry> _list = [];
    private readonly Dictionary<string, Entry> _open = [];
    private readonly Dictionary<string, JsonArray> _earlyHeaders = [];
    private readonly Dictionary<string, Entry> _blocked = [];
    private readonly Dictionary<string, (long Count, string By)> _apis = [];
    private JsonObject? _tls;
    private string _mainFrame = "";
    private string _pendingMain = "";
    private long _seq;
    private long _epoch = 1;
    private int _dropped;

    public string PageUrl { get; private set; } = "";

    /// <summary>A coleta custa tempo de carregamento: só fica ligada com o painel aberto.</summary>
    public bool Recording { get; private set; }

    /// <summary>A coleta começou com a página já aberta: falta o começo do tráfego dela.</summary>
    public bool Partial { get; private set; } = true;

    public void Record(bool on, string url)
    {
        lock (_gate)
        {
            if (on == Recording) return;
            Recording = on;
            Partial = true;
            PageUrl = url;
            ClearRequests();
        }
    }

    /// <summary>A aba vai navegar: identifica o documento principal mesmo se o id do frame mudar.</summary>
    public void Navigating(string url)
    {
        lock (_gate)
        {
            _pendingMain = WithoutFragment(url);
            if (Recording) return;
            // Sem coleta ninguém avisa que o documento trocou: os recursos usados são da página nova.
            Reset();
            PageUrl = url;
        }
    }

    public void SetMainFrame(string frameId)
    {
        lock (_gate) _mainFrame = frameId;
    }

    public void Clear()
    {
        lock (_gate) Reset();
    }

    /// <summary>Contagem vinda do script da página: dado não confiável, só soma com limite.</summary>
    public void CountApi(string api, long count, string by)
    {
        if (api.Length is 0 or > 40) return;
        lock (_gate)
        {
            var known = _apis.TryGetValue(api, out var old);
            if (!known && _apis.Count >= 60) return;
            _apis[api] = (old.Count + Math.Clamp(count, 1, 100_000), string.IsNullOrEmpty(old.By) ? Cut(by, 300) : old.By);
        }
    }

    /// <summary>O navegador respondeu no lugar do servidor: nada saiu do computador.</summary>
    public void Blocked(string url, string reason)
    {
        lock (_gate)
        {
            if (!Recording) return;
            var entry = _open.Values.LastOrDefault(e => e.Url == url && e.Status == 0);
            if (entry is null)
            {
                entry = Add(new Entry { Url = url, Page = PageUrl, Type = "other", Time = Now() });
                _blocked[url] = entry;
            }
            MarkBlocked(entry, reason);
        }
    }

    /// <summary>Evento do DevTools. Devolve o id do pedido quando a resposta terminou e o corpo pode ser lido.</summary>
    public string? OnEvent(string name, string json, string session)
    {
        using var doc = JsonDocument.Parse(json);
        var e = doc.RootElement;
        var requestId = Str(e, "requestId");
        if (requestId.Length == 0) return null;
        var key = session + "/" + requestId;
        lock (_gate)
        {
            if (!Recording) return null;
            switch (name)
            {
                case "Network.requestWillBeSent": OnRequest(e, key, requestId, session); break;
                case "Network.requestWillBeSentExtraInfo": OnRequestHeaders(e, key); break;
                case "Network.responseReceived": if (_open.TryGetValue(key, out var r)) OnResponse(r, e.GetProperty("response")); break;
                case "Network.responseReceivedExtraInfo": if (_open.TryGetValue(key, out var x)) OnResponseHeaders(x, e); break;
                case "Network.loadingFinished": return OnFinished(e, key, requestId);
                case "Network.loadingFailed": OnFailed(e, key); break;
                case "Network.webSocketCreated": OnSocket(e, key); break;
                case "Network.webSocketFrameSent": OnFrame(e, key, sent: true); break;
                case "Network.webSocketFrameReceived": OnFrame(e, key, sent: false); break;
                case "Network.webSocketClosed": if (_open.Remove(key, out var ws)) Finish(ws, ws.Time); break;
            }
        }
        return null;
    }

    public void SetResponse(string session, string requestId, string text)
    {
        lock (_gate)
        {
            var entry = _list.LastOrDefault(e => e.Key == session + "/" + requestId);
            if (entry is null) return;
            entry.Response = Cut(text, MaxResponse);
            Touch(entry);
        }
    }

    public void DropResponses()
    {
        lock (_gate) foreach (var e in _list) e.Response = "";
    }

    // ================= Consultas do painel =================

    public JsonObject Requests(long since)
    {
        lock (_gate)
        {
            var list = new JsonArray();
            foreach (var e in _list.Where(e => e.Rev > since)) list.Add(e.Brief());
            return new JsonObject { ["seq"] = _seq, ["epoch"] = _epoch, ["dropped"] = _dropped, ["list"] = list };
        }
    }

    public JsonObject? Request(string id)
    {
        lock (_gate) return _list.FirstOrDefault(e => e.Id == id)?.Full();
    }

    public JsonArray Export()
    {
        lock (_gate) return new JsonArray([.. _list.Select(JsonNode? (e) => e.Full())]);
    }

    public JsonObject Context()
    {
        lock (_gate)
        {
            var main = _list.LastOrDefault(e => e.Type == "main_frame" && e.Status != 0 && e.Redirect.Length == 0);
            return new JsonObject
            {
                ["url"] = PageUrl,
                ["apis"] = new JsonArray([.. _apis.Select(JsonNode? (a) => new JsonObject { ["api"] = a.Key, ["count"] = a.Value.Count, ["by"] = a.Value.By })]),
                ["tls"] = _tls?.DeepClone(),
                ["headers"] = main?.ResponseHeaders.DeepClone() ?? new JsonArray(),
                ["ip"] = main?.Ip ?? "",
                ["mainUrl"] = main?.Url ?? PageUrl,
            };
        }
    }

    // ================= Eventos =================

    private void OnRequest(JsonElement e, string key, string requestId, string session)
    {
        var request = e.GetProperty("request");
        var url = Str(request, "url");
        if (url.StartsWith("data:", StringComparison.Ordinal) || url.StartsWith("blob:", StringComparison.Ordinal)) return;
        var time = Num(e, "wallTime") * 1000;
        var clock = Num(e, "timestamp");
        var redirected = e.TryGetProperty("redirectResponse", out var redirect);
        // Num redirecionamento o Chromium repete o requestId: o pedido anterior termina aqui.
        if (redirected && _open.Remove(key, out var previous))
        {
            OnResponse(previous, redirect);
            previous.Redirect = url;
            Finish(previous, clock);
        }
        var cdpType = Str(e, "type");
        var frame = Str(e, "frameId");
        var isMain = cdpType == "Document" && session.Length == 0
            && (frame == _mainFrame || _mainFrame.Length == 0 || WithoutFragment(url) == _pendingMain);
        if (isMain)
        {
            _mainFrame = frame;
            if (!redirected) Reset();
            Partial = false;
            PageUrl = url;
        }
        if (_blocked.Remove(url, out var entry))
        {
            // O bloqueio chegou antes do evento de rede: completa o mesmo registro.
            _list.Remove(entry);
            _list.Add(entry);
        }
        else
        {
            entry = Add(new Entry { Url = url });
        }
        entry.Key = key;
        entry.Page = isMain ? url : PageUrl;
        entry.Time = time > 0 ? time : Now();
        entry.Clock = clock;
        entry.Method = Str(request, "method");
        entry.Type = isMain ? "main_frame" : TypeName(cdpType);
        entry.From = e.TryGetProperty("initiator", out var by) && Str(by, "url") is { Length: > 0 } script ? script : Str(e, "documentURL");
        entry.Body = Readable(Cut(Str(request, "postData"), MaxBody));
        entry.RequestHeaders = Headers(request);
        if (_earlyHeaders.Remove(key, out var early)) entry.RequestHeaders = early;
        entry.BodySize = Str(request, "postData").Length;
        if (!entry.IsBlocked) entry.Sent = SentSize(entry);
        _open[key] = entry;
        Touch(entry);
    }

    private void OnRequestHeaders(JsonElement e, string key)
    {
        // Só este evento traz os cabeçalhos reais (Cookie incluído), e pode chegar antes do pedido.
        var headers = Headers(e);
        if (_open.TryGetValue(key, out var entry))
        {
            entry.RequestHeaders = headers;
            if (!entry.IsBlocked) entry.Sent = SentSize(entry);
            Touch(entry);
        }
        else
        {
            if (_earlyHeaders.Count > 200) _earlyHeaders.Clear();
            _earlyHeaders[key] = headers;
        }
    }

    private void OnResponse(Entry entry, JsonElement response)
    {
        if (entry.IsBlocked) return;
        entry.Status = (int)Num(response, "status");
        if (!entry.HasRealHeaders) entry.ResponseHeaders = Headers(response);
        entry.Mime = Str(response, "mimeType");
        entry.Ip = Str(response, "remoteIPAddress").Trim('[', ']');
        entry.Cached = Bool(response, "fromDiskCache") || Bool(response, "fromServiceWorker") || Bool(response, "fromPrefetchCache");
        entry.Received = Math.Max(entry.Received, (long)Num(response, "encodedDataLength"));
        if (entry.Type == "main_frame" && response.TryGetProperty("securityDetails", out var s)) _tls = Tls(entry.Url, s);
        Touch(entry);
    }

    private static void OnResponseHeaders(Entry entry, JsonElement e)
    {
        if (entry.IsBlocked) return;
        entry.ResponseHeaders = Headers(e);
        entry.HasRealHeaders = true;
    }

    private string? OnFinished(JsonElement e, string key, string requestId)
    {
        if (!_open.Remove(key, out var entry)) return null;
        if (!entry.IsBlocked) entry.Received = Math.Max(entry.Received, (long)Num(e, "encodedDataLength"));
        Finish(entry, Num(e, "timestamp"));
        var text = entry.Type is "main_frame" or "sub_frame" or "xmlhttprequest" && IsText(entry.Mime);
        return text && !entry.IsBlocked ? requestId : null;
    }

    private void OnFailed(JsonElement e, string key)
    {
        if (!_open.Remove(key, out var entry)) return;
        var error = Str(e, "errorText");
        if (!entry.IsBlocked)
        {
            if (error.Contains("BLOCKED_BY_CLIENT", StringComparison.Ordinal) || error.Contains("BLOCKED_BY_ADMINISTRATOR", StringComparison.Ordinal))
                MarkBlocked(entry, "Bloqueado pelo navegador ou por uma extensão");
            else
                entry.Error = Bool(e, "canceled") && error.Length == 0 ? "Cancelado pela página" : error.Length > 0 ? error : "Falhou";
        }
        Finish(entry, Num(e, "timestamp"));
    }

    private void OnSocket(JsonElement e, string key)
    {
        var entry = Add(new Entry { Key = key, Url = Str(e, "url"), Page = PageUrl, Type = "websocket", Time = Now(), Status = 101 });
        _open[key] = entry;
        Touch(entry);
    }

    private void OnFrame(JsonElement e, string key, bool sent)
    {
        if (!_open.TryGetValue(key, out var entry) || !e.TryGetProperty("response", out var frame)) return;
        var size = Str(frame, "payloadData").Length;
        if (sent) entry.Sent += size;
        else entry.Received += size;
        Touch(entry);
    }

    // ================= Apoio =================

    private void Reset()
    {
        _apis.Clear();
        ClearRequests();
    }

    private void ClearRequests()
    {
        _list.Clear();
        _open.Clear();
        _earlyHeaders.Clear();
        _blocked.Clear();
        _tls = null;
        _dropped = 0;
        _epoch = ++_seq;
    }

    private Entry Add(Entry entry)
    {
        entry.Id = "r" + ++_seq;
        _list.Add(entry);
        if (_list.Count > MaxRequests)
        {
            _open.Remove(_list[0].Key);
            _list.RemoveAt(0);
            _dropped++;
        }
        Touch(entry);
        return entry;
    }

    private void Touch(Entry entry) => entry.Rev = ++_seq;

    private void MarkBlocked(Entry entry, string reason)
    {
        entry.IsBlocked = true;
        entry.Error = reason;
        entry.Status = 0;
        entry.Sent = entry.Received = 0;
        entry.Done = true;
        Touch(entry);
    }

    private void Finish(Entry entry, double clock)
    {
        if (clock > 0 && entry.Clock > 0) entry.Duration = Math.Max(0, (clock - entry.Clock) * 1000);
        entry.Done = true;
        Touch(entry);
    }

    private static long SentSize(Entry entry)
    {
        long size = entry.Method.Length + entry.Url.Length + entry.BodySize;
        foreach (var h in entry.RequestHeaders) size += ((string?)h!["name"] ?? "").Length + ((string?)h["value"] ?? "").Length + 4;
        return size;
    }

    private static JsonObject Tls(string url, JsonElement s) => new()
    {
        ["host"] = Uri.TryCreate(url, UriKind.Absolute, out var u) ? u.Host : "",
        ["state"] = "secure",
        ["version"] = Str(s, "protocol"),
        ["cipher"] = Str(s, "cipher"),
        ["group"] = Str(s, "keyExchangeGroup") is { Length: > 0 } g ? g : Str(s, "keyExchange"),
        ["subject"] = Str(s, "subjectName"),
        ["issuer"] = Str(s, "issuer"),
        ["from"] = Num(s, "validFrom") * 1000,
        ["to"] = Num(s, "validTo") * 1000,
        ["sha256"] = "",
        ["ct"] = Str(s, "certificateTransparencyCompliance"),
    };

    private static JsonArray Headers(JsonElement owner)
    {
        var list = new JsonArray();
        if (!owner.TryGetProperty("headers", out var headers) || headers.ValueKind != JsonValueKind.Object) return list;
        foreach (var h in headers.EnumerateObject())
            // Cabeçalho repetido (Set-Cookie) vem num só valor, separado por quebra de linha.
            foreach (var value in (h.Value.ValueKind == JsonValueKind.String ? h.Value.GetString()! : h.Value.ToString()).Split('\n'))
                list.Add(new JsonObject { ["name"] = h.Name, ["value"] = value });
        return list;
    }

    private static string TypeName(string type) => type switch
    {
        "Document" => "sub_frame",
        "Stylesheet" => "stylesheet",
        "Image" => "image",
        "Media" => "media",
        "Font" => "font",
        "Script" => "script",
        "XHR" or "Fetch" or "EventSource" => "xmlhttprequest",
        "Ping" => "ping",
        "WebSocket" => "websocket",
        "Manifest" => "web_manifest",
        "CSPViolationReport" => "csp_report",
        _ => "other",
    };

    private static bool IsText(string mime) =>
        mime.StartsWith("text/", StringComparison.Ordinal) || mime.Contains("json", StringComparison.Ordinal)
        || mime.Contains("javascript", StringComparison.Ordinal) || mime.Contains("xml", StringComparison.Ordinal);

    private static string Readable(string body) =>
        body.AsSpan(0, Math.Min(body.Length, 2000)).ContainsAnyInRange('\0', '\b') ? "[dados binários]" : body;

    private static string WithoutFragment(string url) => url.IndexOf('#') is >= 0 and var i ? url[..i] : url;

    private static string Cut(string text, int max) => text.Length <= max ? text : text[..max];

    private static double Now() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();

    private static string Str(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString()! : "";

    private static double Num(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number ? v.GetDouble() : 0;

    private static bool Bool(JsonElement e, string name) => e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.True;

    private sealed class Entry
    {
        public string Id = "";
        public string Key = "";
        public long Rev;
        public string Url = "";
        public string Page = "";
        public string Method = "GET";
        public string Type = "other";
        public string From = "";
        public string Body = "";
        public string Response = "";
        public string Error = "";
        public string Redirect = "";
        public string Mime = "";
        public string Ip = "";
        public double Time;
        public double Clock;
        public double Duration;
        public int Status;
        public int BodySize;
        public long Sent;
        public long Received;
        public bool IsBlocked;
        public bool Cached;
        public bool Done;
        public bool HasRealHeaders;
        public JsonArray RequestHeaders = [];
        public JsonArray ResponseHeaders = [];

        public JsonObject Brief() => new()
        {
            ["id"] = Id, ["rev"] = Rev, ["time"] = Time, ["method"] = Method, ["url"] = Url, ["page"] = Page, ["type"] = Type,
            ["status"] = Status, ["blocked"] = IsBlocked, ["error"] = Error, ["sent"] = Sent, ["received"] = Received,
            ["cached"] = Cached, ["duration"] = Duration, ["done"] = Done, ["mime"] = Mime, ["ip"] = Ip,
        };

        public JsonObject Full()
        {
            var o = Brief();
            o["from"] = From;
            o["body"] = Body;
            o["response"] = Response;
            if (Redirect.Length > 0) o["redirect"] = Redirect;
            o["reqHeaders"] = RequestHeaders.DeepClone();
            o["resHeaders"] = ResponseHeaders.DeepClone();
            return o;
        }
    }
}
