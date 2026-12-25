using System.Net;
using System.Text;
using System.Text.Json;
using Azure.Core;
using Azure.Data.Tables;
using Azure.Identity;
using Denz.AccountTool;
using Denz.Api.Account;
using Denz.Api.Storage;
using Denz.Api.Tests.Health;
using Denz.Api.Tests.Storage;
using Denz.Api.Tests.Sync;
using static Denz.Api.Tests.Sync.SyncTestData;

namespace Denz.Api.Tests.Account;

// The owner's commands against Azurite, with a stand-in for the external tenant's Graph.
[Collection(SyncStorage.Name)]
public sealed class AccountToolTests(AzuriteFixture azurite) : IAsyncLifetime
{
    private const string Email = "person@example.com";
    private const string Issuer = "fixturetenant.onmicrosoft.com";
    private static CancellationToken Token => TestContext.Current.CancellationToken;

    private readonly TableClient data = azurite.Service.GetTableClient(AzuriteFixture.NewTableName());
    private readonly TableClient recordTable = azurite.Service.GetTableClient(AzuriteFixture.NewTableName());
    private readonly FixedClock clock = new();
    private readonly FakeGraph graph = new();
    private DeletionRecords records = null!;

    public async ValueTask InitializeAsync()
    {
        await data.CreateAsync(Token);
        await recordTable.CreateAsync(Token);
        records = new DeletionRecords(recordTable);
    }

    public async ValueTask DisposeAsync()
    {
        await data.DeleteAsync();
        await recordTable.DeleteAsync();
    }

    [Fact]
    public async Task CompleteRemovesTheIdentityForGoodAndRecordsWhen()
    {
        var id = graph.Add(Email);
        await RequestedAsync(id, days: 1);
        await records.SetDataDeletedAsync(id, clock.Now.AddDays(-1), Token);

        var (exit, _) = await RunAsync("complete");

        Assert.Equal(DeletionCommands.Done, exit);
        Assert.Empty(graph.Users);
        Assert.Empty(graph.RecycleBin);
        Assert.Equal([$"DELETE users/{id}", $"DELETE directory/deletedItems/{id}"], graph.Calls);
        var record = (await records.FindAsync(id, Token))!;
        Assert.Equal(clock.Now, record.IdentityDeletedAt);
        Assert.Equal(clock.Now.AddDays(-1), record.DataDeletedAt);
    }

    [Fact]
    public async Task RemainingDataIsDeletedBeforeTheIdentity()
    {
        var id = graph.Add(Email);
        var other = NewId();
        await SeedAsync(id, 150);
        await SeedAsync(other, 2);
        await RequestedAsync(id, days: 1);
        var leftAtIdentityRemoval = -1;
        graph.OnDelete = () => leftAtIdentityRemoval = leftAtIdentityRemoval < 0 ? Count(id) : leftAtIdentityRemoval;

        var (exit, _) = await RunAsync("complete");

        Assert.Equal(DeletionCommands.Done, exit);
        Assert.Equal(0, leftAtIdentityRemoval);
        Assert.Equal(0, Count(id));
        Assert.Equal(2, Count(other));
        Assert.Equal(clock.Now, (await records.FindAsync(id, Token))!.DataDeletedAt);
    }

    [Fact]
    public async Task DataWrittenAfterTheDeletionCompletedIsSweptBeforeTheIdentity()
    {
        var id = graph.Add(Email);
        await RequestedAsync(id, days: 1);
        await records.SetDataDeletedAsync(id, clock.Now.AddDays(-1), Token);
        await SeedAsync(id, 3);

        await RunAsync("complete");

        Assert.Equal(0, Count(id));
    }

    [Fact]
    public async Task TheEmailAddressIsFreeForANewEmptyAccountAfterwards()
    {
        var id = graph.Add(Email);
        await SeedAsync(id, 3);
        await RequestedAsync(id, days: 1);

        await RunAsync("complete");
        Assert.False(graph.HoldsAddress(Email));
        var signedUpAgain = graph.Add(Email);

        Assert.NotEqual(id, signedUpAgain);
        Assert.Equal(0, Count(signedUpAgain));
        Assert.Null(await records.FindAsync(signedUpAgain, Token));
    }

    [Fact]
    public async Task PendingListsOnlyRemainingIdentitiesOldestFirstWithTheirRequestTimes()
    {
        var newer = NewId();
        var older = NewId();
        var removed = NewId();
        await RequestedAsync(newer, days: 2);
        await RequestedAsync(older, days: 21);
        await RequestedAsync(removed, days: 25);
        await records.SetIdentityDeletedAsync(removed, clock.Now, Token);

        var (exit, output) = await RunAsync("pending");

        Assert.Equal(DeletionCommands.Done, exit);
        Assert.Equal(
            [
                $"{older}  requested 2026-12-11 12:00Z  21 days  app",
                $"{newer}  requested 2026-12-30 12:00Z  2 days  app",
                "Pending deletions: 2.",
            ],
            output);
        Assert.Empty(graph.Calls);
    }

    [Fact]
    public async Task PendingFailsOnceARequestIsOlderThanTwentyOneDays()
    {
        var id = NewId();
        await records.RequestAsync(id, "app", clock.Now.AddDays(-21).AddMinutes(-1), Token);

        var (exit, output) = await RunAsync("pending");

        Assert.Equal(DeletionCommands.Overdue, exit);
        Assert.NotEqual(0, exit);
        Assert.Contains("Older than 21 days: run complete now.", output);
    }

    [Fact]
    public async Task AnEmailRequestBlocksTheAccountDeletesItsDataAndRemovesItsIdentity()
    {
        using var user = new SyncEndpointHarness(data, deletions: records);
        graph.Add(Email, user.UserId);
        await user.PushAsync(Profile("Aron", 2000));
        var other = graph.Add("other@example.com");
        await SeedAsync(other, 2);

        var (exit, output) = await RunAsync("request", "--email", Email);

        Assert.Equal(DeletionCommands.Done, exit);
        Assert.Equal(410, (await user.PullRawAsync()).Status);
        Assert.Empty(await user.StoredAsync());
        Assert.Equal([other], graph.Users.Keys);
        Assert.Empty(graph.RecycleBin);
        var record = (await records.FindAsync(user.UserId, Token))!;
        Assert.Equal(("email", clock.Now, clock.Now, clock.Now),
            (record.Source, record.RequestedAt, record.DataDeletedAt, record.IdentityDeletedAt));
        Assert.Equal(2, Count(other));
        Assert.DoesNotContain(output, line => line.Contains(Email, StringComparison.Ordinal));
    }

    [Fact]
    public async Task AnEmailRequestKeepsTheFirstRequestOfAnAccountAlreadyBeingDeleted()
    {
        var id = graph.Add(Email);
        await RequestedAsync(id, days: 3);

        await RunAsync("request", "--email", Email);

        var record = (await records.FindAsync(id, Token))!;
        Assert.Equal(("app", clock.Now.AddDays(-3)), (record.Source, record.RequestedAt));
        Assert.Equal(clock.Now, record.IdentityDeletedAt);
    }

    [Fact]
    public async Task AnAddressWithoutAnAccountIsReportedAndNothingIsDeleted()
    {
        var other = graph.Add("other@example.com");
        await SeedAsync(other, 2);

        var (exit, output) = await RunAsync("request", "--email", Email);

        Assert.Equal(DeletionCommands.Failed, exit);
        Assert.Equal(["No account exists for this address. Nothing was deleted."], output);
        Assert.Equal(2, graph.Calls.Count);
        Assert.All(graph.Calls, call => Assert.StartsWith("GET users?", call));
        Assert.Empty(await records.ListAsync(Token));
        Assert.Equal(2, Count(other));
        Assert.Equal([other], graph.Users.Keys);
    }

    [Fact]
    public async Task SeveralMatchingAccountsAreRefused()
    {
        var first = graph.Add(Email);
        var second = graph.Add(Email);
        await SeedAsync(first, 2);

        var (exit, output) = await RunAsync("request", "--email", Email);

        Assert.Equal(DeletionCommands.Failed, exit);
        Assert.Equal(["Several accounts match this address. Nothing was deleted."], output);
        Assert.Empty(await records.ListAsync(Token));
        Assert.Equal(2, Count(first));
        Assert.Equal(new[] { first, second }.Order(), graph.Users.Keys.Order());
    }

    [Fact]
    public async Task MoreThanOnePageOfMatchesDeletesNothing()
    {
        graph.Add(Email);
        graph.MorePages = true;

        var (exit, _) = await RunAsync("request", "--email", Email);

        Assert.Equal(DeletionCommands.Failed, exit);
        Assert.Empty(await records.ListAsync(Token));
        Assert.Single(graph.Users);
    }

    [Fact]
    public async Task TheUserIsFoundByTheMailPropertyWhenNoIdentityMatches()
    {
        var id = graph.Add(identity: "other@example.com", mail: Email);

        var (exit, _) = await RunAsync("request", "--email", Email);

        Assert.Equal(DeletionCommands.Done, exit);
        Assert.Empty(graph.Users);
        Assert.NotNull((await records.FindAsync(id, Token))!.IdentityDeletedAt);
    }

    [Fact]
    public async Task TheAddressIsEscapedInTheFilter()
    {
        await RunAsync("request", "--email", "o'brien@example.com");

        Assert.Equal(
            [
                $"identities/any(i:i/issuerAssignedId eq 'o''brien@example.com' and i/issuer eq '{Issuer}')",
                "mail eq 'o''brien@example.com'",
            ],
            graph.Filters);
    }

    [Theory]
    [InlineData("")]
    [InlineData("not-an-address")]
    [InlineData("Person <person@example.com>")]
    [InlineData("x@example.com' or '1' eq '1")]
    public async Task AnythingButAnAddressIsRefusedBeforeGraphIsAsked(string email)
    {
        var (exit, output) = await RunAsync("request", "--email", email);

        Assert.Equal(DeletionCommands.Failed, exit);
        Assert.Equal(["Not an email address."], output);
        Assert.Empty(graph.Calls);
    }

    [Fact]
    public async Task TheDeletionRecordHoldsNoPersonalData()
    {
        var id = graph.Add(Email);
        await records.RequestAsync(id, "app", clock.Now, Token);
        Assert.Equal(["RequestedAt", "Source"], await PropertiesAsync(id));

        await RunAsync("request", "--email", Email);

        Assert.Equal(["DataDeletedAt", "IdentityDeletedAt", "RequestedAt", "Source"], await PropertiesAsync(id));
        var stored = (await recordTable.GetEntityAsync<TableEntity>(id, "deletion", cancellationToken: Token)).Value;
        Assert.DoesNotContain(stored, property => property.Value.ToString()!.Contains('@'));
    }

    [Fact]
    public async Task PruneRemovesRecordsThirtyDaysAfterTheIdentityWasRemoved()
    {
        var expired = NewId();
        var recent = NewId();
        var pending = NewId();
        foreach (var id in new[] { expired, recent, pending })
        {
            await RequestedAsync(id, days: 60);
        }
        await records.SetIdentityDeletedAsync(expired, clock.Now.AddDays(-30).AddMinutes(-1), Token);
        await records.SetIdentityDeletedAsync(recent, clock.Now.AddDays(-30), Token);

        var (exit, output) = await RunAsync("prune");

        Assert.Equal(DeletionCommands.Done, exit);
        Assert.Equal(["Pruned deletion records: 1."], output);
        Assert.Null(await records.FindAsync(expired, Token));
        Assert.NotNull(await records.FindAsync(recent, Token));
        Assert.NotNull(await records.FindAsync(pending, Token));
    }

    [Theory]
    [InlineData(true, false)]
    [InlineData(false, true)]
    [InlineData(false, false)]
    public async Task AUserGraphDoesNotFindCountsAsRemoved(bool exists, bool recycled)
    {
        var id = exists ? graph.Add(Email) : NewId();
        if (recycled) graph.RecycleBin[id] = (Email, null);
        await RequestedAsync(id, days: 1);

        var (exit, _) = await RunAsync("complete");

        Assert.Equal(DeletionCommands.Done, exit);
        Assert.Empty(graph.Users);
        Assert.Empty(graph.RecycleBin);
        Assert.Equal(clock.Now, (await records.FindAsync(id, Token))!.IdentityDeletedAt);
    }

    [Theory]
    [InlineData("DELETE users/")]
    [InlineData("DELETE directory/deletedItems/")]
    public async Task TheFirstOtherErrorStopsTheRunAndARepeatFinishes(string failing)
    {
        var first = graph.Add(Email);
        var second = graph.Add("other@example.com");
        await RequestedAsync(first, days: 2);
        await RequestedAsync(second, days: 1);
        graph.Fail = call => call.StartsWith(failing, StringComparison.Ordinal);

        var (exit, output) = await RunAsync("complete");

        Assert.Equal(DeletionCommands.Failed, exit);
        Assert.Equal("Stopped: Graph answered 403 Authorization_RequestDenied. Correct the cause and run the command again.",
            output[^1]);
        Assert.DoesNotContain(graph.Calls, call => call.Contains(second, StringComparison.Ordinal));
        Assert.Null((await records.FindAsync(first, Token))!.IdentityDeletedAt);
        Assert.Null((await records.FindAsync(second, Token))!.IdentityDeletedAt);
        Assert.DoesNotContain(output, line => line.Contains(FakeCredential.Value, StringComparison.Ordinal));
        graph.Fail = null;

        Assert.Equal(DeletionCommands.Done, (await RunAsync("complete")).Exit);
        Assert.Empty(graph.Users);
        Assert.Empty(graph.RecycleBin);
        Assert.NotNull((await records.FindAsync(second, Token))!.IdentityDeletedAt);
    }

    [Fact]
    public async Task ThePurgeWaitsForTheDeletedUserToReachTheRecycleBin()
    {
        var id = graph.Add(Email);
        await RequestedAsync(id, days: 1);
        graph.PurgeMisses = 2;

        var (_, output) = await RunAsync("complete");

        Assert.Empty(graph.RecycleBin);
        Assert.Equal(3, graph.Calls.Count(call => call.StartsWith("DELETE directory/", StringComparison.Ordinal)));
        Assert.DoesNotContain(output, line => line.Contains("recycle bin", StringComparison.Ordinal));
    }

    [Fact]
    public async Task AUserThatNeverReachesTheRecycleBinIsReported()
    {
        var id = graph.Add(Email);
        await RequestedAsync(id, days: 1);
        graph.PurgeMisses = int.MaxValue;

        var (exit, output) = await RunAsync("complete");

        Assert.Equal(DeletionCommands.Done, exit);
        Assert.Contains($"{id}: the recycle bin did not list the deleted user. Check it in the admin center.", output);
        Assert.Equal(5, graph.Calls.Count(call => call.StartsWith("DELETE directory/", StringComparison.Ordinal)));
    }

    [Fact]
    public async Task AMissingSignInIsReportedWithoutDetails()
    {
        await RequestedAsync(NewId(), days: 1);

        var (exit, output) = await RunAsync(new FakeCredential(fails: true), "complete");

        Assert.Equal(DeletionCommands.Failed, exit);
        Assert.Equal("Stopped: sign-in failed; run az login for both tenants (see AGENTS.md). " +
            "Correct the cause and run the command again.", output[^1]);
        Assert.Empty(graph.Calls);
    }

    [Theory]
    [InlineData]
    [InlineData("request")]
    [InlineData("request", Email)]
    [InlineData("complete", "--all")]
    public async Task OtherArgumentsOnlyShowTheCommands(params string[] args)
    {
        var (exit, output) = await RunAsync(args);

        Assert.Equal(DeletionCommands.Failed, exit);
        Assert.Equal(["Commands: pending | complete | request --email <address> | prune"], output);
        Assert.Empty(graph.Calls);
    }

    [Fact]
    public void TheOwnerSignInReachesTheSameStorageAccount()
    {
        var service = TableServiceClientFactory.CreateForOwner(new FakeCredential());

        Assert.Equal(new Uri(TableServiceClientFactoryTests.TableServiceUri), service.Uri);
    }

    private Task<(int Exit, string[] Output)> RunAsync(params string[] args) => RunAsync(new FakeCredential(), args);

    private async Task<(int Exit, string[] Output)> RunAsync(TokenCredential credential, params string[] args)
    {
        var output = new StringWriter();
        using var http = new HttpClient(graph, disposeHandler: false);
        var commands = new DeletionCommands(records, new AccountEraser([data], clock),
            new GraphDirectory(http, credential, Issuer, TimeSpan.Zero), clock, output);
        var exit = await commands.RunAsync(args, Token);
        return (exit, output.ToString().Split(Environment.NewLine, StringSplitOptions.RemoveEmptyEntries));
    }

    private Task<DeletionRecord> RequestedAsync(string id, int days) =>
        records.RequestAsync(id, "app", clock.Now.AddDays(-days), Token);

    private async Task SeedAsync(string id, int count)
    {
        foreach (var batch in Enumerable.Range(0, count).Chunk(100))
        {
            await data.SubmitTransactionAsync(batch.Select(index => new TableTransactionAction(
                TableTransactionActionType.Add, new TableEntity(id, $"row|{index:D4}"))), Token);
        }
    }

    private int Count(string id) =>
        data.Query<TableEntity>(TableClient.CreateQueryFilter($"PartitionKey eq {id}"), cancellationToken: Token).Count();

    private async Task<string[]> PropertiesAsync(string id) =>
    [
        .. (await recordTable.GetEntityAsync<TableEntity>(id, "deletion", cancellationToken: Token)).Value.Keys
            .Except(["odata.etag", "PartitionKey", "RowKey", "Timestamp"])
            .Order(StringComparer.Ordinal),
    ];

    private sealed class FixedClock : TimeProvider
    {
        public DateTimeOffset Now { get; } = new(2027, 1, 1, 12, 0, 0, TimeSpan.Zero);

        public override DateTimeOffset GetUtcNow() => Now;
    }

    private sealed class FakeCredential(bool fails = false) : TokenCredential
    {
        public const string Value = "fixture-token";

        public override AccessToken GetToken(TokenRequestContext requestContext, CancellationToken cancellationToken) =>
            fails ? throw new CredentialUnavailableException("fixture-private")
                : requestContext.Scopes is ["https://graph.microsoft.com/.default"]
                    ? new AccessToken(Value, DateTimeOffset.UtcNow.AddHours(1))
                    : throw new InvalidOperationException("Unexpected scope.");

        public override ValueTask<AccessToken> GetTokenAsync(
            TokenRequestContext requestContext, CancellationToken cancellationToken) =>
            ValueTask.FromResult(GetToken(requestContext, cancellationToken));
    }

    // Users and recycle bin of an external tenant, keyed by object id.
    private sealed class FakeGraph : HttpMessageHandler
    {
        private const string Origin = "https://graph.microsoft.com/v1.0/";

        public Dictionary<string, (string Identity, string? Mail)> Users { get; } = [];
        public Dictionary<string, (string Identity, string? Mail)> RecycleBin { get; } = [];
        public List<string> Calls { get; } = [];
        public List<string> Filters { get; } = [];
        public Func<string, bool>? Fail { get; set; }
        public Action? OnDelete { get; set; }
        public bool MorePages { get; set; }
        public int PurgeMisses { get; set; }

        public string Add(string identity, string? id = null, string? mail = null)
        {
            id ??= NewId();
            Users.Add(id, (identity, mail));
            return id;
        }

        public bool HoldsAddress(string email) => Users.Values.Concat(RecycleBin.Values).Any(user => user.Identity == email);

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var url = request.RequestUri!.AbsoluteUri;
            Assert.StartsWith(Origin, url);
            Assert.Equal($"Bearer {FakeCredential.Value}", request.Headers.Authorization?.ToString());
            var path = url[Origin.Length..];
            var call = $"{request.Method} {path}";
            Calls.Add(call);
            if (Fail?.Invoke(call) == true)
            {
                return Reply(HttpStatusCode.Forbidden, """{"error":{"code":"Authorization_RequestDenied"}}""");
            }

            if (request.Method == HttpMethod.Get)
            {
                return Reply(HttpStatusCode.OK, Query(path));
            }

            Assert.Equal(HttpMethod.Delete, request.Method);
            OnDelete?.Invoke();
            var id = path[(path.LastIndexOf('/') + 1)..];
            if (path.StartsWith("users/", StringComparison.Ordinal))
            {
                if (!Users.Remove(id, out var user)) return Reply(HttpStatusCode.NotFound);
                RecycleBin.Add(id, user);
                return Reply(HttpStatusCode.NoContent);
            }
            Assert.StartsWith("directory/deletedItems/", path);
            if (PurgeMisses > 0)
            {
                PurgeMisses--;
                return Reply(HttpStatusCode.NotFound);
            }
            return Reply(RecycleBin.Remove(id) ? HttpStatusCode.NoContent : HttpStatusCode.NotFound);
        }

        private string Query(string path)
        {
            const string prefix = "users?$filter=";
            const string suffix = "&$select=id";
            Assert.StartsWith(prefix, path);
            Assert.EndsWith(suffix, path);
            var filter = Uri.UnescapeDataString(path[prefix.Length..^suffix.Length]);
            Filters.Add(filter);
            var byIdentity = filter.StartsWith("identities/", StringComparison.Ordinal);
            var ids = Users.Where(user =>
            {
                var value = byIdentity ? user.Value.Identity : user.Value.Mail;
                return value is not null && filter.Contains($"eq '{value.Replace("'", "''")}'", StringComparison.Ordinal);
            }).Select(user => new { id = user.Key });
            var page = new Dictionary<string, object> { ["value"] = ids.ToArray() };
            if (MorePages) page["@odata.nextLink"] = $"{Origin}users?$skiptoken=next";
            return JsonSerializer.Serialize(page);
        }

        private static Task<HttpResponseMessage> Reply(HttpStatusCode status, string body = "") =>
            Task.FromResult(new HttpResponseMessage(status)
            {
                Content = new StringContent(body, Encoding.UTF8, "application/json"),
            });
    }
}
