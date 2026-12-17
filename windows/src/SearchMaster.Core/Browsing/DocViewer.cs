using System.Reflection;
using System.Security.Cryptography;
using System.Text;

namespace SearchMaster.Core.Browsing;

/// <summary>
/// Word, PowerPoint, ODT e Markdown: o WebView2 não exibe (baixa ou mostra texto cru). O arquivo vai em
/// base64 para uma cópia de docviewer.html (recurso embutido) e a aba abre essa página local. A
/// renderização é JavaScript na própria página; nada sai do computador. A CSP só libera o script dela.
/// </summary>
public static class DocViewer
{
    public const string Placeholder = "__SM_DOC__";
    public const long MaxBytes = 80L * 1024 * 1024;

    private static readonly HashSet<string> Extensions = new(StringComparer.OrdinalIgnoreCase)
    {
        ".docx", ".docm", ".dotx", ".dotm",
        ".pptx", ".pptm", ".ppsx", ".ppsm", ".potx", ".potm",
        ".odt", ".ott",
        ".md", ".markdown", ".mdown", ".mkd", ".mkdn", ".mdwn", ".rmd",
        ".doc", ".ppt", ".pps",
    };

    private static readonly Lazy<string> TemplateText = new(() =>
    {
        using var s = typeof(DocViewer).Assembly.GetManifestResourceStream("SearchMaster.Core.docviewer.html")
            ?? throw new InvalidOperationException("docviewer.html não embutido");
        using var r = new StreamReader(s, Encoding.UTF8);
        return r.ReadToEnd();
    });

    /// <summary>Página do visualizador ainda sem documento (para testes e diagnóstico).</summary>
    public static string Template => TemplateText.Value;

    public static bool IsDocument(string? pathOrName) =>
        !string.IsNullOrEmpty(pathOrName) && Extensions.Contains(Path.GetExtension(pathOrName));

    /// <summary>HTML completo com o documento embutido.</summary>
    public static string BuildPage(ReadOnlySpan<byte> bytes, string fileName)
    {
        var template = Template;
        var at = template.IndexOf(Placeholder, StringComparison.Ordinal);
        if (at < 0) throw new InvalidOperationException("docviewer.html sem marcador");
        var sb = new StringBuilder(template.Length + bytes.Length * 4 / 3 + 256);
        sb.Append(template, 0, at);
        sb.Append("{\"name\":").Append(JsonString(fileName)).Append(",\"data\":\"").Append(Convert.ToBase64String(bytes)).Append("\"}");
        sb.Append(template, at + Placeholder.Length, template.Length - at - Placeholder.Length);
        return sb.ToString();
    }

    /// <summary>
    /// Gera a página em <paramref name="cacheDir"/> e devolve o caminho. Mesmo conteúdo, mesmo arquivo
    /// (hash no nome): reabrir não acumula cópias. Páginas com mais de 7 dias são apagadas.
    /// </summary>
    public static string Render(string sourcePath, string cacheDir)
    {
        var info = new FileInfo(sourcePath);
        if (info.Length > MaxBytes) throw new IOException($"Arquivo maior que {MaxBytes / (1024 * 1024)} MB");
        var bytes = File.ReadAllBytes(sourcePath);
        Directory.CreateDirectory(cacheDir);
        Cleanup(cacheDir);
        var hash = Convert.ToHexStringLower(SHA256.HashData(bytes).AsSpan(0, 6));
        var name = info.Name;
        var safe = string.Concat(Path.GetFileNameWithoutExtension(name).Select(c => Path.GetInvalidFileNameChars().Contains(c) ? '_' : c));
        if (safe.Length > 80) safe = safe[..80];
        var target = Path.Combine(cacheDir, $"{safe}-{hash}.html");
        File.WriteAllText(target, BuildPage(bytes, name), new UTF8Encoding(false));
        return target;
    }

    private static void Cleanup(string dir)
    {
        var limit = DateTime.UtcNow.AddDays(-7);
        foreach (var f in Directory.EnumerateFiles(dir, "*.html"))
        {
            try
            {
                if (File.GetLastWriteTimeUtc(f) < limit) File.Delete(f);
            }
            catch (IOException) { }
            catch (UnauthorizedAccessException) { }
        }
    }

    /// <summary>String JSON segura dentro de &lt;script&gt;: &lt; &gt; &amp; viram \u.</summary>
    internal static string JsonString(string s)
    {
        var sb = new StringBuilder(s.Length + 2).Append('"');
        foreach (var c in s)
        {
            switch (c)
            {
                case '"': sb.Append("\\\""); break;
                case '\\': sb.Append("\\\\"); break;
                default:
                    if (c < ' ' || c is '<' or '>' or '&' or '\u2028' or '\u2029') sb.Append("\\u").Append(((int)c).ToString("x4", System.Globalization.CultureInfo.InvariantCulture));
                    else sb.Append(c);
                    break;
            }
        }
        return sb.Append('"').ToString();
    }
}
