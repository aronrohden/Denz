using System.Reflection;
using System.Text;
using System.Text.Json;
using Azure;
using Denz.Api.Me;
using Denz.Api.Tests.Auth;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Extensions.Logging;

namespace Denz.Api.Tests.Me;

public sealed class MeFunctionTests
{
    private const string OtherUser = "cccccccc-dddd-4eee-8fff-000000000000";

    [Fact]
    public void TriggerIsGetAtMeWithoutInput()
    {
        var parameters = typeof(MeFunction).GetMethod(nameof(MeFunction.Run))!.GetParameters();
        var trigger = parameters[0].GetCustomAttribute<HttpTriggerAttribute>();

        Assert.NotNull(trigger);
        Assert.NotNull(trigger.Methods);
        Assert.Equal("get", Assert.Single(trigger.Methods));
        Assert.Equal("me", trigger.Route);
        Assert.Equal([typeof(HttpRequest), typeof(FunctionContext), typeof(CancellationToken)],
            parameters.Select(parameter => parameter.ParameterType));
    }

    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task ReportsTheCallerFromTheTokenWithoutCaching(bool hasCloudData)
    {
        using var api = new DenzApiHarness();
        api.Probe.HasCloudData = hasCloudData;

        var response = await api.MeAsync($"Bearer {DenzApiHarness.Token()}");

        Assert.Equal(200, response.Status);
        Assert.Equal("no-store", response.Headers.CacheControl.ToString());
        Assert.Equal("application/json", response.Headers.ContentType.ToString());
        AssertAccount(response.Body, DenzApiHarness.UserId, hasCloudData);
        Assert.Equal([DenzApiHarness.UserId], api.Probe.Calls);
    }

    [Fact]
    public async Task IgnoresAnotherAccountNamedInTheRequest()
    {
        using var api = new DenzApiHarness();

        var response = await api.MeAsync($"Bearer {DenzApiHarness.Token()}", request =>
        {
            request.Path = $"/api/me/{OtherUser}";
            request.QueryString = new QueryString($"?userId={OtherUser}&oid={OtherUser}");
            request.RouteValues["userId"] = OtherUser;
            request.Headers["x-user-id"] = OtherUser;
            request.Headers["x-ms-client-principal-id"] = OtherUser;
            request.ContentType = "application/json";
            request.Body = new MemoryStream(Encoding.UTF8.GetBytes($$"""{"userId":"{{OtherUser}}"}"""));
        });

        Assert.Equal(200, response.Status);
        AssertAccount(response.Body, DenzApiHarness.UserId, false);
        Assert.Equal([DenzApiHarness.UserId], api.Probe.Calls);
    }

    [Fact]
    public async Task AStorageFailureAnswers503AndLogsOnlyStatusAndErrorCode()
    {
        using var api = new DenzApiHarness();
        api.Probe.Failure = new RequestFailedException(500, "Secret stored value", "InternalError", null);

        var response = await api.MeAsync($"Bearer {DenzApiHarness.Token()}");

        Assert.Equal((503, ""), (response.Status, response.Body));
        Assert.Equal("5", response.Headers.RetryAfter.ToString());
        Assert.Equal("no-store", response.Headers.CacheControl.ToString());
        var warning = Assert.Single(api.Logs.Entries, entry => entry.Level == LogLevel.Warning);
        Assert.Contains("500 InternalError", warning.Text);
        Assert.All(api.Logs.Entries, entry => Assert.DoesNotContain("Secret", entry.Text));
    }

    [Fact]
    public async Task TokensAndEmailsNeverReachTheLogs()
    {
        using var api = new DenzApiHarness();
        string[] tokens =
        [
            DenzApiHarness.Token(),
            DenzApiHarness.Token(expires: TimeSpan.FromMinutes(-10)),
            DenzApiHarness.Token(audience: OtherUser),
            DenzApiHarness.Token(issuer: "https://issuer.invalid/"),
            DenzApiHarness.Token(scope: "Data.Read"),
            DenzApiHarness.Token(objectId: null),
            "not-a-token-value",
        ];

        foreach (var token in tokens) await api.MeAsync($"Bearer {token}");

        Assert.NotEmpty(api.Logs.Entries);
        var secrets = tokens.SelectMany(token => token.Split('.')).Append(DenzApiHarness.Email);
        Assert.All(api.Logs.Entries, entry => Assert.All(secrets, secret => Assert.DoesNotContain(secret, entry.Text)));
    }

    private static void AssertAccount(string body, string userId, bool hasCloudData)
    {
        using var json = JsonDocument.Parse(body);
        Assert.Equal(["userId", "hasCloudData"], json.RootElement.EnumerateObject().Select(property => property.Name));
        Assert.Equal(userId, json.RootElement.GetProperty("userId").GetString());
        Assert.Equal(hasCloudData, json.RootElement.GetProperty("hasCloudData").GetBoolean());
    }
}
