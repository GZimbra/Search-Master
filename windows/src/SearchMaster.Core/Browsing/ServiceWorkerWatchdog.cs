using System.Text.Json;

namespace SearchMaster.Core.Browsing;

/// <summary>
/// Contorna o bug do WebView2 (WebView2Feedback #5764): com qualquer filtro de WebResourceRequested
/// (o bloqueador usa "*"), service workers com static routing (addRoutes) ficam presos em "starting".
/// O documento vem do cache, mas o resto das requisições trava: o Gmail carrega pela metade, sem ícones,
/// "Não conectado" e loading infinito. Parar o worker preso (CDP ServiceWorker.stopWorker) destrava;
/// ele sobe de novo normal em ~3 s.
/// Esta classe só decide QUEM parar a partir dos eventos ServiceWorker.workerVersionUpdated.
/// </summary>
public sealed class ServiceWorkerWatchdog(TimeSpan threshold)
{
    /// <summary>Worker saudável sobe em bem menos de 1 s; 4 s preso em "starting" é o bug.</summary>
    public static readonly TimeSpan DefaultThreshold = TimeSpan.FromSeconds(4);

    private readonly Dictionary<string, DateTimeOffset> _startingSince = new(StringComparer.Ordinal);
    private readonly Dictionary<string, DateTimeOffset> _stoppedAt = new(StringComparer.Ordinal);
    private readonly Dictionary<string, int> _attempts = new(StringComparer.Ordinal);

    /// <summary>Depois de tantas tentativas sem o worker subir, desiste (não fica em laço para sempre).</summary>
    public const int MaxAttempts = 3;

    public ServiceWorkerWatchdog() : this(DefaultThreshold) { }

    public TimeSpan Threshold { get; } = threshold;

    /// <summary>Quantos workers ativos estão hoje em "starting" (para saber se vale agendar uma checagem).</summary>
    public int StartingCount => _startingSince.Count;

    /// <summary>Processa o JSON de ServiceWorker.workerVersionUpdated: { "versions": [ { versionId, runningStatus, status, ... } ] }.</summary>
    public void OnVersionsUpdated(string json, DateTimeOffset now)
    {
        JsonDocument doc;
        try
        {
            doc = JsonDocument.Parse(json);
        }
        catch (JsonException)
        {
            return;
        }
        using (doc)
        {
            if (doc.RootElement.ValueKind != JsonValueKind.Object ||
                !doc.RootElement.TryGetProperty("versions", out var versions) ||
                versions.ValueKind != JsonValueKind.Array) return;
            foreach (var v in versions.EnumerateArray())
            {
                if (v.ValueKind != JsonValueKind.Object) continue;
                var id = Str(v, "versionId");
                if (id is null) continue;
                var running = Str(v, "runningStatus");
                var status = Str(v, "status");
                if (running == "starting" && status == "activated")
                {
                    if (_attempts.GetValueOrDefault(id) < MaxAttempts) _startingSince.TryAdd(id, now);
                }
                else
                {
                    _startingSince.Remove(id);
                    if (running == "running" || status == "redundant")
                    {
                        _stoppedAt.Remove(id);
                        _attempts.Remove(id);
                    }
                }
            }
        }
    }

    /// <summary>
    /// Workers presos há pelo menos <see cref="Threshold"/>. Cada um é devolvido uma vez; se continuar
    /// preso, volta a ser devolvido só depois de mais um intervalo (evita martelar stopWorker).
    /// </summary>
    public IReadOnlyList<string> TakeStuck(DateTimeOffset now)
    {
        List<string>? result = null;
        foreach (var (id, since) in _startingSince)
        {
            if (now - since < Threshold) continue;
            if (_stoppedAt.TryGetValue(id, out var last) && now - last < Threshold) continue;
            (result ??= []).Add(id);
        }
        if (result is null) return [];
        foreach (var id in result)
        {
            _stoppedAt[id] = now;
            var n = _attempts[id] = _attempts.GetValueOrDefault(id) + 1;
            if (n >= MaxAttempts) _startingSince.Remove(id);
            else _startingSince[id] = now;
        }
        return result;
    }

    private static string? Str(JsonElement e, string name) =>
        e.TryGetProperty(name, out var p) && p.ValueKind == JsonValueKind.String ? p.GetString() : null;
}
