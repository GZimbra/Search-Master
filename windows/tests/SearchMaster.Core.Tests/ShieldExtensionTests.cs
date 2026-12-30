using System.Text.Json.Nodes;
using SearchMaster.Core.AdBlock;

namespace SearchMaster.Core.Tests;

public sealed class ShieldExtensionTests : IDisposable
{
    private readonly string _root = Path.Combine(Path.GetTempPath(), "agora-escudo-" + Guid.NewGuid().ToString("N"));

    public void Dispose()
    {
        if (Directory.Exists(_root)) Directory.Delete(_root, recursive: true);
    }

    private static JsonNode Read(string folder, string file) => JsonNode.Parse(File.ReadAllText(Path.Combine(folder, file)))!;

    [Fact]
    public void Ad_rules_block_only_third_parties_and_keep_exceptions()
    {
        var list = HostBlocklist.Parse(new StringReader("0.0.0.0 Ads.com\n0.0.0.0 sub.ads.com\n0.0.0.0 x.track.net\n0.0.0.0 anúncio.com"), ["accounts.google.com"]);
        var rules = Read(ShieldExtension.Ads(list, "v1").Write(_root), "rules.json").AsArray();

        var allow = rules.Single(r => (string?)r!["action"]!["type"] == "allow")!;
        var block = rules.Single(r => (string?)r!["action"]!["type"] == "block")!;
        Assert.True((int)allow["priority"]! > (int)block["priority"]!);
        Assert.Equal("accounts.google.com", (string?)allow["condition"]!["requestDomains"]!.AsArray().Single());
        Assert.Equal("thirdParty", (string?)block["condition"]!["domainType"]);
        // Subdomínio já coberto e nome fora do ASCII saem; o segundo invalidaria a regra inteira.
        Assert.Equal(["ads.com", "x.track.net"], block["condition"]!["requestDomains"]!.AsArray().Select(d => (string)d!));
    }

    [Fact]
    public void New_list_gets_new_folder_and_name_but_same_id()
    {
        var list = new HostBlocklist(["ads.com"]);
        var (old, next) = (ShieldExtension.Ads(list, "v1"), ShieldExtension.Ads(list, "v2"));
        var (a, b) = (old.Write(_root), next.Write(_root));

        Assert.Equal(old.Id, next.Id);
        Assert.NotEqual(old.Name, next.Name);
        Assert.NotEqual(a, b);
        next.Prune(_root, b);
        Assert.False(Directory.Exists(a));
        Assert.True(File.Exists(Path.Combine(b, "manifest.json")));
    }

    [Fact]
    public void Id_follows_chromium_format_and_is_recognized()
    {
        var gpc = ShieldExtension.Gpc();
        Assert.True(gpc.Id.Length == 32 && gpc.Id.All(c => c is >= 'a' and <= 'p'));
        Assert.True(ShieldExtension.IsOwn(gpc.Id));
        Assert.False(ShieldExtension.IsOwn("ddkjiahejlhfcafbddmgiahcphecmpfh"));
        Assert.Equal("Sec-GPC", (string?)Read(gpc.Write(_root), "rules.json")[0]!["action"]!["requestHeaders"]![0]!["header"]);
    }
}
