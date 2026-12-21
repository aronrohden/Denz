using Azure;
using Azure.Data.Tables;
using Azure.Identity;

namespace Denz.Api.Health;

public sealed class TableStorageProbe(TableClient? table) : IStorageProbe
{
    public const string TableName = "health";
    private static readonly TimeSpan ProbeTimeout = TimeSpan.FromSeconds(2);

    public async Task<bool> IsAvailableAsync(CancellationToken cancellationToken)
    {
        if (table is null)
        {
            return false;
        }

        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        deadline.CancelAfter(ProbeTimeout);

        try
        {
            // Bound the response even if a credential or transport is slow to cancel.
            return await ReadFirstPageAsync(table, deadline.Token).WaitAsync(deadline.Token);
        }
        catch (RequestFailedException)
        {
            return false;
        }
        catch (AuthenticationFailedException)
        {
            return false;
        }
        catch (OperationCanceledException) when (deadline.IsCancellationRequested && !cancellationToken.IsCancellationRequested)
        {
            return false;
        }
    }

    private static async Task<bool> ReadFirstPageAsync(TableClient table, CancellationToken token)
    {
        var query = table.QueryAsync<TableEntity>(
            filter: "PartitionKey eq 'health' and RowKey eq 'probe'",
            maxPerPage: 1,
            select: ["PartitionKey"],
            cancellationToken: token);
        // A successful first page (even empty, even with continuation) proves read access.
        await using var pages = query.AsPages().GetAsyncEnumerator(token);
        return await pages.MoveNextAsync();
    }
}
