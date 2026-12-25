using System.Text;
using System.Text.Json;
using Azure.Data.Tables;
using Denz.Api.Account;
using Denz.Api.Me;
using Denz.Api.Sync;
using Denz.Api.Tests.Auth;
using Denz.Api.Tests.Health;
using Microsoft.AspNetCore.Http;
using Microsoft.Extensions.Logging;
using static Denz.Api.Tests.Sync.SyncTestData;

namespace Denz.Api.Tests.Sync;

// One Azurite for all sync tests: each fixture may have to start its own, and tests use separate partitions.
[CollectionDefinition(Name)]
public sealed class SyncStorage : ICollectionFixture<AzuriteFixture>
{
    public const string Name = "Sync storage";
}

// Push, pull and "who am I" through the real middleware and functions, for one fresh account.
internal sealed class SyncEndpointHarness(
    TableClient? table, SyncTypeRegistry? registry = null, IDeletionRecords? deletions = null) : IDisposable
{
    public DenzApiHarness Api { get; } = new(deletions: deletions);
    public FixedTime Time { get; } = new(1_800_000_000_000);
    public SyncTypeRegistry Registry { get; } = registry ?? SyncTypeRegistry.Load();
    public string UserId { get; } = NewId();
    private UserPartitionStore Store { get; } = new(table);

    public static string Bearer(string userId) => $"Bearer {DenzApiHarness.Token(objectId: userId)}";

    public Task<DenzApiHarness.Response> PushRawAsync(
        string body, string? authorization = null, Action<HttpRequest>? change = null) =>
        Api.SendAsync("SyncPush", authorization ?? Bearer(UserId), request =>
        {
            request.ContentType = "application/json";
            request.Body = new MemoryStream(Encoding.UTF8.GetBytes(body));
            change?.Invoke(request);
        }, (request, context) =>
            new PushFunction(Registry, Store, Time, Logger<PushFunction>())
                .Run(request, context, TestContext.Current.CancellationToken));

    public async Task<SyncPushResponse> PushAsync(params SyncRow[] rows)
    {
        var response = await PushRawAsync(Body(rows));
        Assert.Equal(200, response.Status);
        return JsonSerializer.Deserialize<SyncPushResponse>(response.Body, Json)!;
    }

    public Task<DenzApiHarness.Response> PullRawAsync(
        string query = "", string? authorization = null, Action<HttpRequest>? change = null) =>
        Api.SendAsync("SyncPull", authorization ?? Bearer(UserId), request =>
        {
            request.QueryString = new QueryString(query);
            change?.Invoke(request);
        }, (request, context) =>
            new PullFunction(Store, Time, Logger<PullFunction>())
                .Run(request, context, TestContext.Current.CancellationToken));

    public async Task<SyncPullResponse> PullAsync(string cursor = "", int? limit = null)
    {
        var response = await PullRawAsync($"?cursor={cursor}{(limit is null ? "" : $"&limit={limit}")}");
        Assert.Equal(200, response.Status);
        return JsonSerializer.Deserialize<SyncPullResponse>(response.Body, Json)!;
    }

    public async Task<List<SyncRow>> PullAllAsync()
    {
        var rows = new List<SyncRow>();
        var cursor = "";
        SyncPullResponse page;
        do
        {
            page = await PullAsync(cursor);
            rows.AddRange(page.Rows);
            cursor = page.NextCursor;
        }
        while (page.HasMore);
        return rows;
    }

    public async Task<bool> HasCloudDataAsync()
    {
        var response = await Api.SendAsync("Me", Bearer(UserId), null, (request, context) =>
            new MeFunction(new TableCloudDataProbe(table), Logger<MeFunction>())
                .Run(request, context, TestContext.Current.CancellationToken));
        Assert.Equal(200, response.Status);
        return JsonDocument.Parse(response.Body).RootElement.GetProperty("hasCloudData").GetBoolean();
    }

    // What is really stored in an account's partition, ordered by row key.
    public async Task<TableEntity[]> StoredAsync(string? userId = null)
    {
        var entities = new List<TableEntity>();
        await foreach (var entity in table!.QueryAsync<TableEntity>(
            TableClient.CreateQueryFilter($"PartitionKey eq {userId ?? UserId}"),
            cancellationToken: TestContext.Current.CancellationToken))
        {
            entities.Add(entity);
        }
        return [.. entities.OrderBy(entity => entity.RowKey, StringComparer.Ordinal)];
    }

    // Everything stored, including ETags, as comparable text.
    public async Task<string> SnapshotAsync(string? userId = null) => string.Join('\n',
        (await StoredAsync(userId)).Select(entity => $"{entity.RowKey} {entity.ETag} " + string.Join(';',
            entity.Where(property => property.Key is not ("odata.etag" or "Timestamp"))
                .OrderBy(property => property.Key, StringComparer.Ordinal)
                .Select(property => $"{property.Key}={property.Value}"))));

    public void Dispose() => Api.Dispose();

    private ILogger<T> Logger<T>() => LoggerFactory.Create(builder =>
        builder.SetMinimumLevel(LogLevel.Trace).AddProvider(Api.Logs)).CreateLogger<T>();
}
