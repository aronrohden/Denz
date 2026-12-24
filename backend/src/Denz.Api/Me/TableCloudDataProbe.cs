using Azure;
using Azure.Data.Tables;

namespace Denz.Api.Me;

public sealed class TableCloudDataProbe(TableClient? table) : ICloudDataProbe
{
    public async Task<bool> HasCloudDataAsync(string objectId, CancellationToken cancellationToken)
    {
        // Answering "no data" without storage would let a device treat an existing account as empty.
        if (table is null)
        {
            throw new RequestFailedException(503, "Table storage is not configured.");
        }

        // Data row keys sort below "~"; change entries and the counter do not.
        var live = table.QueryAsync<TableEntity>(
            TableClient.CreateQueryFilter($"PartitionKey eq {objectId} and RowKey lt {"~"} and del eq {false}"),
            maxPerPage: 1,
            select: ["RowKey"],
            cancellationToken: cancellationToken);
        await foreach (var _ in live)
        {
            return true;
        }
        return false;
    }
}
