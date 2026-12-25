using System.Buffers.Text;
using System.Diagnostics;
using System.Globalization;
using System.Net;
using System.Text;
using System.Text.RegularExpressions;
using Denz.Api.Auth;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Attributes;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Enums;
using Microsoft.Extensions.Logging;
using Microsoft.OpenApi.Models;

namespace Denz.Api.Sync;

public sealed partial class PullFunction(UserPartitionStore store, TimeProvider time, ILogger<PullFunction> logger)
{
    private const int PageSize = 100;

    [Function("SyncPull")]
    [OpenApiOperation("pullSyncRows", ["Sync"], Summary = "Fetch changes",
        Description = "Returns the signed-in account's rows changed after the cursor, oldest first.")]
    [OpenApiSecurity("bearer", SecuritySchemeType.Http, Scheme = OpenApiSecuritySchemeType.Bearer, BearerFormat = "JWT")]
    [OpenApiParameter("cursor", In = ParameterLocation.Query, Required = false, Type = typeof(string),
        Description = "The nextCursor of the previous page. Omit it to fetch everything.")]
    [OpenApiParameter("limit", In = ParameterLocation.Query, Required = false, Type = typeof(int),
        Description = "The page size, 1 to 100 (the default).")]
    [OpenApiResponseWithBody(HttpStatusCode.OK, "application/json", typeof(SyncPullResponse),
        Description = "One page of changed rows.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.BadRequest, Description = "The cursor or the limit is invalid.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Unauthorized, Description = "The token is missing or invalid.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Forbidden, Description = "The token lacks the Denz data permission.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Gone, Description = "The account is deleted.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.ServiceUnavailable, Description = "Storage is busy or unavailable; retry later.")]
    public Task<IResult> Run(
        [HttpTrigger(AuthorizationLevel.Anonymous, "get", Route = "sync/pull")] HttpRequest request,
        FunctionContext context,
        CancellationToken cancellationToken) => SyncHttp.RunAsync(request, logger, async () =>
    {
        var user = (DenzUser)context.Items[typeof(DenzUser)];
        var started = Stopwatch.GetTimestamp();

        var cursor = request.Query["cursor"].ToString();
        var limit = PageSize;
        if (!TryDecodeCursor(cursor, out var after) ||
            (request.Query.TryGetValue("limit", out var text) &&
                (!int.TryParse(text.ToString(), NumberStyles.None, CultureInfo.InvariantCulture, out limit) ||
                    limit is < 1 or > PageSize)))
        {
            logger.LogInformation("Sync pull refused ({Status})", StatusCodes.Status400BadRequest);
            return Results.StatusCode(StatusCodes.Status400BadRequest);
        }

        var page = await store.ReadChangesAsync(user.ObjectId, after, limit, cancellationToken);
        var next = page.LastKey is null ? cursor : Base64Url.EncodeToString(Encoding.UTF8.GetBytes(page.LastKey));

        logger.LogInformation("Sync pull: {Rows} rows in {Milliseconds} ms",
            page.Rows.Count, (long)Stopwatch.GetElapsedTime(started).TotalMilliseconds);
        return Results.Json(
            new SyncPullResponse([.. page.Rows], next, page.HasMore, time.GetUtcNow().ToUnixTimeMilliseconds()),
            contentType: "application/json");
    });

    // A cursor is the key of a change entry. Only that exact form reaches the query filter.
    private static bool TryDecodeCursor(string cursor, out string? key)
    {
        key = null;
        if (cursor.Length == 0)
        {
            return true;
        }
        if (cursor.Length > 200 || !Base64Url.IsValid(cursor))
        {
            return false;
        }
        key = Encoding.UTF8.GetString(Base64Url.DecodeFromChars(cursor));
        return ChangeKey().IsMatch(key);
    }

    [GeneratedRegex(@"\A~c\|[0-9]{19}\|[a-z_]{1,40}\|(?:self|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\z")]
    private static partial Regex ChangeKey();
}
