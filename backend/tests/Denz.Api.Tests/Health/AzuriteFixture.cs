using System.Diagnostics;
using System.Net.Sockets;
using Azure.Data.Tables;
using Denz.Api.Storage;

namespace Denz.Api.Tests.Health;

public sealed class AzuriteFixture : IAsyncLifetime
{
    private Process? ownedAzurite;
    private TableClient? createdTable;

    public TableServiceClient Service { get; private set; } = null!;
    public TableClient ExistingTable => createdTable!;

    public async ValueTask InitializeAsync()
    {
        // A cold start is slow: a virus scanner reads the package's thousands of files as npm and Node load them,
        // which alone has taken 50 seconds.
        using var deadline = new CancellationTokenSource(TimeSpan.FromMinutes(3));
        try
        {
            var candidate = int.Parse(Environment.GetEnvironmentVariable("DENZ_TEST_AZURITE_PORT") ?? "10002");
            var port = await IsAzuriteAsync(candidate, deadline.Token)
                ? candidate
                : await StartAzuriteAsync(deadline.Token);
            Service = LocalTableStorage.Create(port, new TableClientOptions { Retry = { MaxRetries = 0 } });
            var table = Service.GetTableClient(NewTableName());
            await table.CreateAsync(deadline.Token);
            createdTable = table;
        }
        catch
        {
            await StopOwnedProcessAsync();
            throw;
        }
    }

    public async ValueTask DisposeAsync()
    {
        try
        {
            if (createdTable is not null)
            {
                using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(5));
                await createdTable.DeleteAsync(deadline.Token);
            }
        }
        finally
        {
            await StopOwnedProcessAsync();
        }
    }

    public static string NewTableName() => $"denzhealth{Guid.NewGuid():N}";

    private static async Task<bool> IsAzuriteAsync(int port, CancellationToken token)
    {
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(token);
        deadline.CancelAfter(TimeSpan.FromSeconds(2));
        try
        {
            await using var connection = await LocalTableStorage.ConnectAsync(port, deadline.Token);
            return true;
        }
        catch (Exception ex) when (ex is SocketException or HttpRequestException or IOException ||
            (ex is OperationCanceledException && !token.IsCancellationRequested))
        {
            return false;
        }
    }

    private async Task<int> StartAzuriteAsync(CancellationToken token)
    {
        // Resolve the pinned package, then own Node directly (no lingering npm child).
        var windows = OperatingSystem.IsWindows();
        var resolve = new ProcessStartInfo(windows ? "cmd.exe" : "npm")
        {
            WorkingDirectory = AppContext.BaseDirectory,
            UseShellExecute = false,
            RedirectStandardOutput = true,
        };
        if (windows)
        {
            resolve.ArgumentList.Add("/d");
            resolve.ArgumentList.Add("/c");
            resolve.ArgumentList.Add("npm.cmd");
        }
        foreach (var arg in new[] { "exec", "--yes", "--package=azurite@3.38.0", "--", windows ? "where.exe" : "which", "azurite-table" })
        {
            resolve.ArgumentList.Add(arg);
        }

        using var npm = Process.Start(resolve)!;
        using var cancellation = token.Register(() =>
        {
            if (!npm.HasExited)
            {
                npm.Kill(entireProcessTree: true);
            }
        });
        var executable = await npm.StandardOutput.ReadLineAsync(token);
        await npm.StandardOutput.ReadToEndAsync(token);
        await npm.WaitForExitAsync(token);
        if (npm.ExitCode != 0 || string.IsNullOrEmpty(executable))
        {
            throw new InvalidOperationException("Could not resolve azurite@3.38.0.");
        }

        var entry = Path.GetFullPath("../azurite/dist/src/table/main.js", Path.GetDirectoryName(executable)!);
        var start = new ProcessStartInfo("node")
        {
            WorkingDirectory = AppContext.BaseDirectory,
            UseShellExecute = false,
            RedirectStandardOutput = true,
            ArgumentList = { entry, "--tableHost", "127.0.0.1", "--tablePort", "0", "--inMemoryPersistence", "--disableTelemetry", "--silent" },
        };
        start.Environment.Remove("AZURITE_ACCOUNTS");
        ownedAzurite = Process.Start(start)!;
        // Port zero lets the OS reserve a private port atomically for each test process.
        const string ready = "Azurite Table service successfully listens on http://127.0.0.1:";
        while (await ownedAzurite.StandardOutput.ReadLineAsync(token) is { } line)
        {
            if (line.StartsWith(ready, StringComparison.Ordinal) && int.TryParse(line[ready.Length..], out var port))
            {
                return port;
            }
        }
        throw new InvalidOperationException("Azurite stopped before reporting its private Table port.");
    }

    private async Task StopOwnedProcessAsync()
    {
        if (ownedAzurite is not null)
        {
            using var process = ownedAzurite;
            ownedAzurite = null;
            if (!process.HasExited)
            {
                process.Kill();
                await process.WaitForExitAsync();
            }
        }
    }
}
