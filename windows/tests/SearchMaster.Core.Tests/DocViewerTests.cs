using System.Text;
using System.Text.Json;
using SearchMaster.Core.Browsing;

namespace SearchMaster.Core.Tests;

public class DocumentViewerTests
{
    [Theory]
    [InlineData(@"C:\a\relatorio.docx", true)]
    [InlineData(@"C:\a\Slides.PPTX", true)]
    [InlineData("README.md", true)]
    [InlineData("texto.odt", true)]
    [InlineData("antigo.doc", true)]
    [InlineData("a.pdf", false)]
    [InlineData("index.html", false)]
    [InlineData("md", false)]
    [InlineData(null, false)]
    public void Reconhece_documentos(string? path, bool expected) => Assert.Equal(expected, DocViewer.IsDocument(path));

    [Fact]
    public void Embute_o_arquivo_no_marcador_com_nome_escapado()
    {
        var bytes = Encoding.UTF8.GetBytes("# Olá");
        var html = DocViewer.BuildPage(bytes, "</script><b>x.md");
        Assert.DoesNotContain(DocViewer.Placeholder, html, StringComparison.Ordinal);
        Assert.DoesNotContain("</script><b>", html, StringComparison.Ordinal);
        const string open = "<script type=\"application/json\" id=\"sm-doc\">";
        var start = html.IndexOf(open, StringComparison.Ordinal) + open.Length;
        var json = html[start..html.IndexOf("</script>", start, StringComparison.Ordinal)];
        using var doc = JsonDocument.Parse(json);
        Assert.Equal("</script><b>x.md", doc.RootElement.GetProperty("name").GetString());
        Assert.Equal(bytes, Convert.FromBase64String(doc.RootElement.GetProperty("data").GetString()!));
    }

    [Fact]
    public void Template_tem_csp_sem_unsafe_inline_para_script()
    {
        var t = DocViewer.Template;
        Assert.Contains("Content-Security-Policy", t, StringComparison.Ordinal);
        Assert.Contains("script-src 'sha256-", t, StringComparison.Ordinal);
        Assert.Contains("default-src 'none'", t, StringComparison.Ordinal);
    }

    [Fact]
    public void Render_grava_no_cache_e_reaproveita_o_mesmo_arquivo()
    {
        var dir = Path.Combine(Path.GetTempPath(), "sm-docviewer-test-" + Guid.NewGuid().ToString("N")[..8]);
        var src = Path.Combine(dir, "notas.md");
        Directory.CreateDirectory(dir);
        File.WriteAllText(src, "# Notas");
        try
        {
            var a = DocViewer.Render(src, Path.Combine(dir, "cache"));
            var b = DocViewer.Render(src, Path.Combine(dir, "cache"));
            Assert.Equal(a, b);
            Assert.EndsWith(".html", a, StringComparison.Ordinal);
            Assert.StartsWith("notas-", Path.GetFileName(a), StringComparison.Ordinal);
        }
        finally
        {
            Directory.Delete(dir, true);
        }
    }
}
