using System.Text;
using System.Text.Json.Nodes;
using Denz.Api.Sync;
using static Denz.Api.Tests.Sync.SyncTestData;

namespace Denz.Api.Tests.Sync;

public sealed class SyncValidatorTests
{
    private const string NoteId = "0f8fad5b-d9cb-469f-a165-70867728950e";
    private static readonly SyncTypeRegistry Registry = SyncTypeRegistry.Parse(AllKinds);

    private static CheckedRow Single(JsonObject row) =>
        Assert.Single(Check(Registry, new JsonObject { ["rows"] = new JsonArray(row) }.ToJsonString()).Rows);

    private static JsonObject Note(string field, string value) => new()
    {
        ["type"] = "note",
        ["id"] = NoteId,
        ["createdAt"] = 1,
        ["deletedAt"] = null,
        ["fields"] = new JsonObject { [field] = new JsonObject { ["v"] = JsonNode.Parse(value), ["t"] = 2 } },
    };

    [Theory]
    [InlineData("title", "\"abcde\"")]
    [InlineData("title", "\"\"")]
    [InlineData("title", "null")]
    [InlineData("title", "\"\\ud83d\\ude00\\ud83d\\ude00\\ud83d\\ude00\\ud83d\\ude00\\ud83d\\ude00\"")]
    [InlineData("memo", "\"a\\nb\\r\"")]
    [InlineData("category", "\"a\"")]
    [InlineData("category", "\"not_yet_known_0123456789_abcdefg\"")]
    [InlineData("parent_id", "\"0f8fad5b-d9cb-469f-a165-70867728950e\"")]
    [InlineData("parent_id", "null")]
    [InlineData("reps", "1")]
    [InlineData("reps", "10")]
    [InlineData("weight", "0")]
    [InlineData("weight", "72.5")]
    [InlineData("weight", "500")]
    [InlineData("done", "true")]
    [InlineData("done", "false")]
    [InlineData("logged_at", "0")]
    public void AcceptsValuesWithinTheirKindAndLimits(string field, string value)
    {
        var row = Single(Note(field, value));

        Assert.Null(row.Code);
        Assert.Equal(2, row.Row!.Fields[field].T);
    }

    [Theory]
    [InlineData("title", "\"abcdef\"")]
    [InlineData("title", "\"a\\nb\"")]
    [InlineData("title", "\"a\\u0000\"")]
    [InlineData("title", "\"a\\u007f\"")]
    [InlineData("title", "\"a\\rb\"")]
    [InlineData("title", "\"a\\tb\"")]
    [InlineData("memo", "\"a\\tb\"")]
    [InlineData("memo", "\"a\\u0000\"")]
    [InlineData("memo", "\"a\\u007f\"")]
    [InlineData("memo", "\"a\\u0085b\"")]
    [InlineData("memo", "\"a\\nbcde\"")]
    [InlineData("title", "1")]
    [InlineData("title", "true")]
    [InlineData("category", "\"\"")]
    [InlineData("category", "\"Upper\"")]
    [InlineData("category", "\"with space\"")]
    [InlineData("category", "\"not_yet_known_0123456789_abcdefgh\"")]
    [InlineData("category", "null")]
    [InlineData("parent_id", "\"self\"")]
    [InlineData("parent_id", "\"0F8FAD5B-D9CB-469F-A165-70867728950E\"")]
    [InlineData("parent_id", "\"x' or PartitionKey ne '\"")]
    [InlineData("reps", "0")]
    [InlineData("reps", "11")]
    [InlineData("reps", "1.5")]
    [InlineData("reps", "1e30")]
    [InlineData("reps", "\"1\"")]
    [InlineData("reps", "null")]
    [InlineData("weight", "-0.1")]
    [InlineData("weight", "500.1")]
    [InlineData("weight", "1e400")]
    [InlineData("weight", "\"NaN\"")]
    [InlineData("done", "0")]
    [InlineData("done", "\"true\"")]
    [InlineData("done", "null")]
    [InlineData("logged_at", "-1")]
    [InlineData("logged_at", "1.5")]
    public void RejectsValuesOutsideTheirKindAndLimits(string field, string value)
    {
        var row = Single(Note(field, value));

        Assert.Equal("invalid_value", row.Code);
        Assert.Null(row.Row);
    }

    // Every limit of every registered type, so later types are covered without new tests.
    [Fact]
    public void EnforcesEveryLimitOfEveryRegisteredType()
    {
        var registry = SyncTypeRegistry.Load();

        Assert.All(registry.Types, type =>
        {
            var id = type.Singleton ? "self" : NoteId;
            string? Code(string name, object? value) =>
                Assert.Single(Check(registry, Body(Row(type.Code, id, (name, value, 1)))).Rows).Code;

            Assert.Equal("unknown_field", Code("not_registered", "x"));
            Assert.Equal("invalid_id",
                Assert.Single(Check(registry, Body(Row(type.Code, type.Singleton ? NoteId : "self"))).Rows).Code);
            Assert.All(type.Fields, field =>
            {
                Assert.Equal(field.Nullable ? null : "invalid_value", Code(field.Name, null));
                var (valid, invalid) = field.Kind switch
                {
                    FieldKind.Text => ((object)new string('a', field.MaxLength!.Value), (object)new string('a', field.MaxLength!.Value + 1)),
                    FieldKind.Code => (new string('a', 32), new string('a', 33)),
                    FieldKind.Ref => (NoteId, "self"),
                    FieldKind.Integer or FieldKind.Real => (field.Min ?? 0, field.Max + 1 ?? (object)"1"),
                    FieldKind.Boolean => (true, 1),
                    _ => (0, -1),
                };
                Assert.Null(Code(field.Name, valid));
                Assert.Equal("invalid_value", Code(field.Name, invalid));
            });
        });
    }

    [Theory]
    [InlineData("unknown", "self", "unknown_type")]
    [InlineData("user_profile|self", "self", "unknown_type")]
    [InlineData("user_profile", "0f8fad5b-d9cb-469f-a165-70867728950e", "invalid_id")]
    [InlineData("note", "self", "invalid_id")]
    [InlineData("note", "0F8FAD5B-D9CB-469F-A165-70867728950E", "invalid_id")]
    [InlineData("note", "0f8fad5bd9cb469fa16570867728950e", "invalid_id")]
    [InlineData("note", "~meta", "invalid_id")]
    [InlineData("note", "a/b\\c#d?e", "invalid_id")]
    public void RejectsUnknownTypesAndMalformedIds(string type, string id, string code)
    {
        var row = Assert.Single(Check(Registry, Body(Row(type, id))).Rows);

        Assert.Equal((type, id, code), (row.Type, row.Id, row.Code));
    }

    [Theory]
    [InlineData("createdAt")]
    [InlineData("deletedAt")]
    public void RejectsNegativeRowTimes(string member)
    {
        var row = Note("done", "true");
        row[member] = -1;

        Assert.Equal("invalid_value", Single(row).Code);
    }

    [Fact]
    public void RejectsNegativeChangeTimes() =>
        Assert.Equal("invalid_value",
            Assert.Single(Check(Registry, Body(Row("user_profile", "self", ("display_name", "a", -1)))).Rows).Code);

    [Fact]
    public void RefusedRowsDoNotAffectTheOthers()
    {
        var push = Check(Registry, Body(Profile("Aron", 1), Row("unknown", "self"), Row("note", NoteId, ("done", true, 1))));

        Assert.Null(push.Refusal);
        Assert.Equal([null, "unknown_type", null], push.Rows.Select(row => row.Code));
    }

    [Fact]
    public void RejectsARowOver32KiB()
    {
        var push = Check(Registry, Body(Profile(new string('a', 32 * 1024), 1), Profile("Aron", 1)));

        Assert.Equal(["too_large", null], push.Rows.Select(row => row.Code));
    }

    [Theory]
    [InlineData(30, null)]
    [InlineData(31, 413)]
    public void LimitsTheNumberOfRows(int count, int? refusal)
    {
        var rows = Enumerable.Range(0, count).Select(_ => Row("note", NewId())).ToArray();

        var push = Check(Registry, Body(rows));

        Assert.Equal(refusal, push.Refusal);
        Assert.Equal(refusal is null ? count : 0, push.Rows.Count);
    }

    [Theory]
    [InlineData(1024 * 1024, null)]
    [InlineData(1024 * 1024 + 1, 413)]
    public void LimitsTheRequestSize(int size, int? refusal) =>
        Assert.Equal(refusal, Check(Registry, """{"rows":[]}""".PadRight(size)).Refusal);

    [Theory]
    [InlineData("")]
    [InlineData("null")]
    [InlineData("[]")]
    [InlineData("{}")]
    [InlineData("""{"rows":{}}""")]
    [InlineData("""{"rows":[],"userId":"x"}""")]
    [InlineData("""{"rows":[],"rows":[]}""")]
    [InlineData("""{"rows":[],}""")]
    [InlineData("""{"rows":[]}{}""")]
    [InlineData("""/* c */{"rows":[]}""")]
    [InlineData("""{"rows":[1]}""")]
    [InlineData("""{"rows":[{}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":null}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":null,"fields":{},"oid":"x"}]}""")]
    [InlineData("""{"rows":[{"type":1,"id":"a","createdAt":1,"deletedAt":null,"fields":{}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":null,"createdAt":1,"deletedAt":null,"fields":{}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":"1","deletedAt":null,"fields":{}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1.5,"deletedAt":null,"fields":{}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":false,"fields":{}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":null,"fields":[]}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":null,"fields":{"done":true}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":null,"fields":{"done":{"v":true}}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":null,"fields":{"done":{"v":{},"t":1}}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":null,"fields":{"done":{"v":true,"t":null}}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":null,"fields":{"done":{"v":true,"t":1,"x":1}}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"a","createdAt":1,"deletedAt":null,"fields":{"done":{"v":true,"t":1},"done":{"v":true,"t":1}}}]}""")]
    [InlineData("""{"rows":[{"type":"\ud800","id":"a","createdAt":1,"deletedAt":null,"fields":{}}]}""")]
    [InlineData("""{"rows":[{"type":"note","id":"0f8fad5b-d9cb-469f-a165-70867728950e","createdAt":1,"deletedAt":null,"fields":{"title":{"v":"\udc00","t":1}}}]}""")]
    public void RefusesAMalformedRequest(string body)
    {
        var push = Check(Registry, body);

        Assert.Equal(400, push.Refusal);
        Assert.Empty(push.Rows);
    }

    [Fact]
    public void RefusesInvalidUtf8AndDeepNesting()
    {
        byte[] invalid = [.. Encoding.UTF8.GetBytes("""{"rows":[],"x":" """), 0xFF, .. "\"}"u8];

        Assert.Equal(400, SyncValidator.Check(Registry, invalid).Refusal);
        Assert.Equal(400, Check(Registry, $$"""{"rows":{{new string('[', 100)}}{{new string(']', 100)}}}""").Refusal);
    }
}
