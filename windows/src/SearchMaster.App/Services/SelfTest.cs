using System.IO;
using System.Text;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Media.Imaging;
using SearchMaster.App.Views;

namespace SearchMaster.App.Services;

/// <summary>
/// Roteiro automático para o CI (<c>SearchMaster.exe --selftest &lt;pasta&gt;</c>): percorre as telas,
/// tira screenshots da janela (inclusive popups e o conteúdo do WebView2) e grava selftest.log.
/// Código de saída 0 = tudo ok; 1 = alguma verificação falhou.
/// </summary>
internal sealed class SelfTest(MainWindow w, string outDir)
{
    private readonly StringBuilder _log = new();
    private int _failures;

    public async Task RunAsync()
    {
        Directory.CreateDirectory(outDir);
        try
        {
            w.Topmost = true;
            w.Activate();
            Check(w.Services.AdBlocker.Count > 0, $"lista de bloqueio carregada ({w.Services.AdBlocker.Count} domínios, {w.Services.AdBlocker.Source})");
            await Wait(2500);
            Shot("01-pagina-inicial");

            w.FocusAddress();
            await Wait(300);
            w.AddressBox.Text = "wikipedia";
            await Wait(3000);
            Check(w.SuggestionPopup.IsOpen, "sugestões abertas ao digitar");
            Shot("02-digitando-endereco");
            w.CloseSuggestions();

            w.Navigate("pt.wikipedia.org");
            await WaitLoaded(20000);
            await Wait(1500);
            Check(w.SelectedTab?.Url.Contains("wikipedia.org", StringComparison.Ordinal) == true, $"navegou para a Wikipedia ({w.SelectedTab?.Url})");
            Shot("03-wikipedia");

            w.NewTab("https://g1.globo.com");
            await WaitLoaded(30000);
            await Wait(4000);
            var blocked = w.SelectedTab?.Blocked ?? 0;
            Check(blocked > 0, $"bloqueio de anúncios atuou no g1.globo.com ({blocked} requisições bloqueadas)");
            Shot("04-site-com-bloqueio");

            w.NewTab(isPrivate: true);
            await Wait(800);
            Shot("05-aba-privada");

            // O runner do CI vem com os efeitos do Windows desligados, e o app respeita: liga só para este trecho.
            var transition = ThemeManager.Settings.Transition;
            ThemeManager.Settings.Transition = Core.Theming.TransitionStyle.Zoom;
            await w.ShowTabsOverviewAsync();
            await WaitFlight("abrir a grade");
            Check(w.Tabs.Count == 3, $"3 abas abertas ({w.Tabs.Count})");
            Check(!w.Flight.IsFlying && w.Flight.Tab is null, "a página pousou no card");
            Shot("06-abas");

            // Transição da grade: o card cresce até a página, inverte no meio e termina limpo.
            w.SelectTab(w.Tabs[0]);
            w.ShowOverlay(Overlay.None);
            w.Flight.Freeze(0.5);
            await Wait(300);
            Shot("20-abas-meio-do-caminho");
            w.ShowOverlay(Overlay.Tabs);
            Check(Math.Abs(w.Flight.Reveal - 0.5) < 0.01, $"inverter não salta ({w.Flight.Reveal:F2})");
            await WaitFlight("reabrir a grade");
            Check(w.Flight.Reveal == 1 && w.TabsOverview.Visibility == Visibility.Visible, "a grade reabriu inteira");
            w.ShowOverlay(Overlay.None);
            await WaitFlight("voltar à página");
            await Wait(500);
            Check(w.Flight.Reveal == 0 && w.Flight.Tab is null && w.WebHost.Visibility == Visibility.Visible && w.TabsOverview.Visibility == Visibility.Collapsed,
                $"a página real voltou depois do voo (reveal {w.Flight.Reveal:F3}, foto {w.Flight.Tab?.Id}, web {w.WebHost.Visibility}, grade {w.TabsOverview.Visibility})");
            Shot("21-abas-pousou-na-pagina");
            await w.ShowTabsOverviewAsync();
            await Wait(1200);
            ThemeManager.Settings.Transition = transition;

            w.ShowLibrary(LibrarySection.History);
            await Wait(1200);
            var history = w.Services.Database.History();
            Check(history.Count >= 2, $"histórico gravado ({history.Count} entradas)");
            Shot("07-historico");

            w.ShowOverlay(Overlay.Settings);
            await Wait(1500);
            Shot("08-configuracoes");

            w.ShowOverlay(Overlay.None);
            w.SelectTab(w.Tabs[0]);
            await Wait(800);
            Shot("09-volta-wikipedia");

            // Barra de favoritos: a estrela adiciona e a barra mostra.
            w.ToggleBookmarkForTest();
            await Wait(800);
            Check(w.BookmarksBar.Visibility == Visibility.Visible && w.BookmarksItems.Items.Count > 0, $"barra de favoritos mostra o favorito ({w.BookmarksItems.Items.Count} itens)");
            Shot("10-barra-favoritos");

            // Arquivos locais: PDF e HTML gerados aqui, abertos como o Explorer abriria (caminho do Windows).
            var files = Path.Combine(outDir, "arquivos");
            Directory.CreateDirectory(files);
            var pdf = Path.Combine(files, "teste search master.pdf");
            await File.WriteAllBytesAsync(pdf, MinimalPdf("Agora abriu este PDF"));
            var html = Path.Combine(files, "pagina.html");
            await File.WriteAllTextAsync(html, "<!doctype html><meta charset=utf-8><title>Página local</title><body style='background:#111;color:#fff;font:32px Segoe UI'><h1>HTML local aberto</h1>");

            w.OpenLocalFiles([pdf]);
            await WaitLoaded(20000);
            await Wait(2500);
            var pdfTab = w.SelectedTab;
            Check(pdfTab?.Url.StartsWith("file:///", StringComparison.Ordinal) == true, $"PDF local abriu em file:// ({pdfTab?.Url})");
            var type = pdfTab?.Core is { } pc ? await pc.ExecuteScriptAsync("document.contentType") : "null";
            Check(type == "\"application/pdf\"", $"PDF local exibido no visualizador ({type})");
            Shot("11-pdf-local");

            w.OpenFromOtherInstance([html]);
            await WaitLoaded(15000);
            await Wait(1000);
            Check(w.SelectedTab?.Title == "Página local", $"HTML local por argumento de linha de comando ({w.SelectedTab?.Title})");
            Shot("12-html-local");

            w.Navigate("https://www.w3.org/WAI/ER/tests/xhtml/testfiles/resources/pdf/dummy.pdf");
            await WaitLoaded(30000);
            await Wait(3000);
            var webType = w.SelectedTab?.Core is { } wc ? await wc.ExecuteScriptAsync("document.contentType") : "null";
            Check(webType == "\"application/pdf\"", $"PDF da web exibido no visualizador ({webType})");
            Shot("13-pdf-web");

            // Temas: cores e animações combinadas livremente, aplicadas ao vivo.
            var neon = new Core.Theming.ThemeSettings { BackgroundAnimation = Core.Theming.BackgroundAnimation.Stars, LogoAnimation = Core.Theming.LogoAnimation.Spin };
            neon.ApplyPreset(Core.Theming.ThemePresets.ById("neon")!);
            ThemeManager.Apply(neon);
            w.Services.Settings.Theme = neon;
            w.ShowOverlay(Overlay.Settings);
            await Wait(1500);
            var red = ((System.Windows.Media.SolidColorBrush)Application.Current.Resources["Red"]).Color;
            Check(red == System.Windows.Media.Color.FromRgb(0x00, 0xE5, 0xFF), $"tema Neon aplicado ao vivo (cor principal {red})");
            Shot("14-tema-neon-configuracoes");
            w.ShowOverlay(Overlay.None);
            w.NewTab();
            await Wait(1500);
            Shot("15-tema-neon-inicio");

            var light = new Core.Theming.ThemeSettings { BackgroundAnimation = Core.Theming.BackgroundAnimation.LiveGrid, LogoAnimation = Core.Theming.LogoAnimation.Pulse, Transition = Core.Theming.TransitionStyle.Zoom };
            light.ApplyPreset(Core.Theming.ThemePresets.ById("claro")!);
            ThemeManager.Apply(light);
            await Wait(1500);
            var text = ((System.Windows.Media.SolidColorBrush)Application.Current.Resources["TextHigh"]).Color;
            Check(text.R < 0x40, $"tema claro inverte o texto ({text})");
            Shot("16-tema-claro-inicio");

            // Mistura: principal de um tema, secundária de outro, fundo e animações sorteados.
            var mix = Core.Theming.ThemeSettings.Random(new Random(7));
            ThemeManager.Apply(mix);
            await w.ShowTabsOverviewAsync();
            await Wait(1500);
            Shot("17-tema-misturado-abas");
            w.ShowOverlay(Overlay.None);
            ThemeManager.Apply(new Core.Theming.ThemeSettings());

            var args = App.ParseArgs(["--single-argument", "https://a.b/x", "--selftest", "c"]).Urls;
            // Símbolo da página inicial: o radar precisa avançar sem travar (amostras a cada 50 ms por 2,5 s).
            w.NewTab();
            await Wait(800);
            double last = w.Home.Logo.RadarAngle, total = 0;
            var stalls = 0;
            var stalledFor = 0;
            for (var i = 0; i < 50; i++)
            {
                await Wait(50);
                var a = w.Home.Logo.RadarAngle;
                var delta = (a - last + 360) % 360;
                total += delta;
                stalledFor = delta < 0.01 ? stalledFor + 50 : 0;
                if (stalledFor >= 300) stalls++;
                last = a;
            }
            Check(total > 10 && stalls == 0, $"radar do símbolo gira sem travar ({total:F1}° em 2,5 s, {stalls} travadas)");

            // Atalhos da página inicial: adicionar, mover, persistir.
            var before = w.Home.Links.Count;
            Check(w.Home.AddLink("", "example.com"), "atalho adicionado pela página inicial");
            Check(w.Home.Links.Count == before + 1 && w.Home.Links[^1].Url == "https://example.com", $"atalho normalizado ({w.Home.Links[^1].Url})");
            Check(w.Services.Settings.QuickLinks?.Count == before + 1, "atalhos salvos nas configurações");
            await Wait(600);
            Shot("18-atalhos");
            w.Home.ResetLinks();

            // Pastas na barra de favoritos: criar, mover favorito, abrir a lista.
            w.ShowOverlay(Overlay.None);
            if (!w.Services.Settings.ShowBookmarksBar) w.ToggleBookmarksBar();
            var db = w.Services.Database;
            var folder = db.CreateBookmarkFolder("Trabalho");
            db.CreateBookmarkFolder("Leitura");
            db.ToggleBookmark("https://github.com/", "GitHub");
            db.ToggleBookmark("https://learn.microsoft.com/", "Microsoft Learn");
            foreach (var b in db.Bookmarks().Where(b => b.Url is "https://github.com/" or "https://learn.microsoft.com/"))
                db.MoveBookmark(b.Id, folder.Id);
            w.RefreshBookmarksBar();
            await Wait(800);
            var barFolder = w.BarFolderForTest("Trabalho");
            Check(barFolder?.Items.Count == 2, $"pasta \"Trabalho\" na barra com 2 favoritos ({barFolder?.Items.Count})");
            Check(w.BarFolderForTest("Leitura") is { Items.Count: 0 }, "pasta vazia aparece na barra");
            if (barFolder is not null && w.BarFolderButtonForTest(barFolder) is { } anchor)
            {
                w.OpenFolderMenu(barFolder, anchor);
                await Wait(600);
                Shot("19-pasta-favoritos");
            }
            db.RenameBookmarkFolder(folder.Id, "Projetos");
            Check(db.BookmarkFolders().Any(f => f.Name == "Projetos") && db.Bookmarks().Count(b => b.Folder == "Projetos") == 2, "renomear pasta leva os favoritos");

            // Login com popup (Google no Figma): window.open, o popup fecha a si mesmo, o opener fecha o popup.
            await PopupLoginAsync();

            await SecurityPanelAsync();

            Check(App.UnhandledCount == 0, $"nenhuma exceção não tratada durante o roteiro ({App.UnhandledCount})");
            Check(args.Count == 1 && args[0] == "https://a.b/x --selftest c", "--single-argument não aceita opções injetadas na URL");
        }
        catch (Exception e)
        {
            _failures++;
            _log.AppendLine("EXCEÇÃO: " + e);
        }
        finally
        {
            _log.AppendLine(_failures == 0 ? "RESULTADO: OK" : $"RESULTADO: {_failures} falha(s)");
            await File.WriteAllTextAsync(Path.Combine(outDir, "selftest.log"), _log.ToString());
            Application.Current.Shutdown(_failures == 0 ? 0 : 1);
        }
    }

    /// <summary>PDF 1.4 de uma página com uma linha de texto, com tabela xref correta.</summary>
    private static byte[] MinimalPdf(string text)
    {
        var objs = new[]
        {
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
            "",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        };
        var stream = $"BT /F1 28 Tf 72 700 Td ({text}) Tj ET";
        objs[3] = $"<< /Length {stream.Length} >>\nstream\n{stream}\nendstream";
        var sb = new StringBuilder("%PDF-1.4\n");
        var offsets = new List<int>();
        for (var i = 0; i < objs.Length; i++)
        {
            offsets.Add(Encoding.ASCII.GetByteCount(sb.ToString()));
            sb.Append($"{i + 1} 0 obj\n{objs[i]}\nendobj\n");
        }
        var xref = Encoding.ASCII.GetByteCount(sb.ToString());
        sb.Append($"xref\n0 {objs.Length + 1}\n0000000000 65535 f \n");
        foreach (var o in offsets) sb.Append($"{o:D10} 00000 n \n");
        sb.Append($"trailer\n<< /Size {objs.Length + 1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n");
        return Encoding.ASCII.GetBytes(sb.ToString());
    }

    private async Task PopupLoginAsync()
    {
        w.Navigate("https://www.figma.com/login");
        await WaitLoaded(30000);
        await Wait(5000);
        Shot("20-figma-login");
        var figma = w.SelectedTab!;
        var before = w.Tabs.Count;
        var clicked = figma.Core is { } fc
            ? await fc.ExecuteScriptAsync("(() => { const b = [...document.querySelectorAll('button,a,[role=button]')].find(e => /google/i.test(e.textContent)); if (!b) return 'sem botão'; b.click(); return b.textContent.trim(); })()")
            : "sem WebView";
        Note($"figma: clicou em {clicked}");
        await Wait(8000);
        Shot("21-figma-popup-google");
        var popup = w.Tabs.FirstOrDefault(t => t.OpenerId == figma.Id && t.Core is not null);
        Note($"figma: {w.Tabs.Count} abas, popup = {popup?.Url ?? "nenhum"}");
        if (popup?.Core is { } pc)
        {
            Note("chamando window.close() no popup");
            try { await pc.ExecuteScriptAsync("window.close()"); } catch (Exception e) { Note("window.close no popup: " + e.Message); }
            await Wait(3000);
            Check(!w.Tabs.Contains(popup), "popup do Google fechou com window.close()");
        }

        w.SelectTab(figma);
        await figma.Core!.ExecuteScriptAsync("window.__p = window.open('https://accounts.google.com/', 'login', 'width=480,height=640'); 1");
        await Wait(6000);
        Check(w.Tabs.Count == before + 1, $"window.open com tamanho abriu aba ({w.Tabs.Count})");
        Shot("22-popup-sintetico");
        try { await figma.Core!.ExecuteScriptAsync("window.__p && window.__p.close(); 1"); } catch (Exception e) { Note("opener.close: " + e.Message); }
        await Wait(3000);
        Check(w.Tabs.Count == before, $"opener fechou o popup ({w.Tabs.Count})");
        Check(w.SelectedTab == figma, "seleção voltou para a aba que abriu o popup");
    }

    /// <summary>Painel de segurança: tráfego, cookies, proteções e uma extensão real da Chrome Web Store.</summary>
    private async Task SecurityPanelAsync()
    {
        w.NewTab("https://g1.globo.com/?utm_source=teste");
        await WaitLoaded(30000);
        await Wait(5000);
        var site = w.SelectedTab!;
        Check(!site.Url.Contains("utm_source", StringComparison.Ordinal), $"link aberto sem rastreamento ({site.Url})");
        var log = site.Monitor!.Log;
        Check(w.Shield.Active && !site.HasRequestFilter, $"bloqueio pelo motor, sem esperar o app (escudo {w.Shield.Active}, filtro {site.HasRequestFilter})");
        Check(site.Blocked > 0, $"escudo conta os bloqueios do motor ({site.Blocked})");
        var gpc = await site.Core!.ExecuteScriptAsync("navigator.globalPrivacyControl === true");
        Check(gpc == "true", $"Global Privacy Control visível para a página ({gpc})");
        Check(!log.Recording && log.Requests(0)["list"]!.AsArray().Count == 0, "sem painel aberto nada é registrado");

        // Painel aberto numa página que já carregou: pede para recarregar, e daí em diante registra tudo.
        w.Security.Open();
        await WaitLoaded(15000);
        await Wait(1500);
        var early = w.SelectedTab!;
        Check(log is { Recording: true, Partial: true }, "painel liga o registro e avisa que falta o começo da página");
        Shot("23a-painel-recarregar");
        var clicked = await early.Core!.ExecuteScriptAsync("(() => { const b = [...document.querySelectorAll('main button')].find(b => b.textContent === 'Recarregar o site'); if (!b) return document.querySelector('main').textContent.slice(0, 200); b.click(); return 'ok'; })()");
        Note($"recarregar pelo painel: {clicked}");
        await Wait(11000);
        Check(w.SelectedTab == early, "painel volta para a frente depois de recarregar");
        Check(!log.Partial, "botão do painel recarregou o site");
        var requests = log.Requests(0)["list"]!.AsArray();
        Check(requests.Count > 20, $"tráfego coletado ({requests.Count} pedidos)");
        Check(requests.Any(r => (string?)r!["type"] == "main_frame" && (int)r["status"]! == 200), "documento principal registrado com resposta");
        Check(requests.Any(r => (bool)r!["blocked"]!), $"bloqueios aparecem no tráfego ({requests.Count(r => (bool)r!["blocked"]!)})");
        Check(requests.Any(r => (string?)r!["ip"] is { Length: > 0 }), "IP dos servidores registrado");
        Note("recursos usados pela página: " + string.Join(", ", log.Context()["apis"]!.AsArray().Select(a => (string?)a!["api"])));

        async Task<System.Text.Json.Nodes.JsonNode?> Ask(string type, object args)
        {
            var answer = await w.Security.AnswerAsync(System.Text.Json.JsonSerializer.Serialize(new { id = 1, type, args }));
            if (answer["error"] is { } error) Note($"{type}: {error}");
            return answer["value"];
        }

        var context = await Ask("context", new { tab = site.Id });
        Check((string?)context?["tls"]?["sha256"] is { Length: 95 }, $"certificado lido ({context?["tls"]?["issuer"]})");
        Check(await Ask("cookies", new { }) is System.Text.Json.Nodes.JsonArray { Count: > 0 }, "cookies listados");
        Check(await Ask("storage", new { tab = site.Id }) is { } storage && storage["local"] is not null, "armazenamento do site lido");
        Check((string?)(await Ask("page", new { tab = site.Id }))?["html"] is { Length: > 1000 }, "HTML da página lido");
        Check(await Ask("fetch", new { url = "https://exemplo.com/segredo" }) is null, "consulta fora da lista é recusada");

        w.SelectTab(site);
        w.Security.Open();
        await WaitLoaded(15000);
        await Wait(3000);
        var panel = w.SelectedTab!;
        var title = panel.Core is { } pc ? await pc.ExecuteScriptAsync("document.querySelector('main h2')?.textContent") : "null";
        Check(panel.IsPanel && title is not ("null" or "\"\""), $"painel aberto ({title})");
        Shot("23-painel-resumo");
        foreach (var (id, shot) in new[] { ("trafego", "24-painel-trafego"), ("rastreadores", "25-painel-rastreadores"), ("cookies", "26-painel-cookies"), ("guardado", "27-painel-guardado"), ("protecoes", "28-painel-protecoes"), ("raiox", "29-painel-raio-x"), ("osint", "30-painel-investigar"), ("execucao", "31-painel-execucao") })
        {
            await panel.Core!.ExecuteScriptAsync($"document.querySelector('nav [data-id={id}]').click()");
            await Wait(1500);
            var failed = await panel.Core!.ExecuteScriptAsync("document.querySelector('main > .warn')?.textContent ?? ''");
            Check(failed == "\"\"", $"seção {id} abriu {failed}");
            Shot(shot);
        }

        // Extensão de verdade: baixa da Chrome Web Store, confere a assinatura e carrega.
        const string ublock = "ddkjiahejlhfcafbddmgiahcphecmpfh";
        w.NewTab("https://chromewebstore.google.com/detail/ublock-origin-lite/" + ublock);
        await WaitLoaded(30000);
        await Wait(3000);
        Check(w.StoreButton.IsVisible, "botão Adicionar ao Ágora aparece na página da loja");
        Shot("32-chrome-web-store");
        w.Security.ConfirmForTest = false;
        Check(await w.Security.Extensions.InstallAsync(ublock) is null, "recusar a permissão não instala");
        w.Security.ConfirmForTest = true;
        var name = await w.Security.Extensions.InstallAsync(ublock);
        var installed = (await w.Security.Extensions.ListAsync()).FirstOrDefault(e => (string?)e!["id"] == ublock);
        Check(name is not null && installed is not null && (bool)installed["enabled"]!, $"extensão da Chrome Web Store instalada ({name} {installed?["version"]})");
        w.Security.Open("extensoes");
        await WaitLoaded(15000);
        await Wait(2500);
        Shot("33-painel-extensoes");
        if (await w.Security.Extensions.RunAsync(ublock, "open") is { } popup)
        {
            w.NewTab(popup);
            await WaitLoaded(15000);
            await Wait(1500);
            Check(w.SelectedTab?.Url.StartsWith("chrome-extension://", StringComparison.Ordinal) == true, $"janela da extensão abriu ({w.SelectedTab?.Url})");
            Shot("34-extensao-aberta");
        }
        Note("removendo a extensão com a janela dela aberta");
        await w.Security.Extensions.RunAsync(ublock, "remove");
        Note("remoção terminou");
        Check((await w.Security.Extensions.ListAsync()).All(e => (string?)e!["id"] != ublock), "extensão removida");
        foreach (var t in w.Tabs.Where(t => t.IsPanel).ToList()) w.CloseTab(t);
        await Wait(500);
        Check(!log.Recording, "fechar o painel desliga o registro");

        // Desligar e religar o escudo depois que a aba que o instalou já fechou.
        async Task<string> AdAsync(BrowserTab tab) => await tab.Core!.CallDevToolsProtocolMethodAsync("Runtime.evaluate",
            """{"awaitPromise":true,"returnByValue":true,"expression":"fetch('https://securepubads.g.doubleclick.net/tag/js/gpt.js',{mode:'no-cors'}).then(()=>'passou',()=>'barrado')"}""");
        w.CloseAllTabs(privateOnly: false);
        w.NewTab("https://example.com/");
        await WaitLoaded(20000);
        var probe = w.SelectedTab!;
        Check((await AdAsync(probe)).Contains("barrado", StringComparison.Ordinal), "anúncio barrado com o escudo ligado");
        w.Services.Settings.AdBlockEnabled = false;
        await w.Shield.ApplyAsync();
        Check((await AdAsync(probe)).Contains("passou", StringComparison.Ordinal), "escudo desligado deixa passar");
        w.Services.Settings.AdBlockEnabled = true;
        await w.Shield.ApplyAsync();
        var again = await AdAsync(probe);
        for (var i = 0; i < 10 && !again.Contains("barrado", StringComparison.Ordinal); i++)
        {
            Note($"escudo religado ainda deixa passar ({i})");
            await Wait(500);
            again = await AdAsync(probe);
        }
        Check(w.Shield.Active && again.Contains("barrado", StringComparison.Ordinal), "escudo religado volta a barrar");
        w.NewTab("https://g1.globo.com/", isPrivate: true);
        await WaitLoaded(30000);
        await Wait(3000);
        Check(w.SelectedTab is { HasRequestFilter: true, Blocked: > 0 }, $"aba privada continua bloqueando ({w.SelectedTab?.Blocked})");
    }

    private void Note(string text)
    {
        _log.AppendLine("INFO  " + text);
        Flush();
    }

    private void Check(bool ok, string what)
    {
        if (!ok) _failures++;
        _log.AppendLine((ok ? "OK    " : "FALHA ") + what);
        Flush();
    }

    /// <summary>Grava a cada linha: se o processo cair, o log mostra até onde foi.</summary>
    private void Flush()
    {
        try { File.WriteAllText(Path.Combine(outDir, "selftest.log"), _log.ToString()); } catch (IOException) { }
    }

    private static Task Wait(int ms) => Task.Delay(ms);

    private async Task WaitLoaded(int timeoutMs)
    {
        var start = Environment.TickCount64;
        await Task.Delay(500);
        while (w.SelectedTab?.IsLoading == true && Environment.TickCount64 - start < timeoutMs) await Task.Delay(200);
    }

    /// <summary>Copia a área da janela na tela: pega popups e a superfície do WebView2, que RenderTargetBitmap não vê.</summary>
    /// <summary>Espera a transição terminar e registra duração e quadros.</summary>
    private async Task WaitFlight(string what)
    {
        var clock = System.Diagnostics.Stopwatch.StartNew();
        while (w.Flight.IsFlying && clock.ElapsedMilliseconds < 3000) await Wait(10);
        Check(!w.Flight.IsFlying, $"{what}: {clock.ElapsedMilliseconds} ms, {w.Flight.Frames} quadros");
    }

    private void Shot(string name)
    {
        try
        {
            var hwnd = new WindowInteropHelper(w).Handle;
            NativeMethods.SetForegroundWindow(hwnd);
            NativeMethods.GetWindowRect(hwnd, out var r);
            int width = r.Right - r.Left, height = r.Bottom - r.Top;
            var screen = NativeMethods.GetDC(0);
            var mem = NativeMethods.CreateCompatibleDC(screen);
            var bmp = NativeMethods.CreateCompatibleBitmap(screen, width, height);
            var old = NativeMethods.SelectObject(mem, bmp);
            NativeMethods.BitBlt(mem, 0, 0, width, height, screen, r.Left, r.Top, NativeMethods.SrcCopy | NativeMethods.CaptureBlt);
            NativeMethods.SelectObject(mem, old);
            var source = Imaging.CreateBitmapSourceFromHBitmap(bmp, 0, Int32Rect.Empty, BitmapSizeOptions.FromEmptyOptions());
            NativeMethods.DeleteObject(bmp);
            NativeMethods.DeleteDC(mem);
            NativeMethods.ReleaseDC(0, screen);
            var enc = new PngBitmapEncoder();
            enc.Frames.Add(BitmapFrame.Create(source));
            using var fs = File.Create(Path.Combine(outDir, name + ".png"));
            enc.Save(fs);
            _log.AppendLine($"SHOT  {name}.png ({width}x{height})");
        }
        catch (Exception e)
        {
            _log.AppendLine($"SHOT  {name} falhou: {e.Message}");
        }
    }
}
