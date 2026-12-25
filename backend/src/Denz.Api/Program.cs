using System.Net;
using Denz.Api;
using Denz.Api.Account;
using Denz.Api.Auth;
using Denz.Api.Health;
using Denz.Api.Me;
using Denz.Api.Pages;
using Denz.Api.Storage;
using Denz.Api.Sync;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Builder;
using Microsoft.Azure.Functions.Worker.Extensions.OpenApi;
using Microsoft.Azure.Functions.Worker.Http;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Abstractions;
using Microsoft.Azure.WebJobs.Extensions.OpenApi.Core.Configurations;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;
using Microsoft.OpenApi.Models;

var builder = FunctionsApplication.CreateBuilder(args);
builder.ConfigureFunctionsWebApplication();

// The isolated OpenAPI extension does not enforce its own visibility settings.
var localDevelopment = builder.Configuration["AZURE_FUNCTIONS_ENVIRONMENT"] == "Development";
var hideDocument = !localDevelopment || builder.Configuration.GetValue<bool>("OpenApi:HideDocument");
var hideUi = hideDocument || builder.Configuration.GetValue<bool>("OpenApi:HideSwaggerUI");
builder.UseWhen(context => context.FunctionDefinition.Name switch
{
    nameof(DefaultOpenApiHttpTrigger.RenderOpenApiDocument) or
    nameof(DefaultOpenApiHttpTrigger.RenderSwaggerDocument) => hideDocument,
    nameof(DefaultOpenApiHttpTrigger.RenderSwaggerUI) or
    nameof(DefaultOpenApiHttpTrigger.RenderOAuth2Redirect) => hideUi,
    _ => false,
}, async (context, _) =>
{
    var request = await context.GetHttpRequestDataAsync();
    context.GetInvocationResult().Value = request!.CreateResponse(HttpStatusCode.NotFound);
});
builder.UseMiddleware<AuthenticationMiddleware>();
builder.UseMiddleware<DeletedAccountGuard>();

var tableService = TableServiceClientFactory.Create(builder.Configuration);
builder.Services.AddSingleton<IStorageProbe>(new TableStorageProbe(tableService?.GetTableClient(TableStorageProbe.TableName)));
builder.Services.AddSingleton(new BuildVersion());
builder.Services.AddSingleton<IOpenApiConfigurationOptions, DenzOpenApiOptions>();
builder.Services.AddDenzAuthentication(builder.Configuration);
var userData = tableService?.GetTableClient(UserPartitionStore.TableName);
builder.Services.AddSingleton<ICloudDataProbe>(new TableCloudDataProbe(userData));
builder.Services.AddSingleton(new UserPartitionStore(userData));
builder.Services.AddSingleton(SyncTypeRegistry.Load());
builder.Services.AddSingleton<IDeletionRecords>(new DeletionRecords(tableService?.GetTableClient(DeletionRecords.TableName)));
builder.Services.AddSingleton<IAccountEraser>(new AccountEraser(
    tableService is null ? null : [.. UserDataTables.Names.Select(tableService.GetTableClient)], TimeProvider.System));
builder.Services.AddSingleton(TimeProvider.System);
builder.Services.AddSingleton(new PublicPages(builder.Configuration["Privacy:ContactEmail"]));

var app = builder.Build();
app.Services.WarnIfSignInIsUnconfigured();
app.Run();

sealed class DenzOpenApiOptions : DefaultOpenApiConfigurationOptions, IDocumentFilter
{
    public DenzOpenApiOptions()
    {
        Info = new OpenApiInfo
        {
            Title = "Denz API",
            Version = "1.0.0",
            Description = "HTTP endpoints for the Denz backend.",
            Contact = new OpenApiContact
            {
                Name = "Denz",
                Url = new Uri("https://github.com/aronrohden/Denz"),
            },
        };
        DocumentFilters.Add(this);
    }

    public void Apply(IHttpRequestDataObject request, OpenApiDocument document)
    {
        // Keep the Functions route prefix in each path so removing deployment-specific
        // servers leaves the same URLs in the committed description.
        var paths = new OpenApiPaths();
        foreach (var (path, operation) in document.Paths)
        {
            paths.Add($"/api{path}", operation);
        }
        document.Paths = paths;
        SyncOpenApi.Apply(document);
        // HEAD answers like GET without a body and would repeat its operation id.
        foreach (var item in paths.Values) item.Operations.Remove(OperationType.Head);
        document.Servers = [new OpenApiServer { Url = $"{request.Scheme}://{request.Host}" }];
        document.Tags =
        [
            new OpenApiTag { Name = "Health", Description = "Backend availability." },
            new OpenApiTag { Name = "Account", Description = "The signed-in account." },
            new OpenApiTag { Name = "AccountDeletion", Description = "Deleting the signed-in account." },
            new OpenApiTag { Name = "Sync", Description = "The signed-in account's synced data." },
            new OpenApiTag { Name = "Pages", Description = "Public web pages." },
        ];
    }
}
