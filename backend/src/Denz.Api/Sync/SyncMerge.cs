namespace Denz.Api.Sync;

// The server's merge rules. The app runs the same vectors, backend/contracts/merge-vectors.json.
public static class SyncMerge
{
    public const long ClockToleranceMs = 60_000;

    // Returns the stored instance when the incoming row changes nothing.
    public static SyncRow Merge(SyncRow? stored, SyncRow incoming, long serverTime)
    {
        long Clamp(long time) => IsAhead(time, serverTime) ? serverTime : time;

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
            if (TimeToStore(fields.GetValueOrDefault(name), field, serverTime) is { } time)
            {
                fields[name] = field with { T = time };
                changed = true;
            }
        }
        return changed
            ? new SyncRow(incoming.Type, incoming.Id, stored?.CreatedAt ?? Clamp(incoming.CreatedAt), null, fields)
            : stored!;
    }

    private static bool IsAhead(long time, long serverTime) => time > serverTime + ClockToleranceMs;

    // The time the incoming value is stored with, or null when nothing is written.
    private static long? TimeToStore(SyncField? current, SyncField incoming, long serverTime)
    {
        if (!IsAhead(incoming.T, serverTime))
        {
            return current is null || incoming.T > current.T ? incoming.T : null;
        }
        if (current is null)
        {
            return serverTime;
        }
        // A guarded time moves with the server's clock, so a resent value must not count as a newer change. A changed
        // value goes after the stored time too, which can be ahead of the server itself: an edit made after seeing it wins.
        return Equals(incoming.V, current.V) ? null : Math.Max(serverTime, current.T + 1);
    }
}
