using System.IO;
using System.IO.Pipes;
using System.Security.Cryptography;
using System.Text;

namespace SearchMaster.App.Services;

/// <summary>
/// Uma instância por usuário. Uma segunda execução (link ou arquivo aberto com o Search Master como
/// app padrão) manda os argumentos pelo pipe nomeado e sai; a primeira abre em novas abas.
/// </summary>
internal sealed class SingleInstance : IDisposable
{
    // Nome estável entre processos. string.GetHashCode() é randomizado por processo no .NET:
    // com ele cada execução criava um mutex diferente e a instância única nunca funcionava.
    private static readonly string Name = "SearchMaster-" + Convert.ToHexString(
        SHA256.HashData(Encoding.UTF8.GetBytes(Environment.UserDomainName + "\\" + Environment.UserName)))[..16];

    private readonly Mutex _mutex;
    private readonly CancellationTokenSource _cts = new();
    private readonly Lock _gate = new();
    private readonly List<string[]> _pending = [];
    private Action<IReadOnlyList<string>>? _handler;

    private SingleInstance(Mutex mutex) => _mutex = mutex;

    /// <summary>Null se outra instância já está rodando (e já recebeu <paramref name="args"/>).</summary>
    public static SingleInstance? TryAcquire(IReadOnlyList<string> args)
    {
        var mutex = new Mutex(initiallyOwned: true, Name, out var created);
        if (created)
        {
            var instance = new SingleInstance(mutex);
            instance.StartServer();
            return instance;
        }
        mutex.Dispose();
        // A janela da primeira instância só consegue vir para frente se este processo (que tem o foco) deixar.
        NativeMethods.AllowSetForegroundWindow(NativeMethods.AsfwAny);
        for (var attempt = 0; attempt < 3; attempt++)
        {
            try
            {
                using var client = new NamedPipeClientStream(".", Name, PipeDirection.Out, PipeOptions.CurrentUserOnly);
                client.Connect(5000);
                using var w = new StreamWriter(client, new UTF8Encoding(false));
                w.Write(args.Count == 0 ? "\n" : string.Join('\n', args));
                return null;
            }
            catch (Exception e) when (e is IOException or TimeoutException or UnauthorizedAccessException)
            {
                AppServices.Log($"Instância principal não respondeu (tentativa {attempt + 1}): {e.Message}");
                Thread.Sleep(500);
            }
        }
        return null;
    }

    /// <summary>
    /// O servidor sobe antes do WebView2 ficar pronto: um duplo clique em vários PDFs durante o startup
    /// não se perde. Os argumentos ficam em fila até a janela registrar o handler.
    /// </summary>
    private void StartServer()
    {
        _ = Task.Run(async () =>
        {
            while (!_cts.IsCancellationRequested)
            {
                try
                {
                    await using var server = new NamedPipeServerStream(Name, PipeDirection.In, 1, PipeTransmissionMode.Byte, PipeOptions.Asynchronous | PipeOptions.CurrentUserOnly);
                    await server.WaitForConnectionAsync(_cts.Token);
                    using var r = new StreamReader(server, Encoding.UTF8);
                    var buffer = new char[64 * 1024];
                    var read = await r.ReadBlockAsync(buffer.AsMemory(), _cts.Token);
                    var args = new string(buffer, 0, read).Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
                    Action<IReadOnlyList<string>>? handler;
                    lock (_gate)
                    {
                        handler = _handler;
                        if (handler is null) _pending.Add(args);
                    }
                    handler?.Invoke(args);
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

    /// <summary>Registra quem abre os argumentos e entrega o que chegou antes disso.</summary>
    public void Listen(Action<IReadOnlyList<string>> onArgs)
    {
        List<string[]> queued;
        lock (_gate)
        {
            _handler = onArgs;
            queued = [.. _pending];
            _pending.Clear();
        }
        foreach (var a in queued) onArgs(a);
    }

    public void Dispose()
    {
        _cts.Cancel();
        _mutex.ReleaseMutex();
        _mutex.Dispose();
    }
}
