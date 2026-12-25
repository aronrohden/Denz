using System.Text.Json;
using System.Text.Json.Nodes;
using Denz.Api.Sync;
using static Denz.Api.Tests.Sync.SyncTestData;

namespace Denz.Api.Tests.Sync;

public sealed class SyncMergeTests
{
    // The nightly run tries more histories.
    private static readonly int Histories =
        int.TryParse(Environment.GetEnvironmentVariable("DENZ_PROPERTY_HISTORIES"), out var histories) ? histories : 500;
    private const long Now = 1_000_000;
    private static readonly string[] Fields = ["a", "b", "c"];

    public static TheoryData<string> VectorNames() =>
        [.. Vectors()["vectors"]!.AsArray().Select(vector => vector!["name"]!.GetValue<string>())];

    [Theory]
    [MemberData(nameof(VectorNames))]
    public void MatchesTheSharedVector(string name)
    {
        var file = Vectors();
        var vector = file["vectors"]!.AsArray().Single(item => item!["name"]!.GetValue<string>() == name)!;
        var stored = Read(vector["stored"]);

        var merged = SyncMerge.Merge(stored, Read(vector["incoming"])!, file["serverTime"]!.GetValue<long>());

        Assert.Equal(State(Read(vector["merged"])!), State(merged));
        Assert.Equal(vector["changed"]!.GetValue<bool>(), !ReferenceEquals(stored, merged));
    }

    [Fact]
    public void Idempotence() => ForEachHistory((random, rows) =>
    {
        SyncRow? state = null;
        foreach (var row in rows)
        {
            state = SyncMerge.Merge(state, row, Now);
            Assert.Same(state, SyncMerge.Merge(state, row, Now));
        }
    });

    [Fact]
    public void OrderIndependenceForDistinctTimes() => ForEachHistory((random, _) =>
    {
        long[] times = [.. Enumerable.Range(1, 40).Select(time => (long)time)];
        random.Shuffle(times);
        var next = 0;
        List<SyncRow> rows = [.. Enumerable.Range(0, random.Next(2, 8)).Select(_ => Edit(random, () => times[next++]))];
        if (random.Next(3) == 0)
        {
            rows.Add(Deleted("note", "self", times[next]));
        }
        // The second order also delivers some rows twice.
        SyncRow[] other = [.. rows, .. rows.Where(_ => random.Next(2) == 0)];
        random.Shuffle(other);

        Assert.Equal(State(Apply(rows)), State(Apply(other)));
    });

    [Fact]
    public void DeleteWins() => ForEachHistory((random, rows) =>
    {
        rows.Insert(random.Next(rows.Count + 1), Deleted("note", "self", random.Next(100)));

        var state = Apply(rows);

        Assert.NotNull(state.DeletedAt);
        Assert.Empty(state.Fields);
    });

    [Fact]
    public void TimesNeverGoBackOrBeyondTheTolerance() => ForEachHistory((random, rows) =>
    {
        SyncRow? state = null;
        foreach (var (merged, row) in rows.Index())
        {
            var next = SyncMerge.Merge(state, row, Now);
            // A guarded change goes 1 ms after a stored time that is still ahead.
            Assert.All(next.Fields.Values,
                field => Assert.InRange(field.T, 0, Now + SyncMerge.ClockToleranceMs + merged));
            if (state is not null && next.DeletedAt is null)
            {
                Assert.All(state.Fields, field => Assert.True(next.Fields[field.Key].T >= field.Value.T));
            }
            state = next;
        }
    });

    [Fact]
    public void DefaultValuesNeverOverride() => ForEachHistory((random, rows) =>
    {
        var state = Apply(rows);
        var defaults = Row("note", "self", [.. Fields.Select(name => (name, (object?)"default", 0L))]);

        var merged = SyncMerge.Merge(state, defaults, Now);

        Assert.All(state.Fields, field => Assert.Equal(field.Value, merged.Fields[field.Key]));
    });

    // Devices with their own clocks, also far ahead of the server's: each adopts the row it pulls, edits it with a time
    // past the one it saw, and sends it.
    [Fact]
    public void AnEditMadeAfterSeeingAChangeWinsAndDevicesConvergeWhateverTheClocks() => ForEachHistory((random, _) =>
    {
        long[] skews = [.. Enumerable.Range(0, 3).Select(_ => random.Next(3) switch
        {
            0 => 0L,
            1 => random.Next(-600_000, 600_000),
            _ => 31_536_000_000L,
        })];
        var seen = new SyncRow?[skews.Length];
        SyncRow? state = null;
        var serverTime = Now;
        for (var step = random.Next(1, 20); step > 0; step--)
        {
            serverTime += random.Next(3);
            var device = random.Next(skews.Length);
            seen[device] = state;
            var name = Fields[random.Next(Fields.Length)];
            var before = seen[device]?.Fields.GetValueOrDefault(name)?.T ?? 0;
            var edit = Row("note", "self", (name, $"{step}", Math.Max(serverTime + skews[device], before + 1)));

            state = SyncMerge.Merge(state, edit, serverTime);

            Assert.Equal($"{step}", state.Fields[name].V);
            // The answer is what the device now holds; sending that again changes nothing.
            seen[device] = state;
            Assert.Same(state, SyncMerge.Merge(state, seen[device]!, serverTime));
        }

        // Once every device has pulled the row, sending it changes nothing, also when the server's clock is earlier.
        Assert.Same(state, SyncMerge.Merge(state, state!, serverTime - 5_000));
    });

    private static void ForEachHistory(Action<Random, List<SyncRow>> property)
    {
        for (var seed = 0; seed < Histories; seed++)
        {
            var random = new Random(seed);
            // Times collide, include defaults and reach far into the future.
            long Time() => random.Next(9) switch
            {
                0 => 0,
                1 => Now + random.Next(2) * SyncMerge.ClockToleranceMs * 10,
                2 => Now + SyncMerge.ClockToleranceMs,
                _ => random.Next(1, 20),
            };
            List<SyncRow> rows = [.. Enumerable.Range(0, random.Next(1, 8)).Select(_ =>
                random.Next(10) == 0 ? Deleted("note", "self", Time()) : Edit(random, Time))];
            try
            {
                property(random, rows);
            }
            catch (Exception exception)
            {
                throw new InvalidOperationException($"Failed with seed {seed}.", exception);
            }
        }
    }

    private static SyncRow Edit(Random random, Func<long> time) => Row("note", "self",
        [.. Fields.Where(_ => random.Next(2) == 0).Select(name => (name, (object?)$"{random.Next(3)}", time()))]);

    private static SyncRow Apply(IEnumerable<SyncRow> rows) =>
        rows.Aggregate((SyncRow?)null, (state, row) => SyncMerge.Merge(state, row, Now))!;

    // Comparable text with fields in a fixed order.
    private static string State(SyncRow row) => Text(new
    {
        row.Type,
        row.Id,
        row.CreatedAt,
        row.DeletedAt,
        Fields = row.Fields.OrderBy(field => field.Key, StringComparer.Ordinal).Select(field => new { field.Key, field.Value }),
    });

    private static JsonNode Vectors() => JsonNode.Parse(Contract("merge-vectors.json"))!;

    // Values as the validator produces them: strings, longs, doubles, bools and null.
    private static SyncRow? Read(JsonNode? node)
    {
        if (node?.Deserialize<SyncRow>(Json) is not { } row)
        {
            return null;
        }
        return row with
        {
            Fields = row.Fields.ToDictionary(field => field.Key, field => field.Value with
            {
                V = ((JsonElement?)field.Value.V) is not { } value ? null : value.ValueKind switch
                {
                    JsonValueKind.String => value.GetString(),
                    JsonValueKind.Number => value.TryGetInt64(out var integer) ? integer : value.GetDouble(),
                    _ => value.GetBoolean(),
                },
            }),
        };
    }
}
