using System.Net;
using Denz.Api.Auth;
using Denz.Api.Sync;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Attributes;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Enums;
using Microsoft.Extensions.Logging;
using Microsoft.OpenApi.Models;

namespace Denz.Api.Me;

public sealed class MeFunction(ICloudDataProbe probe, ILogger<MeFunction> logger)
{
    [Function("Me")]
    [OpenApiOperation("getMe", ["Account"], Summary = "Who am I",
        Description = "Reports the signed-in account and whether it has cloud data.")]
    [OpenApiSecurity("bearer", SecuritySchemeType.Http, Scheme = OpenApiSecuritySchemeType.Bearer, BearerFormat = "JWT")]
    [OpenApiResponseWithBody(HttpStatusCode.OK, "application/json", typeof(MeResponse),
        Description = "The signed-in account.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Unauthorized, Description = "The token is missing or invalid.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Forbidden, Description = "The token lacks the Denz data permission.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.Gone, Description = "The account is deleted.")]
    [OpenApiResponseWithoutBody(HttpStatusCode.ServiceUnavailable, Description = "Storage is busy or unavailable; retry later.")]
    public Task<IResult> Run(
        [HttpTrigger(AuthorizationLevel.Anonymous, "get", Route = "me")] HttpRequest request,
        FunctionContext context,
        CancellationToken cancellationToken) => SyncHttp.RunAsync(request, logger, async () =>
    {
        var user = (DenzUser)context.Items[typeof(DenzUser)];
        var hasCloudData = await probe.HasCloudDataAsync(user.ObjectId, cancellationToken);

        return Results.Json(new MeResponse(user.ObjectId, hasCloudData), contentType: "application/json");
    });
}
