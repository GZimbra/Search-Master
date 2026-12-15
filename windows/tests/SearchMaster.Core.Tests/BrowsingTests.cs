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
    [InlineData("file:///c:/windows", "https://www.google.com/search?q=file%3A%2F%2F%2Fc%3A%2Fwindows")]
    [InlineData("como fazer pão", "https://www.google.com/search?q=como%20fazer%20p%C3%A3o")]
    public void Address_input(string raw, string expected) => Assert.Equal(expected, AddressInput.ToUrl(raw, SearchEngine.Google));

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
