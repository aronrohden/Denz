using Azure;
using Azure.Identity;
using Microsoft.AspNetCore.Http;
using Microsoft.Extensions.Logging;

namespace Denz.Api.Sync;

// The endpoints that use the user's data answer storage failures alike.
internal static class SyncHttp
{
    // Failures log only statuses and error codes: exception messages can carry stored values.
    public static async Task<IResult> RunAsync(HttpRequest request, ILogger logger, Func<Task<IResult>> action)
    {
        request.HttpContext.Response.Headers.CacheControl = "no-store";
        try
        {
            return await action();
        }
        catch (SyncConflictException)
        {
            logger.LogWarning("Sync gave up after repeated write conflicts");
        }
        catch (RequestFailedException exception)
        {
            logger.LogWarning("Storage request failed ({Status} {ErrorCode})", exception.Status, exception.ErrorCode);
        }
        catch (AuthenticationFailedException)
        {
            logger.LogWarning("Storage sign-in failed");
        }
        request.HttpContext.Response.Headers.RetryAfter = "5";
        return Results.StatusCode(StatusCodes.Status503ServiceUnavailable);
    }
}
