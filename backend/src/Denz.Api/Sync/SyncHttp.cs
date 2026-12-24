using Azure;
using Azure.Identity;
using Microsoft.AspNetCore.Http;
using Microsoft.Extensions.Logging;

namespace Denz.Api.Sync;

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
            logger.LogWarning("Sync storage request failed ({Status} {ErrorCode})", exception.Status, exception.ErrorCode);
        }
        catch (AuthenticationFailedException)
        {
            logger.LogWarning("Sync storage sign-in failed");
        }
        request.HttpContext.Response.Headers.RetryAfter = "5";
        return Results.StatusCode(StatusCodes.Status503ServiceUnavailable);
    }
}
