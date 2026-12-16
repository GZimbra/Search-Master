using SearchMaster.Core.AdBlock;
using SearchMaster.Core.Browsing;

namespace SearchMaster.Core.Tests;

public class BrowsingTests
{
    [Theory]
    [InlineData("github.com", "https://github.com")]
    [InlineData("localhost:8080/x", "https://localhost:8080/x")]
    [InlineData("https://a.b/c?d", "https://a.b/c?d")]
    [InlineData("about:blank", "about:blank")]
    [InlineData("   ", "about:blank")]
    [InlineData("javascript:alert(1)", "https://www.google.com/search?q=javascript%3Aalert%281%29")]
    [InlineData("file:///c:/windows", "file:///c:/windows")]
    [InlineData(@"C:\Users\Ana\Documentos\relatório final.pdf", "file:///C:/Users/Ana/Documentos/relat%C3%B3rio%20final.pdf")]
    [InlineData(@"""D:\site\index.html""", "file:///D:/site/index.html")]
    [InlineData(@"\\servidor\pasta\a.htm", "file://servidor/pasta/a.htm")]
    [InlineData("data:text/html,<b>x</b>", "https://www.google.com/search?q=data%3Atext%2Fhtml%2C%3Cb%3Ex%3C%2Fb%3E")]
    [InlineData("como fazer pão", "https://www.google.com/search?q=como%20fazer%20p%C3%A3o")]
    public void Address_input(string raw, string expected) => Assert.Equal(expected, AddressInput.ToUrl(raw, SearchEngine.Google));

    [Fact]
    public void Local_files()
    {
        Assert.Equal(@"C:\x\a b.pdf", LocalFiles.ToLocalPath("file:///C:/x/a%20b.pdf"));
        Assert.Equal(@"\\srv\share\x.html", LocalFiles.ToLocalPath("file://srv/share/x.html"));
        Assert.Null(LocalFiles.ToLocalPath("https://a.b/x.pdf"));
        Assert.Equal("a b.pdf", UrlDisplay.Host("file:///C:/x/a%20b.pdf"));
        Assert.Equal("A", UrlDisplay.Monogram("file:///C:/x/a%20b.pdf"));
        Assert.True(UrlDisplay.IsLocal("file:///C:/x.pdf"));
        Assert.False(LocalFiles.TryToFileUrl("C:", out _));
        Assert.False(LocalFiles.TryToFileUrl("github.com", out _));
    }

    [Theory]
    [InlineData("https://img.G1.globo.com/x.png?a=b", "img.g1.globo.com")]
    [InlineData("https://user:pw@ads.example.com:8443/p", "ads.example.com")]
    [InlineData("wss://live.site.io", "live.site.io")]
    [InlineData("http://[::1]:80/", "")]
    [InlineData("file:///C:/x.pdf", "")]
    [InlineData("data:text/plain,x", "")]
    [InlineData("https://a.com?x=@evil.com", "a.com")]
    public void Host_of(string url, string expected) => Assert.Equal(expected, HostNames.HostOf(url));

    [Theory]
    [InlineData("img.g1.globo.com", "globo.com")]
    [InlineData("www.uol.com.br", "uol.com.br")]
    [InlineData("news.bbc.co.uk", "bbc.co.uk")]
    [InlineData("localhost", "localhost")]
    [InlineData("github.com", "github.com")]
    [InlineData("com.br", "com.br")]
    public void Site_of(string host, string expected) => Assert.Equal(expected, HostNames.SiteOf(host));

    [Fact]
    public void Url_display()
    {
        Assert.Equal("pt.wikipedia.org", UrlDisplay.Host("https://www.pt.wikipedia.org/wiki/X"));
        Assert.Equal("P", UrlDisplay.Monogram("https://pt.wikipedia.org"));
        Assert.Equal("•", UrlDisplay.Monogram("about:blank"));
    }

    [Fact]
    public void Suggestions_parse_is_defensive()
    {
        Assert.Equal(["a", "b"], GoogleSuggestions.Parse("""["q",["a"," b ","a",""," "],[],{}]"""));
        Assert.Empty(GoogleSuggestions.Parse("<html>"));
        Assert.Empty(GoogleSuggestions.Parse("""{"q":1}"""));
    }

    [Fact]
    public void Blocklist_matches_suffixes_and_respects_allowlist()
    {
        const string hosts = """
            # comentário
            0.0.0.0 doubleclick.net
            127.0.0.1 localhost
            ads.example.com # inline
            ||tracker.io^
            1.2.3.4 notblocked.com
            0.0.0.0 path.com/x
            """;
        var list = HostBlocklist.Parse(new StringReader(hosts), allow: ["ok.doubleclick.net"]);
        Assert.Equal(3, list.Count);
        Assert.True(list.IsBlocked("doubleclick.net"));
        Assert.True(list.IsBlocked("a.b.DoubleClick.net."));
        Assert.False(list.IsBlocked("ok.doubleclick.net"));
        Assert.False(list.IsBlocked("notdoubleclick.net"));
        Assert.True(list.IsBlockedUrl("https://x.tracker.io/p.js"));
        Assert.False(list.IsBlockedUrl("data:text/html,x"));
        Assert.False(list.IsBlocked("notblocked.com"));
        Assert.False(list.IsBlocked("localhost"));
    }
}

public class QuickLinkTests
{
    [Fact]
    public void Normalize_address_and_name()
    {
        var q = QuickLinks.Normalize("", "github.com/gzimbra", SearchEngine.Google)!;
        Assert.Equal("https://github.com/gzimbra", q.Url);
        Assert.Equal("Github.com", q.Name);
        Assert.Equal("Meu site", QuickLinks.Normalize("  Meu site ", "https://a.b", SearchEngine.Google)!.Name);
        Assert.Null(QuickLinks.Normalize("x", "   ", SearchEngine.Google));
    }

    [Fact]
    public void Load_defaults_and_copy()
    {
        var list = QuickLinks.Load(null);
        Assert.Equal(8, list.Count);
        list[0].Name = "mudou";
        Assert.Equal("Wikipedia", QuickLinks.Defaults[0].Name);
        Assert.Empty(QuickLinks.Load([]));
    }

    [Fact]
    public void Move_clamps()
    {
        var list = QuickLinks.Load(null);
        QuickLinks.Move(list, 0, -1);
        Assert.Equal("Wikipedia", list[0].Name);
        QuickLinks.Move(list, 0, 1);
        Assert.Equal("GitHub", list[0].Name);
        Assert.Equal("Wikipedia", list[1].Name);
        QuickLinks.Move(list, 7, 5);
        Assert.Equal("Reddit", list[7].Name);
    }
}
