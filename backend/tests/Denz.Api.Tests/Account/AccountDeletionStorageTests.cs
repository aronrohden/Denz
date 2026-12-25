using System.Diagnostics;
using System.Text;
using Azure;
using Azure.Data.Tables;
using Denz.Api.Account;
using Denz.Api.Sync;
using Denz.Api.Tests.Auth;
using Denz.Api.Tests.Health;
using Denz.Api.Tests.Sync;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;
using static Denz.Api.Tests.Sync.SyncTestData;

namespace Denz.Api.Tests.Account;

// Deletion, the guard and sync against Azurite, with a user data table and a record table of their own.
[Collection(SyncStorage.Name)]
public sealed class AccountDeletionStorageTests(AzuriteFixture azurite) : IAsyncLifetime
{
    private static readonly TimeSpan Budget = TimeSpan.FromSeconds(20);
    private static CancellationToken Token => TestContext.Current.CancellationToken;

    private readonly TableClient data = azurite.Service.GetTableClient(AzuriteFixture.NewTableName());
    private readonly TableClient recordTable = azurite.Service.GetTableClient(AzuriteFixture.NewTableName());
    private readonly SteppingTime time = new();
    private DeletionRecords records = null!;
    private AccountEraser eraser = null!;
    private SyncEndpointHarness user = null!;

    public async ValueTask InitializeAsync()
    {
        await data.CreateAsync(Token);
        await recordTable.CreateAsync(Token);
        records = new DeletionRecords(recordTable);
        eraser = new AccountEraser([data], time);
        user = new SyncEndpointHarness(data, deletions: records);
    }

    public async ValueTask DisposeAsync()
    {
        user?.Dispose();
        await data.DeleteAsync();
        await recordTable.DeleteAsync();
    }

    [Fact]
    public async Task EveryRecordOfTheAccountIsDeletedAndOtherAccountsStayUnchanged()
    {
        using var other = new SyncEndpointHarness(data, deletions: records);
        foreach (var account in new[] { user, other })
        {
            await account.PushAsync(Profile("Aron", 2000), Deleted("user_profile", "self", 3000));
        }
        await data.AddEntityAsync(new TableEntity(user.UserId, "body_metric|1") { ["del"] = true }, Token);
        var stored = await user.StoredAsync();
        Assert.Contains(stored, entity => entity.RowKey == "~meta");
        Assert.Contains(stored, entity => entity.RowKey.StartsWith("~c|", StringComparison.Ordinal));
        Assert.Contains(stored, entity => entity.GetBoolean("del") == true);
        var untouched = await user.SnapshotAsync(other.UserId);

        var response = await DeleteAsync();

        Assert.Equal((200, """{"status":"completed","identity":"pending"}"""), (response.Status, response.Body));
        Assert.Empty(await user.StoredAsync());
        Assert.Equal(untouched, await user.SnapshotAsync(other.UserId));
        Assert.Null(await records.FindAsync(other.UserId, Token));
        var record = (await records.FindAsync(user.UserId, Token))!;
        Assert.Equal("app", record.Source);
        Assert.NotNull(record.DataDeletedAt);
        Assert.Null(record.IdentityDeletedAt);
    }

    [Fact]
    public async Task AnAccountWithoutCloudDataSucceeds()
    {
        var response = await DeleteAsync();

        Assert.Equal((200, """{"status":"completed","identity":"pending"}"""), (response.Status, response.Body));
        Assert.NotNull((await records.FindAsync(user.UserId, Token))!.DataDeletedAt);
    }

    [Fact]
    public async Task RepeatingGivesTheSameOutcomeAndKeepsTheFirstTimes()
    {
        var first = await DeleteAsync();
        var stored = (await records.FindAsync(user.UserId, Token))!;
        time.Now += TimeSpan.FromDays(1);

        var second = await DeleteAsync();

        Assert.Equal((first.Status, first.Body), (second.Status, second.Body));
        Assert.Equal(stored, await records.FindAsync(user.UserId, Token));
    }

    [Fact]
    public async Task ALargeAccountContinuesUntilNothingIsLeft()
    {
        await SeedAsync(1250);
        // Each batch costs five of the twenty seconds.
        time.Step = TimeSpan.FromSeconds(5);

        var response = await DeleteAsync();

        Assert.Equal((202, """{"status":"inProgress"}"""), (response.Status, response.Body));
        Assert.Equal(950, (await user.StoredAsync()).Length);
        Assert.Null((await records.FindAsync(user.UserId, Token))!.DataDeletedAt);
        var calls = 1;
        while (response.Status == 202 && calls < 10)
        {
            response = await DeleteAsync();
            calls++;
        }
        Assert.Equal((200, 5), (response.Status, calls));
        Assert.Empty(await user.StoredAsync());
        Assert.NotNull((await records.FindAsync(user.UserId, Token))!.DataDeletedAt);
    }

    [Fact]
    public async Task MoreThanOnePageIsErasedInOneCall()
    {
        await SeedAsync(1001);

        Assert.True(await eraser.EraseAsync(user.UserId, Budget, Token));

        Assert.Empty(await user.StoredAsync());
    }

    [Fact]
    public async Task AnInterruptedDeletionLeavesTheAccountBlockedAndARepeatFinishesIt()
    {
        await SeedAsync(250);
        time.OnRead = read =>
        {
            if (read == 3) throw new RequestFailedException(503, "Interrupted.");
        };

        var interrupted = await DeleteAsync();

        Assert.Equal(503, interrupted.Status);
        Assert.Equal(150, (await user.StoredAsync()).Length);
        Assert.Null((await records.FindAsync(user.UserId, Token))!.DataDeletedAt);
        Assert.Equal(410, (await user.PullRawAsync()).Status);
        time.OnRead = null;

        var repeated = await DeleteAsync();

        Assert.Equal((200, """{"status":"completed","identity":"pending"}"""), (repeated.Status, repeated.Body));
        Assert.Empty(await user.StoredAsync());
    }

    [Fact]
    public async Task APushThatWritesDuringTheDeletionIsRemovedToo()
    {
        await SeedAsync(150);
        // A push that passed the guard before the record existed commits after the first batch was listed.
        time.OnRead = read =>
        {
            if (read == 2)
            {
                new UserPartitionStore(data).MergeAsync(user.UserId, [Profile("late", 2000)], 5000, Token)
                    .GetAwaiter().GetResult();
            }
        };

        var response = await DeleteAsync();

        Assert.Equal(200, response.Status);
        Assert.Empty(await user.StoredAsync());
    }

    [Fact]
    public async Task ARecordDeletedByAnotherRunDoesNotStopTheErase()
    {
        await SeedAsync(150);
        time.OnRead = read =>
        {
            if (read == 2) data.DeleteEntity(user.UserId, "row|0000", cancellationToken: Token);
        };

        Assert.True(await eraser.EraseAsync(user.UserId, Budget, Token));

        Assert.Empty(await user.StoredAsync());
    }

    [Fact]
    public async Task NothingIsStoredForADeletedAccount()
    {
        await user.PushAsync(Profile("Aron", 2000));
        Assert.Equal(200, (await DeleteAsync()).Status);

        var push = await user.PushRawAsync(Body(Profile("again", 4000)));

        Assert.Equal((410, ""), (push.Status, push.Body));
        Assert.Equal(410, (await user.PullRawAsync()).Status);
        Assert.Empty(await user.StoredAsync());
    }

    [Fact]
    public async Task AMissingRecordTableLetsNothingThrough()
    {
        var missing = new DeletionRecords(azurite.Service.GetTableClient(AzuriteFixture.NewTableName()));
        using var blocked = new SyncEndpointHarness(data, deletions: missing);

        var response = await blocked.PushRawAsync(Body(Profile("Aron", 2000)));

        Assert.Equal((503, ""), (response.Status, response.Body));
        Assert.Empty(await blocked.StoredAsync());
    }

    [Fact]
    public async Task MissingStorageSettingsAnswer503()
    {
        await Assert.ThrowsAsync<RequestFailedException>(() => new DeletionRecords(null).FindAsync(user.UserId, Token));
        await Assert.ThrowsAsync<RequestFailedException>(() =>
            new AccountEraser(null, time).EraseAsync(user.UserId, Budget, Token));
    }

    [Fact]
    public async Task AThousandRecordsAreDeletedWithinTenSeconds()
    {
        // Stored as sync stores them: each record has a change entry, and the account has one counter.
        var store = new UserPartitionStore(data);
        foreach (var batch in Enumerable.Range(0, 1000).Select(index => Row("user_profile", $"{index:D4}",
            ("display_name", "Aron", 2000))).Chunk(30))
        {
            await store.MergeAsync(user.UserId, batch, 5000, Token);
        }
        Assert.Equal(2001, (await user.StoredAsync()).Length);

        var started = Stopwatch.GetTimestamp();
        var response = await DeleteAsync();
        var elapsed = Stopwatch.GetElapsedTime(started);

        TestContext.Current.TestOutputHelper?.WriteLine($"Deleting 1,000 records: {elapsed.TotalMilliseconds:F0} ms.");
        Assert.Equal(200, response.Status);
        Assert.Empty(await user.StoredAsync());
        Assert.True(elapsed <= TimeSpan.FromSeconds(10), $"Deleting 1,000 records took {elapsed.TotalSeconds:F1} s.");
    }

    [Fact]
    public async Task TheGuardAddsAtMostFiftyMilliseconds()
    {
        async Task<double> MedianAsync(bool guarded)
        {
            user.Api.Guarded = guarded;
            var samples = new List<double>();
            for (var call = 0; call < 21; call++)
            {
                var started = Stopwatch.GetTimestamp();
                Assert.False(await user.HasCloudDataAsync());
                samples.Add(Stopwatch.GetElapsedTime(started).TotalMilliseconds);
            }
            return samples.Order().ElementAt(samples.Count / 2);
        }

        // The first calls warm up the connection and the token validation.
        await MedianAsync(true);
        var without = await MedianAsync(false);
        var guarded = await MedianAsync(true);

        TestContext.Current.TestOutputHelper?.WriteLine($"Guard overhead: {guarded - without:F1} ms median.");
        Assert.True(guarded - without <= 50, $"Guard overhead {guarded - without:F1} ms.");
    }

    private Task<DenzApiHarness.Response> DeleteAsync() =>
        user.Api.SendAsync(AccountDeletionFunction.Name, SyncEndpointHarness.Bearer(user.UserId),
            request => request.Body = new MemoryStream(Encoding.UTF8.GetBytes("""{"confirm":"delete-my-account"}""")),
            (request, context) => new AccountDeletionFunction(records, eraser, time,
                    user.Api.Services.GetRequiredService<ILogger<AccountDeletionFunction>>())
                .Run(request, context, Token));

    private async Task SeedAsync(int count)
    {
        foreach (var batch in Enumerable.Range(0, count).Chunk(100))
        {
            await data.SubmitTransactionAsync(batch.Select(index => new TableTransactionAction(
                TableTransactionActionType.Add, new TableEntity(user.UserId, $"row|{index:D4}"))), Token);
        }
    }

    // Time passes only by Step at each reading of the clock, which the eraser does before every batch.
    private sealed class SteppingTime : TimeProvider
    {
        private long reads;
        private long elapsed;

        public DateTimeOffset Now { get; set; } = DateTimeOffset.FromUnixTimeMilliseconds(1_800_000_000_000);
        public TimeSpan Step { get; set; }
        public Action<long>? OnRead { get; set; }

        public override long TimestampFrequency => TimeSpan.TicksPerSecond;

        public override DateTimeOffset GetUtcNow() => Now;

        public override long GetTimestamp()
        {
            OnRead?.Invoke(++reads);
            return elapsed += Step.Ticks;
        }
    }
}
