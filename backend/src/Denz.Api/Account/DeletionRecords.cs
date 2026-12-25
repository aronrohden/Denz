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
            return Read((await Table.GetEntityAsync<TableEntity>(objectId, RowKey,
                cancellationToken: cancellationToken)).Value);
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

    // The rest serves the owner tool.
    public async Task<IReadOnlyList<(string ObjectId, DeletionRecord Record)>> ListAsync(CancellationToken cancellationToken)
    {
        var records = new List<(string, DeletionRecord)>();
        await foreach (var entity in Table.QueryAsync<TableEntity>(
            TableClient.CreateQueryFilter($"RowKey eq {RowKey}"), cancellationToken: cancellationToken))
        {
            records.Add((entity.PartitionKey, Read(entity)));
        }
        return records;
    }

    public Task SetIdentityDeletedAsync(string objectId, DateTimeOffset deletedAt, CancellationToken cancellationToken) =>
        Table.UpdateEntityAsync(
            new TableEntity(objectId, RowKey) { [nameof(DeletionRecord.IdentityDeletedAt)] = deletedAt },
            ETag.All, TableUpdateMode.Merge, cancellationToken);

    public Task DeleteAsync(string objectId, CancellationToken cancellationToken) =>
        Table.DeleteEntityAsync(objectId, RowKey, ETag.All, cancellationToken);

    private static DeletionRecord Read(TableEntity entity) => new(
        entity.GetDateTimeOffset(nameof(DeletionRecord.RequestedAt))!.Value,
        entity.GetDateTimeOffset(nameof(DeletionRecord.DataDeletedAt)),
        entity.GetDateTimeOffset(nameof(DeletionRecord.IdentityDeletedAt)),
        entity.GetString(nameof(DeletionRecord.Source)));
}
