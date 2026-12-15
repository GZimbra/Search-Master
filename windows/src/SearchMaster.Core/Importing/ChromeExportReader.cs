using System.IO.Compression;
using System.Text;

namespace SearchMaster.Core.Importing;

/// <summary>
/// Ponto de entrada para arquivos escolhidos pelo usuário. Descobre o formato pelo conteúdo:
/// zip do Google Takeout, HTML de favoritos, CSV de senhas ou JSON de histórico avulso.
/// Limites contra zip bomb: <see cref="MaxEntryBytes"/> por arquivo e <see cref="MaxZipEntries"/> entradas.
/// </summary>
public sealed class ChromeExportReader(
    long maxEntryBytes = ChromeExportReader.DefaultMaxEntryBytes,
    int maxZipEntries = ChromeExportReader.DefaultMaxZipEntries,
    int maxVisits = ChromeExportReader.DefaultMaxVisits)
{
    public const long DefaultMaxEntryBytes = 128L * 1024 * 1024;
    public const int DefaultMaxZipEntries = 10_000;
    public const int DefaultMaxVisits = 200_000;
    private const int SniffBytes = 4096;
    private static readonly byte[] ZipMagic = [0x50, 0x4B, 0x03, 0x04];
    private static readonly HashSet<string> ZipCandidates = [".html", ".json", ".csv"];

    public long MaxEntryBytes => maxEntryBytes;
    public int MaxZipEntries => maxZipEntries;

    public ImportBatch ReadFile(string path)
    {
        using var fs = File.OpenRead(path);
        return Read(fs, Path.GetFileName(path));
    }

    public ImportBatch Read(Stream input, string name = "arquivo")
    {
        var buffered = new BufferedStream(input, 64 * 1024);
        var head = Peek(buffered, SniffBytes, out var replay);
        if (head.AsSpan().StartsWith(ZipMagic)) return ReadZip(replay);
        return ReadSingle(replay, Encoding.UTF8.GetString(head), name);
    }

    private ImportBatch ReadZip(Stream input)
    {
        using var zip = new ZipArchive(input, ZipArchiveMode.Read, leaveOpen: true);
        if (zip.Entries.Count > maxZipEntries) throw new ImportException("Zip com entradas demais");
        var total = ImportBatch.Empty;
        var found = false;
        foreach (var entry in zip.Entries)
        {
            if (entry.FullName.EndsWith('/') || !ZipCandidates.Contains(Path.GetExtension(entry.Name).ToLowerInvariant())) continue;
            if (entry.Length > maxEntryBytes) throw new ImportTooLargeException($"{entry.Name} passa de {maxEntryBytes / (1024 * 1024)} MB");
            try
            {
                using var s = entry.Open();
                var head = Peek(s, SniffBytes, out var replay);
                total += ReadSingle(replay, Encoding.UTF8.GetString(head), entry.Name);
                found = true;
            }
            catch (ImportTooLargeException) { throw; }
            catch (ImportException) { /* Autofill.json e afins: ignorados. */ }
        }
        if (!found) throw new ImportException("Nenhum favorito, histórico ou senha encontrado no zip");
        return total;
    }

    private ImportBatch ReadSingle(Stream input, string head, string name)
    {
        var limited = new LimitedStream(input, maxEntryBytes, name);
        if (TakeoutHistoryParser.LooksLikeHistory(head)) return TakeoutHistoryParser.Parse(limited, maxVisits);
        if (NetscapeBookmarkParser.LooksLikeBookmarks(head)) return NetscapeBookmarkParser.Parse(ReadText(limited));
        if (PasswordCsvParser.LooksLikePasswords(head)) return PasswordCsvParser.Parse(ReadText(limited));
        throw new ImportException($"Formato não reconhecido: {name}");
    }

    private static string ReadText(Stream s)
    {
        using var reader = new StreamReader(s, Encoding.UTF8, detectEncodingFromByteOrderMarks: true, leaveOpen: true);
        return reader.ReadToEnd();
    }

    /// <summary>Lê até <paramref name="size"/> bytes e devolve um stream que reentrega esses bytes antes do resto.</summary>
    private static byte[] Peek(Stream input, int size, out Stream replay)
    {
        var buf = new byte[size];
        var n = 0;
        while (n < size)
        {
            var r = input.Read(buf, n, size - n);
            if (r <= 0) break;
            n += r;
        }
        var head = buf[..n];
        replay = new PrefixedStream(head, input);
        return head;
    }

    private sealed class PrefixedStream(byte[] prefix, Stream rest) : Stream
    {
        private int _pos;
        public override bool CanRead => true;
        public override bool CanSeek => false;
        public override bool CanWrite => false;
        public override long Length => throw new NotSupportedException();
        public override long Position { get => throw new NotSupportedException(); set => throw new NotSupportedException(); }
        public override void Flush() { }
        public override int Read(byte[] buffer, int offset, int count)
        {
            if (_pos < prefix.Length)
            {
                var n = Math.Min(count, prefix.Length - _pos);
                Array.Copy(prefix, _pos, buffer, offset, n);
                _pos += n;
                return n;
            }
            return rest.Read(buffer, offset, count);
        }
        public override long Seek(long offset, SeekOrigin origin) => throw new NotSupportedException();
        public override void SetLength(long value) => throw new NotSupportedException();
        public override void Write(byte[] buffer, int offset, int count) => throw new NotSupportedException();
    }

    private sealed class LimitedStream(Stream inner, long max, string name) : Stream
    {
        private long _total;
        public override bool CanRead => true;
        public override bool CanSeek => false;
        public override bool CanWrite => false;
        public override long Length => throw new NotSupportedException();
        public override long Position { get => throw new NotSupportedException(); set => throw new NotSupportedException(); }
        public override void Flush() { }
        public override int Read(byte[] buffer, int offset, int count)
        {
            var n = inner.Read(buffer, offset, count);
            _total += n;
            if (_total > max) throw new ImportTooLargeException($"{name} passa de {max / (1024 * 1024)} MB");
            return n;
        }
        public override long Seek(long offset, SeekOrigin origin) => throw new NotSupportedException();
        public override void SetLength(long value) => throw new NotSupportedException();
        public override void Write(byte[] buffer, int offset, int count) => throw new NotSupportedException();
    }
}
