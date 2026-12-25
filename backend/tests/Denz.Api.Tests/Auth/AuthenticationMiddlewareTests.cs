using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using Denz.Api.Auth;
using Microsoft.AspNetCore.Authorization;
using Microsoft.Extensions.Logging;
using Microsoft.IdentityModel.Protocols;
using Microsoft.IdentityModel.Protocols.OpenIdConnect;
using Microsoft.IdentityModel.Tokens;

namespace Denz.Api.Tests.Auth;

public sealed class AuthenticationMiddlewareTests
{
    private const string OtherTenant = "99999999-9999-4999-8999-999999999999";

    [Fact]
    public void StartupWarnsOnceWhenSignInIsUnconfigured()
    {
        using var api = new DenzApiHarness(new Dictionary<string, string?>());

        api.Services.WarnIfSignInIsUnconfigured();

        var (level, text) = Assert.Single(api.Logs.Entries);
        Assert.Equal(LogLevel.Warning, level);
        Assert.Contains("unconfigured", text);
    }

    [Fact]
    public void StartupDoesNotWarnWhenSignInIsConfigured()
    {
        using var api = new DenzApiHarness();

        api.Services.WarnIfSignInIsUnconfigured();

        Assert.Empty(api.Logs.Entries);
    }

    [Fact]
    public async Task ValidTokenIsProcessed()
    {
        using var api = new DenzApiHarness();

        var response = await api.MeAsync($"Bearer {DenzApiHarness.Token()}");

        Assert.True(response.Executed);
        Assert.Equal(200, response.Status);
    }

    [Fact]
    public async Task PermissionAmongOtherScopesIsAccepted()
    {
        using var api = new DenzApiHarness();

        var response = await api.MeAsync($"Bearer {DenzApiHarness.Token(scope: "Other.Read Data.ReadWrite")}");

        Assert.Equal(200, response.Status);
    }

    [Theory]
    [InlineData(null)]
    [InlineData("")]
    [InlineData("Basic dXNlcjpwYXNz")]
    [InlineData("Bearer ")]
    [InlineData("Bearer not-a-token")]
    [InlineData("Bearer a.b.c")]
    public async Task MissingOrMalformedTokenIsRefused(string? authorization)
    {
        using var api = new DenzApiHarness();

        AssertRefused(await api.MeAsync(authorization), api, 401);
    }

    [Theory]
    [InlineData("expired")]
    [InlineData("not yet valid")]
    [InlineData("other tenant issuer")]
    [InlineData("workforce issuer")]
    [InlineData("subdomain issuer")]
    [InlineData("other audience")]
    [InlineData("identifier URI audience")]
    [InlineData("other signing key")]
    [InlineData("unsigned")]
    [InlineData("tampered")]
    [InlineData("other tid")]
    [InlineData("missing tid")]
    [InlineData("missing oid")]
    public async Task InvalidTokenIsRefused(string name)
    {
        using var api = new DenzApiHarness();
        using var otherRsa = RSA.Create(2048);
        const string workforce = "0b79d738-0b74-4be7-b81d-6f8667f3bce5";
        var token = name switch
        {
            "expired" => DenzApiHarness.Token(notBefore: TimeSpan.FromHours(-2), expires: TimeSpan.FromMinutes(-10)),
            "not yet valid" => DenzApiHarness.Token(notBefore: TimeSpan.FromMinutes(10)),
            "other tenant issuer" => DenzApiHarness.Token(
                issuer: $"https://{OtherTenant}.ciamlogin.com/{OtherTenant}/v2.0", tenantId: OtherTenant),
            "workforce issuer" => DenzApiHarness.Token(
                issuer: $"https://login.microsoftonline.com/{workforce}/v2.0", tenantId: workforce),
            "subdomain issuer" => DenzApiHarness.Token(
                issuer: $"https://ciamtest.ciamlogin.com/{DenzApiHarness.TenantId}/v2.0"),
            "other audience" => DenzApiHarness.Token(audience: OtherTenant),
            "identifier URI audience" => DenzApiHarness.Token(audience: $"api://{DenzApiHarness.ClientId}"),
            "other signing key" => DenzApiHarness.Token(key: new RsaSecurityKey(otherRsa) { KeyId = "test-key" }),
            "unsigned" => Unsigned(DenzApiHarness.Token()),
            "tampered" => Tampered(DenzApiHarness.Token()),
            "other tid" => DenzApiHarness.Token(tenantId: OtherTenant),
            "missing tid" => DenzApiHarness.Token(tenantId: null),
            "missing oid" => DenzApiHarness.Token(objectId: null),
            _ => throw new ArgumentOutOfRangeException(nameof(name)),
        };

        AssertRefused(await api.MeAsync($"Bearer {token}"), api, 401);
    }

    [Theory]
    [InlineData(null, false)]
    [InlineData("", false)]
    [InlineData("Data.Read", false)]
    [InlineData("data.readwrite", false)]
    [InlineData("Data.ReadWrite.All", false)]
    [InlineData(null, true)]
    public async Task TokenWithoutThePermissionIsForbidden(string? scope, bool appRole)
    {
        using var api = new DenzApiHarness();
        var token = DenzApiHarness.Token(scope: scope,
            extraClaims: appRole ? new Dictionary<string, object> { ["roles"] = "Data.ReadWrite" } : null);

        AssertRefused(await api.MeAsync($"Bearer {token}"), api, 403);
    }

    [Fact]
    public async Task UnavailableSigningKeysRefuseWithoutDetail()
    {
        using var api = new DenzApiHarness(metadata: new FailingMetadata());

        AssertRefused(await api.MeAsync($"Bearer {DenzApiHarness.Token()}"), api, 401);
        Assert.Contains(api.Logs.Entries, entry => entry.Level == LogLevel.Warning &&
            entry.Text.StartsWith("Token validation failed (InvalidOperationException)", StringComparison.Ordinal));
    }

    [Theory]
    [InlineData(null)]
    [InlineData("Bearer not-a-token")]
    public async Task HealthStaysPublic(string? authorization)
    {
        using var api = new DenzApiHarness();

        var response = await api.HealthAsync(authorization);

        Assert.True(response.Executed);
        Assert.Equal(200, response.Status);
        Assert.Contains("\"status\":\"ok\"", response.Body);
    }

    public static TheoryData<string, string?> InvalidSettings => new()
    {
        { "Instance", null },
        { "Instance", "" },
        { "Instance", "ciamtest.ciamlogin.com" },
        { "Instance", "http://ciamtest.ciamlogin.com/" },
        { "Instance", "https://login.microsoftonline.com/" },
        { "Instance", "https://ciamtest.ciamlogin.com.example.com/" },
        { "Instance", "https://ciamtest.ciamlogin.com/tenant" },
        { "TenantId", null },
        { "TenantId", "" },
        { "TenantId", "common" },
        { "TenantId", "00000000-0000-0000-0000-000000000000" },
        { "ClientId", null },
        { "ClientId", "" },
        { "ClientId", "api://denz" },
        { "ClientId", "00000000-0000-0000-0000-000000000000" },
    };

    [Theory]
    [MemberData(nameof(InvalidSettings))]
    public Task MissingOrMalformedSettingRefusesEveryProtectedCall(string key, string? value)
    {
        var settings = DenzApiHarness.Settings();
        settings[$"AzureAd:{key}"] = value;
        return AssertUnconfiguredAsync(settings);
    }

    [Fact]
    public Task NoSettingsAtAllRefuseEveryProtectedCall() => AssertUnconfiguredAsync([]);

    [Fact]
    public void OnlyHealthThePublicPagesAndTheOpenApiFunctionsPassThrough() =>
        Assert.Equal(
            [
                "AccountDeletionPage", "Health", "PrivacyPage",
                "RenderOAuth2Redirect", "RenderOpenApiDocument", "RenderSwaggerDocument", "RenderSwaggerUI",
            ],
            AuthenticationMiddleware.PassThrough.Order(StringComparer.Ordinal));

    [Fact]
    public void OnlyHealthAndThePublicPagesAllowAnonymousCalls()
    {
        var anonymous = typeof(AuthenticationMiddleware).Assembly.GetTypes()
            .SelectMany(type => type.GetMethods().Cast<MemberInfo>().Prepend(type))
            .Where(member => member.IsDefined(typeof(AllowAnonymousAttribute)))
            .Select(member => $"{member.DeclaringType?.Name}.{member.Name}");

        Assert.Equal(
            ["AccountDeletionPageFunction.Run", "HealthFunction.Run", "PrivacyPageFunction.Run"],
            anonymous.Distinct().Order(StringComparer.Ordinal));
    }

    private static async Task AssertUnconfiguredAsync(Dictionary<string, string?> settings)
    {
        using var api = new DenzApiHarness(settings);

        AssertRefused(await api.MeAsync(null), api, 401);
        AssertRefused(await api.MeAsync($"Bearer {DenzApiHarness.Token()}"), api, 401);
        var health = await api.HealthAsync();
        Assert.Equal(200, health.Status);
        Assert.Contains("\"status\":\"ok\"", health.Body);
    }

    private static void AssertRefused(DenzApiHarness.Response response, DenzApiHarness api, int status)
    {
        Assert.Equal(status, response.Status);
        Assert.Empty(response.Body);
        Assert.False(response.Executed);
        Assert.Empty(api.Probe.Calls);
        // No error parameters: the challenge says nothing about why.
        Assert.Equal(status == 401 ? "Bearer" : "", response.Headers.WWWAuthenticate.ToString());
    }

    private static string Encode(string text) => Base64UrlEncoder.Encode(Encoding.UTF8.GetBytes(text));

    private static string Unsigned(string token) => $"{Encode("""{"alg":"none"}""")}.{token.Split('.')[1]}.";

    private static string Tampered(string token)
    {
        var parts = token.Split('.');
        var payload = Base64UrlEncoder.Decode(parts[1])
            .Replace(DenzApiHarness.UserId, OtherTenant, StringComparison.Ordinal);
        return $"{parts[0]}.{Encode(payload)}.{parts[2]}";
    }

    private sealed class FailingMetadata : IConfigurationManager<OpenIdConnectConfiguration>
    {
        public Task<OpenIdConnectConfiguration> GetConfigurationAsync(CancellationToken cancel) =>
            throw new InvalidOperationException("metadata unavailable at https://private.example");

        public void RequestRefresh() { }
    }
}
