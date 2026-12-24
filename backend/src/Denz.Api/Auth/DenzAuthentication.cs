using System.Text.RegularExpressions;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;
using Microsoft.Identity.Web;
using Microsoft.IdentityModel.Tokens;

namespace Denz.Api.Auth;

public sealed record AzureAdSettings(string TenantId, string ClientId);

public static partial class DenzAuthentication
{
    // Without complete, well-formed settings nothing is registered and the middleware refuses every protected call.
    public static IServiceCollection AddDenzAuthentication(this IServiceCollection services, IConfiguration configuration)
    {
        var section = configuration.GetSection("AzureAd");
        if (!InstancePattern().IsMatch(section["Instance"] ?? "") ||
            !Guid.TryParseExact(section["TenantId"], "D", out var tenant) || tenant == Guid.Empty ||
            !Guid.TryParseExact(section["ClientId"], "D", out var client) || client == Guid.Empty)
        {
            return services;
        }

        var settings = new AzureAdSettings(tenant.ToString("D"), client.ToString("D"));
        var issuer = $"https://{settings.TenantId}.ciamlogin.com/{settings.TenantId}/v2.0";
        services.AddSingleton(settings);
        services.AddAuthentication(JwtBearerDefaults.AuthenticationScheme).AddMicrosoftIdentityWebApi(section);
        // The library would otherwise fail a token without any scope before the middleware can answer 403.
        services.Configure<MicrosoftIdentityOptions>(JwtBearerDefaults.AuthenticationScheme,
            options => options.AllowWebApiToBeAuthorizedByACL = true);
        services.PostConfigure<JwtBearerOptions>(JwtBearerDefaults.AuthenticationScheme, options =>
        {
            options.MapInboundClaims = false;
            options.TokenValidationParameters.ValidAudience = settings.ClientId;
            options.TokenValidationParameters.ValidIssuers = [issuer];
            // Replaces the library's validator so that only the pinned issuer is accepted.
            options.TokenValidationParameters.IssuerValidator = (actual, _, _) =>
                actual == issuer ? actual : throw new SecurityTokenInvalidIssuerException("Unexpected issuer.");
        });
        return services;
    }

    public static void WarnIfSignInIsUnconfigured(this IServiceProvider services)
    {
        if (services.GetService<AzureAdSettings>() is null)
        {
            services.GetRequiredService<ILogger<AuthenticationMiddleware>>()
                .LogWarning("Sign-in is unconfigured; protected endpoints refuse every call");
        }
    }

    [GeneratedRegex(@"\Ahttps://[a-z0-9-]+\.ciamlogin\.com/?\z")]
    private static partial Regex InstancePattern();
}
