using System.IO;
using System.Reflection;
using System.Text;

namespace SearchMaster.App.Services.Security;

/// <summary>Arquivos do painel, embutidos no executável.</summary>
internal static class PanelAssets
{
    private static readonly Dictionary<string, string> Names = Assembly.GetExecutingAssembly().GetManifestResourceNames()
        .Where(n => n.StartsWith("panel", StringComparison.Ordinal))
        .ToDictionary(n => n.Replace('\\', '/')["panel/".Length..], n => n);

    public static Stream? Open(string path) =>
        Names.TryGetValue(path, out var name) ? Assembly.GetExecutingAssembly().GetManifestResourceStream(name) : null;

    public static string Text(string path)
    {
        using var stream = Open(path) ?? throw new FileNotFoundException(path);
        using var reader = new StreamReader(stream, Encoding.UTF8);
        return reader.ReadToEnd();
    }

    public static string ContentType(string path) => Path.GetExtension(path) switch
    {
        ".html" => "text/html; charset=utf-8",
        ".js" => "text/javascript; charset=utf-8",
        ".css" => "text/css; charset=utf-8",
        _ => "application/octet-stream",
    };
}
