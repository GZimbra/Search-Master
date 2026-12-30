using System.Buffers.Binary;
using System.IO.Compression;
using System.Security.Cryptography;
using System.Text;
using SearchMaster.Core.Security;

namespace SearchMaster.Core.Tests;

public sealed class SecurityTests : IDisposable
{
    private readonly string _dir = Directory.CreateTempSubdirectory("crx").FullName;

    public void Dispose() => Directory.Delete(_dir, recursive: true);

    // ================= Tráfego =================

    private static string Request(string id, string url, string type = "Script", string extra = "") =>
        $$"""{"requestId":"{{id}}","frameId":"F","type":"{{type}}","timestamp":10,"wallTime":1700000000,"documentURL":"https://site.com/","request":{"url":"{{url}}","method":"GET","headers":{} } {{extra}} }""";

    private static TrafficLog Page()
    {
        var log = new TrafficLog();
        log.Record(true, "");
        log.SetMainFrame("F");
        log.OnEvent("Network.requestWillBeSent", Request("1", "https://site.com/", "Document"), "");
        return log;
    }

    [Fact]
    public void Nothing_is_kept_until_recording_starts_and_open_page_is_partial()
    {
        var log = new TrafficLog();
        log.SetMainFrame("F");
        log.Navigating("https://site.com/");
        log.CountApi("canvas", 1, "");
        log.OnEvent("Network.requestWillBeSent", Request("1", "https://site.com/", "Document"), "");
        log.Blocked("https://ads.com/a.js", "x");
        Assert.Empty(log.Requests(0)["list"]!.AsArray());

        log.Record(true, "https://site.com/");
        Assert.True(log.Partial);
        Assert.Equal("https://site.com/", (string?)log.Context()["url"]);
        Assert.Single(log.Context()["apis"]!.AsArray());

        log.OnEvent("Network.requestWillBeSent", Request("2", "https://site.com/", "Document"), "");
        Assert.False(log.Partial);
        Assert.Single(log.Requests(0)["list"]!.AsArray());

        log.Record(false, "https://site.com/");
        Assert.Empty(log.Requests(0)["list"]!.AsArray());
    }

    [Fact]
    public void Request_gets_headers_response_and_size()
    {
        var log = Page();
        log.OnEvent("Network.requestWillBeSentExtraInfo", """{"requestId":"2","headers":{"Cookie":"a=1"}}""", "");
        log.OnEvent("Network.requestWillBeSent", Request("2", "https://cdn.com/a.js"), "");
        log.OnEvent("Network.responseReceived", """{"requestId":"2","response":{"status":200,"mimeType":"text/javascript","remoteIPAddress":"[2001:db8::1]","headers":{"Set-Cookie":"a=1\nb=2"}}}""", "");
        log.OnEvent("Network.loadingFinished", """{"requestId":"2","timestamp":10.5,"encodedDataLength":1234}""", "");

        var list = log.Requests(0)["list"]!.AsArray();
        Assert.Equal(2, list.Count);
        var full = log.Request((string)list[1]!["id"]!)!;
        Assert.Equal(200, (int)full["status"]!);
        Assert.Equal(1234, (long)full["received"]!);
        Assert.Equal(500, (double)full["duration"]!, 1);
        Assert.Equal("2001:db8::1", (string)full["ip"]!);
        Assert.Equal("Cookie", (string)full["reqHeaders"]![0]!["name"]!);
        Assert.Equal(2, full["resHeaders"]!.AsArray().Count);
        Assert.Equal("https://site.com/", (string)full["page"]!);
        Assert.True((bool)full["done"]!);
    }

    [Fact]
    public void New_page_restarts_the_log_but_iframe_does_not()
    {
        var log = Page();
        var epoch = (long)log.Requests(0)["epoch"]!;
        log.OnEvent("Network.requestWillBeSent", Request("3", "https://ad.com/frame", "Document").Replace("\"frameId\":\"F\"", "\"frameId\":\"G\""), "");
        Assert.Equal(epoch, (long)log.Requests(0)["epoch"]!);
        log.OnEvent("Network.requestWillBeSent", Request("4", "https://site.com/b", "Document"), "");
        Assert.NotEqual(epoch, (long)log.Requests(0)["epoch"]!);
        Assert.Single(log.Requests(0)["list"]!.AsArray());
    }

    [Fact]
    public void Redirect_keeps_both_steps()
    {
        var log = Page();
        log.OnEvent("Network.requestWillBeSent", Request("1", "https://www.site.com/", "Document", ""","redirectResponse":{"status":301,"headers":{}}"""), "");
        var list = log.Requests(0)["list"]!.AsArray();
        Assert.Equal([301, 0], list.Select(r => (int)r!["status"]!));
        Assert.Equal("https://www.site.com/", (string)log.Request((string)list[0]!["id"]!)!["redirect"]!);
        Assert.Equal("https://www.site.com/", log.PageUrl);
    }

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public void Blocked_request_is_one_entry_in_any_order(bool blockedFirst)
    {
        var log = Page();
        void Block() => log.Blocked("https://ads.com/x.js", "escudo");
        if (blockedFirst) Block();
        log.OnEvent("Network.requestWillBeSent", Request("5", "https://ads.com/x.js"), "");
        if (!blockedFirst) Block();
        // A resposta 403 é do próprio navegador, não do servidor.
        log.OnEvent("Network.responseReceived", """{"requestId":"5","response":{"status":403,"headers":{}}}""", "");
        var hit = Assert.Single(log.Requests(0)["list"]!.AsArray(), r => (string)r!["url"]! == "https://ads.com/x.js")!;
        Assert.True((bool)hit["blocked"]!);
        Assert.Equal(0, (int)hit["status"]!);
        Assert.Equal(0, (long)hit["sent"]!);
        Assert.Equal("script", (string)hit["type"]!);
    }

    [Fact]
    public void Same_request_id_in_another_process_is_another_request()
    {
        var log = Page();
        log.OnEvent("Network.requestWillBeSent", Request("1", "https://frame.com/a.js"), "S2");
        Assert.Equal(2, log.Requests(0)["list"]!.AsArray().Count);
    }

    [Fact]
    public void Only_changes_after_the_given_sequence_are_returned()
    {
        var log = Page();
        var seq = (long)log.Requests(0)["seq"]!;
        Assert.Empty(log.Requests(seq)["list"]!.AsArray());
        log.OnEvent("Network.loadingFailed", """{"requestId":"1","timestamp":11,"errorText":"net::ERR_FAILED"}""", "");
        Assert.Equal("net::ERR_FAILED", (string)Assert.Single(log.Requests(seq)["list"]!.AsArray())!["error"]!);
    }

    [Fact]
    public void Memory_is_limited()
    {
        var log = Page();
        for (var i = 0; i < TrafficLog.MaxRequests + 10; i++) log.OnEvent("Network.requestWillBeSent", Request("x" + i, "https://a.com/" + i), "");
        var r = log.Requests(0);
        Assert.Equal(TrafficLog.MaxRequests, r["list"]!.AsArray().Count);
        Assert.Equal(11, (int)r["dropped"]!);
    }

    // ================= Links =================

    [Theory]
    [InlineData("https://a.com/p?id=1&fbclid=x#s", "https://a.com/p?id=1#s")]
    [InlineData("https://a.com/?utm_source=x&utm_medium=y", "https://a.com/")]
    [InlineData("https://a.com/?q=a%20b", null)]
    [InlineData("https://a.com/", null)]
    public void Tracking_parameters_are_removed(string url, string? expected) => Assert.Equal(expected, LinkRules.Clean(url));

    [Theory]
    [InlineData("http://site.com/a", "https://site.com/a")]
    [InlineData("https://site.com/", null)]
    [InlineData("http://192.168.0.1/", null)]
    [InlineData("http://localhost/", null)]
    [InlineData("http://site.com:8080/", null)]
    [InlineData("http://nas.local/", null)]
    public void Http_is_upgraded_only_for_public_sites(string url, string? expected) => Assert.Equal(expected, LinkRules.ToHttps(url));

    // ================= Extensões =================

    [Theory]
    [InlineData("https://chromewebstore.google.com/detail/ublock-origin-lite/ddkjiahejlhfcafbddmgiahcphecmpfh?hl=pt", "ddkjiahejlhfcafbddmgiahcphecmpfh")]
    [InlineData("ddkjiahejlhfcafbddmgiahcphecmpfh", "ddkjiahejlhfcafbddmgiahcphecmpfh")]
    [InlineData("https://chromewebstore.google.com/search/ublock", null)]
    [InlineData("https://chromewebstore.google.com.golpe.com/detail/x/ddkjiahejlhfcafbddmgiahcphecmpfh", null)]
    [InlineData("../../ddkjiahejlhfcafbddmgiahcphecmpfh", null)]
    [InlineData(null, null)]
    public void Extension_id_comes_only_from_the_store(string? text, string? expected) => Assert.Equal(expected, CrxPackage.IdFrom(text));

    [Fact]
    public void Signed_package_is_extracted_and_keeps_its_id()
    {
        using var rsa = RSA.Create(2048);
        var key = rsa.ExportSubjectPublicKeyInfo();
        var crx = Crx(rsa, ("manifest.json", """{"manifest_version":3,"name":"__MSG_nome__","version":"1.2","default_locale":"en","permissions":["cookies"],"host_permissions":["<all_urls>"],"action":{"default_popup":"p.html"}}"""),
            ("_locales/en/messages.json", """{"Nome":{"message":"Teste"}}"""), ("_metadata/verified_contents.json", "x"));
        CrxPackage.Extract(crx, CrxPackage.IdOf(key), _dir);
        Assert.False(Directory.Exists(Path.Combine(_dir, "_metadata")));
        Assert.Contains(Convert.ToBase64String(key)[..40], File.ReadAllText(Path.Combine(_dir, "manifest.json")));
        var manifest = ExtensionManifest.Load(_dir)!;
        Assert.Equal(("Teste", "1.2", 3, "p.html"), (manifest.Name, manifest.Version, manifest.ManifestVersion, manifest.Popup));
        Assert.Equal(["Ler e alterar dados em todos os sites, inclusive senhas digitadas", "Ler e alterar cookies, inclusive os de login"],
            ExtensionPermissions.Describe(manifest.Permissions, manifest.Origins));
    }

    [Fact]
    public void Tampered_or_swapped_package_is_refused()
    {
        using var rsa = RSA.Create(2048);
        var id = CrxPackage.IdOf(rsa.ExportSubjectPublicKeyInfo());
        var crx = Crx(rsa, ("manifest.json", "{}"));
        Assert.Throws<InvalidDataException>(() => CrxPackage.Extract(crx, new string('a', 32), _dir));
        crx[^1] ^= 1;
        Assert.Throws<InvalidDataException>(() => CrxPackage.Extract(crx, id, _dir));
        Assert.Throws<InvalidDataException>(() => CrxPackage.Extract("<html>"u8.ToArray(), id, _dir));
        Assert.Empty(Directory.GetFileSystemEntries(_dir));
    }

    [Fact]
    public void Package_cannot_write_outside_its_folder()
    {
        using var rsa = RSA.Create(2048);
        var crx = Crx(rsa, ("../fora.txt", "x"));
        Assert.Throws<InvalidDataException>(() => CrxPackage.Extract(crx, CrxPackage.IdOf(rsa.ExportSubjectPublicKeyInfo()), _dir));
        Assert.False(File.Exists(Path.Combine(_dir, "..", "fora.txt")));
    }

    private static byte[] Crx(RSA rsa, params (string Name, string Text)[] files)
    {
        using var zip = new MemoryStream();
        using (var archive = new ZipArchive(zip, ZipArchiveMode.Create, leaveOpen: true))
            foreach (var (name, text) in files)
            {
                using var w = new StreamWriter(archive.CreateEntry(name).Open());
                w.Write(text);
            }
        var signed = Field(1, new byte[16]);
        var body = new List<byte>();
        body.AddRange("CRX3 SignedData\0"u8.ToArray());
        body.AddRange(Size(signed.Length));
        body.AddRange(signed);
        body.AddRange(zip.ToArray());
        var signature = rsa.SignData(body.ToArray(), HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
        byte[] header = [.. Field(2, [.. Field(1, rsa.ExportSubjectPublicKeyInfo()), .. Field(2, signature)]), .. Field(10000, signed)];
        return [.. Encoding.ASCII.GetBytes("Cr24"), .. Size(3), .. Size(header.Length), .. header, .. zip.ToArray()];
    }

    private static byte[] Size(int value)
    {
        var b = new byte[4];
        BinaryPrimitives.WriteInt32LittleEndian(b, value);
        return b;
    }

    private static byte[] Field(int number, byte[] value) => [.. Varint((uint)(number << 3 | 2)), .. Varint((uint)value.Length), .. value];

    private static List<byte> Varint(uint value)
    {
        var list = new List<byte>();
        for (; value >= 0x80; value >>= 7) list.Add((byte)(value | 0x80));
        list.Add((byte)value);
        return list;
    }
}
