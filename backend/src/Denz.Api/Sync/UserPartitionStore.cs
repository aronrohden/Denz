using Azure;
using Azure.Data.Tables;

namespace Denz.Api.Sync;

public sealed record ChangePage(IReadOnlyList<SyncRow> Rows, string? LastKey, bool HasMore);

public sealed class SyncConflictException() : Exception("The partition kept changing while merging.");

// One partition per account: data rows "<type>|<id>", the pull index "~c|<seq>|<type>|<id>" and the counter "~meta".
public sealed class UserPartitionStore(TableClient? table)
{
    public const string TableName = "userdata";
    private const string ChangePrefix = "~c|";
    private const string ChangeEnd = "~c}";
    private const string MetaKey = "~meta";
    private const string ChangedAt = "_changed_at";
    private const int Attempts = 5;

    private TableClient Table => table ?? throw new RequestFailedException(503, "Table storage is not configured.");

    private static string DataKey(SyncRow row) => $"{row.Type}|{row.Id}";

    private static string ChangeKey(long sequence, SyncRow row) => $"{ChangePrefix}{sequence:D19}|{DataKey(row)}";

    // Returns the stored state of each row after the merge, in the order given.
    public async Task<IReadOnlyList<SyncRow>> MergeAsync(
        string userId, IReadOnlyList<SyncRow> rows, long serverTime, CancellationToken cancellationToken)
    {
        if (rows.Count == 0)
        {
            return [];
        }

        for (var attempt = 1; ; attempt++)
        {
            try
            {
                return await TryMergeAsync(userId, rows, serverTime, cancellationToken);
            }
            catch (RequestFailedException exception) when (exception.Status is 409 or 412)
            {
                if (attempt == Attempts)
                {
                    throw new SyncConflictException();
                }
                await Task.Delay(Random.Shared.Next(10, 101), cancellationToken);
            }
        }
    }

    private async Task<IReadOnlyList<SyncRow>> TryMergeAsync(
        string userId, IReadOnlyList<SyncRow> rows, long serverTime, CancellationToken cancellationToken)
    {
        async Task<TableEntity?> ReadAsync(string rowKey)
        {
            var response = await Table.GetEntityIfExistsAsync<TableEntity>(userId, rowKey, cancellationToken: cancellationToken);
            return response.HasValue ? response.Value : null;
        }

        var meta = ReadAsync(MetaKey);
        var reads = rows.Select(DataKey).Distinct().ToDictionary(key => key, ReadAsync);
        await Task.WhenAll([meta, .. reads.Values]);

        var stored = reads.Where(read => read.Value.Result is not null)
            .ToDictionary(read => read.Key, read => ToRow(read.Value.Result!));
        var merged = new Dictionary<string, SyncRow>(stored);
        foreach (var row in rows)
        {
            merged[DataKey(row)] = SyncMerge.Merge(merged.GetValueOrDefault(DataKey(row)), row, serverTime);
        }

        var changed = merged.Where(row => !ReferenceEquals(row.Value, stored.GetValueOrDefault(row.Key))).ToArray();
        if (changed.Length > 0)
        {
            var sequence = (meta.Result?.GetInt64("seq") ?? 0) + 1;
            // The counter goes first: a concurrent commit fails the transaction before anything else is checked.
            var actions = new List<TableTransactionAction>
            {
                Write(new TableEntity(userId, MetaKey) { ["seq"] = sequence }, meta.Result),
            };
            foreach (var (key, row) in changed)
            {
                var previous = reads[key].Result;
                actions.Add(Write(ToEntity(userId, key, row, sequence), previous));
                actions.Add(Write(ToEntity(userId, ChangeKey(sequence, row), row, sequence), null));
                if (previous is not null)
                {
                    actions.Add(new TableTransactionAction(TableTransactionActionType.Delete,
                        new TableEntity(userId, ChangeKey(previous.GetInt64("seq")!.Value, row)), ETag.All));
                }
            }
            await Table.SubmitTransactionAsync(actions, cancellationToken);
        }
        return [.. rows.Select(row => merged[DataKey(row)])];
    }

    // Changes after the given change-entry key, oldest first.
    public async Task<ChangePage> ReadChangesAsync(
        string userId, string? afterKey, int limit, CancellationToken cancellationToken)
    {
        var after = afterKey ?? ChangePrefix;
        var query = Table.QueryAsync<TableEntity>(
            TableClient.CreateQueryFilter($"PartitionKey eq {userId} and RowKey gt {after} and RowKey lt {ChangeEnd}"),
            maxPerPage: limit + 1,
            cancellationToken: cancellationToken);
        var entries = new List<TableEntity>();
        await foreach (var entry in query)
        {
            entries.Add(entry);
            if (entries.Count > limit)
            {
                break;
            }
        }
        var page = entries.Take(limit).ToArray();
        return new ChangePage([.. page.Select(ToRow)], page.LastOrDefault()?.RowKey, entries.Count > limit);
    }

    private static TableTransactionAction Write(TableEntity entity, TableEntity? previous) => previous is null
        ? new TableTransactionAction(TableTransactionActionType.Add, entity)
        : new TableTransactionAction(TableTransactionActionType.UpdateReplace, entity, previous.ETag);

    // A field is present when it has a change time; a null value has no value property.
    private static TableEntity ToEntity(string userId, string rowKey, SyncRow row, long sequence)
    {
        var entity = new TableEntity(userId, rowKey)
        {
            ["type"] = row.Type,
            ["id"] = row.Id,
            ["created_at"] = row.CreatedAt,
            ["del"] = row.DeletedAt is not null,
            ["seq"] = sequence,
        };
        if (row.DeletedAt is { } deletedAt)
        {
            entity["deleted_at"] = deletedAt;
        }
        foreach (var (name, field) in row.Fields)
        {
            entity[name + ChangedAt] = field.T;
            if (field.V is not null)
            {
                entity[name] = field.V;
            }
        }
        return entity;
    }

    private static SyncRow ToRow(TableEntity entity)
    {
        var fields = new Dictionary<string, SyncField>(StringComparer.Ordinal);
        foreach (var key in entity.Keys.Where(key => key.EndsWith(ChangedAt, StringComparison.Ordinal)))
        {
            var name = key[..^ChangedAt.Length];
            fields[name] = new SyncField(entity.TryGetValue(name, out var value) ? value : null, entity.GetInt64(key)!.Value);
        }
        return new SyncRow(entity.GetString("type"), entity.GetString("id"), entity.GetInt64("created_at")!.Value,
            entity.GetInt64("deleted_at"), fields);
    }
}
