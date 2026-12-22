namespace Denz.Api.Health;

public interface IStorageProbe
{
    Task<bool> IsAvailableAsync(CancellationToken cancellationToken);
}
