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

            await w.ShowTabsOverviewAsync();
            await Wait(1200);
            Check(w.Tabs.Count == 3, $"3 abas abertas ({w.Tabs.Count})");
            Shot("06-abas");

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

    private void Check(bool ok, string what)
    {
        if (!ok) _failures++;
        _log.AppendLine((ok ? "OK    " : "FALHA ") + what);
    }

    private static Task Wait(int ms) => Task.Delay(ms);

    private async Task WaitLoaded(int timeoutMs)
    {
        var start = Environment.TickCount64;
        await Task.Delay(500);
        while (w.SelectedTab?.IsLoading == true && Environment.TickCount64 - start < timeoutMs) await Task.Delay(200);
    }

    /// <summary>Copia a área da janela na tela: pega popups e a superfície do WebView2, que RenderTargetBitmap não vê.</summary>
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
