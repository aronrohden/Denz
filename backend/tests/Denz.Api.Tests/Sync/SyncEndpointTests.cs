using System.Buffers.Text;
using System.Collections.Concurrent;
using System.Diagnostics;
using System.Reflection;
using System.Text;
using System.Text.Json;
using Azure.Core;
using Azure.Core.Pipeline;
using Azure.Data.Tables;
using Denz.Api.Storage;
using Denz.Api.Sync;
using Denz.Api.Tests.Auth;
using Denz.Api.Tests.Health;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Extensions.Logging;
using static Denz.Api.Tests.Sync.SyncTestData;

namespace Denz.Api.Tests.Sync;

[Collection(SyncStorage.Name)]
public sealed class SyncEndpointTests(AzuriteFixture azurite)
{
    private static readonly SyncTypeRegistry AllKindsRegistry = SyncTypeRegistry.Parse(AllKinds);

    private TableClient Table => azurite.ExistingTable;

    private SyncEndpointHarness Account(SyncTypeRegistry? registry = null) => new(Table, registry);

    private static SyncRow Preferences(params (string Name, object? Value, long Time)[] fields) =>
        Row("user_preferences", "self", fields);

    private static SyncRow Note(string id, string title, long time) => Row("note", id, ("title", title, time));

    // Values come back as JSON elements, so rows are compared as JSON with fields in a fixed order.
    private static string State(SyncRow row) => Text(row with
    {
        Fields = row.Fields.OrderBy(field => field.Key, StringComparer.Ordinal).ToDictionary(),
    });

    private static void AssertRows(IEnumerable<SyncRow> actual, params SyncRow[] expected) =>
        Assert.Equal(expected.Select(State), actual.Select(State));

    [Theory]
    [InlineData(nameof(PushFunction), "post", "sync/push")]
    [InlineData(nameof(PullFunction), "get", "sync/pull")]
    public void TriggersMatchTheContract(string function, string method, string route)
    {
        var type = typeof(PushFunction).Assembly.GetType($"Denz.Api.Sync.{function}")!;
        var trigger = type.GetMethod("Run")!.GetParameters()[0].GetCustomAttribute<HttpTriggerAttribute>()!;

        Assert.Equal([method], trigger.Methods!);
        Assert.Equal(route, trigger.Route);
    }

    public static TheoryData<bool, string> RegisteredTypes()
    {
        var data = new TheoryData<bool, string>();
        foreach (var type in SyncTypeRegistry.Load().Types) data.Add(false, type.Code);
        foreach (var type in AllKindsRegistry.Types) data.Add(true, type.Code);
        return data;
    }

    [Theory]
    [MemberData(nameof(RegisteredTypes))]
    public async Task EveryRegisteredTypeRoundTrips(bool allKinds, string code)
    {
        using var account = Account(allKinds ? AllKindsRegistry : null);
        var type = account.Registry.Find(code)!;
        var id = type.Singleton ? "self" : NewId();
        object Sample(FieldSpec field) => field.Kind switch
        {
            FieldKind.Text => "2026Z",
            FieldKind.Code => "lb",
            FieldKind.Ref => "0f8fad5b-d9cb-469f-a165-70867728950e",
            FieldKind.Integer => 5,
            FieldKind.Real => field.Max ?? 500m,
            FieldKind.Boolean => false,
            _ => 1_800_000_000_000,
        };
        var full = Row(code, id, [.. type.Fields.Select(field => (field.Name, (object?)Sample(field), 2000L))]);

        var pushed = await account.PushAsync(full);

        var result = Assert.Single(pushed.Results);
        Assert.Equal((code, id, "accepted", null), (result.Type, result.Id, result.Status, result.Code));
        AssertRows([result.Row!], full);
        AssertRows((await account.PullAsync()).Rows, full);

        // Null values survive as null, not as missing fields.
        var cleared = Row(code, id,
            [.. type.Fields.Select(field => (field.Name, field.Nullable ? null : (object?)Sample(field), 3000L))]);
        await account.PushAsync(cleared);
        AssertRows((await account.PullAsync()).Rows, cleared);
    }

    [Fact]
    public async Task APushWritesTheRowItsChangeEntryAndTheCounterTogether()
    {
        using var account = Account();
        var profile = "user_profile|self";

        await account.PushAsync(Profile("Aron", 2000));
        var first = await account.StoredAsync();
        await account.PushAsync(Profile("Aron R", 3000));
        var second = await account.StoredAsync();

        Assert.Equal([profile, $"~c|0000000000000000001|{profile}", "~meta"], first.Select(entity => entity.RowKey));
        // The previous change entry is gone, so a pull returns each item once.
        Assert.Equal([profile, $"~c|0000000000000000002|{profile}", "~meta"], second.Select(entity => entity.RowKey));
        Assert.All(second.Take(2), entity =>
        {
            Assert.Equal("Aron R", entity.GetString("display_name"));
            Assert.Equal(3000, entity.GetInt64("display_name_changed_at"));
            Assert.Equal(1000, entity.GetInt64("created_at"));
            Assert.Equal(2, entity.GetInt64("seq"));
            Assert.False(entity.GetBoolean("del"));
            Assert.False(entity.ContainsKey("deleted_at"));
        });
        Assert.Equal(2, second[2].GetInt64("seq"));
    }

    // Spec "Response lost" and "App killed mid-sync".
    [Fact]
    public async Task ResendingChangesStoresNothingNewAndReturnsTheSameRows()
    {
        using var account = Account(AllKindsRegistry);
        SyncRow[] batch = [Note(NewId(), "one", 2000), Note(NewId(), "two", 2000), Deleted("note", NewId(), 2500)];
        var first = await account.PushAsync(batch);
        var stored = await account.SnapshotAsync();

        account.Time.Milliseconds += 60_000;
        var again = await account.PushAsync(batch);
        var partly = await account.PushAsync(batch[1], batch[1]);

        Assert.Equal(stored, await account.SnapshotAsync());
        Assert.Equal(first.Results.Select(result => State(result.Row!)), again.Results.Select(result => State(result.Row!)));
        Assert.All(again.Results, result => Assert.Equal("accepted", result.Status));
        Assert.All(partly.Results, result => AssertRows([result.Row!], batch[1]));
        Assert.Equal(3, (await account.PullAsync()).Rows.Count);
    }

    [Fact]
    public async Task ResendingAFutureStampedChangeAfterALostResponseStoresNothingNew()
    {
        using var account = Account();
        var ahead = Profile("Aron", account.Time.Milliseconds + 31_536_000_000);
        await account.PushAsync(ahead);
        var stored = await account.SnapshotAsync();

        account.Time.Milliseconds += 60_000;
        await account.PushAsync(ahead);

        Assert.Equal(stored, await account.SnapshotAsync());
    }

    // How a device with only refused rows learns that the registry has changed.
    [Fact]
    public async Task APushWithoutRowsAnswersWithTheRegistryVersionAndStoresNothing()
    {
        using var account = Account();

        var response = await account.PushAsync();

        Assert.Empty(response.Results);
        Assert.Equal(account.Registry.Version, response.RegistryVersion);
        Assert.Empty(await account.StoredAsync());
    }

    [Fact]
    public async Task TheSameRowTwiceInOneRequestIsMergedOnce()
    {
        using var account = Account();

        var response = await account.PushAsync(Profile("old", 2000), Profile("new", 3000));

        Assert.All(response.Results, result => AssertRows([result.Row!], Profile("new", 3000)));
        AssertRows((await account.PullAsync()).Rows, Profile("new", 3000));
    }

    // Spec "Clock a year ahead".
    [Fact]
    public async Task AClockAYearAheadDoesNotWinForever()
    {
        using var account = Account();
        var phone = await account.PushAsync(
            Preferences(("weight_unit", "lb", account.Time.Milliseconds + 31_536_000_000)));
        Assert.Equal(account.Time.Milliseconds, phone.Results[0].Row!.Fields["weight_unit"].T);

        account.Time.Milliseconds += 60_000;
        var tablet = Preferences(("weight_unit", "kg", account.Time.Milliseconds));
        await account.PushAsync(tablet);

        AssertRows((await account.PullAsync()).Rows, tablet);
    }

    // Spec "Exactly the same change time": the first to arrive stays, and both devices are told so.
    [Fact]
    public async Task ExactlyTheSameChangeTimeKeepsTheStoredValue()
    {
        using var account = Account();
        await account.PushAsync(Profile("phone", 2000));

        var tablet = await account.PushAsync(Profile("tablet", 2000));

        AssertRows([tablet.Results[0].Row!], Profile("phone", 2000));
        AssertRows((await account.PullAsync()).Rows, Profile("phone", 2000));
    }

    // Spec "Older tablet edits an item": fields it does not send are kept.
    [Fact]
    public async Task FieldsARequestDoesNotSendAreKept()
    {
        using var account = Account();
        await account.PushAsync(Preferences(("weight_unit", "kg", 2000), ("distance_unit", "mi", 2000)));

        await account.PushAsync(Preferences(("weight_unit", "lb", 3000)));

        AssertRows((await account.PullAsync()).Rows,
            Preferences(("weight_unit", "lb", 3000), ("distance_unit", "mi", 2000)));
    }

    // Spec "A delete wins over a concurrent edit" (both orders) and "Restored copy from an old device".
    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task ADeleteWinsOverAConcurrentEdit(bool deleteFirst)
    {
        using var account = Account(AllKindsRegistry);
        var id = NewId();
        await account.PushAsync(Note(id, "one", 2000));
        var delete = Deleted("note", id, 2500);
        var edit = Note(id, "two", 9000);

        await account.PushAsync(deleteFirst ? delete : edit);
        var response = await account.PushAsync(deleteFirst ? edit : delete);
        var restored = await account.PushAsync(Note(id, "new", 99_000));

        AssertRows([response.Results[0].Row!], delete);
        AssertRows([restored.Results[0].Row!], delete);
        AssertRows((await account.PullAsync()).Rows, delete);
    }

    // Spec "Deleted name is not kept".
    [Fact]
    public async Task ADeletionRemovesTheContentAndKeepsTheMarker()
    {
        using var account = Account();
        await account.PushAsync(Profile("Secret Name", 2000));

        await account.PushAsync(Deleted("user_profile", "self", 3000) with
        {
            Fields = new() { ["display_name"] = new("Secret Name", 2000) },
        });

        var stored = await account.StoredAsync();
        Assert.DoesNotContain("Secret Name", await account.SnapshotAsync());
        Assert.Equal(3, stored.Length);
        Assert.All(stored.Take(2), entity =>
        {
            Assert.True(entity.GetBoolean("del"));
            Assert.Equal(3000, entity.GetInt64("deleted_at"));
            Assert.Equal(("user_profile", "self"), (entity.GetString("type"), entity.GetString("id")));
            Assert.Equal(["PartitionKey", "RowKey", "Timestamp", "created_at", "del", "deleted_at", "id", "odata.etag", "seq", "type"],
                entity.Keys.Order(StringComparer.Ordinal));
        });
        AssertRows((await account.PullAsync()).Rows, Deleted("user_profile", "self", 3000));
    }

    // Spec "Unknown data type", "Text too long", "One change refused" and "Connection drops halfway" (server side).
    [Fact]
    public async Task RefusedRowsAreReportedAndTheOthersAreStored()
    {
        using var account = Account();

        var response = await account.PushAsync(
            Row("unknown", "self"),
            Preferences(("weight_unit", "lb", 2000)),
            Profile(new string('a', 41), 2000),
            Row("user_profile", "self", ("height", 1, 2000)));

        Assert.Equal(["unknown_type", null, "invalid_value", "unknown_field"], response.Results.Select(result => result.Code));
        Assert.Equal(["rejected", "accepted", "rejected", "rejected"], response.Results.Select(result => result.Status));
        Assert.Equal([false, true, false, false], response.Results.Select(result => result.Row is not null));
        Assert.Equal(account.Registry.Version, response.RegistryVersion);
        Assert.Equal(account.Time.Milliseconds, response.ServerTime);
        Assert.Equal(["user_preferences|self", "~c|0000000000000000001|user_preferences|self", "~meta"],
            (await account.StoredAsync()).Select(entity => entity.RowKey));
    }

    [Fact]
    public async Task RejectedRowsOmitTheStoredRow()
    {
        using var account = Account();

        var response = await account.PushRawAsync(Body(Row("unknown", "self")));

        var result = JsonDocument.Parse(response.Body).RootElement.GetProperty("results")[0];
        Assert.Equal(["type", "id", "status", "code"], result.EnumerateObject().Select(property => property.Name));
    }

    // Spec "Oversized request" and "Malformed request".
    [Theory]
    [InlineData("rows", 413)]
    [InlineData("size", 413)]
    [InlineData("syntax", 400)]
    [InlineData("member", 400)]
    [InlineData("shape", 400)]
    public async Task ARefusedRequestStoresNothing(string problem, int status)
    {
        using var account = Account();
        var valid = Body(Profile("Aron", 2000));
        var body = problem switch
        {
            "rows" => Body([.. Enumerable.Repeat(Profile("Aron", 2000), 31)]),
            "size" => valid.PadRight(1024 * 1024 + 1),
            "syntax" => valid[..^1],
            "member" => valid[..^1] + ",\"userId\":\"x\"}",
            _ => """{"rows":[{"type":"user_profile","id":"self"}]}""",
        };

        var response = await account.PushRawAsync(body);

        Assert.Equal((status, ""), (response.Status, response.Body));
        Assert.Empty(await account.StoredAsync());
    }

    // Spec "No token".
    [Theory]
    [InlineData("")]
    [InlineData("Bearer not-a-token")]
    [InlineData("expired")]
    public async Task WithoutAValidTokenNothingIsReadOrWritten(string authorization)
    {
        using var account = Account();
        await account.PushAsync(Profile("Aron", 2000));
        var stored = await account.SnapshotAsync();
        if (authorization == "expired")
        {
            authorization = $"Bearer {DenzApiHarness.Token(objectId: account.UserId, expires: TimeSpan.FromMinutes(-10))}";
        }

        var push = await account.PushRawAsync(Body(Profile("changed", 9000)), authorization);
        var pull = await account.PullRawAsync(authorization: authorization);

        Assert.All([push, pull], response => Assert.Equal((401, "", false), (response.Status, response.Body, response.Executed)));
        Assert.Equal(stored, await account.SnapshotAsync());
    }

    [Fact]
    public async Task WithoutTheDataPermissionNothingIsReadOrWritten()
    {
        using var account = Account();
        var authorization = $"Bearer {DenzApiHarness.Token(objectId: account.UserId, scope: "Data.Read")}";

        var push = await account.PushRawAsync(Body(Profile("Aron", 2000)), authorization);
        var pull = await account.PullRawAsync(authorization: authorization);

        Assert.All([push, pull], response => Assert.Equal((403, false), (response.Status, response.Executed)));
        Assert.Empty(await account.StoredAsync());
    }

    // Spec "Two accounts" and "Request names another account".
    [Fact]
    public async Task AnAccountOnlyReachesItsOwnData()
    {
        using var a = Account();
        using var b = Account();
        await b.PushAsync(Profile("B", 2000));
        var bStored = await b.SnapshotAsync();
        var bCursor = (await b.PullAsync()).NextCursor;
        await a.PushAsync(Profile("A", 3000));

        var named = await a.PushRawAsync(Body(Profile("A2", 4000)), change: request =>
        {
            request.Path = $"/api/sync/push/{b.UserId}";
            request.QueryString = new($"?userId={b.UserId}&oid={b.UserId}");
            request.RouteValues["userId"] = b.UserId;
            request.Headers["x-user-id"] = b.UserId;
            request.Headers["x-ms-client-principal-id"] = b.UserId;
        });
        var refused = new[]
        {
            await a.PushRawAsync($$"""{"userId":"{{b.UserId}}","rows":[]}"""),
            await a.PushRawAsync(Body(Profile("x", 9000)).Replace("\"type\"", $"\"oid\":\"{b.UserId}\",\"type\"")),
        };
        var rejected = await a.PushAsync(
            Row("user_profile", b.UserId, ("display_name", "x", 9000)),
            Row($"{b.UserId}|user_profile", "self"),
            Row("user_profile", "self", ("PartitionKey", b.UserId, 9000)));
        var pulled = await a.PullRawAsync($"?cursor={bCursor}&userId={b.UserId}&partition={b.UserId}");
        var everything = await a.PullAsync();

        Assert.Equal(200, named.Status);
        Assert.All(refused, response => Assert.Equal(400, response.Status));
        Assert.Equal(["invalid_id", "unknown_type", "unknown_field"], rejected.Results.Select(result => result.Code));
        AssertRows(everything.Rows, Profile("A2", 4000));
        Assert.DoesNotContain("\"B\"", pulled.Body);
        Assert.Equal(bStored, await b.SnapshotAsync());
        AssertRows((await b.PullAsync()).Rows, Profile("B", 2000));
    }

    [Fact]
    public async Task PullsPagesOfAHundredInCommitOrder()
    {
        using var account = Account(AllKindsRegistry);
        var ids = Enumerable.Range(0, 250).Select(_ => NewId()).ToArray();
        foreach (var batch in ids.Chunk(30))
        {
            await account.PushAsync([.. batch.Select(id => Note(id, "one", 2000))]);
        }

        var first = await account.PullAsync();
        var second = await account.PullAsync(first.NextCursor);
        var third = await account.PullAsync(second.NextCursor);
        var done = await account.PullAsync(third.NextCursor);

        Assert.Equal([100, 100, 50, 0], new[] { first, second, third, done }.Select(page => page.Rows.Count));
        Assert.Equal([true, true, false, false], new[] { first, second, third, done }.Select(page => page.HasMore));
        Assert.Equal(third.NextCursor, done.NextCursor);
        Assert.Equal(ids.Order(), new[] { first, second, third }.SelectMany(page => page.Rows).Select(row => row.Id).Order());
        Assert.Single((await account.PullAsync(limit: 1)).Rows);

        await account.PushAsync(Note(ids[0], "two", 3000));
        AssertRows((await account.PullAsync(third.NextCursor)).Rows, Note(ids[0], "two", 3000));
    }

    // 30 changed rows are the largest transaction: 91 operations. The time bound only guards against gross regressions.
    [Fact]
    public async Task AFullPushOfChangedRowsFitsOneTransaction()
    {
        using var account = Account(AllKindsRegistry);
        var ids = Enumerable.Range(0, 30).Select(_ => NewId()).ToArray();
        await account.PushAsync([.. ids.Select(id => Note(id, "one", 2000))]);
        var started = Stopwatch.GetTimestamp();

        var response = await account.PushAsync([.. ids.Select(id => Note(id, "two", 3000))]);

        Assert.True(Stopwatch.GetElapsedTime(started) < TimeSpan.FromSeconds(10));
        Assert.All(response.Results, result => Assert.Equal("accepted", result.Status));
        var stored = await account.StoredAsync();
        Assert.Equal(61, stored.Length);
        Assert.Equal(2, stored.Single(entity => entity.RowKey == "~meta").GetInt64("seq"));
    }

    [Fact]
    public async Task AnEmptyAccountPullsNothing()
    {
        using var account = Account();

        var page = await account.PullAsync();

        Assert.Empty(page.Rows);
        Assert.Equal(("", false, account.Time.Milliseconds), (page.NextCursor, page.HasMore, page.ServerTime));
    }

    [Theory]
    [InlineData("?limit=0")]
    [InlineData("?limit=101")]
    [InlineData("?limit=-1")]
    [InlineData("?limit=ten")]
    [InlineData("?limit=")]
    [InlineData("?limit=1&limit=2")]
    [InlineData("?cursor=!!!")]
    [InlineData("?cursor=bm90LWEta2V5")]
    [InlineData("?cursor=~meta")]
    [InlineData("?cursor=a&cursor=b")]
    public async Task RefusesAnInvalidCursorOrLimit(string query)
    {
        using var account = Account();

        var response = await account.PullRawAsync(query);

        Assert.Equal((400, ""), (response.Status, response.Body));
    }

    [Theory]
    [InlineData("~meta")]
    [InlineData("~c|0000000000000000001|user_profile|self' or PartitionKey ne '")]
    [InlineData("~c|1|user_profile|self")]
    [InlineData("user_profile|self")]
    public async Task RefusesAWellEncodedCursorThatIsNotAChangeKey(string key)
    {
        using var account = Account();

        var response = await account.PullRawAsync($"?cursor={Base64Url.EncodeToString(Encoding.UTF8.GetBytes(key))}");

        Assert.Equal(400, response.Status);
    }

    [Fact]
    public async Task ParallelPushesLoseNoUpdateAndPullsSeeNoGap()
    {
        var registry = SyncTypeRegistry.Parse("""
            {"types":[{"code":"note","singleton":false,"fields":[
              {"name":"a","kind":"integer","nullable":false},{"name":"b","kind":"integer","nullable":false},
              {"name":"c","kind":"integer","nullable":false},{"name":"d","kind":"integer","nullable":false}]}]}
            """);
        using var account = Account(registry);
        var shared = NewId();
        var created = new ConcurrentBag<string> { shared };
        var commits = 0;

        async Task WriteAsync(string field)
        {
            for (var round = 1; round <= 8; round++)
            {
                var own = NewId();
                created.Add(own);
                var body = Body(Row("note", shared, (field, round, round)), Row("note", own, (field, round, round)));
                DenzApiHarness.Response response;
                // As a device does when the server gives up on a contended write.
                while ((response = await account.PushRawAsync(body)).Status == 503)
                {
                    await Task.Delay(20, TestContext.Current.CancellationToken);
                }
                Assert.Equal(200, response.Status);
                Interlocked.Increment(ref commits);
            }
        }

        var seen = new Dictionary<string, string>();
        var cursor = "";
        async Task DrainAsync()
        {
            SyncPullResponse page;
            do
            {
                page = await account.PullAsync(cursor, 3);
                foreach (var row in page.Rows) seen[row.Id] = State(row);
                cursor = page.NextCursor;
            }
            while (page.HasMore);
        }

        var writers = Task.WhenAll(new[] { "a", "b", "c", "d" }.Select(field => Task.Run(() => WriteAsync(field))));
        while (!writers.IsCompleted) await DrainAsync();
        await writers;
        await DrainAsync();

        Assert.Equal(created.Order(), seen.Keys.Order());
        var fresh = (await account.PullAllAsync()).ToDictionary(row => row.Id, State);
        Assert.Equal(fresh.OrderBy(row => row.Key), seen.OrderBy(row => row.Key));
        var stored = await account.StoredAsync();
        var item = stored.Single(entity => entity.RowKey == $"note|{shared}");
        Assert.All(["a", "b", "c", "d"], field => Assert.Equal(8, item.GetInt64(field)));
        Assert.Equal(commits, stored.Single(entity => entity.RowKey == "~meta").GetInt64("seq"));
    }

    [Theory]
    [InlineData(1, 200)]
    [InlineData(4, 200)]
    [InlineData(5, 503)]
    public async Task RetriesAConflictingCommitFiveTimesAndThenAnswers503(int conflicts, int status)
    {
        using var account = Account();
        var racing = new RacingWriter(Table, account.UserId, conflicts);
        var options = new TableClientOptions { Retry = { MaxRetries = 0 } };
        options.AddPolicy(racing, HttpPipelinePosition.PerCall);
        var contended = LocalTableStorage.Create(azurite.Service.Uri.Port, options).GetTableClient(Table.Name);
        using var device = new SyncEndpointHarness(contended);

        var response = await device.PushRawAsync(Body(Profile("Aron", 2000)), SyncEndpointHarness.Bearer(account.UserId));

        Assert.Equal(status, response.Status);
        Assert.Equal(Math.Min(conflicts + 1, 5), racing.Commits);
        Assert.Equal(status == 503 ? "5" : "", response.Headers.RetryAfter.ToString());
        Assert.Equal(status == 200, (await account.StoredAsync()).Any(entity => entity.RowKey == "user_profile|self"));
    }

    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task UnavailableStorageAnswers503WithoutDetail(bool configured)
    {
        var missing = configured ? azurite.Service.GetTableClient(AzuriteFixture.NewTableName()) : null;
        using var account = new SyncEndpointHarness(missing);

        var push = await account.PushRawAsync(Body(Profile("Secret Name", 2000)));
        var pull = await account.PullRawAsync();

        Assert.All([push, pull], response =>
        {
            Assert.Equal((503, ""), (response.Status, response.Body));
            Assert.Equal("5", response.Headers.RetryAfter.ToString());
        });
        Assert.Equal(2, account.Api.Logs.Entries.Count(entry => entry.Level == LogLevel.Warning));
        Assert.All(account.Api.Logs.Entries, entry => Assert.DoesNotContain("Secret Name", entry.Text));
    }

    [Fact]
    public async Task ResponsesAreNotCachedAndLogsCarryOnlyCountsCodesAndDurations()
    {
        using var account = Account(AllKindsRegistry);
        var id = NewId();

        var push = await account.PushRawAsync(Body(Note(id, "Zyx", 2000), Row("Secret-type", "Secret-id")));
        var pull = await account.PullRawAsync();
        var cursor = JsonSerializer.Deserialize<SyncPullResponse>(pull.Body, Json)!.NextCursor;
        await account.PullRawAsync($"?cursor={cursor}");

        Assert.All([push, pull], response => Assert.Equal("no-store", response.Headers.CacheControl.ToString()));
        var logs = string.Join('\n', account.Api.Logs.Entries.Select(entry => entry.Text));
        Assert.Contains("1 accepted, 1 rejected (unknown_type)", logs);
        Assert.Contains("Sync pull: 1 rows", logs);
        Assert.All(new[] { "Zyx", "Secret", id, account.UserId, cursor }, value => Assert.DoesNotContain(value, logs));
    }

    // Changes the account's counter just before a commit reaches storage, as another device's commit would.
    private sealed class RacingWriter(TableClient table, string userId, int conflicts) : HttpPipelinePolicy
    {
        public int Commits { get; private set; }

        public override async ValueTask ProcessAsync(HttpMessage message, ReadOnlyMemory<HttpPipelinePolicy> pipeline)
        {
            if (message.Request.Uri.Path.EndsWith("$batch", StringComparison.Ordinal) && Commits++ < conflicts)
            {
                var meta = await table.GetEntityIfExistsAsync<TableEntity>(userId, "~meta");
                var sequence = meta.HasValue ? meta.Value!.GetInt64("seq") : 0;
                await table.UpsertEntityAsync(new TableEntity(userId, "~meta") { ["seq"] = sequence });
            }
            await ProcessNextAsync(message, pipeline);
        }

        public override void Process(HttpMessage message, ReadOnlyMemory<HttpPipelinePolicy> pipeline) =>
            throw new NotSupportedException();
    }
}
