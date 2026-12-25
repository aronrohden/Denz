using System.Diagnostics;
using System.Net;
using Denz.Api.Auth;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Attributes;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Enums;
using Microsoft.Extensions.Logging;
using Microsoft.OpenApi.Models;

namespace Denz.Api.Sync;

public sealed class PushFunction(
    SyncTypeRegistry registry, UserPartitionStore store, TimeProvider time, ILogger<PushFunction> logger)
{
    [Function("SyncPush")]
    [OpenApiOperation("pushSyncRows", ["Sync"], Summary = "Send changes",
        Description = "Merges up to 30 changed rows into the signed-in account and returns each row's stored state.")]
    [OpenApiSecurity("bearer", SecuritySchemeType.Http, Scheme = OpenApiSecuritySchemeType.Bearer, BearerFormat = "JWT")]
    [OpenApiRequestBody("application/json", typeof(SyncPushRequest), Required = true,
        Description = "At most 30 rows and 1 MiB, each row at most 32 KiB.")]
    [OpenApiResponseWithBody(HttpStatusCode.OK, "application/json", typeof(SyncPushResponse),
        Description = "The outcome of each row, in request order.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.BadRequest, Description = "The body does not follow this contract.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Unauthorized, Description = "The token is missing or invalid.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Forbidden, Description = "The token lacks the Denz data permission.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Gone, Description = "The account is deleted.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.RequestEntityTooLarge, Description = "The body or the number of rows is too large.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.ServiceUnavailable, Description = "Storage is busy or unavailable; retry later.")]
    public Task<IResult> Run(
        [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "sync/push")] HttpRequest request,
        FunctionContext context,
        CancellationToken cancellationToken) => SyncHttp.RunAsync(request, logger, async () =>
    {
        var user = (DenzUser)context.Items[typeof(DenzUser)];
        var started = Stopwatch.GetTimestamp();

        // One byte beyond the limit is enough to know the body is too large.
        var buffer = new byte[SyncValidator.MaxRequestBytes + 1];
        var length = await request.Body.ReadAtLeastAsync(buffer, buffer.Length, throwOnEndOfStream: false, cancellationToken);
        var push = SyncValidator.Check(registry, buffer.AsMemory(0, length));
        if (push.Refusal is { } status)
        {
            logger.LogInformation("Sync push refused ({Status})", status);
            return Results.StatusCode(status);
        }

        var serverTime = time.GetUtcNow().ToUnixTimeMilliseconds();
        SyncRow[] valid = [.. push.Rows.Where(row => row.Row is not null).Select(row => row.Row!)];
        var merged = new Queue<SyncRow>(await store.MergeAsync(user.ObjectId, valid, serverTime, cancellationToken));
        List<SyncPushResult> results =
        [
            .. push.Rows.Select(row => row.Row is null
                ? new SyncPushResult(row.Type, row.Id, SyncPushResult.Rejected, row.Code, null)
                : new SyncPushResult(row.Type, row.Id, SyncPushResult.Accepted, null, merged.Dequeue())),
        ];

        logger.LogInformation("Sync push: {Accepted} accepted, {Rejected} rejected ({Codes}) in {Milliseconds} ms",
            valid.Length, results.Count - valid.Length,
            string.Join(',', push.Rows.Select(row => row.Code).OfType<string>().Distinct()),
            (long)Stopwatch.GetElapsedTime(started).TotalMilliseconds);
        return Results.Json(new SyncPushResponse(results, serverTime, registry.Version), contentType: "application/json");
    });
}
