using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using Azure;
using Azure.Data.Tables;
using Denz.Api.Health;
using Denz.Api.Storage;

namespace Denz.Api.Tests.Health;

public sealed class TableStorageProbeTests(AzuriteFixture azurite) : IClassFixture<AzuriteFixture>
{
    [Fact]
    public async Task MissingEntityIsAvailable()
    {
        var cancellationToken = TestContext.Current.CancellationToken;
        var table = azurite.ExistingTable;
        var error = await Assert.ThrowsAsync<RequestFailedException>(
            () => table.GetEntityAsync<TableEntity>("health", "probe", cancellationToken: cancellationToken));

        Assert.Equal(404, error.Status);
        Assert.Equal("ResourceNotFound", error.ErrorCode);
        Assert.True(await new TableStorageProbe(table).IsAvailableAsync(cancellationToken));
        if (Environment.GetEnvironmentVariable("DENZ_TEST_OVERLAP") == "1")
        {
            await WaitForPeerAsync(cancellationToken);
        }
        await HealthFunctionTests.AssertResponseAsync(new TableStorageProbe(table), 200, "ok", "ok");
        await AssertEmptyAsync(table, cancellationToken);
    }

    // test-azurite.ps1 holds independent test processes here until a peer has
    // finished teardown. Markers live only in each isolated test output.
    private async Task WaitForPeerAsync(CancellationToken token)
    {
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(token);
        deadline.CancelAfter(TimeSpan.FromSeconds(90));
        var ready = Path.Combine(AppContext.BaseDirectory, "ready");
        var resume = Path.Combine(AppContext.BaseDirectory, "resume");
        await File.WriteAllTextAsync(ready + ".tmp", $"{azurite.Service.Uri.Port} {azurite.ExistingTable.Name}", token);
        File.Move(ready + ".tmp", ready);
        while (!File.Exists(resume))
        {
            await Task.Delay(100, deadline.Token);
        }

        foreach (var removed in await File.ReadAllLinesAsync(resume, token))
        {
            var peer = azurite.Service.GetTableClient(removed);
            var error = await Assert.ThrowsAsync<RequestFailedException>(
                () => peer.GetEntityAsync<TableEntity>("health", "probe", cancellationToken: token));
            Assert.Equal("TableNotFound", error.ErrorCode);
        }
    }

    [Fact]
    public async Task MissingTableIsUnavailable()
    {
        var cancellationToken = TestContext.Current.CancellationToken;
        var table = azurite.Service.GetTableClient(AzuriteFixture.NewTableName());
        var error = await Assert.ThrowsAsync<RequestFailedException>(
            () => table.GetEntityAsync<TableEntity>("health", "probe", cancellationToken: cancellationToken));

        Assert.Equal(404, error.Status);
        Assert.Equal("TableNotFound", error.ErrorCode);
        Assert.False(await new TableStorageProbe(table).IsAvailableAsync(cancellationToken));
        await HealthFunctionTests.AssertResponseAsync(new TableStorageProbe(table), 503, "degraded", "unavailable");
        var after = await Assert.ThrowsAsync<RequestFailedException>(
            () => table.GetEntityAsync<TableEntity>("health", "probe", cancellationToken: cancellationToken));
        Assert.Equal("TableNotFound", after.ErrorCode);
    }

    [Fact]
    public async Task RejectedCredentialIsUnavailable()
    {
        var cancellationToken = TestContext.Current.CancellationToken;
        var table = UseWrongKey(azurite.Service.Uri).GetTableClient(azurite.ExistingTable.Name);
        var error = await Assert.ThrowsAsync<RequestFailedException>(
            () => table.GetEntityAsync<TableEntity>("health", "probe", cancellationToken: cancellationToken));

        Assert.Equal(403, error.Status);
        Assert.False(await new TableStorageProbe(table).IsAvailableAsync(cancellationToken));
        await AssertEmptyAsync(azurite.ExistingTable, cancellationToken);
    }

    [Fact]
    public async Task ConnectionRefusedIsUnavailableWithinTheBudget()
    {
        var cancellationToken = TestContext.Current.CancellationToken;
        using var socket = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp);
        socket.Bind(new IPEndPoint(IPAddress.Loopback, 0));
        var endpoint = (IPEndPoint)socket.LocalEndPoint!;
        var table = UseWrongKey(new Uri($"http://{endpoint}/devstoreaccount1"))
            .GetTableClient(TableStorageProbe.TableName);

        var stopwatch = Stopwatch.StartNew();
        Assert.False(await new TableStorageProbe(table).IsAvailableAsync(cancellationToken)
            .WaitAsync(TimeSpan.FromSeconds(3), cancellationToken));
        Assert.InRange(stopwatch.Elapsed, TimeSpan.Zero, TimeSpan.FromSeconds(3));
    }

    [Fact]
    public async Task StalledEndpointIsUnavailableAfterTwoSeconds()
    {
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(TestContext.Current.CancellationToken);
        deadline.CancelAfter(TimeSpan.FromSeconds(5));
        var cancellationToken = deadline.Token;
        using var listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start();
        var table = UseWrongKey(new Uri($"http://{listener.LocalEndpoint}/devstoreaccount1"))
            .GetTableClient(TableStorageProbe.TableName);

        var stopwatch = Stopwatch.StartNew();
        var probe = new TableStorageProbe(table).IsAvailableAsync(cancellationToken);
        using var connection = await listener.AcceptTcpClientAsync(cancellationToken);

        Assert.False(await probe.WaitAsync(cancellationToken));
        Assert.InRange(stopwatch.Elapsed, TimeSpan.FromMilliseconds(1800), TimeSpan.FromSeconds(3));
    }

    private static async Task AssertEmptyAsync(TableClient table, CancellationToken token)
    {
        var rows = new List<TableEntity>();
        await foreach (var row in table.QueryAsync<TableEntity>(cancellationToken: token))
        {
            rows.Add(row);
        }
        Assert.Empty(rows);
    }

    private static TableServiceClient UseWrongKey(Uri endpoint)
    {
        var wrongKey = Convert.ToBase64String(new byte[32]);
        var credential = new TableSharedKeyCredential("devstoreaccount1", wrongKey);
        var options = new TableClientOptions { Transport = LocalTableStorage.Transport, Retry = { MaxRetries = 0 } };
        return new TableServiceClient(endpoint, credential, options);
    }
}
