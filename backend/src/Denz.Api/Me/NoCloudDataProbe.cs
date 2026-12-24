namespace Denz.Api.Me;

// No cloud data storage exists yet.
public sealed class NoCloudDataProbe : ICloudDataProbe
{
    public Task<bool> HasCloudDataAsync(string objectId, CancellationToken cancellationToken) => Task.FromResult(false);
}
