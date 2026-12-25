using System.Reflection;
using System.Text;
using Azure;
using Azure.Identity;
using Denz.Api.Account;
using Denz.Api.Tests.Auth;
using Denz.Api.Tests.Sync;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;

namespace Denz.Api.Tests.Account;

public sealed class AccountDeletionFunctionTests : IDisposable
{
    private const string OtherUser = "cccccccc-dddd-4eee-8fff-000000000000";
    private const string Confirmed = """{"confirm":"delete-my-account"}""";

    private readonly DenzApiHarness api = new();
    private readonly FakeEraser eraser = new();
    private readonly FixedTime time = new(1_800_000_000_000);

    public void Dispose() => api.Dispose();

    [Fact]
    public void TriggerIsPostAtAccountDeletion()
    {
        var trigger = typeof(AccountDeletionFunction).GetMethod(nameof(AccountDeletionFunction.Run))!
            .GetParameters()[0].GetCustomAttribute<HttpTriggerAttribute>()!;

        Assert.Equal("post", Assert.Single(trigger.Methods!));
        Assert.Equal("account/deletion", trigger.Route);
    }

    [Theory]
    [InlineData(false, "pending")]
    [InlineData(true, "removed")]
    public async Task CompletionReportsTheIdentityState(bool identityRemoved, string identity)
    {
        if (identityRemoved)
        {
            api.FakeDeletions.Stored[DenzApiHarness.UserId] =
                new DeletionRecord(time.GetUtcNow(), time.GetUtcNow(), time.GetUtcNow(), "app");
        }

        var response = await DeleteAsync(Confirmed);

        Assert.Equal(200, response.Status);
        Assert.Equal($$"""{"status":"completed","identity":"{{identity}}"}""", response.Body);
        Assert.Equal("no-store", response.Headers.CacheControl.ToString());
        Assert.Equal("application/json", response.Headers.ContentType.ToString());
        Assert.Equal([(DenzApiHarness.UserId, TimeSpan.FromSeconds(20))], eraser.Calls);
        Assert.Equal(time.GetUtcNow(), api.FakeDeletions.Stored[DenzApiHarness.UserId].DataDeletedAt);
    }

    [Fact]
    public async Task DataLeftAnswersInProgress()
    {
        eraser.Completes = false;

        var response = await DeleteAsync(Confirmed);

        Assert.Equal(202, response.Status);
        Assert.Equal("""{"status":"inProgress"}""", response.Body);
        Assert.Equal("no-store", response.Headers.CacheControl.ToString());
        var record = api.FakeDeletions.Stored[DenzApiHarness.UserId];
        Assert.Equal(("app", time.GetUtcNow(), null), (record.Source, record.RequestedAt, record.DataDeletedAt));
    }

    [Theory]
    [InlineData("")]
    [InlineData("{}")]
    [InlineData("null")]
    [InlineData("not json")]
    [InlineData("\"delete-my-account\"")]
    [InlineData("""{"confirm":true}""")]
    [InlineData("""{"confirm":"delete-my-account "}""")]
    [InlineData("""{"confirm":"Delete-My-Account"}""")]
    [InlineData("""{"Confirm":"delete-my-account"}""")]
    [InlineData("""{"confirm":"\ud800"}""")]
    [InlineData("""{"confirm":"delete-my-account"}x""")]
    public async Task WithoutTheExactConfirmationNothingHappens(string body) => AssertNothingHappened(await DeleteAsync(body));

    [Fact]
    public async Task ABodyOverOneKibibyteIsRefused()
    {
        var padded = Confirmed + new string(' ', 1024 - Confirmed.Length);

        AssertNothingHappened(await DeleteAsync(padded + " "));
        Assert.Equal(200, (await DeleteAsync(padded)).Status);
    }

    [Fact]
    public async Task OnlyTheAccountOfTheTokenIsDeleted()
    {
        var response = await DeleteAsync(
            $$"""{"confirm":"delete-my-account","oid":"{{OtherUser}}","userId":"{{OtherUser}}"}""",
            request =>
            {
                request.Path = $"/api/account/deletion/{OtherUser}";
                request.QueryString = new QueryString($"?userId={OtherUser}&oid={OtherUser}");
                request.RouteValues["userId"] = OtherUser;
                request.Headers["x-ms-client-principal-id"] = OtherUser;
            });

        Assert.Equal(200, response.Status);
        Assert.Equal([DenzApiHarness.UserId], api.FakeDeletions.Stored.Keys);
        Assert.Equal(DenzApiHarness.UserId, Assert.Single(eraser.Calls).ObjectId);
    }

    [Theory]
    [InlineData(null, 401)]
    [InlineData("Bearer not-a-token", 401)]
    [InlineData("without permission", 403)]
    public async Task WithoutASignInNothingIsDeleted(string? authorization, int status)
    {
        if (authorization == "without permission") authorization = $"Bearer {DenzApiHarness.Token(scope: "Data.Read")}";

        var response = await SendAsync(authorization, Confirmed);

        Assert.Equal((status, "", false), (response.Status, response.Body, response.Executed));
        Assert.Empty(api.FakeDeletions.Stored);
        Assert.Empty(eraser.Calls);
    }

    [Theory]
    [InlineData("record")]
    [InlineData("eraser")]
    [InlineData("sign-in")]
    public async Task AStorageFailureAnswers503WithoutDetail(string failing)
    {
        var failure = new RequestFailedException(500, "Secret stored value", "InternalError", null);
        if (failing == "record") api.FakeDeletions.Failure = failure;
        else eraser.Failure = failing == "eraser" ? failure : new AuthenticationFailedException("Secret credential");

        var response = await DeleteAsync(Confirmed);

        Assert.Equal((503, ""), (response.Status, response.Body));
        Assert.Equal("no-store", response.Headers.CacheControl.ToString());
        Assert.Equal("5", response.Headers.RetryAfter.ToString());
        Assert.All(api.Logs.Entries, entry => Assert.DoesNotContain("Secret", entry.Text));
    }

    [Fact]
    public async Task LogsNameNoAccount()
    {
        await DeleteAsync(Confirmed);
        await DeleteAsync("{}");

        Assert.Contains(api.Logs.Entries, entry => entry.Text.StartsWith("Account deletion completed", StringComparison.Ordinal));
        Assert.All(api.Logs.Entries, entry =>
        {
            Assert.DoesNotContain(DenzApiHarness.UserId, entry.Text);
            Assert.DoesNotContain(DenzApiHarness.Email, entry.Text);
        });
    }

    private void AssertNothingHappened(DenzApiHarness.Response response)
    {
        Assert.Equal((400, ""), (response.Status, response.Body));
        Assert.Equal("no-store", response.Headers.CacheControl.ToString());
        Assert.Empty(api.FakeDeletions.Stored);
        Assert.Empty(eraser.Calls);
    }

    private Task<DenzApiHarness.Response> DeleteAsync(string body, Action<HttpRequest>? change = null) =>
        SendAsync($"Bearer {DenzApiHarness.Token()}", body, change);

    private Task<DenzApiHarness.Response> SendAsync(string? authorization, string body, Action<HttpRequest>? change = null) =>
        api.SendAsync(AccountDeletionFunction.Name, authorization, request =>
        {
            request.Body = new MemoryStream(Encoding.UTF8.GetBytes(body));
            change?.Invoke(request);
        }, (request, context) => new AccountDeletionFunction(api.Deletions, eraser, time,
                api.Services.GetRequiredService<ILogger<AccountDeletionFunction>>())
            .Run(request, context, TestContext.Current.CancellationToken));

    private sealed class FakeEraser : IAccountEraser
    {
        public List<(string ObjectId, TimeSpan Budget)> Calls { get; } = [];
        public bool Completes { get; set; } = true;
        public Exception? Failure { get; set; }

        public Task<bool> EraseAsync(string objectId, TimeSpan budget, CancellationToken cancellationToken)
        {
            Calls.Add((objectId, budget));
            return Failure is null ? Task.FromResult(Completes) : Task.FromException<bool>(Failure);
        }
    }
}
