using System.Text.Json;
using System.Text.Json.Nodes;

namespace SearchMaster.Core.Security;

/// <summary>O que o painel mostra de uma extensão, lido do manifest.json da pasta dela.</summary>
public sealed record ExtensionManifest(
    string Name,
    string Version,
    string Description,
    string Author,
    int ManifestVersion,
    string? Popup,
    string? Options,
    IReadOnlyList<string> Permissions,
    IReadOnlyList<string> Origins)
{
    private static readonly JsonDocumentOptions Lenient = new() { AllowTrailingCommas = true, CommentHandling = JsonCommentHandling.Skip };

    public static JsonObject? ParseJson(string text)
    {
        try
        {
            return JsonNode.Parse(text, documentOptions: Lenient) as JsonObject;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    public static ExtensionManifest? Load(string folder)
    {
        var path = Path.Combine(folder, "manifest.json");
        if (!File.Exists(path) || ParseJson(File.ReadAllText(path)) is not { } m) return null;
        var messages = Messages(folder, Text(m["default_locale"]));
        var permissions = Strings(m["permissions"]);
        // Scripts injetados também leem a página: contam como acesso ao site.
        var origins = Strings(m["host_permissions"])
            .Concat((m["content_scripts"] as JsonArray)?.OfType<JsonObject>().SelectMany(s => Strings(s["matches"])) ?? []).Distinct().ToList();
        var action = (m["action"] ?? m["browser_action"] ?? m["page_action"]) as JsonObject;
        return new ExtensionManifest(
            Localize(Text(m["name"]), messages),
            Text(m["version"]),
            Localize(Text(m["description"]), messages),
            m["author"] is JsonObject a ? Text(a["email"]) : Text(m["author"]),
            m["manifest_version"] is JsonValue v && v.TryGetValue<int>(out var number) ? number : 0,
            NullIfEmpty(Text(action?["default_popup"])),
            NullIfEmpty(Text((m["options_ui"] as JsonObject)?["page"]) is { Length: > 0 } page ? page : Text(m["options_page"])),
            permissions,
            origins);
    }

    private static JsonObject? Messages(string folder, string fallback)
    {
        foreach (var locale in new[] { "pt_BR", "pt", fallback, "en" })
        {
            if (locale.Length == 0 || locale.AsSpan().ContainsAny('/', '\\', '.')) continue;
            var path = Path.Combine(folder, "_locales", locale, "messages.json");
            if (File.Exists(path) && ParseJson(File.ReadAllText(path)) is { } messages) return messages;
        }
        return null;
    }

    private static string Localize(string text, JsonObject? messages)
    {
        if (!text.StartsWith("__MSG_", StringComparison.Ordinal) || !text.EndsWith("__", StringComparison.Ordinal)) return text;
        var key = text[6..^2];
        var hit = messages?.FirstOrDefault(p => p.Key.Equals(key, StringComparison.OrdinalIgnoreCase)).Value as JsonObject;
        return Text(hit?["message"]) is { Length: > 0 } value ? value : key;
    }

    private static List<string> Strings(JsonNode? node) =>
        (node as JsonArray)?.Select(Text).Where(s => s.Length > 0).ToList() ?? [];

    private static string Text(JsonNode? node) => node is JsonValue v && v.TryGetValue<string>(out var s) ? s : "";

    private static string? NullIfEmpty(string text) => text.Length == 0 ? null : text;
}
