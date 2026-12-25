using System.Net;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Attributes;

namespace Denz.Api.Pages;

public sealed class AccountDeletionPageFunction(PublicPages pages)
{
    [Function("AccountDeletionPage")]
    [AllowAnonymous]
    [OpenApiOperation("getAccountDeletionPage", ["Pages"], Summary = "Show the account deletion page",
        Description = "A public web page that explains how to delete a Denz account. HEAD answers like GET.")]
    [OpenApiResponseWithBody(HttpStatusCode.OK, "text/html", typeof(string), Description = "The page.")]
    [OpenApiResponseWithBody(HttpStatusCode.ServiceUnavailable, "text/html", typeof(string),
        Description = "No valid contact address is configured.")]
    public IResult Run(
        [HttpTrigger(AuthorizationLevel.Anonymous, "get", "head", Route = "account-deletion")] HttpRequest request) =>
        PublicPages.Respond(request, pages.AccountDeletion);
}
