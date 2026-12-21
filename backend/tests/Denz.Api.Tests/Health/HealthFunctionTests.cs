using System.Reflection;
using System.Text.Json;
using Denz.Api.Health;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging.Abstractions;

namespace Denz.Api.Tests.Health;

public sealed class HealthFunctionTests
{
    [Fact]
    public void TriggerIsAnonymousGetAtHealth()
    {
        var method = typeof(HealthFunction).GetMethod(nameof(HealthFunction.Run))!;
        var trigger = method.GetParameters()[0].GetCustomAttribute<HttpTriggerAttribute>();

        Assert.NotNull(trigger);
        Assert.Equal(AuthorizationLevel.Anonymous, trigger.AuthLevel);
        Assert.NotNull(trigger.Methods);
        Assert.Equal("get", Assert.Single(trigger.Methods));
        Assert.Equal("health", trigger.Route);
    }

    [Fact]
    public Task AvailableStorageReturnsOkWithBuildVersion() =>
        AssertResponseAsync(new FakeProbe(() => Task.FromResult(true)), 200, "ok", "ok");

    [Fact]
    public Task UnavailableStorageReturnsDegraded() =>
        AssertResponseAsync(new FakeProbe(() => Task.FromResult(false)), 503, "degraded", "unavailable");

    [Fact]
    public Task ProbeExceptionDoesNotExposeInternalDetails() =>
        AssertResponseAsync(
            new FakeProbe(() => throw new InvalidOperationException(
                "probe failed at https://internal.table.example for example-account and example-identity")),
            503,
            "degraded",
            "unavailable");

    [Fact]
    public Task ProbeTimeoutReturnsDegraded() =>
        AssertResponseAsync(
            new FakeProbe(() => Task.FromException<bool>(new TimeoutException("internal probe timeout"))),
            503,
            "degraded",
            "unavailable");

    internal static async Task AssertResponseAsync(IStorageProbe probe, int statusCode, string status, string storage,
        string expectedVersion = "dev")
    {
        using var services = new ServiceCollection().AddLogging().BuildServiceProvider();
        await using var body = new MemoryStream();
        var context = new DefaultHttpContext { RequestServices = services };
        context.Response.Body = body;
        var function = new HealthFunction(probe, new BuildVersion(), NullLogger<HealthFunction>.Instance);

        var result = await function.Run(context.Request, TestContext.Current.CancellationToken);
        await result.ExecuteAsync(context);

        Assert.Equal(statusCode, context.Response.StatusCode);
        Assert.Equal("no-store", context.Response.Headers.CacheControl.ToString());
        Assert.Equal("application/json", context.Response.ContentType);
        Assert.All(context.Response.Headers.Keys, key => Assert.Contains(key, new[] { "Content-Type", "Cache-Control" }));

        body.Position = 0;
        using var json = await JsonDocument.ParseAsync(body, cancellationToken: TestContext.Current.CancellationToken);
        var properties = json.RootElement.EnumerateObject().ToDictionary(property => property.Name);
        var version = typeof(HealthFunction).Assembly.GetCustomAttribute<AssemblyInformationalVersionAttribute>();

        Assert.NotNull(version);
        Assert.Equal(expectedVersion, version.InformationalVersion);
        Assert.Equal(3, properties.Count);
        Assert.Equal(status, properties["status"].Value.GetString());
        Assert.Equal(storage, properties["storage"].Value.GetString());
        Assert.Equal(version.InformationalVersion, properties["version"].Value.GetString());
    }

    internal sealed class FakeProbe(Func<Task<bool>> check) : IStorageProbe
    {
        public Task<bool> IsAvailableAsync(CancellationToken cancellationToken) => check();
    }
}
