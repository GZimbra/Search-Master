using System.Text;

namespace SearchMaster.Core.Importing;

/// <summary>
/// CSV do Gerenciador de Senhas do Google/Edge/Firefox. Colunas achadas pelo cabeçalho.
/// RFC 4180: aspas duplas, "" como escape, quebras de linha dentro de campo entre aspas.
/// </summary>
public static class PasswordCsvParser
{
    public static bool LooksLikePasswords(string head)
    {
        var header = head.Split('\n', 2)[0].ToLowerInvariant();
        return header.Contains("password", StringComparison.Ordinal) && header.Contains("url", StringComparison.Ordinal);
    }

    public static ImportBatch Parse(string csv)
    {
        var rows = ParseRows(csv.TrimStart('﻿'));
        if (rows.Count == 0) return ImportBatch.Empty;
        var header = rows[0].Select(h => h.Trim().ToLowerInvariant()).ToList();
        var url = header.IndexOf("url");
        var user = header.IndexOf("username");
        var pass = header.IndexOf("password");
        var note = header.FindIndex(h => h is "note" or "notes");
        if (url < 0 || user < 0 || pass < 0) throw new ImportException("CSV sem as colunas url, username e password");

        var skipped = 0;
        var logins = new List<ImportedLogin>();
        foreach (var row in rows.Skip(1))
        {
            var origin = At(row, url) is { } u ? UrlRules.Origin(u) : null;
            var password = At(row, pass) ?? "";
            if (origin is null || password.Length == 0)
            {
                // Entradas android:// (senhas de apps) também caem aqui: não servem para a web.
                if (row.Any(c => !string.IsNullOrWhiteSpace(c))) skipped++;
                continue;
            }
            var n = note >= 0 ? At(row, note) : null;
            logins.Add(new ImportedLogin(origin, At(row, user) ?? "", password, string.IsNullOrWhiteSpace(n) ? null : n));
        }
        return ImportBatch.Of(logins: logins, skipped: skipped);
    }

    private static string? At(List<string> row, int i) => i >= 0 && i < row.Count ? row[i] : null;

    internal static List<List<string>> ParseRows(string text)
    {
        var rows = new List<List<string>>();
        var row = new List<string>();
        var field = new StringBuilder();
        var quoted = false;
        for (var i = 0; i < text.Length; i++)
        {
            var c = text[i];
            if (quoted)
            {
                if (c != '"') field.Append(c);
                else if (i + 1 < text.Length && text[i + 1] == '"') { field.Append('"'); i++; }
                else quoted = false;
                continue;
            }
            switch (c)
            {
                case '"': quoted = true; break;
                case ',': row.Add(field.ToString()); field.Clear(); break;
                case '\r': break;
                case '\n': row.Add(field.ToString()); field.Clear(); rows.Add(row); row = []; break;
                default: field.Append(c); break;
            }
        }
        if (field.Length > 0 || row.Count > 0)
        {
            row.Add(field.ToString());
            rows.Add(row);
        }
        return rows;
    }
}
