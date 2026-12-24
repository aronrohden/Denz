namespace Denz.Api.Me;

public interface ICloudDataProbe
{
    Task<bool> HasCloudDataAsync(string objectId, CancellationToken cancellationToken);
}
