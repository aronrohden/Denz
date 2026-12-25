using System.Net;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Attributes;

namespace Denz.Api.Pages;

public sealed class PrivacyPageFunction(PublicPages pages)
{
    [Function("PrivacyPage")]
    [AllowAnonymous]
    [OpenApiOperation("getPrivacyPage", ["Pages"], Summary = "Show the privacy policy page",
        Description = "The public privacy policy of Denz. HEAD answers like GET.")]
    [OpenApiResponseWithBody(HttpStatusCode.OK, "text/html", typeof(string), Description = "The page.")]
    [OpenApiResponseWithBody(HttpStatusCode.ServiceUnavailable, "text/html", typeof(string),
        Description = "No valid contact address is configured.")]
    public IResult Run(
        [HttpTrigger(AuthorizationLevel.Anonymous, "get", "head", Route = "privacy")] HttpRequest request) =>
        PublicPages.Respond(request, pages.Privacy);
}
