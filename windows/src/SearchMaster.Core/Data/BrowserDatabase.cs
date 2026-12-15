using Microsoft.Data.Sqlite;
using SearchMaster.Core.Importing;

namespace SearchMaster.Core.Data;

public sealed record Bookmark(long Id, string Title, string Url, string Folder, DateTimeOffset AddedAt);
public sealed record HistoryEntry(long Id, string Title, string Url, DateTimeOffset LastVisit, int VisitCount);
public sealed record SavedLogin(long Id, string Origin, string Username, string? Note);

/// <summary>Criptografia das senhas em repouso. No Windows: DPAPI (escopo do usuário).</summary>
public interface ISecretProtector
{
    byte[] Protect(byte[] plain);
    byte[] Unprotect(byte[] cipher);
}

public sealed record ImportSummary(int Bookmarks, int Visits, int Logins, int Skipped)
{
    public override string ToString() =>
        $"{Bookmarks} favoritos, {Visits} páginas do histórico, {Logins} senhas" + (Skipped > 0 ? $" ({Skipped} ignorados)" : "");
}

/// <summary>
/// Favoritos, histórico e senhas em SQLite (WAL). Uma conexão por operação: o pool do
/// Microsoft.Data.Sqlite reaproveita, e não há estado compartilhado entre threads.
/// Abas privadas nunca chamam este tipo.
/// </summary>
public sealed class BrowserDatabase
{
    private const int SchemaVersion = 1;
    private readonly string _connectionString;
    private readonly ISecretProtector _protector;

    public BrowserDatabase(string path, ISecretProtector protector)
    {
        _protector = protector;
        _connectionString = new SqliteConnectionStringBuilder { DataSource = path, Mode = SqliteOpenMode.ReadWriteCreate, Pooling = true }.ToString();
        Migrate();
    }

    private SqliteConnection Open()
    {
        var c = new SqliteConnection(_connectionString);
        c.Open();
        return c;
    }

    private void Migrate()
    {
        using var c = Open();
        Exec(c, "PRAGMA journal_mode=WAL;");
        using var v = c.CreateCommand();
        v.CommandText = "PRAGMA user_version;";
        var version = Convert.ToInt32(v.ExecuteScalar(), System.Globalization.CultureInfo.InvariantCulture);
        if (version >= SchemaVersion) return;
        Exec(c, """
            CREATE TABLE IF NOT EXISTS bookmarks(
              id INTEGER PRIMARY KEY, url TEXT NOT NULL, title TEXT NOT NULL, folder TEXT NOT NULL DEFAULT '', added_at INTEGER NOT NULL);
            CREATE UNIQUE INDEX IF NOT EXISTS ix_bookmarks_url_folder ON bookmarks(url, folder);
            CREATE TABLE IF NOT EXISTS history(
              id INTEGER PRIMARY KEY, url TEXT NOT NULL UNIQUE, title TEXT NOT NULL, last_visit INTEGER NOT NULL, visit_count INTEGER NOT NULL DEFAULT 1);
            CREATE INDEX IF NOT EXISTS ix_history_last ON history(last_visit DESC);
            CREATE TABLE IF NOT EXISTS logins(
              id INTEGER PRIMARY KEY, origin TEXT NOT NULL, username TEXT NOT NULL, password BLOB NOT NULL, note TEXT);
            CREATE UNIQUE INDEX IF NOT EXISTS ix_logins_origin_user ON logins(origin, username);
            PRAGMA user_version = 1;
            """);
    }

    private static void Exec(SqliteConnection c, string sql)
    {
        using var cmd = c.CreateCommand();
        cmd.CommandText = sql;
        cmd.ExecuteNonQuery();
    }

    private static string Like(string q) => "%" + q.Replace("\\", "\\\\").Replace("%", "\\%").Replace("_", "\\_") + "%";

    // ---------- Histórico ----------

    public void RecordVisit(string url, string title, DateTimeOffset when)
    {
        if (!UrlRules.IsImportable(url)) return;
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = """
            INSERT INTO history(url, title, last_visit, visit_count) VALUES($u, $t, $w, 1)
            ON CONFLICT(url) DO UPDATE SET
              title = CASE WHEN excluded.title <> '' THEN excluded.title ELSE history.title END,
              last_visit = max(history.last_visit, excluded.last_visit),
              visit_count = history.visit_count + 1;
            """;
        cmd.Parameters.AddWithValue("$u", url);
        cmd.Parameters.AddWithValue("$t", title);
        cmd.Parameters.AddWithValue("$w", when.ToUnixTimeMilliseconds());
        cmd.ExecuteNonQuery();
    }

    /// <summary>Atualiza só o título (chega depois da navegação), sem contar nova visita.</summary>
    public void UpdateTitle(string url, string title)
    {
        if (title.Length == 0) return;
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = "UPDATE history SET title = $t WHERE url = $u";
        cmd.Parameters.AddWithValue("$u", url);
        cmd.Parameters.AddWithValue("$t", title);
        cmd.ExecuteNonQuery();
    }

    public IReadOnlyList<HistoryEntry> History(string? query = null, int limit = 500)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = string.IsNullOrWhiteSpace(query)
            ? "SELECT id, title, url, last_visit, visit_count FROM history ORDER BY last_visit DESC LIMIT $n"
            : "SELECT id, title, url, last_visit, visit_count FROM history WHERE url LIKE $q ESCAPE '\\' OR title LIKE $q ESCAPE '\\' ORDER BY last_visit DESC LIMIT $n";
        cmd.Parameters.AddWithValue("$n", limit);
        if (!string.IsNullOrWhiteSpace(query)) cmd.Parameters.AddWithValue("$q", Like(query.Trim()));
        return ReadHistory(cmd);
    }

    /// <summary>Para a barra de endereço: prioriza URL que começa com o digitado e as mais visitadas.</summary>
    public IReadOnlyList<HistoryEntry> SuggestHistory(string query, int limit = 4)
    {
        var q = query.Trim();
        if (q.Length == 0) return [];
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = """
            SELECT id, title, url, last_visit, visit_count FROM history
            WHERE url LIKE $q ESCAPE '\' OR title LIKE $q ESCAPE '\'
            ORDER BY (CASE WHEN url LIKE $p ESCAPE '\' OR url LIKE $pw ESCAPE '\' OR url LIKE $ps ESCAPE '\' OR url LIKE $psw ESCAPE '\' THEN 0 ELSE 1 END),
                     visit_count DESC, last_visit DESC
            LIMIT $n
            """;
        var esc = Like(q)[1..^1];
        cmd.Parameters.AddWithValue("$q", Like(q));
        cmd.Parameters.AddWithValue("$p", "http://" + esc + "%");
        cmd.Parameters.AddWithValue("$pw", "http://www." + esc + "%");
        cmd.Parameters.AddWithValue("$ps", "https://" + esc + "%");
        cmd.Parameters.AddWithValue("$psw", "https://www." + esc + "%");
        cmd.Parameters.AddWithValue("$n", limit);
        return ReadHistory(cmd);
    }

    private static List<HistoryEntry> ReadHistory(SqliteCommand cmd)
    {
        var list = new List<HistoryEntry>();
        using var r = cmd.ExecuteReader();
        while (r.Read())
            list.Add(new HistoryEntry(r.GetInt64(0), r.GetString(1), r.GetString(2), DateTimeOffset.FromUnixTimeMilliseconds(r.GetInt64(3)), r.GetInt32(4)));
        return list;
    }

    public void DeleteHistory(long id) => Delete("history", id);

    public void ClearHistory() => ExecOnce("DELETE FROM history");

    // ---------- Favoritos ----------

    public bool IsBookmarked(string url)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = "SELECT 1 FROM bookmarks WHERE url = $u LIMIT 1";
        cmd.Parameters.AddWithValue("$u", url);
        return cmd.ExecuteScalar() is not null;
    }

    /// <summary>Alterna: adiciona em "Favoritos" ou remove todas as cópias da URL. Retorna o novo estado.</summary>
    public bool ToggleBookmark(string url, string title)
    {
        using var c = Open();
        using var tx = c.BeginTransaction();
        using var del = c.CreateCommand();
        del.Transaction = tx;
        del.CommandText = "DELETE FROM bookmarks WHERE url = $u";
        del.Parameters.AddWithValue("$u", url);
        var removed = del.ExecuteNonQuery() > 0;
        if (!removed)
        {
            using var ins = c.CreateCommand();
            ins.Transaction = tx;
            ins.CommandText = "INSERT INTO bookmarks(url, title, folder, added_at) VALUES($u, $t, '', $a)";
            ins.Parameters.AddWithValue("$u", url);
            ins.Parameters.AddWithValue("$t", title.Length == 0 ? url : title);
            ins.Parameters.AddWithValue("$a", DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
            ins.ExecuteNonQuery();
        }
        tx.Commit();
        return !removed;
    }

    public IReadOnlyList<Bookmark> Bookmarks(string? query = null)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = string.IsNullOrWhiteSpace(query)
            ? "SELECT id, title, url, folder, added_at FROM bookmarks ORDER BY folder, added_at DESC"
            : "SELECT id, title, url, folder, added_at FROM bookmarks WHERE url LIKE $q ESCAPE '\\' OR title LIKE $q ESCAPE '\\' OR folder LIKE $q ESCAPE '\\' ORDER BY folder, added_at DESC";
        if (!string.IsNullOrWhiteSpace(query)) cmd.Parameters.AddWithValue("$q", Like(query.Trim()));
        var list = new List<Bookmark>();
        using var r = cmd.ExecuteReader();
        while (r.Read())
            list.Add(new Bookmark(r.GetInt64(0), r.GetString(1), r.GetString(2), r.GetString(3), DateTimeOffset.FromUnixTimeMilliseconds(r.GetInt64(4))));
        return list;
    }

    public void DeleteBookmark(long id) => Delete("bookmarks", id);

    public void ClearBookmarks() => ExecOnce("DELETE FROM bookmarks");

    // ---------- Senhas ----------

    public IReadOnlyList<SavedLogin> Logins(string? query = null)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = string.IsNullOrWhiteSpace(query)
            ? "SELECT id, origin, username, note FROM logins ORDER BY origin, username"
            : "SELECT id, origin, username, note FROM logins WHERE origin LIKE $q ESCAPE '\\' OR username LIKE $q ESCAPE '\\' ORDER BY origin, username";
        if (!string.IsNullOrWhiteSpace(query)) cmd.Parameters.AddWithValue("$q", Like(query.Trim()));
        var list = new List<SavedLogin>();
        using var r = cmd.ExecuteReader();
        while (r.Read()) list.Add(new SavedLogin(r.GetInt64(0), r.GetString(1), r.GetString(2), r.IsDBNull(3) ? null : r.GetString(3)));
        return list;
    }

    /// <summary>Decifra sob demanda (copiar/mostrar). A senha nunca fica em lista na memória.</summary>
    public string RevealPassword(long id)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = "SELECT password FROM logins WHERE id = $id";
        cmd.Parameters.AddWithValue("$id", id);
        var blob = cmd.ExecuteScalar() as byte[] ?? throw new KeyNotFoundException();
        return System.Text.Encoding.UTF8.GetString(_protector.Unprotect(blob));
    }

    public IReadOnlyList<(string Username, long Id)> LoginsForOrigin(string origin)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = "SELECT username, id FROM logins WHERE origin = $o ORDER BY username";
        cmd.Parameters.AddWithValue("$o", origin);
        var list = new List<(string, long)>();
        using var r = cmd.ExecuteReader();
        while (r.Read()) list.Add((r.GetString(0), r.GetInt64(1)));
        return list;
    }

    public void DeleteLogin(long id) => Delete("logins", id);

    public void ClearLogins() => ExecOnce("DELETE FROM logins");

    // ---------- Importação ----------

    public ImportSummary Import(ImportBatch batch)
    {
        using var c = Open();
        using var tx = c.BeginTransaction();
        int b = 0, v = 0, l = 0;

        using (var cmd = c.CreateCommand())
        {
            cmd.Transaction = tx;
            cmd.CommandText = "INSERT OR IGNORE INTO bookmarks(url, title, folder, added_at) VALUES($u, $t, $f, $a)";
            var pu = cmd.Parameters.Add("$u", SqliteType.Text);
            var pt = cmd.Parameters.Add("$t", SqliteType.Text);
            var pf = cmd.Parameters.Add("$f", SqliteType.Text);
            var pa = cmd.Parameters.Add("$a", SqliteType.Integer);
            foreach (var bm in batch.Bookmarks)
            {
                pu.Value = bm.Url;
                pt.Value = bm.Title;
                pf.Value = string.Join(" / ", bm.Folders);
                pa.Value = (bm.AddedAt ?? DateTimeOffset.UtcNow).ToUnixTimeMilliseconds();
                b += cmd.ExecuteNonQuery();
            }
        }
        using (var cmd = c.CreateCommand())
        {
            cmd.Transaction = tx;
            cmd.CommandText = """
                INSERT INTO history(url, title, last_visit, visit_count) VALUES($u, $t, $w, 1)
                ON CONFLICT(url) DO UPDATE SET last_visit = max(history.last_visit, excluded.last_visit),
                  title = CASE WHEN history.title = '' THEN excluded.title ELSE history.title END
                """;
            var pu = cmd.Parameters.Add("$u", SqliteType.Text);
            var pt = cmd.Parameters.Add("$t", SqliteType.Text);
            var pw = cmd.Parameters.Add("$w", SqliteType.Integer);
            foreach (var visit in batch.Visits)
            {
                pu.Value = visit.Url;
                pt.Value = visit.Title;
                pw.Value = visit.VisitedAt.ToUnixTimeMilliseconds();
                v += cmd.ExecuteNonQuery();
            }
        }
        using (var cmd = c.CreateCommand())
        {
            cmd.Transaction = tx;
            cmd.CommandText = """
                INSERT INTO logins(origin, username, password, note) VALUES($o, $u, $p, $n)
                ON CONFLICT(origin, username) DO UPDATE SET password = excluded.password, note = excluded.note
                """;
            var po = cmd.Parameters.Add("$o", SqliteType.Text);
            var pu = cmd.Parameters.Add("$u", SqliteType.Text);
            var pp = cmd.Parameters.Add("$p", SqliteType.Blob);
            var pn = cmd.Parameters.Add("$n", SqliteType.Text);
            foreach (var login in batch.Logins)
            {
                po.Value = login.Origin;
                pu.Value = login.Username;
                pp.Value = _protector.Protect(System.Text.Encoding.UTF8.GetBytes(login.Password));
                pn.Value = (object?)login.Note ?? DBNull.Value;
                l += cmd.ExecuteNonQuery();
            }
        }
        tx.Commit();
        return new ImportSummary(b, v, l, batch.Skipped);
    }

    private void Delete(string table, long id)
    {
        using var c = Open();
        using var cmd = c.CreateCommand();
        cmd.CommandText = $"DELETE FROM {table} WHERE id = $id";
        cmd.Parameters.AddWithValue("$id", id);
        cmd.ExecuteNonQuery();
    }

    private void ExecOnce(string sql)
    {
        using var c = Open();
        Exec(c, sql);
        Exec(c, "PRAGMA wal_checkpoint(TRUNCATE);");
    }
}
