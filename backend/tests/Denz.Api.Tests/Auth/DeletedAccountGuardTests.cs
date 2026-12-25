using System.Reflection;
using Azure;
using Denz.Api.Account;
using Denz.Api.Auth;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;

namespace Denz.Api.Tests.Auth;

public sealed class DeletedAccountGuardTests
{
    private static readonly string[] AuthenticatedFunctions =
    [
        .. typeof(DeletedAccountGuard).Assembly.GetTypes()
            .SelectMany(type => type.GetMethods())
            .Select(method => method.GetCustomAttribute<FunctionAttribute>()?.Name)
            .OfType<string>()
            .Where(name => !AuthenticationMiddleware.PassThrough.Contains(name))
            .Order(StringComparer.Ordinal),
    ];

    [Fact]
    public async Task EveryAuthenticatedFunctionButDeletionIsGoneForADeletedAccount()
    {
        Assert.Superset(new HashSet<string> { "AccountDeletion", "Me", "SyncPull", "SyncPush" }, AuthenticatedFunctions.ToHashSet());
        foreach (var function in AuthenticatedFunctions)
        {
            using var api = Deleted();

            var response = await CallAsync(api, function);

            if (function == AccountDeletionFunction.Name)
            {
                Assert.True(response.Executed, function);
                Assert.Empty(api.FakeDeletions.Reads);
                continue;
            }
            Assert.Equal((function, 410, "", false), (function, response.Status, response.Body, response.Executed));
            Assert.Equal("no-store", response.Headers.CacheControl.ToString());
            Assert.Equal([DenzApiHarness.UserId], api.FakeDeletions.Reads);
        }
    }

    [Fact]
    public async Task WhoAmIIsGoneForADeletedAccount()
    {
        using var api = Deleted();

        var response = await api.MeAsync($"Bearer {DenzApiHarness.Token()}");

        Assert.Equal((410, ""), (response.Status, response.Body));
        Assert.Empty(api.Probe.Calls);
    }

    [Fact]
    public async Task AnotherAccountIsNotAffected()
    {
        using var api = Deleted();

        var response = await api.MeAsync($"Bearer {DenzApiHarness.Token(objectId: "cccccccc-dddd-4eee-8fff-000000000000")}");

        Assert.Equal(200, response.Status);
    }

    [Fact]
    public async Task AStorageFailureLetsNoRequestThrough()
    {
        foreach (var function in AuthenticatedFunctions.Where(name => name != AccountDeletionFunction.Name))
        {
            using var api = new DenzApiHarness();
            api.FakeDeletions.Failure = new RequestFailedException(500, "Secret stored value", "InternalError", null);

            var response = await CallAsync(api, function);

            Assert.Equal((function, 503, "", false), (function, response.Status, response.Body, response.Executed));
            Assert.Equal("5", response.Headers.RetryAfter.ToString());
            Assert.All(api.Logs.Entries, entry => Assert.DoesNotContain("Secret", entry.Text));
        }
    }

    [Fact]
    public async Task HealthNeedsNoDeletionRecord()
    {
        using var api = new DenzApiHarness();
        api.FakeDeletions.Failure = new RequestFailedException(500, "unavailable");

        var response = await api.HealthAsync($"Bearer {DenzApiHarness.Token()}");

        Assert.Equal(200, response.Status);
        Assert.Empty(api.FakeDeletions.Reads);
    }

    private static DenzApiHarness Deleted()
    {
        var api = new DenzApiHarness();
        api.FakeDeletions.Stored[DenzApiHarness.UserId] = new DeletionRecord(DateTimeOffset.UnixEpoch, null, null, "app");
        return api;
    }

    private static Task<DenzApiHarness.Response> CallAsync(DenzApiHarness api, string function) =>
        api.SendAsync(function, $"Bearer {DenzApiHarness.Token()}", null, (_, _) => Task.FromResult(Results.Ok()));
}
