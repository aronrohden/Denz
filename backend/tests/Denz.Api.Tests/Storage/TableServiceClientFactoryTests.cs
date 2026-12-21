using Azure.Identity;
using Denz.Api.Health;
using Denz.Api.Storage;
using Denz.Api.Tests.Health;
using Microsoft.Extensions.Configuration;

namespace Denz.Api.Tests.Storage;

public sealed class TableServiceClientFactoryTests
{
    internal const string TableServiceUri = "https://stdenzdevswc.table.core.windows.net/";
    internal const string ClientId = "4b5f7c70-5b40-42b9-bad8-320efafd383b";
    private const string Emulator = "UseDevelopmentStorage=true";
    private const string PrivateConnection = "DefaultEndpointsProtocol=http;AccountName=devstoreaccount1;" +
        "AccountKey=Eby8vdM02xNOcqFlqUwJPLlmEtlCDXJ1OUzFT50uSRZ6IFsuFq2UVErCz4I6tq/K1SZFPTOtr/KBHBeksoGMGw==;" +
        "BlobEndpoint=http://127.0.0.1:50101/devstoreaccount1;QueueEndpoint=http://127.0.0.1:50102/devstoreaccount1;" +
        "TableEndpoint=http://127.0.0.1:50103/devstoreaccount1";

    [Fact]
    public void ManagedIdentityUsesDesignatedEndpoint()
    {
        var client = TableServiceClientFactory.Create(ManagedSettings());
        Assert.NotNull(client);
        Assert.Equal(new Uri(TableServiceUri), client.Uri);
        Assert.Equal(new Uri(TableServiceUri + "health"), client.GetTableClient(TableStorageProbe.TableName).Uri);
    }

    [Fact]
    public void HostedManagedIdentitySelectsConfiguredClient()
    {
        var settings = HostedSettings(includeHostStorage: true);
        ManagedIdentityId? selected = null;
        var service = TableServiceClientFactory.Create(settings, id =>
        {
            selected = id;
            return new ManagedIdentityCredential(id);
        }, null);

        Assert.NotNull(service);
        Assert.Equal(ManagedIdentityId.FromUserAssignedClientId(ClientId).ToString(), selected?.ToString());
        Assert.Equal(new Uri(TableServiceUri), service.Uri);
    }

    [Fact]
    public async Task HostedManagedIdentityRequiresHostStorageEvenWithValidAppSettings()
    {
        var settings = HostedSettings(includeHostStorage: false);
        Assert.Empty(settings.GetSection("AzureWebJobsStorage").GetChildren());
        Assert.Null(TableServiceClientFactory.Create(settings,
            _ => throw new InvalidOperationException("Unexpected credential selection."), null));
        await AssertUnavailableAsync(settings, Environment.GetEnvironmentVariable("DENZ_TEST_VERSION") ?? "dev");
    }

    [Fact]
    public void DevelopmentUsesOnlyAzurite()
    {
        var client = TableServiceClientFactory.Create(LocalSettings(Emulator));
        Assert.NotNull(client);
        Assert.Equal(new Uri("http://127.0.0.1:10002/devstoreaccount1"), client.Uri);
        var host = TableServiceClientFactory.Create(LocalSettings(PrivateConnection));
        Assert.NotNull(host);
        Assert.Equal(new Uri("http://127.0.0.1:50103/devstoreaccount1"), host.Uri);
    }

    // test-build.ps1 also runs this against each isolated publish output.
    [Fact]
    public async Task BuiltAssemblyEnforcesLocalBoundaryAndReportsExactVersion()
    {
        var version = Environment.GetEnvironmentVariable("DENZ_TEST_VERSION") ?? "dev";
        foreach (var connection in new[] { Emulator, PrivateConnection })
        {
            var settings = LocalSettings(connection);
            settings["AzureWebJobsStorage"] = connection;
            Assert.Equal(version == "dev", TableServiceClientFactory.Create(settings) is not null);
            settings["AZURE_FUNCTIONS_ENVIRONMENT"] = "Production";
            await AssertUnavailableAsync(settings, version);
            settings["DenzStorage"] = "DefaultEndpointsProtocol=https;AccountName=example;AccountKey=YQ==";
            Assert.Null(TableServiceClientFactory.Create(settings));
            settings["DenzStorage"] = connection;
            settings["WEBSITE_INSTANCE_ID"] = "host";
            Assert.Null(TableServiceClientFactory.Create(settings));
            settings["AZURE_FUNCTIONS_ENVIRONMENT"] = "Development";
            Assert.Null(TableServiceClientFactory.Create(settings));
        }
        await HealthFunctionTests.AssertResponseAsync(new HealthFunctionTests.FakeProbe(() => Task.FromResult(true)),
            200, "ok", "ok", version);
    }

    [Theory]
    [InlineData(null, ClientId)]
    [InlineData("not-an-endpoint", ClientId)]
    [InlineData("http://example.table.core.windows.net/", ClientId)]
    [InlineData("http://stdenzdevswc.table.core.windows.net/", ClientId)]
    [InlineData("https://example.table.core.windows.net/", ClientId)]
    [InlineData("https://user@stdenzdevswc.table.core.windows.net/", ClientId)]
    [InlineData("https://stdenzdevswc.table.core.windows.net:444/", ClientId)]
    [InlineData("https://stdenzdevswc.table.core.windows.net.evil.example/", ClientId)]
    [InlineData(TableServiceUri + "health", ClientId)]
    [InlineData(TableServiceUri + "path/../", ClientId)]
    [InlineData(TableServiceUri + "?sig=test", ClientId)]
    [InlineData(TableServiceUri + "#fragment", ClientId)]
    [InlineData(TableServiceUri, null)]
    [InlineData(TableServiceUri, "not-a-client-id")]
    [InlineData(TableServiceUri, "00000000-0000-0000-0000-000000000000")]
    [InlineData(TableServiceUri, " " + ClientId)]
    public async Task InvalidManagedIdentityIsUnavailableWithoutFallingBack(string? endpoint, string? clientId)
    {
        var settings = ManagedSettings();
        settings["DenzStorage:tableServiceUri"] = endpoint;
        settings["DenzStorage:clientId"] = clientId;
        settings["AzureWebJobsStorage:clientId"] = clientId;
        await AssertUnavailableAsync(settings);
        settings["DenzStorage"] = Emulator;
        await AssertUnavailableAsync(settings);
    }

    [Theory]
    [InlineData("DenzStorage", Emulator)]
    [InlineData("DenzStorage", "")]
    [InlineData("DenzStorage:connectionString", Emulator)]
    [InlineData("DenzStorage:clientId:other", ClientId)]
    [InlineData("DenzStorage:credential", null)]
    [InlineData("DenzStorage:credential", "")]
    [InlineData("DenzStorage:credential", "default")]
    [InlineData("AzureWebJobsStorage", Emulator)]
    [InlineData("AzureWebJobsStorage:accountName", "other")]
    [InlineData("AzureWebJobsStorage:clientId", "1bdd5520-a370-4e91-aaf4-02ff24a8675e")]
    [InlineData("AzureWebJobsStorage:credential", "other")]
    [InlineData("AzureWebJobsStorage:connectionString", Emulator)]
    public Task ConflictsAndUnsupportedModesFailClosed(string key, string? value)
    {
        var settings = ManagedSettings();
        settings[key] = value;
        return AssertUnavailableAsync(settings);
    }

    [Theory]
    [InlineData(null)]
    [InlineData("")]
    [InlineData("not-a-connection-string")]
    [InlineData("DefaultEndpointsProtocol=https;AccountName=example;AccountKey=not-base64")]
    [InlineData("DefaultEndpointsProtocol=https;AccountName=example;AccountKey=YQ==")]
    [InlineData("UseDevelopmentStorage=true;DevelopmentStorageProxyUri=http://example.org")]
    public Task MissingOrInvalidConnectionStringIsUnavailable(string? connectionString) =>
        AssertUnavailableAsync(LocalSettings(connectionString));

    [Theory]
    [InlineData("127.0.0.1:50103", "example.org")]
    [InlineData("127.0.0.1:50101", "127.0.0.1@other.example")]
    [InlineData("50102", "65536")]
    [InlineData("50103", "0")]
    [InlineData("AccountKey=", "AccountKey=YQ==;Other=")]
    [InlineData("AccountName=devstoreaccount1", "AccountName=other")]
    [InlineData("50103/devstoreaccount1", "50103/devstoreaccount1?sig=test")]
    [InlineData("TableEndpoint=", "TableEndpoint=http://example.org;TableEndpoint=")]
    public Task RejectModifiedContractConnections(string original, string replacement) =>
        AssertUnavailableAsync(LocalSettings(PrivateConnection.Replace(original, replacement)));

    [Theory]
    [InlineData("AZURE_FUNCTIONS_ENVIRONMENT", null)]
    [InlineData("AZURE_FUNCTIONS_ENVIRONMENT", "Production")]
    [InlineData("AZURE_FUNCTIONS_ENVIRONMENT", "Test")]
    [InlineData("WEBSITE_INSTANCE_ID", "host")]
    [InlineData("WEBSITE_SITE_NAME", "host")]
    [InlineData("IDENTITY_ENDPOINT", "http://localhost")]
    [InlineData("DenzStorage:credential", "unsupported")]
    [InlineData("DenzStorage:credential", "managedidentity")]
    [InlineData("DenzStorage:credential", "")]
    [InlineData("DenzStorage:clientId", ClientId)]
    [InlineData("DenzStorage:tableServiceUri", TableServiceUri)]
    [InlineData("AzureWebJobsStorage:credential", "managedidentity")]
    [InlineData("AzureWebJobsStorage", "DefaultEndpointsProtocol=https;AccountName=example;AccountKey=YQ==")]
    public async Task EmulatorNeedsExplicitLocalDevelopmentWithoutIdentitySettings(string key, string? value)
    {
        foreach (var connection in new[] { Emulator, PrivateConnection })
        {
            var settings = LocalSettings(connection);
            settings[key] = value;
            await AssertUnavailableAsync(settings);
        }
    }

    private static async Task AssertUnavailableAsync(IConfiguration settings, string version = "dev")
    {
        var client = TableServiceClientFactory.Create(settings);
        Assert.Null(client);
        var probe = new TableStorageProbe(client?.GetTableClient(TableStorageProbe.TableName));
        Assert.False(await probe.IsAvailableAsync(TestContext.Current.CancellationToken));
        await HealthFunctionTests.AssertResponseAsync(probe, 503, "degraded", "unavailable", version);
    }

    private static IConfiguration HostedSettings(bool includeHostStorage)
    {
        var settings = ManagedSettings(includeHostStorage: includeHostStorage);
        settings["AZURE_FUNCTIONS_ENVIRONMENT"] = "Production";
        settings["WEBSITE_INSTANCE_ID"] = "instance";
        settings["WEBSITE_SITE_NAME"] = "site";
        settings["IDENTITY_ENDPOINT"] = "http://127.0.0.1/identity";
        return settings;
    }

    internal static IConfiguration ManagedSettings(string id = ClientId, bool includeHostStorage = true)
    {
        var settings = Configure(
            ("DenzStorage:credential", "managedidentity"),
            ("DenzStorage:tableServiceUri", TableServiceUri),
            ("DenzStorage:clientId", id));
        if (includeHostStorage)
        {
            settings["AzureWebJobsStorage:accountName"] = "stdenzdevswc";
            settings["AzureWebJobsStorage:credential"] = "managedidentity";
            settings["AzureWebJobsStorage:clientId"] = id;
        }
        return settings;
    }

    private static IConfiguration LocalSettings(string? connection) => Configure(
        ("AZURE_FUNCTIONS_ENVIRONMENT", "Development"),
        ("AzureWebJobsStorage", Emulator),
        ("DenzStorage", connection));

    private static IConfiguration Configure(params (string Key, string? Value)[] settings) =>
        new ConfigurationBuilder()
            .AddInMemoryCollection(settings.ToDictionary(setting => setting.Key, setting => setting.Value))
            .Build();
}
