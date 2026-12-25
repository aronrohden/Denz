using System.Runtime.CompilerServices;
using Azure.Core;
using Azure.Core.Pipeline;
using Azure.Data.Tables;
using Azure.Identity;
using Microsoft.Extensions.Configuration;

[assembly: InternalsVisibleTo("Denz.Api.Tests")]

namespace Denz.Api.Storage;

public static class TableServiceClientFactory
{
    private const string TableOrigin = "https://stdenzdevswc.table.core.windows.net/";

    public static TableServiceClient? Create(IConfiguration configuration) =>
        Create(configuration, id => new ManagedIdentityCredential(id), null);

    // For the owner tool, which runs on a PC with the owner's own sign-in.
    public static TableServiceClient CreateForOwner(TokenCredential credential) => new(new Uri(TableOrigin), credential);

    internal static TableServiceClient? Create(IConfiguration configuration,
        Func<ManagedIdentityId, TokenCredential> credential, HttpPipelineTransport? transport)
    {
        var storage = configuration.GetSection("DenzStorage");
        var settings = storage.GetChildren().ToArray();
        var host = configuration.GetSection("AzureWebJobsStorage");
        var hostSettings = host.GetChildren().ToArray();
        var hosted = configuration["WEBSITE_INSTANCE_ID"] is not null ||
            configuration["WEBSITE_SITE_NAME"] is not null || configuration["IDENTITY_ENDPOINT"] is not null;
        var options = new TableClientOptions { Retry = { MaxRetries = 0 } };

        if (settings.Length != 0)
        {
            // Compare the original text before Uri can normalize paths, escapes or whitespace.
            var configuredId = storage["clientId"];
            if (!HasThreeFields(settings) ||
                storage.Value is not null || host.Value is not null ||
                storage["credential"] != "managedidentity" || storage["tableServiceUri"] != TableOrigin ||
                !Guid.TryParseExact(configuredId, "D", out var clientId) || clientId == Guid.Empty ||
                !string.Equals(configuredId, clientId.ToString(), StringComparison.OrdinalIgnoreCase) ||
                ((hosted || hostSettings.Length != 0) &&
                    (!HasThreeFields(hostSettings) || host["credential"] != "managedidentity" ||
                     host["accountName"] != "stdenzdevswc" ||
                     !string.Equals(host["clientId"], configuredId, StringComparison.OrdinalIgnoreCase))))
            {
                return null;
            }

            if (transport is not null)
            {
                options.Transport = transport;
            }

            var identity = ManagedIdentityId.FromUserAssignedClientId(clientId.ToString());
            return new TableServiceClient(new Uri(TableOrigin), credential(identity), options);
        }

        if (hosted || hostSettings.Length != 0 || new BuildVersion().Value != "dev" ||
            configuration["AZURE_FUNCTIONS_ENVIRONMENT"] != "Development")
        {
            return null;
        }
        if (host.Value is not null && !LocalTableStorage.TryGetPort(host.Value, out _))
        {
            return null;
        }
        return LocalTableStorage.TryGetPort(storage.Value, out var port) ? LocalTableStorage.Create(port, options) : null;
    }

    private static bool HasThreeFields(IConfigurationSection[] settings) =>
        settings.Length == 3 && settings.All(setting => !setting.GetChildren().Any());
}
