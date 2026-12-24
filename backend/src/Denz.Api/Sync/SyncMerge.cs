namespace Denz.Api.Sync;

// The server's merge rules. The app runs the same vectors, backend/contracts/merge-vectors.json.
public static class SyncMerge
{
    public const long ClockToleranceMs = 60_000;

    // Returns the stored instance when the incoming row changes nothing.
    public static SyncRow Merge(SyncRow? stored, SyncRow incoming, long serverTime)
    {
        bool Ahead(long time) => time > serverTime + ClockToleranceMs;
        long Clamp(long time) => Ahead(time) ? serverTime : time;

        if (stored?.DeletedAt is not null)
        {
            return stored;
        }
        if (incoming.DeletedAt is { } deletedAt)
        {
            return new SyncRow(incoming.Type, incoming.Id, stored?.CreatedAt ?? Clamp(incoming.CreatedAt),
                Clamp(deletedAt), []);
        }

        var fields = new Dictionary<string, SyncField>(stored?.Fields ?? [], StringComparer.Ordinal);
        var changed = stored is null;
        foreach (var (name, field) in incoming.Fields)
        {
            // A clamped time moves with the server's clock, so a resent value must not count as a newer change.
            if (!fields.TryGetValue(name, out var current) ||
                (Clamp(field.T) > current.T && !(Ahead(field.T) && Equals(field.V, current.V))))
            {
                fields[name] = field with { T = Clamp(field.T) };
                changed = true;
            }
        }
        return changed
            ? new SyncRow(incoming.Type, incoming.Id, stored?.CreatedAt ?? Clamp(incoming.CreatedAt), null, fields)
            : stored!;
    }
}
