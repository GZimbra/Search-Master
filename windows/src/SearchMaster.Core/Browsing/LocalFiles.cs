namespace SearchMaster.Core.Browsing;

/// <summary>Arquivos locais: caminho do Windows/UNC ou file:// → URL file:// canônica.</summary>
public static class LocalFiles
{
    /// <summary>Extensões que abrem na aba: o WebView2 exibe direto, e .docx/.pptx/.odt/.md passam pelo <see cref="DocViewer"/>.</summary>
    public static IReadOnlyList<string> ViewableExtensions { get; } =
    [
        ".pdf", ".docx", ".pptx", ".ppsx", ".odt", ".markdown", ".html", ".htm", ".shtml", ".xhtml", ".xht", ".mht", ".mhtml", ".svg", ".xml", ".json", ".txt", ".md", ".log", ".csv",
        ".png", ".jpg", ".jpeg", ".gif", ".webp", ".avif", ".bmp", ".ico", ".mp4", ".webm", ".mp3", ".wav", ".ogg", ".m4a",
    ];

    /// <summary>Filtro do diálogo "Abrir arquivo".</summary>
    public const string OpenDialogFilter =
        "Documentos e páginas|*.pdf;*.docx;*.pptx;*.ppsx;*.odt;*.md;*.markdown;*.html;*.htm;*.shtml;*.xhtml;*.mht;*.mhtml;*.svg;*.xml;*.json;*.txt;*.csv" +
        "|PDF (*.pdf)|*.pdf|Word, PowerPoint, ODT e Markdown|*.docx;*.pptx;*.ppsx;*.odt;*.md;*.markdown|Páginas HTML|*.html;*.htm;*.shtml;*.xhtml;*.mht;*.mhtml" +
        "|Imagens|*.png;*.jpg;*.jpeg;*.gif;*.webp;*.avif;*.bmp;*.svg;*.ico|Áudio e vídeo|*.mp4;*.webm;*.mp3;*.wav;*.ogg;*.m4a" +
        "|Todos os arquivos|*.*";

    public static bool IsFileUrl(string? url) => url?.StartsWith("file:", StringComparison.OrdinalIgnoreCase) == true;

    /// <summary>
    /// "C:\x\a b.pdf", "\\srv\share\x.html", "file:///C:/x.pdf" ou o caminho entre aspas → "file:///C:/x/a%20b.pdf".
    /// Não toca no disco: quem chama decide se o arquivo precisa existir.
    /// </summary>
    public static bool TryToFileUrl(string input, out string url)
    {
        url = "";
        var s = input.Trim();
        if (s.Length >= 2 && s[0] == '"' && s[^1] == '"') s = s[1..^1].Trim();
        if (s.Length < 3) return false;

        if (IsFileUrl(s))
        {
            if (!Uri.TryCreate(s, UriKind.Absolute, out var fu) || !fu.IsFile) return false;
            url = fu.AbsoluteUri;
            return true;
        }

        var isDrivePath = char.IsAsciiLetter(s[0]) && s[1] == ':' && (s[2] == '\\' || s[2] == '/');
        var isUnc = s.StartsWith(@"\\", StringComparison.Ordinal) && s.Length > 2 && s[2] != '\\' && s[2] != '?' && s[2] != '.';
        if (!isDrivePath && !isUnc) return false;
        if (!Uri.TryCreate(s.Replace('/', '\\'), UriKind.Absolute, out var u) || !u.IsFile) return false;
        url = u.AbsoluteUri;
        return true;
    }

    /// <summary>file:///C:/x/a%20b.pdf → "C:\x\a b.pdf". Null se não for arquivo local.</summary>
    public static string? ToLocalPath(string? url)
    {
        if (!IsFileUrl(url) || !Uri.TryCreate(url, UriKind.Absolute, out var u) || !u.IsFile) return null;
        return u.IsUnc ? $@"\\{u.Host}{Uri.UnescapeDataString(u.AbsolutePath).Replace('/', '\\')}" : Uri.UnescapeDataString(u.AbsolutePath).TrimStart('/').Replace('/', '\\');
    }

    /// <summary>Nome do arquivo para título/aba ("relatorio.pdf").</summary>
    public static string FileName(string url)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var u)) return url;
        var path = Uri.UnescapeDataString(u.AbsolutePath).TrimEnd('/');
        var i = path.LastIndexOf('/');
        var name = i >= 0 ? path[(i + 1)..] : path;
        return name.Length > 0 ? name : (u.Host.Length > 0 ? u.Host : url);
    }
}
