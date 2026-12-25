using Azure;
using Azure.Data.Tables;

namespace Denz.Api.Account;

public sealed record DeletionRecord(
    DateTimeOffset RequestedAt, DateTimeOffset? DataDeletedAt, DateTimeOffset? IdentityDeletedAt, string Source);

public interface IDeletionRecords
{
    Task<DeletionRecord?> FindAsync(string objectId, CancellationToken cancellationToken);

    // Returns the stored record, which keeps the first request.
    Task<DeletionRecord> RequestAsync(
        string objectId, string source, DateTimeOffset requestedAt, CancellationToken cancellationToken);

    Task SetDataDeletedAsync(string objectId, DateTimeOffset deletedAt, CancellationToken cancellationToken);
}

public sealed class DeletionRecords(TableClient? table) : IDeletionRecords
{
    public const string TableName = "accountdeletion";
    private const string RowKey = "deletion";

    private TableClient Table => table ?? throw new RequestFailedException(503, "Table storage is not configured.");

    public async Task<DeletionRecord?> FindAsync(string objectId, CancellationToken cancellationToken)
    {
        try
        {
            var entity = (await Table.GetEntityAsync<TableEntity>(objectId, RowKey,
                cancellationToken: cancellationToken)).Value;
            return new DeletionRecord(
                entity.GetDateTimeOffset(nameof(DeletionRecord.RequestedAt))!.Value,
                entity.GetDateTimeOffset(nameof(DeletionRecord.DataDeletedAt)),
                entity.GetDateTimeOffset(nameof(DeletionRecord.IdentityDeletedAt)),
                entity.GetString(nameof(DeletionRecord.Source)));
        }
        // Only a missing entity means "not deleted". A missing table is also a 404 and must fail.
        catch (RequestFailedException exception) when (exception is { Status: 404, ErrorCode: "ResourceNotFound" })
        {
            return null;
        }
    }

    public async Task<DeletionRecord> RequestAsync(
        string objectId, string source, DateTimeOffset requestedAt, CancellationToken cancellationToken)
    {
        try
        {
            await Table.AddEntityAsync(new TableEntity(objectId, RowKey)
            {
                [nameof(DeletionRecord.RequestedAt)] = requestedAt,
                [nameof(DeletionRecord.Source)] = source,
            }, cancellationToken);
            return new DeletionRecord(requestedAt, null, null, source);
        }
        catch (RequestFailedException exception) when (exception.Status == 409)
        {
            return await FindAsync(objectId, cancellationToken)
                ?? throw new RequestFailedException(503, "The deletion record changed while it was read.");
        }
    }

    public Task SetDataDeletedAsync(string objectId, DateTimeOffset deletedAt, CancellationToken cancellationToken) =>
        Table.UpdateEntityAsync(
            new TableEntity(objectId, RowKey) { [nameof(DeletionRecord.DataDeletedAt)] = deletedAt },
            ETag.All, TableUpdateMode.Merge, cancellationToken);
}
