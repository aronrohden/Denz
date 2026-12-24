using System.Net;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Attributes;
using Microsoft.Extensions.Logging;

namespace Denz.Api.Health;

public sealed class HealthFunction(IStorageProbe probe, BuildVersion version, ILogger<HealthFunction> logger)
{
    [Function("Health")]
    [AllowAnonymous]
    [OpenApiOperation("getHealth", ["Health"], Summary = "Check backend health",
        Description = "Reports storage reachability and the running build version.")]
    [OpenApiResponseWithBody(HttpStatusCode.OK, "application/json", typeof(HealthResponse),
        Description = "The backend can reach table storage.")]
    [OpenApiResponseWithBody(HttpStatusCode.ServiceUnavailable, "application/json", typeof(HealthResponse),
        Description = "The backend cannot reach table storage.")]
    public async Task<IResult> Run(
        [HttpTrigger(AuthorizationLevel.Anonymous, "get", Route = "health")] HttpRequest request,
        CancellationToken cancellationToken)
    {
        bool available;
        try
        {
            available = await probe.IsAvailableAsync(cancellationToken);
        }
        catch (Exception exception) when (!cancellationToken.IsCancellationRequested)
        {
            logger.LogWarning("Health storage probe failed ({ExceptionType})", exception.GetType().Name);
            available = false;
        }

        request.HttpContext.Response.Headers.CacheControl = "no-store";
        var body = available
            ? new HealthResponse("ok", "ok", version.Value)
            : new HealthResponse("degraded", "unavailable", version.Value);
        return Results.Json(
            body,
            contentType: "application/json",
            statusCode: available ? StatusCodes.Status200OK : StatusCodes.Status503ServiceUnavailable);
    }
}
