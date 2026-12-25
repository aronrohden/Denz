using System.Net;
using System.Text.Json;
using Denz.Api.Auth;
using Denz.Api.Sync;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Attributes;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Enums;
using Microsoft.Extensions.Logging;
using Microsoft.OpenApi.Models;

namespace Denz.Api.Account;

public sealed class AccountDeletionFunction(
    IDeletionRecords records, IAccountEraser eraser, TimeProvider time, ILogger<AccountDeletionFunction> logger)
{
    public const string Name = "AccountDeletion";
    private const string Confirmation = "delete-my-account";
    private const int MaxRequestBytes = 1024;
    private static readonly TimeSpan Budget = TimeSpan.FromSeconds(20);

    [Function(Name)]
    [OpenApiOperation("deleteAccount", ["AccountDeletion"], Summary = "Delete the account",
        Description = "Deletes all cloud data of the signed-in account and refuses the account from then on. " +
            "Repeat the call while the answer says that it is in progress.")]
    [OpenApiSecurity("bearer", SecuritySchemeType.Http, Scheme = OpenApiSecuritySchemeType.Bearer, BearerFormat = "JWT")]
    [OpenApiRequestBody("application/json", typeof(AccountDeletionRequest), Required = true,
        Description = "confirm must be \"delete-my-account\". At most 1 KiB.")]
    [OpenApiResponseWithBody(HttpStatusCode.OK, "application/json", typeof(AccountDeletionResponse),
        Description = "No cloud data is left. identity is \"pending\" or \"removed\".")]
    [OpenApiResponseWithBody(HttpStatusCode.Accepted, "application/json", typeof(AccountDeletionResponse),
        Description = "Data is left; status is \"inProgress\". Repeat the call.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.BadRequest, Description = "The confirmation is missing or wrong.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Unauthorized, Description = "The token is missing or invalid.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Forbidden, Description = "The token lacks the Denz data permission.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.ServiceUnavailable, Description = "Storage is busy or unavailable; retry later.")]
    public Task<IResult> Run(
        [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "account/deletion")] HttpRequest request,
        FunctionContext context,
        CancellationToken cancellationToken) => SyncHttp.RunAsync(request, logger, async () =>
    {
        var user = (DenzUser)context.Items[typeof(DenzUser)];

        // One byte beyond the limit is enough to know the body is too large.
        var buffer = new byte[MaxRequestBytes + 1];
        var length = await request.Body.ReadAtLeastAsync(buffer, buffer.Length, throwOnEndOfStream: false, cancellationToken);
        if (length > MaxRequestBytes || !IsConfirmed(buffer.AsMemory(0, length)))
        {
            logger.LogInformation("Account deletion refused");
            return Results.StatusCode(StatusCodes.Status400BadRequest);
        }

        var record = await records.RequestAsync(user.ObjectId, "app", time.GetUtcNow(), cancellationToken);
        if (!await eraser.EraseAsync(user.ObjectId, Budget, cancellationToken))
        {
            logger.LogInformation("Account deletion in progress");
            return Results.Json(new AccountDeletionResponse("inProgress", null),
                contentType: "application/json", statusCode: StatusCodes.Status202Accepted);
        }

        if (record.DataDeletedAt is null)
        {
            await records.SetDataDeletedAsync(user.ObjectId, time.GetUtcNow(), cancellationToken);
        }
        logger.LogInformation("Account deletion completed");
        return Results.Json(
            new AccountDeletionResponse("completed", record.IdentityDeletedAt is null ? "pending" : "removed"),
            contentType: "application/json");
    });

    private static bool IsConfirmed(ReadOnlyMemory<byte> body)
    {
        try
        {
            using var json = JsonDocument.Parse(body);
            return json.RootElement.ValueKind == JsonValueKind.Object &&
                json.RootElement.TryGetProperty("confirm", out var confirm) &&
                confirm.ValueKind == JsonValueKind.String && confirm.ValueEquals(Confirmation);
        }
        catch (Exception exception) when (exception is JsonException or InvalidOperationException)
        {
            return false;
        }
    }
}
