namespace SearchMaster.Core.Importing;

/// <summary>Favorito lido de um export. <see cref="Folders"/> = caminho da raiz até a pasta, sem a raiz.</summary>
public sealed record ImportedBookmark(string Title, string Url, IReadOnlyList<string> Folders, DateTimeOffset? AddedAt);

/// <summary>Visita do histórico.</summary>
public sealed record ImportedVisit(string Url, string Title, DateTimeOffset VisitedAt);

/// <summary>Linha do CSV de senhas. <see cref="Origin"/> = esquema + host (+ porta).</summary>
public sealed record ImportedLogin(string Origin, string Username, string Password, string? Note);

/// <summary>Resultado bruto de uma fonte; <see cref="Skipped"/> conta entradas descartadas.</summary>
public sealed record ImportBatch(
    IReadOnlyList<ImportedBookmark> Bookmarks,
    IReadOnlyList<ImportedVisit> Visits,
    IReadOnlyList<ImportedLogin> Logins,
    int Skipped)
{
    public static readonly ImportBatch Empty = new([], [], [], 0);

    public static ImportBatch Of(
        IReadOnlyList<ImportedBookmark>? bookmarks = null,
        IReadOnlyList<ImportedVisit>? visits = null,
        IReadOnlyList<ImportedLogin>? logins = null,
        int skipped = 0) => new(bookmarks ?? [], visits ?? [], logins ?? [], skipped);

    public static ImportBatch operator +(ImportBatch a, ImportBatch b) => new(
        [.. a.Bookmarks, .. b.Bookmarks],
        [.. a.Visits, .. b.Visits],
        [.. a.Logins, .. b.Logins],
        a.Skipped + b.Skipped);

    public bool IsEmpty => Bookmarks.Count == 0 && Visits.Count == 0 && Logins.Count == 0;
}

public class ImportException : Exception
{
    public ImportException() { }
    public ImportException(string message) : base(message) { }
    public ImportException(string message, Exception inner) : base(message, inner) { }
}

public sealed class ImportTooLargeException : ImportException
{
    public ImportTooLargeException() { }
    public ImportTooLargeException(string message) : base(message) { }
    public ImportTooLargeException(string message, Exception inner) : base(message, inner) { }
}
