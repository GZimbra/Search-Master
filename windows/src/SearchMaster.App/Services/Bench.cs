using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Net;
using System.Text;

namespace SearchMaster.App.Services;

internal static class BenchFlags
{
    private static string? Get(string n) => Environment.GetEnvironmentVariable("AGORA_" + n);
    public static bool On { get; } = Get("BENCH") == "1";
    public static bool? Filter { get; } = Get("FILTER") switch { "1" => true, "0" => false, _ => null };
    public static bool Record { get; } = Get("RECORD") == "1";
    public static bool Gate { get; } = Get("GATE") != "0";
    public static bool Short { get; } = Get("SHORT") == "1";
    public static string? Dir { get; } = Get("DIR") is { Length: > 0 } d ? d : null;
    public static bool Shield { get; } = Get("SHIELD") != "0";
    public static bool Warm { get; } = Get("WARM") != "0";
    public static string Args { get; } = Get("ARGS") ?? "";
}

internal sealed class Bench(MainWindow w, string outDir)
{
    private const int Port = 18555;
    private readonly StringBuilder _log = new();
    private int _hits, _gpc;

    public async Task RunAsync()
    {
        Directory.CreateDirectory(outDir);
        try
        {
            using var http = new HttpListener();
            http.Prefixes.Add($"http://localhost:{Port}/");
            http.Start();
            _ = Task.Run(() => ServeAsync(http));
            _log.AppendLine(CultureInfo.InvariantCulture, $"janela_pronta_ms {(DateTime.Now - Process.GetCurrentProcess().StartTime).TotalMilliseconds:F0}");
            w.Shield.Changed += () => _log.AppendLine(CultureInfo.InvariantCulture, $"escudo_pronto_ms {(DateTime.Now - Process.GetCurrentProcess().StartTime).TotalMilliseconds:F0}");
            if (BenchFlags.Short)
            {
                for (var i = 0; i < 12; i++)
                {
                    var sw = Stopwatch.StartNew();
                    w.NewTab($"http://localhost:{Port}/empty?{i}");
                    var t = w.SelectedTab!;
                    var end = "?";
                    while (t.Core is null) await Task.Delay(5);
                    t.Core.NavigationCompleted += (_, e) => end = $"{e.IsSuccess}/{e.WebErrorStatus}";
                    try { await Title("ok", 6000); _log.Append(CultureInfo.InvariantCulture, $"[{sw.Elapsed.TotalMilliseconds:F0}] "); }
                    catch (TimeoutException) { _log.AppendLine($"PRESA aba {i} fim={end} fonte={t.Core?.Source} titulo={t.Core?.DocumentTitle} escudo={w.Shield.Active} filtro={t.HasRequestFilter}"); }
                    await Task.Delay(120);
                }
                _log.AppendLine();
                goto fim;
            }
            await Task.Delay(3500);

            // Abertura de aba nova até a página pronta (página vazia).
            var open = new List<double>();
            for (var i = 0; i < 5; i++)
            {
                var sw = Stopwatch.StartNew();
                w.NewTab($"http://localhost:{Port}/empty?{i}");
                await Title("ok");
                open.Add(sw.Elapsed.TotalMilliseconds);
                await Task.Delay(1500);
                w.CloseTab(w.SelectedTab!);
            }
            Line("aba_nova_ms", open);

            foreach (var kind in new[] { "nostore", "cache" })
            {
                w.NewTab($"http://localhost:{Port}/page?{kind}&warm");
                await Title("ok");
                await Task.Delay(500);
                var times = new List<double>();
                var cpu = Cpu();
                for (var i = 0; i < 10; i++)
                {
                    w.SelectedTab!.Core!.Navigate($"http://localhost:{Port}/page?{kind}&{i}");
                    times.Add(await Title("ok"));
                    await Task.Delay(150);
                }
                var after = Cpu();
                Line(kind + "_ms", times);
                _log.AppendLine(CultureInfo.InvariantCulture, $"{kind}_cpu_ms host={after.Host - cpu.Host:F0} webview={after.Web - cpu.Web:F0}");
            }
            // Voltar: a página sai da memória (bfcache) ou carrega de novo?
            w.SelectedTab!.Core!.Navigate($"http://localhost:{Port}/empty?z");
            await Title("ok");
            await Task.Delay(300);
            w.SelectedTab.Core.GoBack();
            await Task.Delay(1500);
            _log.AppendLine("voltar_da_memoria " + await w.SelectedTab.Core.ExecuteScriptAsync("window.__persisted===true"));
            await Task.Delay(300);
            _log.AppendLine("motivo " + await w.SelectedTab.Core.ExecuteScriptAsync("JSON.stringify(performance.getEntriesByType('navigation')[0].notRestoredReasons)"));
            _log.AppendLine($"gpc {_gpc}/{_hits} filtro={w.SelectedTab.HasRequestFilter} escudo={w.Shield.Active}");
            // Anúncio de verdade precisa ser barrado; o mesmo endereço como script de terceiro.
            var ad = await w.SelectedTab.Core.CallDevToolsProtocolMethodAsync("Runtime.evaluate", """{"awaitPromise":true,"returnByValue":true,"expression":"fetch('https://securepubads.g.doubleclick.net/tag/js/gpt.js',{mode:'no-cors'}).then(r=>'passou '+r.type,e=>'barrado '+e.message)"}""");
            await Task.Delay(1500);
            _log.AppendLine($"anuncio {ad} contador={w.SelectedTab.Blocked}");

            foreach (var url in new[] { "https://pt.wikipedia.org/wiki/Brasil", "https://g1.globo.com/", "https://www.uol.com.br/" })
            {
                var t = new List<double>();
                for (var i = 0; i < 3; i++)
                {
                    var sw = Stopwatch.StartNew();
                    w.NewTab(url);
                    await Task.Delay(100);
                    while (w.SelectedTab!.IsLoading && sw.ElapsedMilliseconds < 25000) await Task.Delay(20);
                    t.Add(sw.Elapsed.TotalMilliseconds);
                    await Task.Delay(1100);
                    if (i == 2) _log.AppendLine($"bloqueados {url} {w.SelectedTab.Blocked}");
                    w.CloseTab(w.SelectedTab);
                }
                Line(new Uri(url).Host, t);
            }
        fim:;
        }
        catch (Exception e)
        {
            _log.AppendLine("EXCEÇÃO " + e);
        }
        await File.WriteAllTextAsync(Path.Combine(outDir, "bench.log"), _log.ToString());
        System.Windows.Application.Current.Shutdown(0);
    }

    private void Line(string name, List<double> v)
    {
        var s = v.Order().ToList();
        _log.AppendLine(CultureInfo.InvariantCulture, $"{name} mediana={s[s.Count / 2]:F0} min={s[0]:F0} max={s[^1]:F0}");
    }

    private (double Host, double Web) Cpu()
    {
        double web = 0;
        foreach (var p in w.Services.Environment.GetProcessInfos())
            try { using var x = Process.GetProcessById(p.ProcessId); web += x.TotalProcessorTime.TotalMilliseconds; } catch (Exception) { }
        using var me = Process.GetCurrentProcess();
        return (me.TotalProcessorTime.TotalMilliseconds, web);
    }

    private double _last;

    /// <summary>Espera o título "ok:ms:nonce" da página, com o tempo medido por ela mesma.</summary>
    private async Task<double> Title(string prefix, int limit = 30000)
    {
        var sw = Stopwatch.StartNew();
        while (sw.ElapsedMilliseconds < limit)
        {
            var parts = (w.SelectedTab?.Core?.DocumentTitle ?? "").Split(':');
            if (parts.Length == 3 && parts[0] == prefix && double.Parse(parts[2], CultureInfo.InvariantCulture) is var nonce && nonce != _last)
            {
                _last = nonce;
                return double.Parse(parts[1], CultureInfo.InvariantCulture);
            }
            await Task.Delay(5);
        }
        throw new TimeoutException("título não chegou");
    }

    private async Task ServeAsync(HttpListener http)
    {
        while (http.IsListening)
        {
            HttpListenerContext c;
            try { c = await http.GetContextAsync(); } catch (Exception) { return; }
            _ = Task.Run(() => Answer(c));
        }
    }

    private void Answer(HttpListenerContext c)
    {
        try
        {
            Interlocked.Increment(ref _hits);
            if (c.Request.Headers["Sec-GPC"] == "1") Interlocked.Increment(ref _gpc);
            var path = c.Request.Url!.AbsolutePath;
            var query = c.Request.Url.Query;
            var (type, text) = path switch
            {
                "/empty" => ("text/html", "<!doctype html><title>x</title><script>onload=()=>document.title='ok:'+performance.now()+':'+Math.random()</script>"),
                "/page" => ("text/html", Page(query.Contains("nostore") ? "n" : "c")),
                _ when path.EndsWith(".js") => ("text/javascript", "window.z=(window.z||0)+1;" + new string(' ', 4000)),
                _ when path.EndsWith(".css") => ("text/css", ".a{color:red}" + new string(' ', 2000)),
                _ when path.EndsWith(".svg") => ("image/svg+xml", "<svg xmlns='http://www.w3.org/2000/svg' width='9' height='9'/>"),
                _ => ("application/json", "{\"a\":1}"),
            };
            c.Response.ContentType = type;
            c.Response.Headers["Cache-Control"] = path.StartsWith("/c/") ? "max-age=3600" : type == "text/html" ? "no-cache" : "no-store";
            var b = Encoding.UTF8.GetBytes(text);
            c.Response.ContentLength64 = b.Length;
            c.Response.OutputStream.Write(b);
            c.Response.Close();
        }
        catch (Exception) { }
    }

    private static string Page(string d)
    {
        var sb = new StringBuilder("<!doctype html><title>x</title><script>onpageshow=e=>window.__persisted=e.persisted</script>");
        for (var i = 0; i < 20; i++) sb.Append($"<link rel=stylesheet href=/{d}/{i}.css>");
        for (var i = 0; i < 100; i++) sb.Append($"<script defer src=/{d}/{i}.js></script>");
        for (var i = 0; i < 200; i++) sb.Append($"<img src=/{d}/{i}.svg>");
        sb.Append($"<script>onload=async()=>{{for(let i=0;i<40;i++)await(await fetch('/{d}/s'+i+'.json')).json();await Promise.all([...Array(100).keys()].map(i=>fetch('/{d}/p'+i+'.json').then(r=>r.json())));document.title='ok:'+performance.now()+':'+Math.random()}}</script>");
        return sb.ToString();
    }
}
