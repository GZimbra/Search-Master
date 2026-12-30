using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace SearchMaster.Core.AdBlock;

/// <summary>
/// Extensões internas (Manifest V3, só declarativeNetRequest) que bloqueiam anúncios e mandam o Sec-GPC dentro
/// do processo de rede do Chromium. Substituem o WebResourceRequested, que parava cada pedido da página até a
/// thread de UI do app responder. Não têm script: são regras que o próprio motor aplica.
/// </summary>
public sealed class ShieldExtension
{
    // Só a chave pública importa: fixa o id da extensão. A privada foi descartada, ninguém assina nada com ela.
    private const string AdsKey = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAyAV1hjJFMBKBRTMOAV0XNl5G2wyVKmPwAJkQnxoKG3+X6f00y9H4AG4JIe+J2D1vTeQrtFd+ldiiRLb8RdlDWPmI2wDEjQbhe3HeFD6DVih6dXA0OcL2ySKBs6qJZs3n7bnujltHD6ntckIXv6GHNIauu36vCGAsWYxaY7Jc0zlnuTEk5HGFQwVa0HekH9bH3HyChWFyBWtrjX7fjYm17rYrWGZ/xpfcpjA4zgxEN4wIf7Q5/2dkCfQwWysl37QPTraB2w91lXxvhOX/sTpxWfh9ncNKZIkGdmuXQQVngeoxWFtslO4s7a+sd+V6uVs7Vey7DkBd7e7DSZ82A78nrwIDAQAB";
    private const string GpcKey = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAz3hyAipvNsF5RhN4m+ih3HanD8MtTwqepNuCWFh88nP3hSEAcEUYnZv5NJZckg1Sgnlaak1dWfLtbbJdlZcXCEme6ZDBNzNQ0Ary5ino/T97/YEEG9/E78jvYdICu2GPkjZXUoofjUAkmuRGzVZ35tARbWOcBc3PQvdypzqmfAG1j1n/W11/BNeslfW1WePNitS33j7Xz7AqLDsdIIovrw39Z+fSw66QM4Na3dIBioMJJ3twU5W+CP6l9Nx1w+Hh4BA5XaJU9l3uvzEqGujpDXiC5btgzSUxJ6SMGR3vDvrWOQPZeewr+3mBtwMtstWBTRY+cEOG2/Ozu1ten1CstQIDAQAB";

    private static readonly string[] AllTypes =
        ["main_frame", "sub_frame", "stylesheet", "script", "image", "font", "object", "xmlhttprequest", "ping", "csp_report", "media", "websocket", "other"];

    private readonly string _key;
    private readonly string _permission;
    private readonly string[] _hosts;
    private readonly Func<JsonArray> _rules;

    private ShieldExtension(string key, string name, string permission, string[] hosts, Func<JsonArray> rules)
    {
        _key = key;
        _permission = permission;
        _hosts = hosts;
        _rules = rules;
        Id = IdOf(key);
        Name = name;
    }

    public string Id { get; }

    /// <summary>Traz a versão das regras: o WebView2 só devolve id e nome, e é assim que se sabe se está atualizada.</summary>
    public string Name { get; }

    public static bool IsOwn(string id) => id == IdOf(AdsKey) || id == IdOf(GpcKey);

    public static ShieldExtension Ads(HostBlocklist list, string version) =>
        new(AdsKey, "Ágora Escudo " + version, "declarativeNetRequest", [], () => AdRules(list));

    public static ShieldExtension Gpc() =>
        new(GpcKey, "Ágora GPC 1", "declarativeNetRequestWithHostAccess", ["<all_urls>"], GpcRules);

    /// <summary>Grava a extensão numa pasta própria da versão: mudar arquivos de uma já instalada faz o WebView2 removê-la.</summary>
    public string Write(string root)
    {
        var parent = Path.Combine(root, Id);
        var folder = Path.Combine(parent, Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(Name)))[..12]);
        if (File.Exists(Path.Combine(folder, "manifest.json"))) return folder;
        Directory.CreateDirectory(folder);
        File.WriteAllText(Path.Combine(folder, "rules.json"), _rules().ToJsonString());
        var manifest = new JsonObject
        {
            ["manifest_version"] = 3,
            ["name"] = Name,
            ["version"] = "1.0",
            ["key"] = _key,
            ["permissions"] = new JsonArray(_permission),
            ["host_permissions"] = new JsonArray([.. _hosts.Select(JsonNode? (h) => h)]),
            ["declarative_net_request"] = new JsonObject
            {
                ["rule_resources"] = new JsonArray(new JsonObject { ["id"] = "rules", ["enabled"] = true, ["path"] = "rules.json" }),
            },
        };
        // Por último: sem ele a pasta conta como incompleta e é refeita.
        File.WriteAllText(Path.Combine(folder, "manifest.json"), manifest.ToJsonString(new JsonSerializerOptions { WriteIndented = true }));
        return folder;
    }

    /// <summary>Apaga as versões anteriores, depois que a atual foi instalada.</summary>
    public void Prune(string root, string current)
    {
        var parent = Path.Combine(root, Id);
        if (!Directory.Exists(parent)) return;
        foreach (var old in Directory.GetDirectories(parent).Where(d => !d.Equals(current, StringComparison.OrdinalIgnoreCase)))
        {
            try
            {
                Directory.Delete(old, recursive: true);
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                // Ainda em uso pelo WebView2: sai na próxima troca de versão.
            }
        }
    }

    private static JsonArray AdRules(HostBlocklist list)
    {
        var rules = new JsonArray();
        if (Hosts(list.AllowedDomains) is { Count: > 0 } allowed)
            rules.Add(new JsonObject { ["id"] = 1, ["priority"] = 2, ["action"] = new JsonObject { ["type"] = "allow" }, ["condition"] = new JsonObject { ["requestDomains"] = allowed } });
        // Só terceiros, e sem main_frame (padrão do Chromium): o site que o usuário abriu nunca é bloqueado.
        if (Hosts(list.TopDomains()) is { Count: > 0 } blocked)
            rules.Add(new JsonObject { ["id"] = 2, ["priority"] = 1, ["action"] = new JsonObject { ["type"] = "block" }, ["condition"] = new JsonObject { ["requestDomains"] = blocked, ["domainType"] = "thirdParty" } });
        return rules;
    }

    private static JsonArray GpcRules() =>
    [
        new JsonObject
        {
            ["id"] = 1,
            ["priority"] = 1,
            ["action"] = new JsonObject
            {
                ["type"] = "modifyHeaders",
                ["requestHeaders"] = new JsonArray(new JsonObject { ["header"] = "Sec-GPC", ["operation"] = "set", ["value"] = "1" }),
            },
            ["condition"] = new JsonObject { ["resourceTypes"] = new JsonArray([.. AllTypes.Select(JsonNode? (t) => t)]) },
        },
    ];

    /// <summary>Um domínio fora do formato invalida a regra inteira no Chromium: só passa ASCII de nome de host.</summary>
    private static JsonArray Hosts(IEnumerable<string> domains) =>
        new([.. domains.Select(d => d.ToLowerInvariant()).Where(IsHost).Distinct().Order(StringComparer.Ordinal).Select(JsonNode? (d) => d)]);

    private static bool IsHost(string d) => d.Length is > 0 and < 254 && d.All(c => char.IsAsciiLetterOrDigit(c) || c is '.' or '-' or '_');

    /// <summary>Regra do Chromium: 16 primeiros bytes do SHA-256 da chave, com cada dígito hexadecimal trocado por a–p.</summary>
    private static string IdOf(string key) =>
        string.Concat(SHA256.HashData(Convert.FromBase64String(key)).Take(16).SelectMany(b => new[] { (char)('a' + (b >> 4)), (char)('a' + (b & 15)) }));
}
