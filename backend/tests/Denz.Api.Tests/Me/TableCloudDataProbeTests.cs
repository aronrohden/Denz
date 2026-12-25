using Azure;
using Denz.Api.Me;
using Denz.Api.Tests.Health;
using Denz.Api.Tests.Sync;

namespace Denz.Api.Tests.Me;

[Collection(SyncStorage.Name)]
public sealed class TableCloudDataProbeTests(AzuriteFixture azurite)
{
    private SyncEndpointHarness Account() => new(azurite.ExistingTable);

    // Spec "Account that only signed in": an untouched install uploads nothing.
    [Fact]
    public async Task AnAccountWithNothingStoredHasNoCloudData()
    {
        using var account = Account();

        Assert.False(await account.HasCloudDataAsync());
    }

    // Spec "Account with a synced name".
    [Fact]
    public async Task ALiveRowIsCloudData()
    {
        using var account = Account();
        await account.PushAsync(SyncTestData.Profile("Aron", 2000));

        Assert.True(await account.HasCloudDataAsync());
    }

    // The change entries and the counter that remain are not data.
    [Fact]
    public async Task OnlyDeletionMarkersAreNoCloudData()
    {
        using var account = Account();
        await account.PushAsync(SyncTestData.Profile("Aron", 2000));
        await account.PushAsync(SyncTestData.Deleted("user_profile", "self", 3000));

        Assert.NotEmpty(await account.StoredAsync());
        Assert.False(await account.HasCloudDataAsync());
    }

    [Fact]
    public async Task ALiveRowBesideADeletionMarkerIsCloudData()
    {
        using var account = Account();
        await account.PushAsync(SyncTestData.Deleted("user_preferences", "self", 3000), SyncTestData.Profile("Aron", 2000));

        Assert.True(await account.HasCloudDataAsync());
    }

    [Fact]
    public async Task AnotherAccountsDataDoesNotCount()
    {
        using var account = Account();
        using var other = Account();
        await other.PushAsync(SyncTestData.Profile("Aron", 2000));

        Assert.False(await account.HasCloudDataAsync());
    }

    [Fact]
    public async Task UnconfiguredStorageIsNotReportedAsNoData()
    {
        var failure = await Assert.ThrowsAsync<RequestFailedException>(() =>
            new TableCloudDataProbe(null).HasCloudDataAsync(SyncTestData.NewId(), TestContext.Current.CancellationToken));

        Assert.Equal(503, failure.Status);
    }
}
