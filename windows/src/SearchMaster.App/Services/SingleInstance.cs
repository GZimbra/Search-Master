using System.IO;
using System.IO.Pipes;
using System.Text;

namespace SearchMaster.App.Services;

/// <summary>
/// Uma instância por usuário. Uma segunda execução (ex.: link aberto com o Search Master como
/// navegador padrão) manda as URLs pelo pipe nomeado e sai; a primeira abre em novas abas.
/// </summary>
internal sealed class SingleInstance : IDisposable
{
    private static readonly string Name = "SearchMaster-" + Environment.UserName.GetHashCode(StringComparison.Ordinal).ToString("x8", System.Globalization.CultureInfo.InvariantCulture);
    private readonly Mutex _mutex;
    private readonly CancellationTokenSource _cts = new();

    private SingleInstance(Mutex mutex) => _mutex = mutex;

    /// <summary>Null se outra instância já está rodando (e já recebeu <paramref name="args"/>).</summary>
    public static SingleInstance? TryAcquire(IReadOnlyList<string> args)
    {
        var mutex = new Mutex(initiallyOwned: true, Name, out var created);
        if (created) return new SingleInstance(mutex);
        mutex.Dispose();
        try
        {
            using var client = new NamedPipeClientStream(".", Name, PipeDirection.Out);
            client.Connect(3000);
            using var w = new StreamWriter(client, Encoding.UTF8);
            w.Write(args.Count == 0 ? "\n" : string.Join('\n', args));
        }
        catch (Exception e) when (e is IOException or TimeoutException or UnauthorizedAccessException)
        {
            AppServices.Log("Instância principal não respondeu: " + e.Message);
        }
        return null;
    }

    public void Listen(Action<IReadOnlyList<string>> onArgs)
    {
        _ = Task.Run(async () =>
        {
            while (!_cts.IsCancellationRequested)
            {
                try
                {
                    // Só o próprio usuário conecta: o pipe herda a ACL padrão (criador + SYSTEM + admins).
                    await using var server = new NamedPipeServerStream(Name, PipeDirection.In, 1, PipeTransmissionMode.Byte, PipeOptions.Asynchronous | PipeOptions.CurrentUserOnly);
                    await server.WaitForConnectionAsync(_cts.Token);
                    using var r = new StreamReader(server, Encoding.UTF8);
                    var text = await r.ReadToEndAsync(_cts.Token);
                    if (text.Length > 64 * 1024) continue;
                    var urls = text.Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
                    onArgs(urls);
                }
                catch (OperationCanceledException)
                {
                    return;
                }
                catch (IOException e)
                {
                    AppServices.Log("Pipe: " + e.Message);
                }
            }
        });
    }

    public void Dispose()
    {
        _cts.Cancel();
        _mutex.ReleaseMutex();
        _mutex.Dispose();
    }
}
