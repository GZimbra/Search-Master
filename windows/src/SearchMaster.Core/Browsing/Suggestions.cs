using System.Net.Http.Headers;
using System.Text.Json;

namespace SearchMaster.Core.Browsing;

/// <summary>Item sob a barra de endereço. <see cref="Url"/> presente = abre direto (histórico/favorito); senão pesquisa.</summary>
public sealed record Suggestion(string Text, string? Url = null, bool FromHistory = false);

/// <summary>
/// Sugestões do Google (mesmo endpoint do Firefox, resposta OpenSearch JSON). Sem cookies: o termo
/// digitado não fica ligado à conta. Cache LRU pequeno para o apagar-e-redigitar não gerar requisição.
/// </summary>
public sealed class GoogleSuggestions : IDisposable
{
    public const int MaxResults = 8;
    private const int CacheSize = 32;
    private const int MaxQuery = 200;

    private readonly HttpClient _http;
    private readonly Func<string> _language;
    private readonly LinkedList<(string Key, IReadOnlyList<string> Value)> _lru = new();
    private readonly Lock _gate = new();

    public GoogleSuggestions(Func<string> language, HttpMessageHandler? handler = null)
    {
        _language = language;
        _http = new HttpClient(handler ?? new SocketsHttpHandler { UseCookies = false }) { Timeout = TimeSpan.FromMilliseconds(2500) };
        _http.DefaultRequestHeaders.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
    }

    public async Task<IReadOnlyList<string>> FetchAsync(string query, CancellationToken ct = default)
    {
        var q = query.Trim();
        if (q.Length == 0 || q.Length > MaxQuery) return [];
        lock (_gate)
        {
            for (var n = _lru.First; n is not null; n = n.Next)
            {
                if (n.Value.Key != q) continue;
                _lru.Remove(n);
                _lru.AddFirst(n);
                return n.Value.Value;
            }
        }
        var url = $"https://www.google.com/complete/search?client=firefox&ie=utf-8&oe=utf-8&hl={Uri.EscapeDataString(_language())}&q={Uri.EscapeDataString(q)}";
        using var resp = await _http.GetAsync(url, ct).ConfigureAwait(false);
        resp.EnsureSuccessStatusCode();
        // O endpoint às vezes responde em ISO-8859-1 conforme o hl; ReadAsString respeita o charset do header.
        var result = Parse(await resp.Content.ReadAsStringAsync(ct).ConfigureAwait(false));
        lock (_gate)
        {
            _lru.AddFirst((q, result));
            while (_lru.Count > CacheSize) _lru.RemoveLast();
        }
        return result;
    }

    /// <summary>Formato <c>["consulta", ["s1", "s2", ...], ...]</c>. Qualquer outra coisa vira lista vazia.</summary>
    public static IReadOnlyList<string> Parse(string body)
    {
        try
        {
            using var doc = JsonDocument.Parse(body);
            if (doc.RootElement.ValueKind != JsonValueKind.Array || doc.RootElement.GetArrayLength() < 2) return [];
            var list = doc.RootElement[1];
            if (list.ValueKind != JsonValueKind.Array) return [];
            return list.EnumerateArray()
                .Where(e => e.ValueKind == JsonValueKind.String)
                .Select(e => e.GetString()!.Trim())
                .Where(s => s.Length > 0)
                .Distinct()
                .Take(MaxResults)
                .ToList();
        }
        catch (JsonException)
        {
            return [];
        }
    }

    public void Dispose() => _http.Dispose();
}
