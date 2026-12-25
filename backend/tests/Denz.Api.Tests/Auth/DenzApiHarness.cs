using System.Collections.Concurrent;
using System.Security.Cryptography;
using System.Text;
using Denz.Api.Account;
using Denz.Api.Auth;
using Denz.Api.Health;
using Denz.Api.Me;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Middleware;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.IdentityModel.JsonWebTokens;
using Microsoft.IdentityModel.Protocols;
using Microsoft.IdentityModel.Protocols.OpenIdConnect;
using Microsoft.IdentityModel.Tokens;

namespace Denz.Api.Tests.Auth;

// Runs requests through the real authentication registration and both middlewares into the real functions.
internal sealed class DenzApiHarness : IDisposable
{
    public const string TenantId = "11111111-2222-4333-8444-555555555555";
    public const string ClientId = "66666666-7777-4888-9999-aaaaaaaaaaaa";
    public const string UserId = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";
    public const string Email = "aron@example.com";
    public const string Issuer = $"https://{TenantId}.ciamlogin.com/{TenantId}/v2.0";

    private static readonly RSA Rsa = RSA.Create(2048);
    private static readonly RsaSecurityKey Key = new(Rsa) { KeyId = "test-key" };

    private readonly ServiceProvider services;

    public FakeCloudDataProbe Probe { get; } = new();
    public FakeDeletionRecords FakeDeletions { get; } = new();
    public IDeletionRecords Deletions { get; }
    public bool Guarded { get; set; } = true;
    public LogRecorder Logs { get; } = new();
    public IServiceProvider Services => services;

    public DenzApiHarness(
        IReadOnlyDictionary<string, string?>? settings = null,
        IConfigurationManager<OpenIdConnectConfiguration>? metadata = null,
        IDeletionRecords? deletions = null)
    {
        Deletions = deletions ?? FakeDeletions;
        var configuration = new ConfigurationBuilder().AddInMemoryCollection(settings ?? Settings()).Build();
        var collection = new ServiceCollection();
        collection.AddSingleton<IConfiguration>(configuration);
        collection.AddLogging(builder => builder.SetMinimumLevel(LogLevel.Trace).AddProvider(Logs));
        collection.AddDenzAuthentication(configuration);

        var openId = new OpenIdConnectConfiguration { Issuer = Issuer };
        openId.SigningKeys.Add(Key);
        collection.PostConfigure<JwtBearerOptions>(JwtBearerDefaults.AuthenticationScheme, options =>
            options.ConfigurationManager = metadata ?? new StaticConfigurationManager<OpenIdConnectConfiguration>(openId));
        services = collection.BuildServiceProvider();
    }

    public static Dictionary<string, string?> Settings() => new()
    {
        ["AzureAd:Instance"] = "https://ciamtest.ciamlogin.com/",
        ["AzureAd:TenantId"] = TenantId,
        ["AzureAd:ClientId"] = ClientId,
    };

    public static string Token(
        string issuer = Issuer,
        string audience = ClientId,
        string? scope = "Data.ReadWrite",
        string? tenantId = TenantId,
        string? objectId = UserId,
        TimeSpan? notBefore = null,
        TimeSpan? expires = null,
        RsaSecurityKey? key = null,
        IDictionary<string, object>? extraClaims = null)
    {
        var claims = new Dictionary<string, object> { ["ver"] = "2.0", ["preferred_username"] = Email };
        if (scope is not null) claims["scp"] = scope;
        if (tenantId is not null) claims["tid"] = tenantId;
        if (objectId is not null) claims["oid"] = objectId;
        foreach (var (name, value) in extraClaims ?? new Dictionary<string, object>()) claims[name] = value;
        var now = DateTime.UtcNow;
        return new JsonWebTokenHandler().CreateToken(new SecurityTokenDescriptor
        {
            Issuer = issuer,
            Audience = audience,
            Claims = claims,
            IssuedAt = now.AddHours(-2),
            NotBefore = now + (notBefore ?? TimeSpan.FromHours(-1)),
            Expires = now + (expires ?? TimeSpan.FromHours(1)),
            SigningCredentials = new SigningCredentials(key ?? Key, SecurityAlgorithms.RsaSha256),
        });
    }

    public Task<Response> MeAsync(string? authorization, Action<HttpRequest>? change = null) =>
        SendAsync("Me", authorization, change, (request, context) =>
            new MeFunction(Probe, services.GetRequiredService<ILogger<MeFunction>>())
                .Run(request, context, TestContext.Current.CancellationToken));

    public Task<Response> HealthAsync(string? authorization = null) =>
        SendAsync("Health", authorization, null, (request, _) =>
            new HealthFunction(new Health.HealthFunctionTests.FakeProbe(() => Task.FromResult(true)), new BuildVersion(),
                NullLogger<HealthFunction>.Instance).Run(request, TestContext.Current.CancellationToken));

    public async Task<Response> SendAsync(string functionName, string? authorization, Action<HttpRequest>? change,
        Func<HttpRequest, FunctionContext, Task<IResult>> function)
    {
        using var scope = services.CreateScope();
        using var body = new MemoryStream();
        var http = new DefaultHttpContext { RequestServices = scope.ServiceProvider };
        http.Response.Body = body;
        if (authorization is not null) http.Request.Headers.Authorization = authorization;
        change?.Invoke(http.Request);
        var context = new FakeFunctionContext(functionName, http);
        var middleware = new AuthenticationMiddleware(
            services.GetRequiredService<ILogger<AuthenticationMiddleware>>(), services.GetService<AzureAdSettings>());

        var guard = new DeletedAccountGuard(Deletions, services.GetRequiredService<ILogger<DeletedAccountGuard>>());

        var executed = false;
        FunctionExecutionDelegate run = async _ =>
        {
            executed = true;
            await (await function(http.Request, context)).ExecuteAsync(http);
        };
        await middleware.Invoke(context, Guarded ? next => guard.Invoke(next, run) : run);

        return new Response(http.Response.StatusCode, Encoding.UTF8.GetString(body.ToArray()), http.Response.Headers,
            executed);
    }

    public void Dispose() => services.Dispose();

    internal sealed record Response(int Status, string Body, IHeaderDictionary Headers, bool Executed);

    internal sealed class FakeCloudDataProbe : ICloudDataProbe
    {
        public List<string> Calls { get; } = [];
        public bool HasCloudData { get; set; }
        public Exception? Failure { get; set; }

        public Task<bool> HasCloudDataAsync(string objectId, CancellationToken cancellationToken)
        {
            Calls.Add(objectId);
            return Failure is null ? Task.FromResult(HasCloudData) : Task.FromException<bool>(Failure);
        }
    }

    internal sealed class FakeDeletionRecords : IDeletionRecords
    {
        public Dictionary<string, DeletionRecord> Stored { get; } = [];
        public List<string> Reads { get; } = [];
        public Exception? Failure { get; set; }

        public Task<DeletionRecord?> FindAsync(string objectId, CancellationToken cancellationToken)
        {
            Reads.Add(objectId);
            return Failure is null
                ? Task.FromResult(Stored.GetValueOrDefault(objectId))
                : Task.FromException<DeletionRecord?>(Failure);
        }

        public Task<DeletionRecord> RequestAsync(
            string objectId, string source, DateTimeOffset requestedAt, CancellationToken cancellationToken)
        {
            if (Failure is not null) return Task.FromException<DeletionRecord>(Failure);
            Stored.TryAdd(objectId, new DeletionRecord(requestedAt, null, null, source));
            return Task.FromResult(Stored[objectId]);
        }

        public Task SetDataDeletedAsync(string objectId, DateTimeOffset deletedAt, CancellationToken cancellationToken)
        {
            Stored[objectId] = Stored[objectId] with { DataDeletedAt = deletedAt };
            return Task.CompletedTask;
        }
    }

    internal sealed class LogRecorder : ILoggerProvider
    {
        public ConcurrentQueue<(LogLevel Level, string Text)> Entries { get; } = new();

        public ILogger CreateLogger(string categoryName) => new Recorder(Entries);

        public void Dispose() { }

        private sealed class Recorder(ConcurrentQueue<(LogLevel, string)> entries) : ILogger
        {
            public IDisposable? BeginScope<TState>(TState state) where TState : notnull => null;

            public bool IsEnabled(LogLevel logLevel) => true;

            public void Log<TState>(LogLevel logLevel, EventId eventId, TState state, Exception? exception,
                Func<TState, Exception?, string> formatter) =>
                entries.Enqueue((logLevel, $"{formatter(state, exception)} {exception}"));
        }
    }

    private sealed class FakeFunctionContext : FunctionContext
    {
        public FakeFunctionContext(string functionName, HttpContext http)
        {
            FunctionDefinition = new FakeFunctionDefinition(functionName);
            // Where the ASP.NET Core integration keeps the request, read by GetHttpContext().
            Items = new Dictionary<object, object> { ["HttpRequestContext"] = http };
        }

        public override FunctionDefinition FunctionDefinition { get; }
        public override IDictionary<object, object> Items { get; set; }
        public override string InvocationId => throw new NotSupportedException();
        public override string FunctionId => throw new NotSupportedException();
        public override TraceContext TraceContext => throw new NotSupportedException();
        public override BindingContext BindingContext => throw new NotSupportedException();
        public override RetryContext RetryContext => throw new NotSupportedException();
        public override IServiceProvider InstanceServices { get; set; } = null!;
        public override IInvocationFeatures Features => throw new NotSupportedException();
    }

    private sealed class FakeFunctionDefinition(string name) : FunctionDefinition
    {
        public override string Name => name;
        public override string PathToAssembly => throw new NotSupportedException();
        public override string EntryPoint => throw new NotSupportedException();
        public override string Id => throw new NotSupportedException();
        public override System.Collections.Immutable.IImmutableDictionary<string, BindingMetadata> InputBindings =>
            throw new NotSupportedException();
        public override System.Collections.Immutable.IImmutableDictionary<string, BindingMetadata> OutputBindings =>
            throw new NotSupportedException();
        public override System.Collections.Immutable.ImmutableArray<FunctionParameter> Parameters =>
            throw new NotSupportedException();
    }
}
