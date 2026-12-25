using Azure;
using Azure.Data.Tables;

namespace Denz.Api.Account;

public interface IAccountEraser
{
    // False when the budget ran out with records left.
    Task<bool> EraseAsync(string objectId, TimeSpan budget, CancellationToken cancellationToken);
}

public sealed class AccountEraser(IReadOnlyList<TableClient>? tables, TimeProvider time) : IAccountEraser
{
    private const int PageSize = 1000;
    private const int TransactionSize = 100;

    public async Task<bool> EraseAsync(string objectId, TimeSpan budget, CancellationToken cancellationToken)
    {
        if (tables is null)
        {
            throw new RequestFailedException(503, "Table storage is not configured.");
        }

        var started = time.GetTimestamp();
        var filter = TableClient.CreateQueryFilter($"PartitionKey eq {objectId}");
        foreach (var table in tables)
        {
            // Queries again until nothing is found, which also removes what was written meanwhile.
            bool found;
            do
            {
                found = false;
                var keys = table.QueryAsync<TableEntity>(filter, PageSize, ["PartitionKey", "RowKey"], cancellationToken);
                await foreach (var batch in keys.Chunk(TransactionSize).WithCancellation(cancellationToken))
                {
                    if (time.GetElapsedTime(started) >= budget)
                    {
                        return false;
                    }

                    found = true;
                    try
                    {
                        await table.SubmitTransactionAsync(batch.Select(entity =>
                            new TableTransactionAction(TableTransactionActionType.Delete, entity, ETag.All)), cancellationToken);
                    }
                    catch (TableTransactionFailedException exception) when (exception.Status == 404)
                    {
                        // Something else deleted one of these. The next query lists what is left.
                    }
                }
            }
            while (found);
        }
        return true;
    }
}
