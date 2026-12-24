using System.Reflection;
using Microsoft.AspNetCore.Authentication;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Extensions.OpenApi;
using Microsoft.Azure.Functions.Worker.Middleware;
using Microsoft.Extensions.Logging;

namespace Denz.Api.Auth;

public sealed class AuthenticationMiddleware(
    ILogger<AuthenticationMiddleware> logger, AzureAdSettings? settings = null) : IFunctionsWorkerMiddleware
{
    private const string Scope = "Data.ReadWrite";

    // Every other function requires a token. The OpenAPI extension's functions cannot carry an attribute.
    public static IReadOnlySet<string> PassThrough { get; } = new HashSet<string>(
    [
        nameof(DefaultOpenApiHttpTrigger.RenderOpenApiDocument),
        nameof(DefaultOpenApiHttpTrigger.RenderSwaggerDocument),
        nameof(DefaultOpenApiHttpTrigger.RenderSwaggerUI),
        nameof(DefaultOpenApiHttpTrigger.RenderOAuth2Redirect),
        .. typeof(AuthenticationMiddleware).Assembly.GetTypes()
            .SelectMany(type => type.GetMethods())
            .Where(method => method.IsDefined(typeof(AllowAnonymousAttribute)))
            .Select(method => method.GetCustomAttribute<FunctionAttribute>()!.Name),
    ]);

    public async Task Invoke(FunctionContext context, FunctionExecutionDelegate next)
    {
        if (!PassThrough.Contains(context.FunctionDefinition.Name))
        {
            var http = context.GetHttpContext() ?? throw new InvalidOperationException("Only HTTP functions are supported.");
            var (status, user) = await AuthenticateAsync(http);
            if (user is null)
            {
                http.Response.StatusCode = status;
                if (status == StatusCodes.Status401Unauthorized)
                {
                    http.Response.Headers.WWWAuthenticate = JwtBearerDefaults.AuthenticationScheme;
                }
                return;
            }
            context.Items[typeof(DenzUser)] = user;
        }
        await next(context);
    }

    private async Task<(int Status, DenzUser? User)> AuthenticateAsync(HttpContext http)
    {
        if (settings is null)
        {
            return Refuse(StatusCodes.Status401Unauthorized, "unconfigured");
        }

        AuthenticateResult result;
        try
        {
            result = await http.AuthenticateAsync(JwtBearerDefaults.AuthenticationScheme);
        }
        catch (Exception exception) when (!http.RequestAborted.IsCancellationRequested)
        {
            // For example, the tenant's signing keys cannot be downloaded.
            logger.LogWarning("Token validation failed ({ExceptionType})", exception.GetType().Name);
            return Refuse(StatusCodes.Status401Unauthorized, "invalid");
        }

        if (!result.Succeeded)
        {
            return Refuse(StatusCodes.Status401Unauthorized, result.None ? "missing" : "invalid");
        }

        var objectId = result.Principal.FindFirst("oid")?.Value;
        if (string.IsNullOrEmpty(objectId) || result.Principal.FindFirst("tid")?.Value != settings.TenantId)
        {
            return Refuse(StatusCodes.Status401Unauthorized, "invalid");
        }

        if (result.Principal.FindFirst("scp")?.Value.Split(' ').Contains(Scope) != true)
        {
            return Refuse(StatusCodes.Status403Forbidden, "forbidden");
        }

        return (StatusCodes.Status200OK, new DenzUser(objectId, settings.TenantId));
    }

    private (int, DenzUser?) Refuse(int status, string category)
    {
        logger.LogDebug("Request refused ({Category})", category);
        return (status, null);
    }
}
