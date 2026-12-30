using System.Buffers.Binary;
using System.IO.Compression;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace SearchMaster.Core.Security;

/// <summary>
/// Pacote .crx (versão 3) da Chrome Web Store. A assinatura é conferida contra o ID da extensão antes de
/// extrair: o ID é o hash da chave do autor, então um pacote trocado no caminho não passa.
/// </summary>
public static partial class CrxPackage
{
    private const long MaxExtracted = 500L * 1024 * 1024;
    private const int MaxFiles = 20_000;

    [GeneratedRegex("(?<![a-p])[a-p]{32}(?![a-p])")]
    private static partial Regex IdPattern();

    /// <summary>ID dentro de um link da loja, ou o próprio ID. Null se não houver.</summary>
    public static string? IdFrom(string? text)
    {
        if (string.IsNullOrWhiteSpace(text)) return null;
        text = text.Trim();
        if (text.Length == 32) return IdPattern().IsMatch(text) ? text : null;
        if (!Uri.TryCreate(text, UriKind.Absolute, out var u) || u.Scheme != Uri.UriSchemeHttps) return null;
        if (u.Host is not ("chromewebstore.google.com" or "chrome.google.com") || !u.AbsolutePath.Contains("/detail/", StringComparison.Ordinal)) return null;
        var m = IdPattern().Match(u.AbsolutePath);
        return m.Success ? m.Value : null;
    }

    public static Uri DownloadUrl(string id, string chromiumVersion) => new(
        "https://clients2.google.com/service/update2/crx?response=redirect&acceptformat=crx3&prodversion=" + Uri.EscapeDataString(chromiumVersion)
        + "&x=" + Uri.EscapeDataString($"id={id}&uc"));

    /// <summary>Confere e extrai para <paramref name="folder"/> (vazia). Lança InvalidDataException se algo não bater.</summary>
    public static void Extract(byte[] crx, string expectedId, string folder)
    {
        var (key, zipStart) = Verify(crx, expectedId);
        var root = Path.GetFullPath(folder) + Path.DirectorySeparatorChar;
        using var zip = new ZipArchive(new MemoryStream(crx, zipStart, crx.Length - zipStart), ZipArchiveMode.Read);
        if (zip.Entries.Count > MaxFiles) throw new InvalidDataException("O pacote tem arquivos demais.");
        long total = 0;
        foreach (var entry in zip.Entries)
        {
            var name = entry.FullName.Replace('\\', '/');
            // _metadata é da loja; o Chromium recusa pastas reservadas numa extensão descompactada.
            if (name.EndsWith('/') || name.StartsWith("_metadata/", StringComparison.Ordinal)) continue;
            var target = Path.GetFullPath(Path.Combine(root, name));
            if (!target.StartsWith(root, StringComparison.Ordinal) || name.Contains(':', StringComparison.Ordinal))
                throw new InvalidDataException("O pacote tenta gravar fora da pasta dele.");
            Directory.CreateDirectory(Path.GetDirectoryName(target)!);
            using var source = entry.Open();
            using var file = File.Create(target);
            var buffer = new byte[81920];
            for (int read; (read = source.Read(buffer)) > 0;)
            {
                total += read;
                if (total > MaxExtracted) throw new InvalidDataException("O pacote é grande demais.");
                file.Write(buffer.AsSpan(0, read));
            }
        }
        KeepId(Path.Combine(root, "manifest.json"), key);
    }

    /// <summary>Sem "key" no manifesto o Chromium inventa outro ID a partir da pasta e a extensão perde os dados.</summary>
    private static void KeepId(string path, byte[] key)
    {
        if (!File.Exists(path)) throw new InvalidDataException("O pacote não tem manifesto.");
        var manifest = ExtensionManifest.ParseJson(File.ReadAllText(path)) ?? throw new InvalidDataException("O manifesto da extensão está danificado.");
        manifest["key"] = Convert.ToBase64String(key);
        File.WriteAllText(path, manifest.ToJsonString(new JsonSerializerOptions { WriteIndented = true }));
    }

    private static (byte[] Key, int ZipStart) Verify(byte[] crx, string expectedId)
    {
        var data = crx.AsSpan();
        if (data.Length < 16 || !data[..4].SequenceEqual("Cr24"u8)) throw new InvalidDataException("O arquivo baixado não é uma extensão do Chrome.");
        if (BinaryPrimitives.ReadUInt32LittleEndian(data[4..]) != 3) throw new InvalidDataException("Formato de extensão antigo, sem assinatura aceita.");
        var headerSize = BinaryPrimitives.ReadUInt32LittleEndian(data[8..]);
        if (headerSize > data.Length - 12) throw new InvalidDataException("O pacote está incompleto.");
        var header = data.Slice(12, (int)headerSize);
        var zipStart = 12 + (int)headerSize;

        byte[] signed = [];
        var proofs = new List<(byte[] Key, byte[] Signature)>();
        foreach (var (field, value) in Fields(header))
        {
            if (field == 10000) signed = value;
            if (field != 2) continue; // sha256_with_rsa
            byte[] key = [], signature = [];
            foreach (var (f, v) in Fields(value))
            {
                if (f == 1) key = v;
                if (f == 2) signature = v;
            }
            proofs.Add((key, signature));
        }

        var owner = proofs.FirstOrDefault(p => IdOf(p.Key) == expectedId);
        if (owner.Key is null) throw new InvalidDataException("O pacote não pertence à extensão pedida.");
        using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        hash.AppendData("CRX3 SignedData\0"u8);
        var size = new byte[4];
        BinaryPrimitives.WriteUInt32LittleEndian(size, (uint)signed.Length);
        hash.AppendData(size);
        hash.AppendData(signed);
        hash.AppendData(data[zipStart..]);
        using var rsa = RSA.Create();
        try
        {
            rsa.ImportSubjectPublicKeyInfo(owner.Key, out _);
            if (rsa.VerifyHash(hash.GetHashAndReset(), owner.Signature, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1)) return (owner.Key, zipStart);
        }
        catch (CryptographicException)
        {
            // Chave malformada: cai na recusa abaixo.
        }
        throw new InvalidDataException("A assinatura da extensão não confere. O pacote foi alterado.");
    }

    /// <summary>ID = 16 primeiros bytes do SHA-256 da chave, com 0-f escrito como a-p.</summary>
    public static string IdOf(byte[] publicKey)
    {
        var hash = SHA256.HashData(publicKey);
        return string.Create(32, hash, (chars, h) =>
        {
            for (var i = 0; i < 16; i++)
            {
                chars[i * 2] = (char)('a' + (h[i] >> 4));
                chars[i * 2 + 1] = (char)('a' + (h[i] & 15));
            }
        });
    }

    /// <summary>Campos length-delimited de uma mensagem protobuf; é tudo que o cabeçalho do CRX3 usa.</summary>
    private static List<(int Field, byte[] Value)> Fields(ReadOnlySpan<byte> data)
    {
        var list = new List<(int, byte[])>();
        var at = 0;
        while (at < data.Length)
        {
            var tag = Varint(data, ref at);
            if ((tag & 7) != 2) throw new InvalidDataException("O cabeçalho do pacote está danificado.");
            var size = Varint(data, ref at);
            if (size > (ulong)(data.Length - at)) throw new InvalidDataException("O cabeçalho do pacote está danificado.");
            list.Add(((int)(tag >> 3), data.Slice(at, (int)size).ToArray()));
            at += (int)size;
        }
        return list;
    }

    private static ulong Varint(ReadOnlySpan<byte> data, ref int at)
    {
        ulong value = 0;
        for (var shift = 0; shift < 64 && at < data.Length; shift += 7)
        {
            var b = data[at++];
            value |= (ulong)(b & 0x7F) << shift;
            if ((b & 0x80) == 0) return value;
        }
        throw new InvalidDataException("O cabeçalho do pacote está danificado.");
    }
}
